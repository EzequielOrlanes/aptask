package com.aptasks.repository

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Date
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate

/** Semana passada que o administrador autorizou a mostrar no quadro (no máximo uma). */
@Repository
class TaskWeekWindowRepository(private val jdbcTemplate: JdbcTemplate) {
    fun find(): LocalDate? = jdbcTemplate.query(
        "SELECT week_start FROM task_week_window WHERE id = 1",
        { rs, _ -> rs.getDate("week_start").toLocalDate() }
    ).firstOrNull()

    fun upsert(weekStart: LocalDate, authorizedAt: Instant) {
        jdbcTemplate.update(
            """
            INSERT INTO task_week_window (id, week_start, authorized_at) VALUES (1, ?, ?)
            ON CONFLICT (id) DO UPDATE SET week_start = EXCLUDED.week_start, authorized_at = EXCLUDED.authorized_at
            """.trimIndent(),
            Date.valueOf(weekStart),
            Timestamp.from(authorizedAt)
        )
    }

    fun clear() {
        jdbcTemplate.update("DELETE FROM task_week_window WHERE id = 1")
    }
}
