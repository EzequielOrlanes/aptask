package com.aptasks.service

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Segunda-feira da semana de [now] no fuso da casa; usada como chave do cache semanal. */
object WeekKeys {
    private val householdZone = ZoneId.of("America/Sao_Paulo")

    @JvmStatic
    fun weekStart(now: Instant): LocalDate =
        now.atZone(householdZone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
}
