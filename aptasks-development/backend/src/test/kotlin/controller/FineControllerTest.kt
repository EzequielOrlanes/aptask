package com.aptasks.controller

import com.aptasks.config.GlobalExceptionHandler
import com.aptasks.dto.fine.FineRequest
import com.aptasks.dto.fine.FineResponse
import com.aptasks.exception.FineNotFoundException
import com.aptasks.exception.FinePhotoNotFoundException
import com.aptasks.model.Fine
import com.aptasks.model.FinePhoto
import com.aptasks.service.FineService
import io.mockk.every
import io.mockk.just
import io.mockk.runs
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.multipart.MaxUploadSizeExceededException
import java.math.BigDecimal
import java.time.LocalDateTime
import java.util.UUID

class FineControllerTest {
    private lateinit var mockMvc: MockMvc
    private val fineService: FineService = mockk()

    @BeforeEach
    fun setUp() {
        mockMvc = MockMvcBuilders
            .standaloneSetup(FineController(fineService))
            .setControllerAdvice(GlobalExceptionHandler())
            .build()
    }

    @Test
    fun `creates a fine and returns it in data`() {
        val fine = storedFine()
        every { fineService.applyFine(any()) } returns fine

        mockMvc.post("/fines") {
            contentType = MediaType.APPLICATION_JSON
            content = validFineRequest()
        }.andExpect {
            status { isOk() }
            jsonPath("$.success") { value(true) }
            jsonPath("$.message") { value("Multa aplicada com sucesso! O bolso agradece e a casa também.") }
            jsonPath("$.data.id") { value(fine.id.toString()) }
        }

        verify(exactly = 1) { fineService.applyFine(any()) }
    }

    @Test
    fun `returns bad request when fine data is invalid`() {
        every { fineService.applyFine(any()) } throws IllegalArgumentException("UUID do remetente (sender) é inválido.")

        mockMvc.post("/fines") {
            contentType = MediaType.APPLICATION_JSON
            content = validFineRequest()
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.success") { value(false) }
            jsonPath("$.error") { value("UUID do remetente (sender) é inválido.") }
        }

        verify(exactly = 1) { fineService.applyFine(any()) }
    }

    @Test
    fun `lists the fines of a resident with a count`() {
        val userId = UUID.randomUUID()
        val fine = FineResponse(
            id = UUID.randomUUID(),
            timestamp = LocalDateTime.of(2026, 10, 15, 12, 0),
            amount = BigDecimal("5.00"),
            senderId = UUID.randomUUID(),
            senderName = "Casa",
            receiverId = userId,
            receiverName = "Bia",
            isPaid = false,
            direction = "received"
        )
        every { fineService.findForResident(userId) } returns listOf(fine)

        mockMvc.get("/fines") { param("userId", userId.toString()) }.andExpect {
            status { isOk() }
            jsonPath("$.count") { value(1) }
            jsonPath("$.data[0].direction") { value("received") }
            jsonPath("$.data[0].receiverName") { value("Bia") }
        }
    }

    @Test
    fun `listing with a malformed userId is a bad request`() {
        mockMvc.get("/fines") { param("userId", "nao-uuid") }.andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("O identificador do morador é inválido.") }
        }
    }

    @Test
    fun `marks a fine as paid`() {
        val fine = storedFine(isPaid = true)
        every { fineService.markPaid(fine.id) } returns fine

        mockMvc.patch("/fines/${fine.id}/paid").andExpect {
            status { isOk() }
            jsonPath("$.success") { value(true) }
            jsonPath("$.data.isPaid") { value(true) }
        }
    }

    @Test
    fun `marking an unknown fine returns not found`() {
        val id = UUID.randomUUID()
        every { fineService.markPaid(id) } throws FineNotFoundException(id)

        mockMvc.patch("/fines/$id/paid").andExpect {
            status { isNotFound() }
            jsonPath("$.success") { value(false) }
        }
    }

    @Test
    fun `marking a fine with a malformed id is a bad request`() {
        mockMvc.patch("/fines/nao-uuid/paid").andExpect {
            status { isBadRequest() }
        }
        verify(exactly = 0) { fineService.markPaid(any()) }
    }

    private fun storedFine(isPaid: Boolean = false) = Fine(
        timestamp = LocalDateTime.of(2026, 10, 15, 12, 0),
        amount = BigDecimal("5.00"),
        sender = UUID.randomUUID(),
        receiver = UUID.randomUUID(),
        isPaid = isPaid
    )

    @Test
    fun `lists every fine for the admin`() {
        every { fineService.findAll() } returns emptyList()

        mockMvc.get("/fines/admin").andExpect {
            status { isOk() }
            jsonPath("$.count") { value(0) }
        }
    }

    @Test
    fun `deletes a fine`() {
        val id = UUID.randomUUID()
        every { fineService.deleteFine(id) } just runs

        mockMvc.delete("/fines/$id").andExpect {
            status { isOk() }
            jsonPath("$.success") { value(true) }
        }
        verify(exactly = 1) { fineService.deleteFine(id) }
    }

    @Test
    fun `deleting an unknown fine returns not found`() {
        val id = UUID.randomUUID()
        every { fineService.deleteFine(id) } throws FineNotFoundException(id)

        mockMvc.delete("/fines/$id").andExpect {
            status { isNotFound() }
        }
    }

    @Test
    fun `creates a fine with a photo from a multipart form`() {
        val fine = storedFine()
        val photo = byteArrayOf(1, 2, 3)
        val request = slot<FineRequest>()
        val received = slot<ByteArray>()
        every { fineService.applyFine(capture(request), capture(received)) } returns fine

        mockMvc.multipart("/fines") {
            file(MockMultipartFile("photo", "prova.jpg", "image/jpeg", photo))
            param("sender", fine.sender.toString())
            param("receiver", fine.receiver.toString())
            param("amount", "5.5")
            param("description", "Louça na pia")
        }.andExpect {
            status { isOk() }
            jsonPath("$.data.id") { value(fine.id.toString()) }
        }

        assertEquals(5.5, request.captured.amount)
        assertEquals("Louça na pia", request.captured.description)
        assertArrayEquals(photo, received.captured)
    }

    @Test
    fun `creates a fine from a multipart form without a photo`() {
        val fine = storedFine()
        every { fineService.applyFine(any(), null) } returns fine

        mockMvc.multipart("/fines") {
            param("sender", fine.sender.toString())
            param("receiver", fine.receiver.toString())
            param("amount", "5")
            param("description", "Louça na pia")
        }.andExpect { status { isOk() } }

        verify(exactly = 1) { fineService.applyFine(any(), null) }
    }

    @Test
    fun `an upload over the limit returns payload too large`() {
        every { fineService.applyFine(any()) } throws MaxUploadSizeExceededException(2L * 1024 * 1024)

        mockMvc.post("/fines") {
            contentType = MediaType.APPLICATION_JSON
            content = validFineRequest()
        }.andExpect {
            status { isPayloadTooLarge() }
            jsonPath("$.error") { value("A foto pode ter no máximo 2 MB.") }
        }
    }

    @Test
    fun `serves the photo of a fine with its content type`() {
        val id = UUID.randomUUID()
        val data = byteArrayOf(1, 2, 3)
        every { fineService.findPhoto(id) } returns FinePhoto("image/png", data)

        mockMvc.get("/fines/$id/photo").andExpect {
            status { isOk() }
            content { contentType("image/png") }
            content { bytes(data) }
            header { string("X-Content-Type-Options", "nosniff") }
        }
    }

    @Test
    fun `asking for the photo of a fine without one returns not found`() {
        val id = UUID.randomUUID()
        every { fineService.findPhoto(id) } throws FinePhotoNotFoundException(id)

        mockMvc.get("/fines/$id/photo").andExpect {
            status { isNotFound() }
            jsonPath("$.success") { value(false) }
        }
    }

    private fun validFineRequest() = """
        {
          "sender": "${UUID.randomUUID()}",
          "receiver": "${UUID.randomUUID()}",
          "amount": 5.0,
          "description": "Louça na pia",
          "timestamp": "2026-10-15T12:00:00"
        }
    """.trimIndent()
}
