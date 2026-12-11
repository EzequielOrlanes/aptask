package com.aptasks.service

import com.aptasks.config.EvictWeeklyCaches
import com.aptasks.config.WEEKLY_BOARD_CACHE
import com.aptasks.config.WEEKLY_TASKS_CACHE
import com.aptasks.model.Task
import com.aptasks.model.TaskWeekExtension
import com.aptasks.model.User
import com.aptasks.repository.TaskRepository
import com.aptasks.repository.TaskRotationHistoryRepository
import com.aptasks.repository.TaskRotationRepository
import com.aptasks.repository.TaskWeekExtensionRepository
import com.aptasks.repository.UserRepository
import mu.KotlinLogging
import org.springframework.cache.annotation.CacheEvict
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek
import java.util.UUID

private val rotationLogger = KotlinLogging.logger {}

data class WeeklyRotationResult(
    val weekStart: LocalDate,
    val rotated: Boolean,
    val taskCount: Int,
    val memberCount: Int,
    val assignmentsPerMember: Map<String, Int>
)

@Service
class TaskRotationService(
    private val taskRepository: TaskRepository,
    private val userRepository: UserRepository,
    private val taskRotationRepository: TaskRotationRepository,
    private val taskRotationHistoryRepository: TaskRotationHistoryRepository,
    private val weekExtensionRepository: TaskWeekExtensionRepository
) {
    private val householdZone = ZoneId.of("America/Sao_Paulo")
    private val rotationAnchor = LocalDate.of(1970, 1, 5) // segunda-feira

    // Depois do novo prazo, o job horário ainda precisa avaliar as multas devidas antes da rotação zerar as tarefas.
    private val extensionGrace = Duration.ofHours(1)

    /** Prorrogação em vigor: o novo prazo ainda não passou (mais a folga do job de multas). */
    fun activeExtension(now: Instant = Instant.now()): TaskWeekExtension? =
        weekExtensionRepository.findActive(now.minus(extensionGrace))

    /** Segunda-feira da semana do calendário. */
    fun calendarWeekStart(now: Instant = Instant.now()): LocalDate =
        now.atZone(householdZone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Semana em vigor: a do calendário, ou a prorrogada enquanto a rotação está adiada. */
    fun currentWeekStart(now: Instant = Instant.now()): LocalDate =
        activeExtension(now)?.weekStart ?: calendarWeekStart(now)

    /**
     * Distribui todas as tarefas cadastradas entre todos os moradores.
     * A diferença semanal entre o maior e o menor número de tarefas é no
     * máximo uma; a tarefa extra e os responsáveis avançam a cada semana.
     */
    // Só invalida quando a rotação de fato gravou: o GET chama este método a cada requisição.
    @CacheEvict(cacheNames = [WEEKLY_TASKS_CACHE, WEEKLY_BOARD_CACHE], allEntries = true, condition = "#result.rotated")
    @Transactional
    fun rotateCurrentWeek(now: Instant = Instant.now()): WeeklyRotationResult {
        val today = now.atZone(householdZone).toLocalDate()
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val tasks = taskRepository.findAll()
        val residents = userRepository.findAll()

        if (tasks.isEmpty() || residents.isEmpty()) {
            return WeeklyRotationResult(weekStart, false, tasks.size, residents.size, emptyMap())
        }

        if (activeExtension(now) != null) {
            rotationLogger.info { "Rotação de $weekStart adiada: o prazo da semana foi prorrogado." }
            return WeeklyRotationResult(weekStart, false, tasks.size, residents.size, emptyMap())
        }

        if (!taskRotationRepository.registerWeekIfAbsent(weekStart, now)) {
            return WeeklyRotationResult(weekStart, false, tasks.size, residents.size, emptyMap())
        }

        val deadline = weekDeadline(weekStart)
        val counts = residents.associate { it.id to 0 }.toMutableMap()
        val previousOwners = taskRotationHistoryRepository.findByWeek(weekStart.minusWeeks(1))
            .mapNotNull { entry -> entry.taskId?.let { it to entry.userId } }
            .toMap()

        planWeek(weekStart, tasks, residents, previousOwners).forEach { (task, responsible) ->
            // Guarda o resultado da semana que está acabando antes de a atribuição zerar a tarefa.
            taskRotationHistoryRepository.sealOutcome(
                taskId = task.id,
                beforeWeek = weekStart,
                isCompleted = task.isCompleted,
                decisionAt = task.decisionAt,
                fineApplied = task.fineAppliedAt != null
            )
            val updated = taskRepository.assignForWeek(task.id, responsible.id, deadline)
            check(updated) { "A tarefa ${task.id} deixou de existir durante a rotação semanal." }
            taskRotationHistoryRepository.recordAssignment(
                taskId = task.id,
                taskDescription = task.description,
                userId = responsible.id,
                userName = responsible.name,
                weekStart = weekStart,
                assignedAt = now
            )
            counts[responsible.id] = counts.getValue(responsible.id) + 1
        }

        return WeeklyRotationResult(
            weekStart = weekStart,
            rotated = true,
            taskCount = tasks.size,
            memberCount = residents.size,
            assignmentsPerMember = residents.associate { it.name to counts.getValue(it.id) }
        )
    }

    /**
     * Define quem fica com cada tarefa em [weekStart]. Não grava nada: serve tanto à rotação
     * quanto à previsão da próxima semana no quadro. [previousOwners] liga tarefa ao responsável
     * da semana anterior, para que ninguém repita a mesma tarefa duas semanas seguidas.
     *
     * O rodízio natural distribui as tarefas em círculo, então ninguém fica com mais de uma a mais
     * que os outros. Quando uma tarefa repetiria o responsável anterior (por exemplo, depois de
     * cadastrar ou remover uma tarefa), ela troca de responsável com outra tarefa, o que mantém a
     * distribuição igual. Só se nenhuma troca resolver, a tarefa avança para o próximo morador.
     */
    fun planWeek(
        weekStart: LocalDate,
        tasks: List<Task>,
        residents: List<User>,
        previousOwners: Map<UUID, UUID>
    ): List<Pair<Task, User>> {
        if (residents.isEmpty()) return emptyList()
        val weekIndex = ChronoUnit.WEEKS.between(rotationAnchor, weekStart)
        val owners = tasks.indices
            .map { Math.floorMod(it.toLong() + weekIndex, residents.size.toLong()).toInt() }
            .toMutableList()

        fun repeats(taskIndex: Int, residentIndex: Int) =
            previousOwners[tasks[taskIndex].id] == residents[residentIndex].id

        if (residents.size > 1) {
            for (i in tasks.indices) {
                if (!repeats(i, owners[i])) continue
                val swapWith = tasks.indices.firstOrNull { j ->
                    j != i && owners[j] != owners[i] && !repeats(i, owners[j]) && !repeats(j, owners[i])
                }
                if (swapWith != null) {
                    val resident = owners[i]
                    owners[i] = owners[swapWith]
                    owners[swapWith] = resident
                } else {
                    rotationLogger.warn {
                        "Tarefa '${tasks[i].description}' repetiu o responsável ${residents[owners[i]].name} " +
                            "na semana $weekStart e nenhuma troca resolveu; avançando para o próximo morador."
                    }
                    owners[i] = Math.floorMod(owners[i] + 1, residents.size)
                }
            }
        }
        return tasks.mapIndexed { index, task -> task to residents[owners[index]] }
    }

    /** Coloca uma nova tarefa na semana atual sem mexer nas tarefas já concluídas. */
    @EvictWeeklyCaches
    @Transactional
    fun assignNewTaskForCurrentWeek(taskId: UUID, now: Instant = Instant.now()) {
        val weekStart = currentWeekStart(now)
        if (!taskRotationRepository.hasRun(weekStart)) {
            rotateCurrentWeek(now)
            return
        }
        val tasks = taskRepository.findAll()
        val residents = userRepository.findAll()
        if (residents.isEmpty()) return
        val newTaskIndex = tasks.indexOfFirst { it.id == taskId }
        if (newTaskIndex < 0) return

        val counts = residents.associate { it.id to 0 }.toMutableMap()
        tasks.filterNot { it.id == taskId }.forEach { task ->
            val residentId = runCatching { UUID.fromString(task.userId) }.getOrNull()
            if (residentId != null && counts.containsKey(residentId)) {
                counts[residentId] = counts.getValue(residentId) + 1
            }
        }

        val lowestCount = counts.values.minOrNull() ?: return
        val leastLoadedResidents = residents.filter { counts.getValue(it.id) == lowestCount }
        val weekIndex = ChronoUnit.WEEKS.between(rotationAnchor, weekStart)
        val chosenIndex = Math.floorMod(weekIndex + newTaskIndex, leastLoadedResidents.size.toLong()).toInt()
        val responsible = leastLoadedResidents[chosenIndex]
        val updated = taskRepository.assignForWeek(taskId, responsible.id, deadlineFor(weekStart, now))
        check(updated) { "A tarefa $taskId deixou de existir durante a atribuição semanal." }
        val task = tasks.first { it.id == taskId }
        taskRotationHistoryRepository.recordAssignment(
            taskId = task.id,
            taskDescription = task.description,
            userId = responsible.id,
            userName = responsible.name,
            weekStart = weekStart,
            assignedAt = now
        )
    }

    fun getHistory(userId: UUID? = null) =
        if (userId == null) taskRotationHistoryRepository.findAll()
        else taskRotationHistoryRepository.findByUserId(userId)

    /** Prazo da semana: o novo prazo, se ela foi prorrogada, ou o fim do domingo. */
    private fun deadlineFor(weekStart: LocalDate, now: Instant): Instant =
        activeExtension(now)?.takeIf { it.weekStart == weekStart }?.extendedUntil ?: weekDeadline(weekStart)

    /** Fim do domingo da semana, no fuso da casa. */
    fun weekDeadline(weekStart: LocalDate): Instant =
        weekStart.plusDays(7).atTime(LocalTime.MIDNIGHT).minusSeconds(1)
            .atZone(householdZone).toInstant()
}
