package com.modcom

import android.app.ActivityManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private val mods = mutableListOf<Pair<String, Map<String, ByteArray>>>()

    private val colOk by lazy { Color.parseColor("#00E5FF") }
    private val colWarn by lazy { Color.parseColor("#FFC93C") }
    private val colErr by lazy { Color.parseColor("#FF1E5A") }
    private val colDim by lazy { Color.parseColor("#8A8A8A") }
    private val colText by lazy { Color.parseColor("#EDEDED") }
    private val colCard by lazy { Color.parseColor("#121212") }

    private val density get() = resources.displayMetrics.density

    private lateinit var ramText: TextView
    private lateinit var status: TextView
    private lateinit var device: Spinner
    private lateinit var results: LinearLayout

    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        status.text = "Lendo ${uris.size} arquivo(s)..."
        io.execute {
            val loaded = uris.mapNotNull { uri ->
                val bytes = runCatching { contentResolver.openInputStream(uri)?.use { Zipper.read(it) } }.getOrNull()
                bytes?.let { displayName(uri) to it }
            }
            ui.post {
                mods += loaded
                status.text = "${mods.size} mod(s) na lista"
                showList()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        ramText = findViewById(R.id.ramText)
        status = findViewById(R.id.status)
        device = findViewById(R.id.device)
        results = findViewById(R.id.results)

        device.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            DeviceProfiles.all.map { "${it.name} · ${it.chip}" }
        )
        device.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = updateRam()
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        findViewById<MaterialButton>(R.id.btnAdd).setOnClickListener { bounce(it); picker.launch(arrayOf("*/*")) }
        findViewById<MaterialButton>(R.id.btnScan).setOnClickListener { bounce(it); scanAll() }
        findViewById<MaterialButton>(R.id.btnOptimize).setOnClickListener { bounce(it); optimizeAll() }
        findViewById<MaterialButton>(R.id.btnClear).setOnClickListener {
            bounce(it)
            mods.clear()
            results.removeAllViews()
            status.text = "Lista limpa"
        }

        updateRam()
        playIntro()
    }

    override fun onResume() {
        super.onResume()
        updateRam()
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    // ---------- Animação de entrada (estilo Switch) ----------

    private fun playIntro() {
        if (!reduceMotion()) {
            val logo = findViewById<View>(R.id.logo)
            logo.scaleX = 0.4f
            logo.scaleY = 0.4f
            logo.alpha = 0f
            logo.animate().scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(650).setInterpolator(OvershootInterpolator(1.4f)).start()

            listOf(R.id.btnAdd, R.id.btnScan, R.id.btnOptimize, R.id.btnClear).forEachIndexed { i, id ->
                val v = findViewById<View>(id)
                v.scaleX = 0f
                v.scaleY = 0f
                v.alpha = 0f
                v.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setStartDelay(300L + i * 110L).setDuration(450)
                    .setInterpolator(OvershootInterpolator(2f)).start()
            }
        }
        playOpeningSound()
    }

    /** Um "plim" curto na primeira abertura do dia. Síntese própria, sem arquivo de áudio. */
    private fun playOpeningSound() {
        try {
            val prefs = getSharedPreferences("modcom", MODE_PRIVATE)
            val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
            if (prefs.getString("sound_day", "") == today) return
            prefs.edit().putString("sound_day", today).apply()

            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 180)
            ui.postDelayed({ tg.release() }, 600)
        } catch (_: Exception) {
            // Som é opcional: se falhar, o app abre do mesmo jeito.
        }
    }

    private fun reduceMotion(): Boolean =
        Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    private fun bounce(v: View) {
        if (reduceMotion()) return
        v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(70).withEndAction {
            v.animate().scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(OvershootInterpolator(3f)).start()
        }.start()
    }

    // ---------- RAM e aparelho ----------

    private fun totalRamGb(): Double {
        val mi = ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        return mi.totalMem / 1e9
    }

    private fun updateRam() {
        val mi = ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        val total = mi.totalMem / 1e9
        val avail = mi.availMem / 1e9
        val p = selectedProfile()
        ramText.text = "RAM %.1f GB total · %.1f GB livre\nLimite de textura: %dpx"
            .format(total, avail, p.maxTexture(total))
    }

    private fun selectedProfile(): DeviceProfile = DeviceProfiles.all[device.selectedItemPosition]

    // ---------- Ações ----------

    private fun scanAll() {
        if (mods.isEmpty()) { status.text = "Adicione um mod primeiro"; return }
        val profile = selectedProfile()
        val ram = totalRamGb()
        val snapshot = mods.toList()
        status.text = "Analisando..."
        io.execute {
            val reports = snapshot.map { (name, files) -> ModScanner(profile, ram).scan(name, files) }
            ui.post {
                status.text = "Análise pronta"
                showReports(reports)
            }
        }
    }

    private fun optimizeAll() {
        if (mods.isEmpty()) { status.text = "Adicione um mod primeiro"; return }
        val maxPx = selectedProfile().maxTexture(totalRamGb())
        val snapshot = mods.toList()
        val dir = getExternalFilesDir(null) ?: filesDir
        status.text = "Otimizando..."
        io.execute {
            val blocks = snapshot.map { (name, files) ->
                val r = Optimizer.run(files, maxPx)
                val out = File(dir, "${safeName(name)}_otimizado.mcpack")
                out.writeBytes(Zipper.write(r.files))
                buildString {
                    appendLine(name)
                    appendLine("  ${r.textures} textura(s) reduzidas pra ${maxPx}px")
                    appendLine("  ${r.minified} JSON(s) compactados")
                    appendLine("  ~${"%.1f".format(r.savedBytes / 1048576.0)} MB economizados")
                    append("  Salvo em: ${out.absolutePath}")
                }
            }
            ui.post {
                status.text = "Otimização pronta"
                addCard("Otimização", blocks.joinToString("\n\n"), colOk)
            }
        }
    }

    // ---------- Lista e resultados ----------

    private fun showList() {
        results.removeAllViews()
        mods.forEach { (name, _) -> addCard(name, "Na lista", colDim) }
    }

    private fun showReports(reports: List<ScanReport>) {
        results.removeAllViews()
        reports.forEach { r ->
            val accent = when {
                r.score >= 70 -> colOk
                r.score >= 40 -> colWarn
                else -> colErr
            }
            val body = buildString {
                appendLine("${r.kind} · nota ${r.score}/100")
                appendLine("${r.textures} texturas · ${r.scripts} scripts · ${r.shaderFiles} shaders · ${"%.1f".format(r.sizeMb)} MB")
                appendLine()
                if (r.findings.isEmpty()) appendLine("✔ Nada de errado encontrado")
                r.findings.take(60).forEach { f ->
                    val icon = when (f.severity) {
                        Severity.ERROR -> "✖"
                        Severity.WARN -> "⚠"
                        Severity.OK -> "✔"
                    }
                    val where = if (f.line > 0) "${f.file}:${f.line}" else f.file
                    appendLine("$icon $where")
                    appendLine("   ${f.message}")
                }
                if (r.findings.size > 60) appendLine("… e mais ${r.findings.size - 60}")
            }
            addCard(r.name, body.trimEnd(), accent)
        }
    }

    private fun addCard(title: String, body: String, accent: Int) {
        val pad = (16 * density).toInt()
        val card = MaterialCardView(this).apply {
            radius = 16 * density
            strokeWidth = (2 * density).toInt()
            strokeColor = accent
            setCardBackgroundColor(colCard)
            cardElevation = 0f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * density).toInt() }
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad, pad, pad)
                addView(TextView(this@MainActivity).apply {
                    text = title
                    textSize = 17f
                    setTextColor(accent)
                    setTypeface(null, Typeface.BOLD)
                })
                addView(TextView(this@MainActivity).apply {
                    text = body
                    textSize = 13f
                    setTextColor(colText)
                    setPadding(0, (8 * density).toInt(), 0, 0)
                })
            })
        }
        results.addView(card)
        if (!reduceMotion()) {
            card.alpha = 0f
            card.translationY = 40 * density
            card.animate().alpha(1f).translationY(0f)
                .setDuration(350).setStartDelay(results.childCount * 60L).start()
        }
    }

    // ---------- Utilidades ----------

    private fun displayName(uri: Uri): String {
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        return (name ?: "mod").substringBeforeLast('.')
    }

    private fun safeName(name: String): String = name.replace(Regex("[^A-Za-z0-9_\\-]"), "_")
}
