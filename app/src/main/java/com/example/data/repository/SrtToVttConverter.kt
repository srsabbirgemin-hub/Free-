package com.example.data.repository

object SrtToVttConverter {
  private val SRT_TIMESTAMP_REGEX =
    Regex("""(\d{1,2}:\d{2}:\d{2}),(\d{3})\s*-->\s*(\d{1,2}:\d{2}:\d{2}),(\d{3})""")

  fun convertToWebVtt(rawContent: String): String {
    val normalized = rawContent.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
    if (normalized.trimStart().startsWith("WEBVTT", ignoreCase = true)) {
      return normalized
    }
    val convertedBody =
      normalized.lines().joinToString("\n") { line ->
        SRT_TIMESTAMP_REGEX.replace(line) { m ->
          "${m.groupValues[1]}.${m.groupValues[2]} --> ${m.groupValues[3]}.${m.groupValues[4]}"
        }
      }
    return "WEBVTT\n\n$convertedBody"
  }
}
