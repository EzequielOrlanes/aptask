import { render, screen, fireEvent, waitFor } from "@testing-library/react";
import AdminWeekWindowPanel from "./AdminWeekWindowPanel";

const board = { weeks: [{ weekStart: "2026-10-12", position: "current" }], viewingWeek: null };

describe("AdminWeekWindowPanel", () => {
  afterEach(() => jest.restoreAllMocks());

  it("só pede a semana passada depois da confirmação do admin", async () => {
    const confirm = jest.spyOn(window, "confirm").mockReturnValueOnce(false).mockReturnValueOnce(true);
    const onOpen = jest.fn().mockResolvedValue(undefined);
    render(<AdminWeekWindowPanel board={board} onOpen={onOpen} onClose={jest.fn()} />);

    fireEvent.click(screen.getByRole("button", { name: /Voltar uma semana/ }));
    expect(onOpen).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole("button", { name: /Voltar uma semana/ }));
    await waitFor(() => expect(onOpen).toHaveBeenCalledWith("2026-10-05"));
    expect(confirm).toHaveBeenCalledTimes(2);
  });

  it("recua a partir da semana já em revisão e permite voltar à atual", async () => {
    jest.spyOn(window, "confirm").mockReturnValue(true);
    const onOpen = jest.fn().mockResolvedValue(undefined);
    const onClose = jest.fn().mockResolvedValue(undefined);
    render(<AdminWeekWindowPanel board={{ ...board, viewingWeek: "2026-10-05" }} onOpen={onOpen} onClose={onClose} />);

    fireEvent.click(screen.getByRole("button", { name: /Voltar uma semana/ }));
    await waitFor(() => expect(onOpen).toHaveBeenCalledWith("2026-09-28"));
    await waitFor(() => expect(screen.getByRole("button", { name: "Voltar para a semana atual" })).toBeEnabled());
    fireEvent.click(screen.getByRole("button", { name: "Voltar para a semana atual" }));
    await waitFor(() => expect(onClose).toHaveBeenCalled());
  });

  it("mostra o erro do backend quando a semana não tem registro", async () => {
    jest.spyOn(window, "confirm").mockReturnValue(true);
    const onOpen = jest.fn().mockRejectedValue({ response: { data: { error: "Não há registro dessa semana." } } });
    render(<AdminWeekWindowPanel board={board} onOpen={onOpen} onClose={jest.fn()} />);

    fireEvent.click(screen.getByRole("button", { name: /Voltar uma semana/ }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Não há registro dessa semana.");
  });
});
