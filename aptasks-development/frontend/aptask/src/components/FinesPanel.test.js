import { render, screen, fireEvent, waitFor } from "@testing-library/react";
import FinesPanel, { parseFineAmount } from "./FinesPanel";
import { compressImage, PhotoError } from "../utils/compressImage";

// jsdom não decodifica imagens nem tem canvas.
jest.mock("../utils/compressImage", () => ({
  compressImage: jest.fn(),
  PhotoError: class PhotoError extends Error {},
}));

const residents = [
  { id: "r-ana", name: "Ana" },
  { id: "r-bia", name: "Bia" },
  { id: "r-caio", name: "Caio" },
];
const currentResident = residents[0];

const fines = [
  { id: "f1", timestamp: "2026-10-15T12:00:00", amount: 5, senderId: "casa", senderName: "Casa", receiverId: "r-ana", receiverName: "Ana", isPaid: false, direction: "received" },
  { id: "f2", timestamp: "2026-10-14T09:30:00", amount: 10.5, senderId: "r-ana", senderName: "Ana", receiverId: "r-bia", receiverName: "Bia", isPaid: true, direction: "sent" },
];

function renderPanel(props = {}) {
  const handlers = {
    onApplyFine: jest.fn().mockResolvedValue(undefined),
    onMarkFinePaid: jest.fn().mockResolvedValue(undefined),
  };
  render(<FinesPanel fines={fines} residents={residents} currentResident={currentResident} {...handlers} {...props} />);
  return handlers;
}

describe("parseFineAmount", () => {
  it("accepts comma or dot decimals with up to two places", () => {
    expect(parseFineAmount("5")).toBe(5);
    expect(parseFineAmount("5,5")).toBe(5.5);
    expect(parseFineAmount("12.50")).toBe(12.5);
  });

  it("rejects zero, negatives, too many decimals and text", () => {
    ["0", "0,00", "-3", "1.234", "abc", "", "1e3"].forEach(text => {
      expect(parseFineAmount(text)).toBeNull();
    });
  });
});

function fillForm({ receiver = "r-bia", amount = "5", description = "Louça na pia" } = {}) {
  fireEvent.change(screen.getByLabelText("Morador"), { target: { value: receiver } });
  fireEvent.change(screen.getByLabelText("Valor (R$)"), { target: { value: amount } });
  fireEvent.change(screen.getByLabelText("Descrição"), { target: { value: description } });
}

const choosePhoto = file => fireEvent.change(screen.getByLabelText("Foto (opcional)"), { target: { files: [file] } });
const photoFile = new File(["conteudo"], "prova.png", { type: "image/png" });

describe("FinesPanel", () => {
  // jsdom não implementa URLs de objeto.
  beforeEach(() => {
    URL.createObjectURL = jest.fn(() => "blob:previa");
    URL.revokeObjectURL = jest.fn();
  });

  it("previews the chosen photo until it is removed", () => {
    renderPanel();

    choosePhoto(photoFile);
    expect(screen.getByRole("img", { name: "Pré-visualização da foto" })).toHaveAttribute("src", "blob:previa");

    fireEvent.click(screen.getByRole("button", { name: "Remover foto" }));
    expect(screen.queryByRole("img", { name: "Pré-visualização da foto" })).not.toBeInTheDocument();
    expect(URL.revokeObjectURL).toHaveBeenCalledWith("blob:previa");
  });

  it("separates received fines from fines applied by the resident", () => {
    renderPanel();

    expect(screen.getByRole("heading", { name: "Recebidas" })).toBeInTheDocument();
    expect(screen.getByText("Aplicada por Casa")).toBeInTheDocument();
    expect(screen.getByText("Você aplicou a Bia")).toBeInTheDocument();
    expect(screen.getByText("Paga")).toBeInTheDocument();
  });

  it("marks an unpaid fine as paid through the callback", async () => {
    const { onMarkFinePaid } = renderPanel();

    fireEvent.click(screen.getByRole("button", { name: "Marcar como paga" }));

    await waitFor(() => expect(onMarkFinePaid).toHaveBeenCalledWith("f1"));
    expect(await screen.findByText("Multa marcada como paga.")).toBeInTheDocument();
  });

  it("keeps the apply button disabled until resident, valid amount and description are filled", () => {
    renderPanel();
    const button = screen.getByRole("button", { name: "Aplicar multa" });

    expect(button).toBeDisabled();

    fireEvent.change(screen.getByLabelText("Morador"), { target: { value: "r-bia" } });
    expect(button).toBeDisabled();

    fireEvent.change(screen.getByLabelText("Valor (R$)"), { target: { value: "0" } });
    expect(button).toBeDisabled();
    expect(screen.getByRole("alert")).toHaveTextContent("maior que zero");

    fireEvent.change(screen.getByLabelText("Valor (R$)"), { target: { value: "7,5" } });
    expect(button).toBeDisabled();

    fireEvent.change(screen.getByLabelText("Descrição"), { target: { value: "   " } });
    expect(button).toBeDisabled();

    fireEvent.change(screen.getByLabelText("Descrição"), { target: { value: "Louça na pia" } });
    expect(button).toBeEnabled();
  });

  it("does not offer the resident themselves as the receiver", () => {
    renderPanel();

    const options = screen.getAllByRole("option").map(option => option.textContent);
    expect(options).toContain("Bia");
    expect(options).not.toContain("Ana");
  });

  it("submits receiver, numeric amount and trimmed description, then clears the form", async () => {
    const { onApplyFine } = renderPanel();

    fillForm({ receiver: "r-caio", amount: "2,5", description: "  Lixo na sala  " });
    fireEvent.click(screen.getByRole("button", { name: "Aplicar multa" }));

    await waitFor(() => expect(onApplyFine).toHaveBeenCalledWith({ receiverId: "r-caio", amount: 2.5, description: "Lixo na sala", photo: undefined }));
    expect(await screen.findByText("Multa registrada.")).toBeInTheDocument();
    expect(screen.getByLabelText("Valor (R$)")).toHaveValue("");
    expect(screen.getByLabelText("Descrição")).toHaveValue("");
    expect(compressImage).not.toHaveBeenCalled();
  });

  it("sends the compressed photo", async () => {
    const compressed = new Blob(["menor"], { type: "image/jpeg" });
    compressImage.mockResolvedValue(compressed);
    const { onApplyFine } = renderPanel();

    fillForm();
    choosePhoto(photoFile);
    fireEvent.click(screen.getByRole("button", { name: "Aplicar multa" }));

    await waitFor(() => expect(onApplyFine).toHaveBeenCalledWith(expect.objectContaining({ photo: compressed })));
    expect(compressImage).toHaveBeenCalledWith(photoFile);
    await waitFor(() => expect(screen.queryByRole("button", { name: "Remover foto" })).not.toBeInTheDocument());
  });

  it("does not register the fine when the photo cannot be read", async () => {
    compressImage.mockRejectedValue(new PhotoError("Não foi possível abrir essa foto."));
    const { onApplyFine } = renderPanel();

    fillForm();
    choosePhoto(photoFile);
    fireEvent.click(screen.getByRole("button", { name: "Aplicar multa" }));

    expect(await screen.findByText("Não foi possível abrir essa foto.")).toBeInTheDocument();
    expect(onApplyFine).not.toHaveBeenCalled();
    expect(screen.getByLabelText("Descrição")).toHaveValue("Louça na pia");
  });

  it("drops the chosen photo when the resident removes it", async () => {
    compressImage.mockClear();
    const { onApplyFine } = renderPanel();

    fillForm();
    choosePhoto(photoFile);
    fireEvent.click(screen.getByRole("button", { name: "Remover foto" }));
    fireEvent.click(screen.getByRole("button", { name: "Aplicar multa" }));

    await waitFor(() => expect(onApplyFine).toHaveBeenCalledWith(expect.objectContaining({ photo: undefined })));
    expect(compressImage).not.toHaveBeenCalled();
  });

  it("shows the description and a link to the photo of a fine", () => {
    renderPanel({ fines: [{ ...fines[0], description: "Louça na pia", hasPhoto: true }] });

    expect(screen.getByText("Louça na pia")).toBeInTheDocument();
    const image = screen.getByRole("img", { name: "Foto da multa: Louça na pia" });
    expect(image.getAttribute("src")).toMatch(/\/fines\/f1\/photo$/);
    expect(image.closest("a")).toHaveAttribute("target", "_blank");
  });

  it("shows the backend error message when applying a fine fails", async () => {
    const error = { response: { data: { error: "O destinatário da multa não foi encontrado." } } };
    renderPanel({ onApplyFine: jest.fn().mockRejectedValue(error) });

    fillForm();
    fireEvent.click(screen.getByRole("button", { name: "Aplicar multa" }));

    expect(await screen.findByText("O destinatário da multa não foi encontrado.")).toBeInTheDocument();
  });

  it("asks for a profile before applying fines", () => {
    renderPanel({ currentResident: undefined });

    expect(screen.getByText("Escolha seu perfil para aplicar multas.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Aplicar multa" })).toBeDisabled();
  });
});
