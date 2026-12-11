package com.aptasks.dto.task

import java.time.LocalDate

/** Segunda-feira da semana passada que o administrador autoriza mostrar no quadro. */
data class WeekWindowRequest(val weekStart: LocalDate)

/** Correção do resultado de uma tarefa numa semana que já passou. */
data class PastOutcomeRequest(val weekStart: LocalDate, val taskId: java.util.UUID, val done: Boolean)
