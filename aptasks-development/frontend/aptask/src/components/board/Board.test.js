import React from "react";
import { render, screen, fireEvent, waitFor } from "@testing-library/react";

import WeeklyBoard from "./WeeklyBoard";
import { buildBoard } from "../../data/board";

const ANA = { id: "ana", name: "Ana" };
const BIA = { id: "bia", name: "Bia" };

const response = {
  weeks: [
    { weekStart: "2026-10-05", weekEnd: "2026-10-11", position: "previous", entries: [
      { userId: "ana", userName: "Ana", taskDescription: "Lixo", status: "done" },
      { userId: "bia", userName: "Bia", taskDescription: "Louça", status: "missed" },
      { userId: "bia", userName: "Bia", taskDescription: "Sala", status: "unknown" },
    ] },
    { weekStart: "2026-10-12", weekEnd: "2026-10-18", position: "current", entries: [
      { userId: "ana", userName: "Ana", taskDescription: "Louça", status: "pending" },
    ] },
    { weekStart: "2026-10-19", weekEnd: "2026-10-25", position: "next", entries: [
      { userId: "bia", userName: "Bia", taskDescription: "Lixo", status: "upcoming" },
    ] },
  ],
};

describe("buildBoard", () => {
  it("monta as três semanas com rótulos, intervalo e semana atual marcada", () => {
    const { weeks } = buildBoard(response, [ANA, BIA]);
    expect(weeks.map(week => week.label)).toEqual(["Semana anterior", "Esta semana", "Próxima semana"]);
    expect(weeks[1].range).toBe("12/10 – 18/10");
    expect(weeks.map(week => week.isCurrent)).toEqual([false, true, false]);
  });

  it("agrupa as tarefas de cada morador por semana, inclusive várias na mesma semana", () => {
    const { people } = buildBoard(response, [ANA, BIA]);
    expect(people[1].cells[0].items).toEqual([
      { task: "Louça", status: "missed", taskId: null },
      { task: "Sala", status: "unknown", taskId: null },
    ]);
    expect(people[0].cells[2].items).toEqual([]);
  });

  it("não inventa semanas nem moradores sem dados", () => {
    expect(buildBoard(null, []).weeks).toEqual([]);
    expect(buildBoard(response, []).people).toEqual([]);
  });
});

describe("WeeklyBoard", () => {
  const renderBoard = props => render(<WeeklyBoard board={response} residents={[ANA, BIA]} ready {...props} />);

  it("mostra o esqueleto enquanto o backend não respondeu", () => {
    renderBoard({ ready: false, board: null });
    expect(screen.getByText("Carregando tarefas…")).toBeInTheDocument();
    expect(screen.queryByText("Ana")).not.toBeInTheDocument();
  });

  it("avisa quando não há tarefas", () => {
    renderBoard({ board: { weeks: [] } });
    expect(screen.getByText("Nenhuma tarefa cadastrada para esta semana.")).toBeInTheDocument();
  });

  it("mostra a semana atual em foco e as vizinhas desfocadas", () => {
    renderBoard();
    expect(screen.queryByText(/Dados de exemplo/)).not.toBeInTheDocument();
    const current = screen.getByRole("region", { name: /Esta semana/ });
    expect(current).toHaveAttribute("aria-current", "true");
    expect(current).toHaveAttribute("data-offset", "0");
    expect(screen.getByRole("button", { name: /Semana anterior, / })).toHaveAttribute("data-offset", "-1");
    expect(screen.getByRole("button", { name: /Próxima semana, / })).toHaveAttribute("data-offset", "1");
  });

  it("mostra o resultado da semana anterior ao trazê-la para o foco", () => {
    renderBoard();
    fireEvent.click(screen.getByRole("button", { name: /Semana anterior, / }));
    const previous = screen.getByRole("region", { name: /Semana anterior/ });
    expect(previous).toHaveAttribute("data-offset", "0");
    expect(previous).toHaveTextContent("Lixo");
    expect(previous).toHaveTextContent("Concluída");
    expect(previous).toHaveTextContent("Não feita");
    expect(previous).toHaveTextContent("Sem registro");
  });

  it("avisa que o prazo foi prorrogado e a rotação está adiada", () => {
    renderBoard({ board: { ...response, extendedUntil: "2026-10-22T21:00:00Z" } });
    expect(screen.getByRole("status")).toHaveTextContent("Prazo da semana prorrogado até");
    expect(screen.getByRole("status")).toHaveTextContent("rotação acontece depois");
  });

  it("não mostra aviso de prorrogação quando o prazo não foi prorrogado", () => {
    renderBoard();
    expect(screen.queryByText(/prorrogado/)).not.toBeInTheDocument();
  });

  it("indica quem não tem tarefa na semana", () => {
    renderBoard();
    expect(screen.getByRole("region", { name: /Esta semana/ })).toHaveTextContent("Sem tarefa");
  });

  it("navega pelos botões e para nas pontas", () => {
    renderBoard();
    fireEvent.click(screen.getByRole("button", { name: "Próxima semana" }));
    expect(screen.getByRole("button", { name: "Próxima semana" })).toBeDisabled();
    expect(screen.getByRole("region", { name: /Próxima semana/ })).toHaveAttribute("data-offset", "0");
  });
});

describe("editar o prazo pela data da semana", () => {
  const futureValue = () => {
    const date = new Date(Date.now() + 2 * 24 * 3600 * 1000);
    const local = new Date(date.getTime() - date.getTimezoneOffset() * 60000);
    return local.toISOString().slice(0, 16);
  };
  const pastValue = () => {
    const date = new Date(Date.now() - 2 * 24 * 3600 * 1000);
    const local = new Date(date.getTime() - date.getTimezoneOffset() * 60000);
    return local.toISOString().slice(0, 16);
  };
  const renderAdmin = onExtendWeek => render(
    <WeeklyBoard board={response} residents={[ANA, BIA]} ready canEdit onExtendWeek={onExtendWeek} />
  );
  const pick = value => fireEvent.change(screen.getByLabelText("Novo prazo"), { target: { value } });

  it("não mostra a data clicável para quem não é administrador", () => {
    render(<WeeklyBoard board={response} residents={[ANA, BIA]} ready onExtendWeek={jest.fn()} />);
    expect(screen.queryByRole("button", { name: /Editar o prazo/ })).not.toBeInTheDocument();
  });

  it("pergunta se pode salvar e envia o prazo da semana atual", async () => {
    const onExtendWeek = jest.fn().mockResolvedValue({ finesCancelled: 2, finesKeptPaid: 0 });
    renderAdmin(onExtendWeek);

    fireEvent.click(screen.getByRole("button", { name: /Editar o prazo da esta semana/ }));
    expect(screen.getByRole("dialog")).toHaveTextContent("Salvar o prazo até");
    pick(futureValue());
    expect(onExtendWeek).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Salvar" }));

    await waitFor(() => expect(onExtendWeek).toHaveBeenCalledTimes(1));
    expect(onExtendWeek.mock.calls[0][0]).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/);
    expect(onExtendWeek.mock.calls[0][1]).toBe("current");
    expect(await screen.findByText(/2 multa\(s\) cancelada\(s\)/)).toBeInTheDocument();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("reabre a semana anterior quando ela está em foco", async () => {
    const onExtendWeek = jest.fn().mockResolvedValue({});
    renderAdmin(onExtendWeek);

    fireEvent.click(screen.getByRole("button", { name: /Semana anterior, / }));
    fireEvent.click(screen.getByRole("button", { name: /Editar o prazo da semana anterior/ }));
    expect(screen.getByRole("dialog")).toHaveTextContent("volta a ser a atual");
    pick(futureValue());
    fireEvent.click(screen.getByRole("button", { name: "Salvar" }));

    await waitFor(() => expect(onExtendWeek).toHaveBeenCalledTimes(1));
    expect(onExtendWeek.mock.calls[0][1]).toBe("previous");
  });

  it("não deixa salvar uma data no passado", () => {
    const onExtendWeek = jest.fn();
    renderAdmin(onExtendWeek);

    fireEvent.click(screen.getByRole("button", { name: /Editar o prazo da esta semana/ }));
    pick(pastValue());

    expect(screen.getByRole("alert")).toHaveTextContent("no futuro");
    expect(screen.getByRole("button", { name: "Salvar" })).toBeDisabled();
  });

  it("cancelar fecha o popup sem salvar", () => {
    const onExtendWeek = jest.fn();
    renderAdmin(onExtendWeek);

    fireEvent.click(screen.getByRole("button", { name: /Editar o prazo da esta semana/ }));
    fireEvent.click(screen.getByRole("button", { name: "Cancelar" }));

    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(onExtendWeek).not.toHaveBeenCalled();
  });

  it("mostra o erro e mantém o popup aberto quando o backend falha", async () => {
    const onExtendWeek = jest.fn().mockRejectedValue(new Error("falhou"));
    renderAdmin(onExtendWeek);

    fireEvent.click(screen.getByRole("button", { name: /Editar o prazo da esta semana/ }));
    pick(futureValue());
    fireEvent.click(screen.getByRole("button", { name: "Salvar" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Não foi possível salvar");
    expect(screen.getByRole("dialog")).toBeInTheDocument();
  });

  it("não oferece edição na semana seguinte", () => {
    renderAdmin(jest.fn());
    fireEvent.click(screen.getByRole("button", { name: /Próxima semana, / }));
    expect(screen.queryByRole("button", { name: /Editar o prazo da próxima semana/ })).not.toBeInTheDocument();
  });
});

describe("quando as semanas mudam", () => {
  const shifted = {
    extendedUntil: "2026-10-25T23:59:00Z",
    weeks: [
      { weekStart: "2026-09-28", weekEnd: "2026-10-04", position: "previous", entries: [] },
      { weekStart: "2026-10-05", weekEnd: "2026-10-11", position: "current", entries: [] },
      { weekStart: "2026-10-12", weekEnd: "2026-10-18", position: "next", entries: [] },
    ],
  };

  it("volta o foco para a nova semana atual, mesmo com outra semana em foco", () => {
    const { rerender } = render(<WeeklyBoard board={response} residents={[ANA, BIA]} ready />);
    fireEvent.click(screen.getByRole("button", { name: /Semana anterior, / }));
    expect(screen.getByRole("region", { name: /Semana anterior/ })).toHaveAttribute("data-offset", "0");

    // O admin reabriu a semana anterior: ela passa a ser a atual e as demais se deslocam.
    rerender(<WeeklyBoard board={shifted} residents={[ANA, BIA]} ready />);

    const current = screen.getByRole("region", { name: /Esta semana/ });
    expect(current).toHaveAttribute("data-offset", "0");
    expect(current).toHaveTextContent("05/10 – 11/10");
  });

  it("mostra o prazo prorrogado no cabeçalho da semana atual", () => {
    render(<WeeklyBoard board={shifted} residents={[ANA, BIA]} ready />);
    expect(screen.getByRole("region", { name: /Esta semana/ })).toHaveTextContent("Prazo até");
    expect(screen.getByRole("button", { name: /Semana anterior, / })).not.toHaveTextContent("Prazo até");
  });
});

describe("cinco semanas", () => {
  const five = {
    weeks: [
      { weekStart: "2026-09-28", weekEnd: "2026-10-04", position: "previous2", entries: [
        { userId: "ana", userName: "Ana", taskDescription: "Sala", status: "done" },
      ] },
      { weekStart: "2026-10-05", weekEnd: "2026-10-11", position: "previous", entries: [] },
      { weekStart: "2026-10-12", weekEnd: "2026-10-18", position: "current", entries: [
        { userId: "ana", userName: "Ana", taskDescription: "Louça", status: "pending" },
      ] },
      { weekStart: "2026-10-19", weekEnd: "2026-10-25", position: "next", entries: [] },
      { weekStart: "2026-10-26", weekEnd: "2026-11-01", position: "next2", entries: [
        { userId: "bia", userName: "Bia", taskDescription: "Lixo", status: "upcoming" },
      ] },
    ],
  };
  const renderFive = () => render(<WeeklyBoard board={five} residents={[ANA, BIA]} ready />);

  it("mostra duas semanas de cada lado da atual, com a atual em foco", () => {
    renderFive();
    expect(screen.getByRole("region", { name: /Esta semana/ })).toHaveAttribute("data-offset", "0");
    expect(screen.getByRole("button", { name: /Semana anterior, / })).toHaveAttribute("data-offset", "-1");
    expect(screen.getByRole("button", { name: /2 semanas atrás, / })).toHaveAttribute("data-offset", "-2");
    expect(screen.getByRole("button", { name: /Próxima semana, / })).toHaveAttribute("data-offset", "1");
    expect(screen.getByRole("button", { name: /Daqui a 2 semanas, / })).toHaveAttribute("data-offset", "2");
  });

  it("traz para o foco uma semana a duas posições de distância", () => {
    renderFive();
    fireEvent.click(screen.getByRole("button", { name: /2 semanas atrás, / }));
    const region = screen.getByRole("region", { name: /2 semanas atrás/ });
    expect(region).toHaveAttribute("data-offset", "0");
    expect(region).toHaveTextContent("Sala");
    expect(region).toHaveTextContent("Concluída");
  });

  it("diz 'Sem registro' numa semana passada sem tarefas no histórico", () => {
    renderFive();
    fireEvent.click(screen.getByRole("button", { name: /Semana anterior, / }));
    expect(screen.getByRole("region", { name: /Semana anterior/ })).toHaveTextContent("Sem registro");
  });

  it("esconde as semanas além de duas posições", () => {
    renderFive();
    fireEvent.click(screen.getByRole("button", { name: /2 semanas atrás, / }));
    // Com a primeira semana em foco, a última fica a quatro posições e sai de cena.
    expect(screen.getByRole("button", { name: /Daqui a 2 semanas, / })).toHaveAttribute("data-offset", "3");
  });

  it("só permite editar o prazo na semana anterior e na atual", () => {
    render(<WeeklyBoard board={five} residents={[ANA, BIA]} ready canEdit onExtendWeek={jest.fn()} />);
    fireEvent.click(screen.getByRole("button", { name: /2 semanas atrás, / }));
    expect(screen.queryByRole("button", { name: /Editar o prazo/ })).not.toBeInTheDocument();
  });
});

describe("status editável pelo admin", () => {
  const board = {
    weeks: [
      { weekStart: "2026-10-05", weekEnd: "2026-10-11", position: "previous", entries: [
        { taskId: "t1", userId: "ana", userName: "Ana", taskDescription: "Lixo", status: "missed" },
        { taskId: null, userId: "bia", userName: "Bia", taskDescription: "Apagada", status: "done" },
      ] },
      { weekStart: "2026-10-12", weekEnd: "2026-10-18", position: "current", entries: [
        { taskId: "t2", userId: "ana", userName: "Ana", taskDescription: "Louça", status: "pending" },
      ] },
    ],
  };

  it("o emoji vira botão só para o admin e só em tarefas que ainda existem", () => {
    const { rerender } = render(<WeeklyBoard board={board} residents={[ANA, BIA]} ready canEdit={false} onSetStatus={jest.fn()} />);
    expect(screen.queryByRole("button", { name: /Marcar como/ })).toBeNull();

    rerender(<WeeklyBoard board={board} residents={[ANA, BIA]} ready canEdit onSetStatus={jest.fn()} />);
    fireEvent.click(screen.getByRole("button", { name: "Ir para Semana anterior (05/10 – 11/10)" }));
    expect(screen.getAllByRole("button", { name: /Marcar como/ })).toHaveLength(1);
  });

  it("clicar no emoji pede a mudança da tarefa certa na semana certa", async () => {
    const onSetStatus = jest.fn().mockResolvedValue(undefined);
    render(<WeeklyBoard board={board} residents={[ANA, BIA]} ready canEdit onSetStatus={onSetStatus} />);

    fireEvent.click(screen.getByRole("button", { name: "Marcar como concluída: Louça" }));

    await waitFor(() => expect(onSetStatus).toHaveBeenCalledWith(expect.objectContaining({ weekStart: "2026-10-12" }), expect.objectContaining({ taskId: "t2" }), true));
  });
});
