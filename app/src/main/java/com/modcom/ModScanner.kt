package com.modcom

import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream

enum class Severity { OK, WARN, ERROR }

data class Finding(val severity: Severity, val file: String, val line: Int, val message: String)

data class ScanReport(
    val name: String,
    val kind: String,
    val score: Int,
    val findings: List<Finding>,
    val textures: Int,
    val shaderFiles: Int,
    val scripts: Int,
    val sizeMb: Double
)

/**
 * Lê um pack/add-on/shader do Bedrock e aponta o que pode travar, crashar ou pesar.
 * Heurísticas de texto: não executa o código.
 */
class ModScanner(private val profile: DeviceProfile, private val ramGb: Double) {

    private val intervalRe = Regex("""setInterval\s*\(""")
    private val whileTrueRe = Regex("""while\s*\(\s*true\s*\)""")
    private val runIntervalRe = Regex("""runInterval\([^,]+,\s*[01]\s*\)""")

    fun scan(name: String, raw: Map<String, ByteArray>): ScanReport {
        val files = flatten(raw)
        val findings = mutableListOf<Finding>()
        val maxTex = profile.maxTexture(ramGb)

        var textures = 0
        var shaders = 0
        var scripts = 0
        var totalBytes = 0L

        if (files.isEmpty()) {
            findings += Finding(Severity.ERROR, name, 0, "Arquivo vazio ou não é um zip válido.")
        }

        val manifests = files.keys.filter { it == "manifest.json" || it.endsWith("/manifest.json") }
        if (files.isNotEmpty() && manifests.isEmpty()) {
            findings += Finding(Severity.ERROR, "manifest.json", 0, "Não encontrado. O Bedrock não importa esse pacote.")
        }
        for (mp in manifests) {
            files[mp]?.let { checkManifest(mp, it, findings) }
        }

        for ((path, bytes) in files) {
            totalBytes += bytes.size
            val lower = path.lowercase()
            when {
                lower.endsWith(".material.bin") -> shaders++
                lower.endsWith(".json") -> checkJson(path, bytes, findings)
                lower.endsWith(".js") -> {
                    scripts++
                    checkScript(path, bytes, findings)
                }
                lower.endsWith(".png") -> {
                    textures++
                    val side = pngSide(bytes)
                    if (side > maxTex) {
                        findings += Finding(
                            Severity.WARN, path, 0,
                            "Textura de ${side}px. Limite do ${profile.name}: ${maxTex}px."
                        )
                    }
                }
            }
        }

        if (shaders > 0) {
            findings += Finding(
                Severity.WARN, "materials", 0,
                "$shaders shader(s) compilado(s) (.material.bin). Dá pra ajustar configuração, mas o código do shader não é editável."
            )
        }

        val mb = totalBytes / (1024.0 * 1024.0)
        if (mb > profile.maxPackMb) {
            findings += Finding(
                Severity.WARN, name, 0,
                "Pacote de ${"%.0f".format(mb)} MB. Sugestão pro ${profile.name}: até ${profile.maxPackMb} MB."
            )
        }
        if (files.size > 3000) {
            findings += Finding(
                Severity.WARN, name, 0,
                "${files.size} arquivos. Muitos arquivos pequenos deixam o carregamento lento."
            )
        }

        val kind = when {
            scripts > 0 -> "Add-on com script"
            shaders > 0 -> "Shader"
            textures > 0 -> "Pack de recurso"
            else -> "Desconhecido"
        }
        val errors = findings.count { it.severity == Severity.ERROR }
        val warns = findings.count { it.severity == Severity.WARN }
        val score = (100 - errors * 20 - warns * 5).coerceIn(0, 100)

        return ScanReport(name, kind, score, findings, textures, shaders, scripts, mb)
    }

    private fun checkManifest(path: String, bytes: ByteArray, findings: MutableList<Finding>) {
        try {
            val m = JSONObject(String(bytes, Charsets.UTF_8))
            val header = m.optJSONObject("header")
            if (header == null || header.optString("uuid").isEmpty()) {
                findings += Finding(Severity.ERROR, path, 0, "header.uuid ausente. O jogo não identifica o pacote.")
            }
            if (header != null && !header.has("version")) {
                findings += Finding(Severity.WARN, path, 0, "header.version ausente.")
            }
            val modules = m.optJSONArray("modules")
            if (modules == null || modules.length() == 0) {
                findings += Finding(Severity.ERROR, path, 0, "Nenhum módulo declarado em modules.")
            }
        } catch (e: Exception) {
            findings += Finding(Severity.ERROR, path, 0, "manifest.json inválido: ${e.message?.take(80)}")
        }
    }

    private fun checkJson(path: String, bytes: ByteArray, findings: MutableList<Finding>) {
        val text = String(bytes, Charsets.UTF_8).trim()
        if (text.isEmpty()) return
        try {
            when {
                text.startsWith("{") -> JSONObject(text)
                text.startsWith("[") -> JSONArray(text)
                else -> throw IllegalArgumentException("não começa com { ou [")
            }
        } catch (e: Exception) {
            findings += Finding(Severity.ERROR, path, 0, "JSON inválido: ${e.message?.take(80)}")
        }
    }

    private fun checkScript(path: String, bytes: ByteArray, findings: MutableList<Finding>) {
        val text = String(bytes, Charsets.UTF_8)
        val hasClear = text.contains("clearInterval")
        text.lines().forEachIndexed { i, line ->
            val trimmed = line.trimStart()
            if (trimmed.startsWith("//")) return@forEachIndexed
            if (intervalRe.containsMatchIn(line) && !hasClear) {
                findings += Finding(Severity.WARN, path, i + 1, "setInterval sem clearInterval. Pode acumular e travar.")
            }
            if (whileTrueRe.containsMatchIn(line)) {
                findings += Finding(Severity.WARN, path, i + 1, "while(true): confirme que tem break, senão trava o jogo.")
            }
            if (runIntervalRe.containsMatchIn(line)) {
                findings += Finding(Severity.WARN, path, i + 1, "runInterval com 0 ou 1 tick roda todo frame. Aumente o intervalo.")
            }
        }
    }

    private fun pngSide(bytes: ByteArray): Int {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        return maxOf(opts.outWidth, opts.outHeight)
    }

    /** Abre .mcpack/.mcaddon/.zip aninhados, pra analisar tudo que está dentro. */
    private fun flatten(raw: Map<String, ByteArray>, prefix: String = ""): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        for ((path, bytes) in raw) {
            val full = prefix + path
            val lower = path.lowercase()
            val nested = if (lower.endsWith(".mcpack") || lower.endsWith(".mcaddon") || lower.endsWith(".zip")) {
                runCatching { Zipper.read(ByteArrayInputStream(bytes)) }.getOrNull()
            } else null
            if (nested != null) out.putAll(flatten(nested, "$full/")) else out[full] = bytes
        }
        return out
    }
}
