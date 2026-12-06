package com.example.server

data class ByteRange(val start: Long, val end: Long) {
  val length: Long
    get() = (end - start) + 1L
}

object RangeParser {
  /**
   * Parses an HTTP `Range` header (e.g., `bytes=0-`, `bytes=500-999`, `bytes=-500`) against
   * [totalSize]. Returns null if the header is malformed or unsatisfiable (caller should return
   * 416 Range Not Satisfiable).
   */
  fun parseSingleByteRange(rangeHeader: String, totalSize: Long): ByteRange? {
    if (totalSize <= 0L) return null
    val trimmed = rangeHeader.trim()
    if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
    val spec = trimmed.substring(6).substringBefore(',').trim()
    val dashIdx = spec.indexOf('-')
    if (dashIdx < 0) return null

    val startPart = spec.substring(0, dashIdx).trim()
    val endPart = spec.substring(dashIdx + 1).trim()

    return try {
      if (startPart.isEmpty()) {
        val suffixLen = endPart.toLong()
        if (suffixLen <= 0L) return null
        val start = (totalSize - suffixLen).coerceAtLeast(0L)
        ByteRange(start, totalSize - 1L)
      } else {
        val start = startPart.toLong()
        val end = if (endPart.isEmpty()) totalSize - 1L else endPart.toLong().coerceAtMost(totalSize - 1L)
        if (start < 0L || start > end || start >= totalSize) return null
        ByteRange(start, end)
      }
    } catch (_: NumberFormatException) {
      null
    }
  }
}
