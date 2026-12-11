package com.aptasks.dto.task

import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * Quadro semanal: duas semanas anteriores, a atual e duas próximas, nessa ordem. [extendedUntil] vem preenchido
 * quando o prazo da semana atual foi prorrogado e a rotação está adiada.
 */
data class WeeklyBoardResponse(
    val weeks: List<BoardWeekResponse>,
    val extendedUntil: Instant? = null,
    /** Semana passada que o administrador autorizou mostrar; as semanas ficam centradas nela. */
    val viewingWeek: LocalDate? = null
)

data class BoardWeekResponse(
    val weekStart: LocalDate,
    val weekEnd: LocalDate,
    /** "previous2", "previous", "current", "viewing" (semana passada autorizada), "next" ou "next2". */
    val position: String,
    val entries: List<BoardEntryResponse>
)

data class BoardEntryResponse(
    /** Tarefa da linha; null quando ela foi apagada depois da semana (então não dá para editar o status). */
    val taskId: UUID?,
    val userId: UUID,
    val userName: String,
    val taskDescription: String,
    /** "done", "missed", "pending", "upcoming" ou "unknown" (semana passada sem registro). */
    val status: String
)
