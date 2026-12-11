import React from "react";
import ResidentAvatar from "../ResidentAvatar";
import { STATUS_LABELS, STATUS_MARKS } from "../../data/board";

// Com `onToggle` (só o admin), o emoji vira um botão que alterna entre concluída e não concluída.
export function StatusBadge({ status, onToggle, taskName }) {
  const action = status === "done" ? "Marcar como não concluída" : "Marcar como concluída";
  return (
    <span className={`task-status board-status is-${status}`} title={STATUS_LABELS[status]}>
      {onToggle ? (
        <button type="button" className="board-status-toggle" onClick={onToggle} title={action} aria-label={`${action}: ${taskName}`}>
          {STATUS_MARKS[status]}
        </button>
      ) : <span aria-hidden="true">{STATUS_MARKS[status]}</span>}
      <span>{STATUS_LABELS[status]}</span>
    </span>
  );
}

export function PersonLabel({ person }) {
  return (
    <span className="board-person">
      <ResidentAvatar resident={person} size="small" />
      <strong>{person.name}</strong>
    </span>
  );
}
