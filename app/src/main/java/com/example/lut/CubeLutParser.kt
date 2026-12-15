package com.example.lut

import com.example.core.model.LutCategory
import com.example.core.model.LutInfo
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import kotlin.math.pow

data class ParsedLut3D(
    val id: String,
    val name: String,
    val category: LutCategory,
    val size: Int,
    val rgbaBytes: ByteArray
) {
    fun toDirectBuffer(): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(rgbaBytes.size)
        buf.put(rgbaBytes)
        buf.flip()
        return buf
    }
}

object CubeLutEngine {

    fun getBuiltInLuts(): List<LutInfo> = listOf(
        LutInfo("cine_blockbuster", "Blockbuster 2383", LutCategory.CINEMATIC, 17, true),
        LutInfo("cine_hollywood_warm", "Anamorphic Gold", LutCategory.CINEMATIC, 17, true),
        LutInfo("to_neon_harbor", "Neon Harbor T&O", LutCategory.TEAL_ORANGE, 17, true),
        LutInfo("to_desert_amber", "Desert Amber T&O", LutCategory.TEAL_ORANGE, 17, true),
        LutInfo("film_2393", "Print Film 2393", LutCategory.FILM_LOOK, 17, true),
        LutInfo("film_800t", "Tungsten 800T", LutCategory.FILM_LOOK, 17, true),
        LutInfo("kodak_portra", "Portra 400 Warm", LutCategory.KODAK_INSPIRED, 17, true),
        LutInfo("kodak_64", "K-Chrome 64", LutCategory.KODAK_INSPIRED, 17, true),
        LutInfo("vintage_70s", "70s Sunfade", LutCategory.VINTAGE, 17, true),
        LutInfo("vintage_sepia", "Warm Matte Fade", LutCategory.VINTAGE, 17, true),
        LutInfo("natural_rec709", "True Rec.709", LutCategory.NATURAL, 17, true),
        LutInfo("natural_daylight", "Soft Daylight", LutCategory.NATURAL, 17, true),
        LutInfo("moody_nordic", "Nordic Slate", LutCategory.MOODY, 17, true),
        LutInfo("moody_emerald", "Deep Emerald Shadow", LutCategory.MOODY, 17, true),
        LutInfo("bw_hp5", "Silver HP5 High", LutCategory.BLACK_WHITE, 17, true),
        LutInfo("bw_trix", "Tri-X 400 Noir", LutCategory.BLACK_WHITE, 17, true)
    )

    fun loadLut(info: LutInfo): ParsedLut3D? {
        if (!info.isBuiltIn && info.filePath != null) {
            val file = File(info.filePath)
            if (file.exists()) {
                return FileInputStream(file).use { parseCubeStream(info.id, info.name, info.category, it) }
            }
        }
        return generateBuiltInLut(info)
    }

    fun parseCubeStream(
        id: String,
        fallbackName: String,
        category: LutCategory,
        inputStream: InputStream
    ): ParsedLut3D? {
        var title = fallbackName
        var size = 0
        var domainMin = floatArrayOf(0f, 0f, 0f)
        var domainMax = floatArrayOf(1f, 1f, 1f)
        val entries = ArrayList<FloatArray>(33 * 33 * 33)

        BufferedReader(InputStreamReader(inputStream)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val trimmed = line!!.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                val upper = trimmed.uppercase()
                when {
                    upper.startsWith("TITLE") -> {
                        title = trimmed.substringAfter("TITLE", "").trim().trim('"')
                            .ifBlank { fallbackName }
                    }
                    upper.startsWith("LUT_3D_SIZE") -> {
                        size = trimmed.split(Regex("\\s+")).getOrNull(1)?.toIntOrNull() ?: 0
                    }
                    upper.startsWith("DOMAIN_MIN") -> {
                        val parts = trimmed.split(Regex("\\s+"))
                        if (parts.size >= 4) {
                            domainMin = floatArrayOf(
                                parts[1].toFloatOrNull() ?: 0f,
                                parts[2].toFloatOrNull() ?: 0f,
                                parts[3].toFloatOrNull() ?: 0f
                            )
                        }
                    }
                    upper.startsWith("DOMAIN_MAX") -> {
                        val parts = trimmed.split(Regex("\\s+"))
                        if (parts.size >= 4) {
                            domainMax = floatArrayOf(
                                parts[1].toFloatOrNull() ?: 1f,
                                parts[2].toFloatOrNull() ?: 1f,
                                parts[3].toFloatOrNull() ?: 1f
                            )
                        }
                    }
                    upper.startsWith("LUT_1D_SIZE") -> {
                        // Not a 3D LUT
                        return null
                    }
                    else -> {
                        val parts = trimmed.split(Regex("\\s+"))
                        if (parts.size >= 3) {
                            val r = parts[0].toFloatOrNull()
                            val g = parts[1].toFloatOrNull()
                            val b = parts[2].toFloatOrNull()
                            if (r != null && g != null && b != null) {
                                val nr = ((r - domainMin[0]) / (domainMax[0] - domainMin[0]).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
                                val ng = ((g - domainMin[1]) / (domainMax[1] - domainMin[1]).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
                                val nb = ((b - domainMin[2]) / (domainMax[2] - domainMin[2]).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
                                entries.add(floatArrayOf(nr, ng, nb))
                            }
                        }
                    }
                }
            }
        }

        if (size <= 1 || entries.size < size * size * size) return null
        val total = size * size * size
        val rgba = ByteArray(total * 4)
        // Standard .cube order: R fastest, then G, then B (which matches GL_TEXTURE_3D width=R, height=G, depth=B)
        for (i in 0 until total) {
            val rgb = entries[i]
            rgba[i * 4] = (rgb[0] * 255f).toInt().coerceIn(0, 255).toByte()
            rgba[i * 4 + 1] = (rgb[1] * 255f).toInt().coerceIn(0, 255).toByte()
            rgba[i * 4 + 2] = (rgb[2] * 255f).toInt().coerceIn(0, 255).toByte()
            rgba[i * 4 + 3] = 255.toByte()
        }
        return ParsedLut3D(id = id, name = title, category = category, size = size, rgbaBytes = rgba)
    }

    private fun generateBuiltInLut(info: LutInfo): ParsedLut3D {
        val n = info.size
        val rgba = ByteArray(n * n * n * 4)
        var idx = 0
        for (bi in 0 until n) {
            val b = bi / (n - 1f)
            for (gi in 0 until n) {
                val g = gi / (n - 1f)
                for (ri in 0 until n) {
                    val r = ri / (n - 1f)
                    val out = transformColor(info.id, r, g, b)
                    rgba[idx++] = (out[0] * 255f).toInt().coerceIn(0, 255).toByte()
                    rgba[idx++] = (out[1] * 255f).toInt().coerceIn(0, 255).toByte()
                    rgba[idx++] = (out[2] * 255f).toInt().coerceIn(0, 255).toByte()
                    rgba[idx++] = 255.toByte()
                }
            }
        }
        return ParsedLut3D(info.id, info.name, info.category, n, rgba)
    }

    private fun sCurve(x: Float, strength: Float): Float {
        val s = x * x * (3f - 2f * x)
        return x * (1f - strength) + s * strength
    }

    private fun transformColor(id: String, rIn: Float, gIn: Float, bIn: Float): FloatArray {
        val luma = 0.2126f * rIn + 0.7152f * gIn + 0.0722f * bIn
        var r = rIn
        var g = gIn
        var b = bIn

        when (id) {
            "cine_blockbuster" -> {
                r = sCurve(r, 0.45f) + 0.03f * luma - 0.04f * (1f - luma)
                g = sCurve(g, 0.4f) + 0.01f * (1f - luma)
                b = sCurve(b, 0.45f) + 0.07f * (1f - luma) - 0.04f * luma
            }
            "cine_hollywood_warm" -> {
                r = sCurve(r, 0.35f) * 1.05f + 0.02f
                g = sCurve(g, 0.32f) * 1.00f
                b = sCurve(b, 0.35f) * 0.88f + 0.03f * (1f - luma)
            }
            "to_neon_harbor" -> {
                val shadowW = (1f - luma).pow(1.4f)
                val highW = luma.pow(1.2f)
                r = sCurve(r, 0.4f) - 0.12f * shadowW + 0.10f * highW
                g = sCurve(g, 0.35f) + 0.04f * shadowW + 0.02f * highW
                b = sCurve(b, 0.4f) + 0.16f * shadowW - 0.14f * highW
            }
            "to_desert_amber" -> {
                val shadowW = (1f - luma).pow(1.5f)
                val highW = luma.pow(1.1f)
                r = sCurve(r, 0.35f) - 0.06f * shadowW + 0.13f * highW
                g = sCurve(g, 0.3f) + 0.03f * shadowW + 0.04f * highW
                b = sCurve(b, 0.35f) + 0.11f * shadowW - 0.17f * highW
            }
            "film_2393" -> {
                r = 0.03f + 0.94f * sCurve(r, 0.52f)
                g = 0.025f + 0.94f * sCurve(g, 0.50f)
                b = 0.035f + 0.91f * sCurve(b, 0.54f)
            }
            "film_800t" -> {
                r = sCurve(r, 0.3f) * 0.95f
                g = sCurve(g, 0.3f) * 1.01f + 0.01f
                b = sCurve(b, 0.3f) * 1.12f + 0.03f * (1f - luma)
            }
            "kodak_portra" -> {
                val satR = luma + (r - luma) * 1.08f
                val satG = luma + (g - luma) * 1.02f
                val satB = luma + (b - luma) * 0.92f
                r = 0.02f + 0.96f * sCurve(satR.coerceIn(0f, 1f), 0.25f) + 0.025f * luma
                g = 0.02f + 0.96f * sCurve(satG.coerceIn(0f, 1f), 0.25f) + 0.01f * luma
                b = 0.025f + 0.93f * sCurve(satB.coerceIn(0f, 1f), 0.25f)
            }
            "kodak_64" -> {
                r = luma + (sCurve(r, 0.42f) - luma) * 1.18f + 0.02f
                g = luma + (sCurve(g, 0.42f) - luma) * 1.12f
                b = luma + (sCurve(b, 0.42f) - luma) * 1.08f - 0.02f
            }
            "vintage_70s" -> {
                r = 0.07f + 0.88f * sCurve(r, 0.15f) + 0.05f
                g = 0.06f + 0.86f * sCurve(g, 0.15f) + 0.02f
                b = 0.05f + 0.78f * sCurve(b, 0.15f)
            }
            "vintage_sepia" -> {
                val desatR = luma * 0.65f + r * 0.35f
                val desatG = luma * 0.65f + g * 0.35f
                val desatB = luma * 0.65f + b * 0.35f
                r = 0.06f + desatR * 0.94f + 0.05f
                g = 0.05f + desatG * 0.89f + 0.01f
                b = 0.05f + desatB * 0.76f
            }
            "natural_rec709" -> {
                r = sCurve(r, 0.12f)
                g = sCurve(g, 0.12f)
                b = sCurve(b, 0.12f)
            }
            "natural_daylight" -> {
                r = r * 1.02f + 0.01f
                g = g * 1.01f + 0.01f
                b = b * 0.99f + 0.005f
            }
            "moody_nordic" -> {
                val d = 0.62f
                r = sCurve(luma * (1f - d) + r * d, 0.45f) * 0.92f
                g = sCurve(luma * (1f - d) + g * d, 0.45f) * 0.97f + 0.01f
                b = sCurve(luma * (1f - d) + b * d, 0.45f) * 1.05f + 0.03f * (1f - luma)
            }
            "moody_emerald" -> {
                val d = 0.72f
                r = sCurve(luma * (1f - d) + r * d, 0.50f) * 0.88f
                g = sCurve(luma * (1f - d) + g * d, 0.50f) * 1.02f + 0.02f * (1f - luma)
                b = sCurve(luma * (1f - d) + b * d, 0.50f) * 0.95f
            }
            "bw_hp5" -> {
                val bw = (0.299f * r + 0.587f * g + 0.114f * b)
                val c = 0.03f + 0.95f * sCurve(bw, 0.55f)
                r = c; g = c; b = c
            }
            "bw_trix" -> {
                val bw = (0.35f * r + 0.55f * g + 0.10f * b)
                val c = sCurve(bw, 0.75f)
                r = c; g = c; b = c
            }
        }
        return floatArrayOf(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }
}
