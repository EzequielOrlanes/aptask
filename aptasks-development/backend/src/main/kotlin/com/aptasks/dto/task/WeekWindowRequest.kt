package com.aptasks.dto.task

import java.time.LocalDate

/** Segunda-feira da semana passada que o administrador autoriza mostrar no quadro. */
data class WeekWindowRequest(val weekStart: LocalDate)
