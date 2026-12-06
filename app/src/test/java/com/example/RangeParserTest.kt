package com.example

import com.example.server.ByteRange
import com.example.server.RangeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RangeParserTest {

  @Test
  fun `parses open ended byte range`() {
    val result = RangeParser.parseSingleByteRange("bytes=0-", 1000L)
    assertEquals(ByteRange(0L, 999L), result)
  }

  @Test
  fun `parses bounded byte range`() {
    val result = RangeParser.parseSingleByteRange("bytes=100-249", 1000L)
    assertEquals(ByteRange(100L, 249L), result)
    assertEquals(150L, result?.length)
  }

  @Test
  fun `clamps end beyond total size`() {
    val result = RangeParser.parseSingleByteRange("bytes=900-5000", 1000L)
    assertEquals(ByteRange(900L, 999L), result)
  }

  @Test
  fun `parses suffix byte range`() {
    val result = RangeParser.parseSingleByteRange("bytes=-200", 1000L)
    assertEquals(ByteRange(800L, 999L), result)
  }

  @Test
  fun `rejects unsatisfiable and malformed ranges`() {
    assertNull(RangeParser.parseSingleByteRange("bytes=1000-1200", 1000L))
    assertNull(RangeParser.parseSingleByteRange("bytes=500-100", 1000L))
    assertNull(RangeParser.parseSingleByteRange("items=0-10", 1000L))
    assertNull(RangeParser.parseSingleByteRange("bytes=abc-def", 1000L))
  }
}
