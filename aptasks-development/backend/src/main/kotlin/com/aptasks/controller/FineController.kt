package com.aptasks.controller

import com.aptasks.dto.ApiResponse
import com.aptasks.dto.fine.FineRequest
import com.aptasks.dto.fine.FineResponse
import com.aptasks.model.Fine
import com.aptasks.service.FineService
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import org.springframework.web.multipart.MultipartFile
import java.time.Duration
import java.time.Instant
import java.util.UUID

@RestController
@RequestMapping("/fines")
class FineController(private val fineService: FineService) {

    /** Registra uma multa manual entre dois moradores. Erros de validação viram 400 pelo GlobalExceptionHandler. */
    @PostMapping(consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun createFine(@RequestBody dto: FineRequest): ResponseEntity<ApiResponse<Fine>> =
        created(fineService.applyFine(dto))

    /** Mesma multa manual, enviada como formulário, com foto opcional. */
    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun createFineWithPhoto(
        @RequestParam sender: String,
        @RequestParam receiver: String,
        @RequestParam amount: Double,
        @RequestParam(required = false) description: String?,
        @RequestPart(required = false) photo: MultipartFile?
    ): ResponseEntity<ApiResponse<Fine>> {
        val dto = FineRequest(amount = amount, sender = sender, receiver = receiver, description = description)
        return created(fineService.applyFine(dto, photo?.bytes))
    }

    /** Foto anexada à multa. */
    @GetMapping("/{id}/photo")
    fun getPhoto(@PathVariable id: String): ResponseEntity<ByteArray> {
        val photo = fineService.findPhoto(parseUuid(id, "O identificador da multa é inválido."))
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(photo.contentType))
            .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
            .header("X-Content-Type-Options", "nosniff")
            .body(photo.data)
    }

    private fun created(fine: Fine): ResponseEntity<ApiResponse<Fine>> =
        ResponseEntity.ok(
            ApiResponse(
                success = true,
                message = "Multa aplicada com sucesso! O bolso agradece e a casa também.",
                data = fine,
                timestamp = Instant.now().toString()
            )
        )

    /** Multas enviadas e recebidas pelo morador informado em `userId`. */
    @GetMapping
    fun listFines(@RequestParam userId: String): ResponseEntity<ApiResponse<List<FineResponse>>> {
        val id = parseUuid(userId, "O identificador do morador é inválido.")
        val fines = fineService.findForResident(id)
        return ResponseEntity.ok(
            ApiResponse(
                success = true,
                data = fines,
                count = fines.size,
                timestamp = Instant.now().toString()
            )
        )
    }

    /** Marca uma multa como paga. */
    @PatchMapping("/{id}/paid")
    fun markPaid(@PathVariable id: String): ResponseEntity<ApiResponse<Fine>> {
        val fine = fineService.markPaid(parseUuid(id, "O identificador da multa é inválido."))
        return ResponseEntity.ok(
            ApiResponse(
                success = true,
                message = "Multa marcada como paga.",
                data = fine,
                timestamp = Instant.now().toString()
            )
        )
    }

    /** Todas as multas, para o administrador. */
    @GetMapping("/admin")
    fun listAllFines(): ResponseEntity<ApiResponse<List<FineResponse>>> {
        val fines = fineService.findAll()
        return ResponseEntity.ok(ApiResponse(success = true, data = fines, count = fines.size, timestamp = Instant.now().toString()))
    }

    /** Remove uma multa (somente administrador, rota protegida pelo AdminAuthInterceptor). */
    @DeleteMapping("/{id}")
    fun deleteFine(@PathVariable id: String): ResponseEntity<ApiResponse<Unit>> {
        fineService.deleteFine(parseUuid(id, "O identificador da multa é inválido."))
        return ResponseEntity.ok(ApiResponse(success = true, message = "Multa removida.", timestamp = Instant.now().toString()))
    }

    private fun parseUuid(value: String, message: String): UUID =
        runCatching { UUID.fromString(value) }.getOrNull() ?: throw IllegalArgumentException(message)
}
