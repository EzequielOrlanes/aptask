package com.aptasks.service

import com.aptasks.config.WEEKLY_BOARD_CACHE
import com.aptasks.dto.task.BoardEntryResponse
import com.aptasks.dto.task.BoardWeekResponse
import com.aptasks.dto.task.TaskRotationOutcome
import com.aptasks.dto.task.WeeklyBoardResponse
import com.aptasks.repository.TaskRepository
import com.aptasks.repository.TaskRotationHistoryRepository
import com.aptasks.repository.TaskWeekWindowRepository
import com.aptasks.repository.UserRepository
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * Monta o quadro semanal com cinco semanas: duas anteriores (do histórico), a atual (ao vivo) e
 * duas próximas (previstas pela mesma regra da rotação, sem gravar nada).
 *
 * Com uma janela autorizada pelo administrador (ver [WeekWindowService]), o quadro se centra numa semana
 * passada ("viewing"); a semana em vigor e a previsão da próxima continuam as mesmas.
 */
@Service
class WeeklyBoardService(
    private val taskRepository: TaskRepository,
    private val userRepository: UserRepository,
    private val historyRepository: TaskRotationHistoryRepository,
    private val rotationService: TaskRotationService,
    private val windowRepository: TaskWeekWindowRepository
) {
    /** Lido do cache Redis por semana; a prorrogação que vence com o tempo é coberta pelo TTL. */
    @Cacheable(cacheNames = [WEEKLY_BOARD_CACHE], key = "T(com.aptasks.service.WeekKeys).weekStart(#a0).toString()")
    fun getBoard(now: Instant = Instant.now()): WeeklyBoardResponse {
        // Com o prazo prorrogado, a semana antiga continua sendo a atual até a rotação acontecer.
        val extension = rotationService.activeExtension(now)
        val calendarStart = rotationService.calendarWeekStart(now)
        val weekStart = extension?.weekStart ?: calendarStart
        val nextStart = maxOf(weekStart.plusWeeks(1), calendarStart)
        val residents = userRepository.findAll()
        val residentsById = residents.associateBy { it.id }
        val tasks = taskRepository.findAll()

        val currentOwners = tasks.mapNotNull { task ->
            val owner = runCatching { UUID.fromString(task.userId) }.getOrNull()?.let { residentsById[it] }
            owner?.let { task to it }
        }
        val current = currentOwners.map { (task, owner) ->
            BoardEntryResponse(task.id, owner.id, owner.name, task.description, if (task.isCompleted) "done" else "pending")
        }

        // Cada semana prevista usa os responsáveis da anterior para ninguém repetir a tarefa.
        val firstOwners = currentOwners.associate { (task, owner) -> task.id to owner.id }
        val nextPlan = rotationService.planWeek(nextStart, tasks, residents, firstOwners)
        val secondOwners = nextPlan.associate { (task, owner) -> task.id to owner.id }
        val nextPlan2 = rotationService.planWeek(nextStart.plusWeeks(1), tasks, residents, secondOwners)

        val window = windowRepository.find()?.takeIf { it.isBefore(weekStart) }
        val center = window ?: weekStart
        val weeks = (-2L..2L).map { offset ->
            val start = center.plusWeeks(offset)
            val entries = when {
                start.isBefore(weekStart) -> past(start)
                start == weekStart -> current
                start == nextStart -> upcoming(nextPlan)
                start == nextStart.plusWeeks(1) -> upcoming(nextPlan2)
                else -> emptyList()
            }
            val position = when {
                start == weekStart -> "current"
                start == center -> "viewing"
                else -> listOf("previous2", "previous", "viewing", "next", "next2")[(offset + 2).toInt()]
            }
            week(start, position, entries)
        }
        return WeeklyBoardResponse(weeks, extendedUntil = extension?.extendedUntil, viewingWeek = window)
    }

    private fun past(weekStart: LocalDate): List<BoardEntryResponse> =
        historyRepository.findOutcomesByWeek(weekStart).map(::entryFor)

    private fun entryFor(outcome: TaskRotationOutcome) = BoardEntryResponse(
        taskId = outcome.taskId,
        userId = outcome.userId,
        userName = outcome.userName,
        taskDescription = outcome.taskDescription,
        status = when (outcome.isCompleted) {
            true -> "done"
            false -> "missed"
            null -> "unknown"
        }
    )

    private fun upcoming(plan: List<Pair<com.aptasks.model.Task, com.aptasks.model.User>>) =
        plan.map { (task, owner) -> BoardEntryResponse(task.id, owner.id, owner.name, task.description, "upcoming") }

    private fun week(start: LocalDate, position: String, entries: List<BoardEntryResponse>) =
        BoardWeekResponse(start, start.plusDays(6), position, entries)
}
