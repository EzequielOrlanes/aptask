package com.aptasks.service

import com.aptasks.config.EvictWeeklyCaches
import com.aptasks.repository.TaskRotationHistoryRepository
import com.aptasks.repository.TaskWeekWindowRepository
import org.springframework.stereotype.Service
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * Janela de visualização do quadro: o administrador autoriza mostrar uma semana que já passou.
 * É só leitura. Não mexe em tarefas, multas, prorrogações nem na rotação, então a distribuição
 * da próxima semana continua exatamente a mesma; fechar a janela volta o quadro para a semana em vigor.
 */
@Service
class WeekWindowService(
    private val windowRepository: TaskWeekWindowRepository,
    private val historyRepository: TaskRotationHistoryRepository,
    private val rotationService: TaskRotationService
) {
    fun current(): LocalDate? = windowRepository.find()

    @EvictWeeklyCaches
    fun open(weekStart: LocalDate, now: Instant = Instant.now()): LocalDate {
        require(weekStart.dayOfWeek == DayOfWeek.MONDAY) { "A semana deve começar numa segunda-feira." }
        require(weekStart.isBefore(rotationService.currentWeekStart(now))) { "Só é possível voltar para uma semana que já passou." }
        require(historyRepository.findOutcomesByWeek(weekStart).isNotEmpty()) { "Não há registro dessa semana." }
        windowRepository.upsert(weekStart, now)
        return weekStart
    }

    /** Corrige o resultado de uma tarefa numa semana já encerrada (histórico). */
    @EvictWeeklyCaches
    fun setPastOutcome(weekStart: LocalDate, taskId: UUID, done: Boolean, now: Instant = Instant.now()) {
        require(weekStart.isBefore(rotationService.currentWeekStart(now))) { "Só é possível corrigir uma semana que já passou." }
        require(historyRepository.setOutcome(taskId, weekStart, done, now)) { "Não há registro dessa tarefa nessa semana." }
    }

    @EvictWeeklyCaches
    fun close() = windowRepository.clear()
}
