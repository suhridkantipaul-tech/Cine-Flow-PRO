package com.example

import com.example.core.model.LutCategory
import com.example.lut.CubeLutEngine
import com.example.portrait.MaskSidecarReader
import com.example.portrait.MaskSidecarRecorder
import com.example.ui.components.formatShutterSpeed
import com.example.ui.components.formatTimecodeMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class CineFlowEngineTest {

    @Test
    fun builtInLutsCoverAllEightCategories() {
        val luts = CubeLutEngine.getBuiltInLuts()
        val categories = luts.map { it.category }.toSet()
        assertEquals(LutCategory.entries.toSet(), categories)
        luts.forEach { info ->
            val parsed = CubeLutEngine.loadLut(info)
            assertNotNull("LUT ${info.id} failed to load", parsed)
            assertEquals(info.size * info.size * info.size * 4, parsed!!.rgbaBytes.size)
        }
    }

    @Test
    fun parseCubeStreamParsesValid3DLut() {
        val cubeText = buildString {
            appendLine("TITLE \"Test Warm Film\"")
            appendLine("LUT_3D_SIZE 2")
            appendLine("DOMAIN_MIN 0.0 0.0 0.0")
            appendLine("DOMAIN_MAX 1.0 1.0 1.0")
            for (b in 0..1) {
                for (g in 0..1) {
                    for (r in 0..1) {
                        appendLine("$r.0 $g.0 $b.0")
                    }
                }
            }
        }
        val parsed = CubeLutEngine.parseCubeStream(
            id = "test_lut",
            fallbackName = "Fallback",
            category = LutCategory.FILM_LOOK,
            inputStream = ByteArrayInputStream(cubeText.toByteArray())
        )
        assertNotNull(parsed)
        assertEquals("Test Warm Film", parsed!!.name)
        assertEquals(2, parsed.size)
        assertEquals(2 * 2 * 2 * 4, parsed.rgbaBytes.size)
    }

    @Test
    fun maskSidecarRoundTripPreservesTimestampsAndMaskBytes() {
        val tempFile = File.createTempFile("test_mask", ".cflowmask")
        try {
            val recorder = MaskSidecarRecorder(tempFile)
            recorder.start(4, 4)
            val frame0 = ByteArray(16) { 10 }
            val frame1 = ByteArray(16) { 200.toByte() }
            recorder.writeFrame(0L, frame0)
            recorder.writeFrame(33L, frame1)
            assertTrue(recorder.stop())

            val reader = MaskSidecarReader(tempFile)
            assertTrue(reader.isValid())
            assertEquals(4, reader.width)
            assertEquals(4, reader.height)
            val nearest = reader.getMaskForTimestampMs(30L)
            assertNotNull(nearest)
            assertEquals(200.toByte(), nearest!!.get(0))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun formattersReturnValidCinemaStrings() {
        assertEquals("00:01:05.50", formatTimecodeMs(65_500L))
        assertEquals("1/48", formatShutterSpeed(1_000_000_000L / 48L))
    }
}
