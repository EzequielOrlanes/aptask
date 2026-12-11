package com.aptasks.service

import com.aptasks.dto.task.TaskRotationOutcome
import com.aptasks.repository.TaskRotationHistoryRepository
import com.aptasks.repository.TaskRotationRepository
import com.aptasks.repository.TaskWeekExtensionRepository
import com.aptasks.repository.TaskWeekWindowRepository
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class WeekWindowServiceTest {
    private val windowRepository = mockk<TaskWeekWindowRepository>(relaxed = true)
    private val history = mockk<TaskRotationHistoryRepository>()
    private val extensions = mockk<TaskWeekExtensionRepository>()
    private val rotationRepository = mockk<TaskRotationRepository>()
    private val rotation = TaskRotationService(mockk(), mockk(), rotationRepository, history, extensions)
    private val service = WeekWindowService(windowRepository, history, rotation)
    // Quarta-feira; a semana em vigor começa na segunda 2026-10-12.
    private val now = Instant.parse("2026-10-14T12:00:00Z")
    private val recorded = listOf(TaskRotationOutcome(UUID.randomUUID(), "Lixo", UUID.randomUUID(), "Ana", true))

    init {
        every { extensions.findActive(any()) } returns null
    }

    @Test
    fun `opens a past week that has a record without touching rotation or tasks`() {
        every { history.findOutcomesByWeek(LocalDate.parse("2026-10-05")) } returns recorded

        service.open(LocalDate.parse("2026-10-05"), now)

        verify { windowRepository.upsert(LocalDate.parse("2026-10-05"), now) }
        confirmVerified(rotationRepository)
    }

    @Test
    fun `refuses the current week, a future week and a day that is not monday`() {
        listOf("2026-10-12", "2026-10-19", "2026-10-06").forEach {
            assertThrows(IllegalArgumentException::class.java) { service.open(LocalDate.parse(it), now) }
        }
        verify(exactly = 0) { windowRepository.upsert(any(), any()) }
    }

    @Test
    fun `refuses a past week with no record`() {
        every { history.findOutcomesByWeek(any()) } returns emptyList()

        assertThrows(IllegalArgumentException::class.java) { service.open(LocalDate.parse("2026-10-05"), now) }
        verify(exactly = 0) { windowRepository.upsert(any(), any()) }
    }

    @Test
    fun `corrects the outcome of a task in a past week only`() {
        val task = UUID.randomUUID()
        every { history.setOutcome(task, LocalDate.parse("2026-10-05"), true, now) } returns true

        service.setPastOutcome(LocalDate.parse("2026-10-05"), task, true, now)

        verify { history.setOutcome(task, LocalDate.parse("2026-10-05"), true, now) }
        assertThrows(IllegalArgumentException::class.java) { service.setPastOutcome(LocalDate.parse("2026-10-12"), task, true, now) }
        every { history.setOutcome(any(), any(), any(), any()) } returns false
        assertThrows(IllegalArgumentException::class.java) { service.setPastOutcome(LocalDate.parse("2026-10-05"), task, false, now) }
    }

    @Test
    fun `closing clears the window`() {
        service.close()

        verify { windowRepository.clear() }
    }
}
