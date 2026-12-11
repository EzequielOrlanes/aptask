import React, { useState } from "react";

// "2026-10-12" -> "2026-10-05" (soma dias sem passar por fuso horário)
function shiftWeek(isoDate, days) {
  const [year, month, day] = isoDate.split("-").map(Number);
  const date = new Date(Date.UTC(year, month - 1, day + days));
  return date.toISOString().slice(0, 10);
}

const formatDay = isoDate => isoDate.split("-").reverse().slice(0, 2).join("/");

// O admin autoriza o quadro a mostrar uma semana que já passou. É só visualização: a distribuição da
// próxima semana e a rotação não mudam, e o quadro só se move quando o admin pede aqui.
function AdminWeekWindowPanel({ board, onOpen, onClose }) {
  const [working, setWorking] = useState(false);
  const [error, setError] = useState("");
  const realWeek = board?.weeks?.find(week => week.position === "current")?.weekStart;
  const viewing = board?.viewingWeek || null;
  if (!realWeek || !onOpen) return null;

  const run = async (question, action) => {
    if (!window.confirm(question)) return;
    setWorking(true);
    setError("");
    try {
      await action();
    } catch (failure) {
      setError(failure?.response?.data?.error || "Não foi possível mudar a semana mostrada. Tente novamente.");
    } finally {
      setWorking(false);
    }
  };

  const back = () => {
    const target = shiftWeek(viewing || realWeek, -7);
    return run(`Autorizar o quadro a mostrar a semana de ${formatDay(target)}? A distribuição da próxima semana não muda.`, () => onOpen(target));
  };
  const forward = () => {
    const target = shiftWeek(viewing, 7);
    if (target >= realWeek) return reset();
    return run(`Autorizar o quadro a mostrar a semana de ${formatDay(target)}?`, () => onOpen(target));
  };
  const reset = () => run("Voltar o quadro para a semana em vigor?", onClose);

  return (
    <section className="admin-task-panel admin-week-window glass-panel" aria-labelledby="admin-week-window-title">
      <div className="admin-panel-heading">
        <div><p className="eyebrow">ÁREA ADMINISTRATIVA</p><h2 id="admin-week-window-title">Rever semana passada</h2></div>
        <span className="admin-badge">ADMIN</span>
      </div>
      <p role="status">
        {viewing
          ? `O quadro está mostrando a semana de ${formatDay(viewing)}. A rotação e a próxima semana seguem normais.`
          : "O quadro mostra a semana em vigor. Voltar para uma semana passada é só uma janela de visualização."}
      </p>
      <div className="admin-week-window-actions">
        <button type="button" onClick={back} disabled={working}>← Voltar uma semana</button>
        {viewing && <button type="button" onClick={forward} disabled={working}>Avançar uma semana →</button>}
        {viewing && <button type="button" onClick={reset} disabled={working}>Voltar para a semana atual</button>}
      </div>
      {error && <p className="board-dialog-error" role="alert">{error}</p>}
    </section>
  );
}

export default AdminWeekWindowPanel;
