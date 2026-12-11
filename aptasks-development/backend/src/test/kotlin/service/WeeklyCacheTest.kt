package com.aptasks.service

import com.aptasks.config.WEEKLY_BOARD_CACHE
import com.aptasks.config.WEEKLY_TASKS_CACHE
import com.aptasks.config.cacheObjectMapper
import com.aptasks.dto.task.BoardEntryResponse
import com.aptasks.dto.task.BoardWeekResponse
import com.aptasks.dto.task.WeeklyBoardResponse
import com.aptasks.dto.task.WeeklyTaskResponse
import com.aptasks.model.Task
import com.aptasks.model.User
import com.aptasks.repository.TaskRepository
import com.aptasks.repository.TaskRotationHistoryRepository
import com.aptasks.repository.TaskRotationRepository
import com.aptasks.repository.TaskWeekExtensionRepository
import com.aptasks.repository.UserRepository
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.cache.concurrent.ConcurrentMapCacheManager
import org.springframework.cache.annotation.EnableCaching
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * Cache semanal com os aspectos do Spring (sem Redis: um cache em memória faz o papel dele):
 * a 2ª leitura não vai ao banco, escrever invalida, e o JSON do Redis volta igual.
 */
class WeeklyCacheTest {
    private val tasks = mockk<TaskRepository>()
    private val users = mockk<UserRepository>()
    private val ana = User(UUID.randomUUID(), "Ana", "ana@example.test", isAtHome = true)
    private val task = Task(
        id = UUID.randomUUID(), description = "Lixo", userId = ana.id.toString(),
        dueAt = Instant.parse("2026-12-06T02:59:59Z")
    )

    private val rotationRepo = mockk<TaskRotationRepository>(relaxed = true)
    private val rotation = TaskRotationService(
        tasks, users, rotationRepo,
        mockk<TaskRotationHistoryRepository>(relaxed = true),
        mockk<TaskWeekExtensionRepository> { every { findActive(any()) } returns null }
    )
    private val fines = mockk<FineService>()

    @Configuration
    @EnableCaching(order = Ordered.LOWEST_PRECEDENCE - 1)
    class Cfg(private val t: WeeklyCacheTest) {
        @Bean fun cacheManager() = ConcurrentMapCacheManager(WEEKLY_TASKS_CACHE, WEEKLY_BOARD_CACHE)
        @Bean fun rotationService() = t.rotation
        @Bean fun taskService() = TaskService(t.tasks, t.users, rotationService(), t.fines, 5.0, "")
    }

    private val context = AnnotationConfigApplicationContext().apply {
        registerBean(Cfg::class.java, this@WeeklyCacheTest)
        refresh()
    }
    private val service = context.getBean(TaskService::class.java)
    private val rotationProxy = context.getBean(TaskRotationService::class.java)

    @AfterEach
    fun close() = context.close()

    @Test
    fun `second weekly read is served from the cache`() {
        every { users.findAll() } returns listOf(ana)
        every { tasks.findAll() } returns listOf(task)
        val now = Instant.parse("2026-12-02T15:00:00Z")

        val first = service.getWeeklyTasks(now)
        val second = service.getWeeklyTasks(now.plusSeconds(3600))

        assertEquals(first, second)
        verify(exactly = 1) { tasks.findAll() }
    }

    @Test
    fun `a different week reads the database again`() {
        every { users.findAll() } returns listOf(ana)
        every { tasks.findAll() } returns listOf(task)

        service.getWeeklyTasks(Instant.parse("2026-12-02T15:00:00Z"))
        service.getWeeklyTasks(Instant.parse("2026-12-09T15:00:00Z"))

        verify(exactly = 2) { tasks.findAll() }
    }

    @Test
    fun `toggling a task invalidates the cached week`() {
        every { users.findAll() } returns listOf(ana)
        every { users.findById(ana.id) } returns ana
        every { tasks.findAll() } returns listOf(task)
        every { tasks.findById(task.id) } returns task
        every { tasks.update(any()) } answers { firstArg() }

        service.getWeeklyTasks()
        service.toggleStatus(task.id)
        service.getWeeklyTasks()

        verify(exactly = 2) { tasks.findAll() }
    }

    @Test
    fun `rotation invalidates the cache only when it actually rotated`() {
        every { users.findAll() } returns listOf(ana)
        every { tasks.findAll() } returns listOf(task)
        every { tasks.assignForWeek(any(), any(), any()) } returns true
        every { rotationRepo.registerWeekIfAbsent(any(), any()) } returns false

        service.getWeeklyTasks() // enche o cache
        clearMocks(tasks, answers = false)

        rotationProxy.rotateCurrentWeek() // já rodou nesta semana: não invalida
        service.getWeeklyTasks()
        verify(exactly = 1) { tasks.findAll() } // só a leitura de dentro da rotação
        clearMocks(tasks, answers = false)

        every { rotationRepo.registerWeekIfAbsent(any(), any()) } returns true
        rotationProxy.rotateCurrentWeek() // roda de verdade: invalida
        service.getWeeklyTasks()
        verify(exactly = 2) { tasks.findAll() } // a da rotação e a releitura depois de invalidar
    }

    @Test
    fun `cached DTOs survive the Redis JSON round trip`() {
        val mapper = cacheObjectMapper()
        val week = LocalDate.of(2026, 11, 30)
        val listType = mapper.typeFactory.constructCollectionType(List::class.java, WeeklyTaskResponse::class.java)
        val tasksList = listOf(
            WeeklyTaskResponse(
                task.id, "Lixo", ana.id, "Ana", week, task.dueAt, "pending",
                decisionRecorded = false, fineApplied = true, fineAmount = 5.0
            )
        )
        val board = WeeklyBoardResponse(
            listOf(BoardWeekResponse(week, week.plusDays(6), "current", listOf(BoardEntryResponse(UUID.randomUUID(), ana.id, "Ana", "Lixo", "done")))),
            extendedUntil = Instant.parse("2026-12-08T02:59:59Z")
        )

        val tasksSerializer = Jackson2JsonRedisSerializer<Any>(mapper, listType)
        val boardSerializer = Jackson2JsonRedisSerializer(mapper, WeeklyBoardResponse::class.java)

        assertEquals(tasksList, tasksSerializer.deserialize(tasksSerializer.serialize(tasksList)))
        assertEquals(board, boardSerializer.deserialize(boardSerializer.serialize(board)))
    }
}
