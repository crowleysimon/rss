package com.crowleysimon.rss.feed

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

object FeedDateParser {
    private val rfc1123 = DateTimeFormatter.RFC_1123_DATE_TIME
    private val isoOffset = DateTimeFormatter.ISO_OFFSET_DATE_TIME
    private val isoInstant = DateTimeFormatter.ISO_INSTANT
    private val naive = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH)

    fun parse(raw: String?): Long? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        return parseOffset(value) ?: parseNaive(value)
    }

    private fun parseOffset(value: String): Long? =
        runCatching { OffsetDateTime.parse(value, rfc1123).toInstant().toEpochMilli() }
            .recoverCatching { OffsetDateTime.parse(value, isoOffset).toInstant().toEpochMilli() }
            .recoverCatching { Instant.from(isoInstant.parse(value)).toEpochMilli() }
            .getOrNull()

    private fun parseNaive(value: String): Long? =
        runCatching {
            LocalDateTime.parse(value, naive).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
}
