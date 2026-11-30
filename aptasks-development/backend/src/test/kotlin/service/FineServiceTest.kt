package com.aptasks.service

import com.aptasks.dto.fine.FineRequest
import com.aptasks.dto.fine.FineResponse
import com.aptasks.exception.FineNotFoundException
import com.aptasks.exception.FinePhotoNotFoundException
import com.aptasks.model.Fine
import com.aptasks.model.FinePhoto
import com.aptasks.model.User
import com.aptasks.repository.FineRepository
import com.aptasks.repository.UserRepository
import io.mockk.every
import io.mockk.just
import io.mockk.runs
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/** Testes unitários de FineService: validações, persistência, listagem e pagamento. */
class FineServiceTest {
    private val fines = mockk<FineRepository>()
    private val users = mockk<UserRepository>()
    private val service = FineService(fines, users)
    private val sender = User(UUID.randomUUID(), "Ana", "ana@example.test")
    private val receiver = User(UUID.randomUUID(), "Bia", "bia@example.test")
    private val timestamp = LocalDateTime.of(2026, 10, 15, 12, 0)

    @BeforeEach
    fun setUp() {
        every { users.findById(sender.id) } returns sender
        every { users.findById(receiver.id) } returns receiver
        every { fines.insert(any()) } answers { firstArg() }
    }

    @Test
    fun `persists an unpaid fine with parsed UUIDs and a two-decimal amount`() {
        val inserted = slot<Fine>()
        every { fines.insert(capture(inserted)) } answers { inserted.captured }

        val result = service.applyFine(request(amount = 5.5))

        val fine = inserted.captured
        assertEquals(sender.id, fine.sender)
        assertEquals(receiver.id, fine.receiver)
        assertEquals(BigDecimal("5.50"), fine.amount)
        assertEquals(timestamp, fine.timestamp)
        assertFalse(fine.isPaid)
        assertEquals(fine, result)
    }

    @Test
    fun `rounds the amount to cents using half-up`() {
        val inserted = slot<Fine>()
        every { fines.insert(capture(inserted)) } answers { inserted.captured }

        service.applyFine(request(amount = 10.005))

        assertEquals(BigDecimal("10.01"), inserted.captured.amount)
    }

    @Test
    fun `rejects an invalid sender UUID without touching the repository`() {
        val error = assertThrows<IllegalArgumentException> {
            service.applyFine(FineRequest(amount = 5.0, sender = "nao-é-uuid", receiver = receiver.id.toString(), description = "Louça na pia"))
        }

        assertEquals("UUID do remetente (sender) é inválido.", error.message)
        verify(exactly = 0) { fines.insert(any()) }
    }

    @Test
    fun `rejects an invalid receiver UUID without touching the repository`() {
        val error = assertThrows<IllegalArgumentException> {
            service.applyFine(FineRequest(amount = 5.0, sender = sender.id.toString(), receiver = "123", description = "Louça na pia"))
        }

        assertEquals("UUID do destinatário (receiver) é inválido.", error.message)
        verify(exactly = 0) { fines.insert(any()) }
    }

    @Test
    fun `rejects a fine where sender and receiver are the same resident`() {
        val error = assertThrows<IllegalArgumentException> {
            service.applyFine(request(sender = sender.id, receiver = sender.id))
        }

        assertTrue(error.message!!.contains("moradores diferentes"))
        verify(exactly = 0) { fines.insert(any()) }
    }

    @Test
    fun `rejects zero, negative, non-finite and oversized amounts`() {
        listOf(0.0, -3.0, 0.004, Double.NaN, Double.POSITIVE_INFINITY, 100_000_000.0).forEach { amount ->
            assertThrows<IllegalArgumentException>("amount=$amount") { service.applyFine(request(amount = amount)) }
        }
        verify(exactly = 0) { fines.insert(any()) }
    }

    @Test
    fun `rejects a sender that does not exist`() {
        val unknown = UUID.randomUUID()
        every { users.findById(unknown) } returns null

        val error = assertThrows<IllegalArgumentException> {
            service.applyFine(request(sender = unknown))
        }

        assertEquals("O remetente da multa não foi encontrado.", error.message)
        verify(exactly = 0) { fines.insert(any()) }
    }

    @Test
    fun `rejects a receiver that does not exist`() {
        val unknown = UUID.randomUUID()
        every { users.findById(unknown) } returns null

        val error = assertThrows<IllegalArgumentException> {
            service.applyFine(request(receiver = unknown))
        }

        assertEquals("O destinatário da multa não foi encontrado.", error.message)
        verify(exactly = 0) { fines.insert(any()) }
    }

    @Test
    fun `lists the fines of a resident`() {
        val listed = listOf(
            FineResponse(UUID.randomUUID(), timestamp, BigDecimal("5.00"), sender.id, sender.name, receiver.id, receiver.name, false, "sent")
        )
        every { fines.findByResident(sender.id) } returns listed

        assertEquals(listed, service.findForResident(sender.id))
    }

    @Test
    fun `listing fines of an unknown resident is rejected`() {
        val unknown = UUID.randomUUID()
        every { users.findById(unknown) } returns null

        assertThrows<IllegalArgumentException> { service.findForResident(unknown) }
        verify(exactly = 0) { fines.findByResident(any()) }
    }

    @Test
    fun `marks an unpaid fine as paid`() {
        val fine = storedFine()
        every { fines.findById(fine.id) } returns fine
        every { fines.markPaid(fine.id) } returns true

        val result = service.markPaid(fine.id)

        assertTrue(result.isPaid)
        verify(exactly = 1) { fines.markPaid(fine.id) }
    }

    @Test
    fun `marking an already paid fine is a no-op`() {
        val fine = storedFine(isPaid = true)
        every { fines.findById(fine.id) } returns fine

        val result = service.markPaid(fine.id)

        assertTrue(result.isPaid)
        verify(exactly = 0) { fines.markPaid(any()) }
    }

    @Test
    fun `marking a missing fine throws not found`() {
        val id = UUID.randomUUID()
        every { fines.findById(id) } returns null

        assertThrows<FineNotFoundException> { service.markPaid(id) }
        verify(exactly = 0) { fines.markPaid(any()) }
    }

    @Test
    fun `lists all fines for the admin`() {
        val listed = listOf(FineResponse(UUID.randomUUID(), timestamp, BigDecimal("5.00"), sender.id, sender.name, receiver.id, receiver.name, false, "all"))
        every { fines.findAll() } returns listed

        assertEquals(listed, service.findAll())
    }

    @Test
    fun `deletes an existing fine`() {
        val id = UUID.randomUUID()
        every { fines.deleteById(id) } returns true

        service.deleteFine(id)

        verify(exactly = 1) { fines.deleteById(id) }
    }

    @Test
    fun `deleting a missing fine throws not found`() {
        val id = UUID.randomUUID()
        every { fines.deleteById(id) } returns false

        assertThrows<FineNotFoundException> { service.deleteFine(id) }
    }

    @Test
    fun `cancels unpaid fines created at the task's fine instant and keeps paid ones`() {
        val appliedAt = Instant.parse("2026-10-18T03:00:00Z")
        val at = LocalDateTime.ofInstant(appliedAt, ZoneId.systemDefault())
        every { fines.countPaidBetween(receiver.id, at.minusSeconds(2), at.plusSeconds(2)) } returns 1
        every { fines.deleteUnpaidBetween(receiver.id, at.minusSeconds(2), at.plusSeconds(2)) } returns 2

        val result = service.cancelAutomaticFines(receiver.id, appliedAt)

        assertEquals(CancelledFines(cancelled = 2, keptPaid = 1), result)
    }

    @Test
    fun `cancels unpaid fines of a resident inside a time window`() {
        val from = Instant.parse("2026-10-12T02:59:59Z")
        val to = Instant.parse("2026-10-12T03:10:00Z")
        val zone = ZoneId.systemDefault()
        every { fines.countPaidBetween(receiver.id, LocalDateTime.ofInstant(from, zone), LocalDateTime.ofInstant(to, zone)) } returns 0
        every { fines.deleteUnpaidBetween(receiver.id, LocalDateTime.ofInstant(from, zone), LocalDateTime.ofInstant(to, zone)) } returns 3

        assertEquals(CancelledFines(cancelled = 3, keptPaid = 0), service.cancelFinesBetween(receiver.id, from, to))
    }

    @Test
    fun `stores the trimmed description of a manual fine`() {
        val result = service.applyFine(request().copy(description = "  Louça na pia  "))

        assertEquals("Louça na pia", result.description)
        assertFalse(result.isAutomatic)
        verify(exactly = 0) { fines.insertPhoto(any(), any()) }
    }

    @Test
    fun `rejects a manual fine without a description or with a too long one`() {
        listOf(null, "", "   ", "a".repeat(501)).forEach { description ->
            assertThrows<IllegalArgumentException>("description=$description") {
                service.applyFine(request().copy(description = description))
            }
        }
        verify(exactly = 0) { fines.insert(any()) }
    }

    @Test
    fun `stores the photo with the type detected from its bytes`() {
        val photos = mapOf(
            "image/jpeg" to bytes(0xFF, 0xD8, 0xFF, 0xE0),
            "image/png" to bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
            "image/webp" to "RIFF0000WEBP".toByteArray()
        )
        photos.forEach { (contentType, data) ->
            val stored = slot<FinePhoto>()
            every { fines.insertPhoto(any(), capture(stored)) } just runs

            val fine = service.applyFine(request(), data)

            assertEquals(contentType, stored.captured.contentType)
            verify(exactly = 1) { fines.insertPhoto(fine.id, stored.captured) }
        }
    }

    @Test
    fun `rejects empty, oversized and non-image photos without saving the fine`() {
        val oversized = bytes(0xFF, 0xD8, 0xFF).copyOf(FineService.MAX_PHOTO_BYTES + 1)
        listOf(ByteArray(0), oversized, "<svg></svg>".toByteArray(), "RIFF0000WAVE".toByteArray()).forEach { data ->
            assertThrows<IllegalArgumentException> { service.applyFine(request(), data) }
        }
        verify(exactly = 0) { fines.insert(any()) }
    }

    @Test
    fun `marks system fines as automatic and cuts a long description`() {
        val result = service.applyAutomaticFine(request().copy(description = "a".repeat(600)))

        assertTrue(result.isAutomatic)
        assertEquals(500, result.description!!.length)
    }

    @Test
    fun `returns the photo of a fine`() {
        val id = UUID.randomUUID()
        val photo = FinePhoto("image/png", bytes(1))
        every { fines.findPhoto(id) } returns photo

        assertEquals(photo, service.findPhoto(id))
    }

    @Test
    fun `asking for a missing photo throws not found`() {
        val id = UUID.randomUUID()
        every { fines.findPhoto(id) } returns null

        assertThrows<FinePhotoNotFoundException> { service.findPhoto(id) }
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun request(
        amount: Double = 5.5,
        sender: UUID = this.sender.id,
        receiver: UUID = this.receiver.id
    ) = FineRequest(
        amount = amount,
        sender = sender.toString(),
        receiver = receiver.toString(),
        timestamp = timestamp,
        description = "Louça na pia"
    )

    private fun storedFine(isPaid: Boolean = false) = Fine(
        id = UUID.randomUUID(),
        timestamp = timestamp,
        amount = BigDecimal("5.00"),
        sender = sender.id,
        receiver = receiver.id,
        isPaid = isPaid
    )
}
