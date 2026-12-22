package com.modcom

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Otimiza sem mudar o comportamento:
 * - PNG maior que o limite do aparelho é reduzido (vizinho mais próximo, sem borrar).
 * - JSON é compactado (espaços e quebras de linha removidos).
 * Scripts (.js) e shaders (.material.bin) não são alterados.
 */
object Optimizer {

    data class Result(
        val files: Map<String, ByteArray>,
        val textures: Int,
        val minified: Int,
        val savedBytes: Long
    )

    fun run(files: Map<String, ByteArray>, maxPx: Int): Result {
        val out = LinkedHashMap<String, ByteArray>()
        var textures = 0
        var minified = 0
        var saved = 0L

        for ((path, bytes) in files) {
            val lower = path.lowercase()
            var result = bytes
            if (lower.endsWith(".png")) {
                val shrunk = shrinkPng(bytes, maxPx)
                if (shrunk != null) {
                    result = shrunk
                    textures++
                }
            } else if (lower.endsWith(".json")) {
                val compact = minifyJson(bytes)
                if (compact != null) {
                    result = compact
                    minified++
                }
            }
            saved += bytes.size - result.size
            out[path] = result
        }

        return Result(out, textures, minified, saved)
    }

    private fun shrinkPng(bytes: ByteArray, maxPx: Int): ByteArray? {
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val side = maxOf(src.width, src.height)
        if (side <= maxPx) {
            src.recycle()
            return null
        }
        val scale = maxPx.toDouble() / side
        val w = maxOf(1, (src.width * scale).toInt())
        val h = maxOf(1, (src.height * scale).toInt())
        val scaled = Bitmap.createScaledBitmap(src, w, h, false)
        val bos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.PNG, 100, bos)
        src.recycle()
        scaled.recycle()
        val newBytes = bos.toByteArray()
        return if (newBytes.size < bytes.size) newBytes else null
    }

    private fun minifyJson(bytes: ByteArray): ByteArray? {
        val text = String(bytes, Charsets.UTF_8).trim()
        val compact = try {
            when {
                text.startsWith("{") -> JSONObject(text).toString()
                text.startsWith("[") -> JSONArray(text).toString()
                else -> null
            }
        } catch (e: Exception) {
            null
        } ?: return null
        val b = compact.toByteArray(Charsets.UTF_8)
        return if (b.size < bytes.size) b else null
    }
}
