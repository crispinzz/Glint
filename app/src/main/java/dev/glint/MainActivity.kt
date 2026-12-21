package dev.glint

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.*

class MainActivity : Activity() {

    private val bg = 0xFF07080C.toInt()
    private val prefs by lazy { getSharedPreferences("glint", MODE_PRIVATE) }
    private val store by lazy { Store(this) }
    private lateinit var stepsRow: LinearLayout
    private lateinit var savedSeqs: LinearLayout
    private lateinit var profileList: LinearLayout
    private lateinit var autoSwitch: Switch
    private lateinit var bgCard: LinearLayout
    private val draft = mutableListOf<Step>()
    private var stepSeconds = 3

    private lateinit var dial: DialView
    private lateinit var subtitle: TextView
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var panels: List<View>
    private lateinit var tabs: List<TextView>
    private lateinit var tabDot: View
    private val cards = mutableListOf<EffectCard>()
    private lateinit var swatchRow: LinearLayout

    @Volatile private var ready = false
    private var lastLive = 0L

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Int) = dp(v.toFloat())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        Ring.prewarm()
        setContentView(buildUi())
        restore()
    }

    // ------------------------------------------------------------------ actions

    private fun persistMain() {
        store.main = Look("effect", dial.effect, dial.hue, dial.brightness, dial.speed)
        store.power = dial.power
    }

    /** Push the current colour/effect to the ring right away (turns it on if it was off). */
    private fun apply() {
        if (!dial.power) dial.setPower(true)
        send()
    }

    /** Power button: on = resume the current look, off = turn the ring off. Nothing else. */
    private fun power(on: Boolean) {
        if (on) send() else { Ring.off(); persistMain(); updateSubtitle() }
    }

    private fun send() {
        updateSubtitle()
        persistMain()
        Ring.play(dial.effect, dial.color, dial.brightness, dial.speed)
        if (!ready) refreshStatus()
    }

    private fun refreshStatus() {
        Thread {
            ready = Ring.isAvailable()
            runOnUiThread {
                statusDot.background = circle(if (ready) 0xFF3DDC84.toInt() else 0xFFFF5252.toInt())
                statusText.text = if (ready) "Conectado" else "Sem anel"
            }
        }.start()
    }

    private fun updateSubtitle() {
        subtitle.text = "Cor ${dial.hue.toInt()}° — ${dial.brightness}%  ·  ${dial.effect.label}"
        cards.forEach { it.baseColor = dial.color; it.speed = dial.speed }
    }

    // ------------------------------------------------------------------ ui

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(22), dp(56), dp(22), dp(18))
        }

        // header
        val header = RelativeLayout(this)
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(this).apply {
            text = "Anel traseiro"; textSize = 32f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        })
        subtitle = TextView(this).apply { textSize = 16f; setTextColor(0xCCFFFFFF.toInt()); setPadding(0, dp(4), 0, 0) }
        titles.addView(subtitle)
        header.addView(titles)

        val status = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(14), dp(8))
            background = pill(0xFF141821.toInt())
            setOnClickListener { refreshStatus() }
        }
        statusDot = View(this).apply { background = circle(0xFF8A90A0.toInt()) }
        status.addView(statusDot, LinearLayout.LayoutParams(dp(8), dp(8)))
        statusText = TextView(this).apply { text = "…"; textSize = 12f; setTextColor(0xCCFFFFFF.toInt()); setPadding(dp(8), 0, 0, 0) }
        status.addView(statusText)
        header.addView(status, RelativeLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            addRule(RelativeLayout.ALIGN_PARENT_END); topMargin = dp(8)
        })
        root.addView(header)

        // dial
        dial = DialView(this).apply {
            onHue = { _, released ->
                val now = SystemClock.uptimeMillis()
                updateSubtitle()
                // live preview on the ring while dragging, throttled
                if (released || now - lastLive > 60) { lastLive = now; apply() }
            }
            onBrightness = { _, released -> updateSubtitle(); if (released) apply() }
            onPower = { on -> power(on) }
        }
        root.addView(dial, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })

        // panels
        val panelHost = FrameLayout(this)
        panels = listOf(effectsPanel(), palettePanel(), scroll(sequencePanel()), scroll(appsPanel()), settingsPanel())
        panels.forEachIndexed { i, v -> v.visibility = if (i == 0) View.VISIBLE else View.GONE; panelHost.addView(v) }
        root.addView(panelHost, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        // tab bar
        root.addView(tabBar(), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(10)
        })

        return root
    }

    private fun effectsPanel(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), dp(8), dp(6)) }
        Effect.values().forEach { e ->
            val card = EffectCard(this, e).apply {
                setOnClickListener {
                    dial.effect = e
                    cards.forEach { it.selectedCard = it.effect == e }
                    apply()
                }
            }
            cards += card
            row.addView(card, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(10) })
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
            addView(row)
        }
    }

    private val defaultPalette = floatArrayOf(0f, 25f, 50f, 120f, 175f, 200f, 235f, 275f, 310f)

    private fun palettePanel(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        box.addView(caption("Suas cores"))
        swatchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(swatchRow) })
        box.addView(TextView(this).apply {
            text = "+  Salvar cor atual"; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(18), dp(12), dp(18), dp(12)); background = pill(0xFF141821.toInt())
            setOnClickListener {
                val saved = savedHues() + dial.hue
                prefs.edit().putString("palette", saved.joinToString(",")).apply()
                fillSwatches(); toast("Cor salva")
            }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(14) })
        return box
    }

    private fun savedHues(): List<Float> =
        prefs.getString("palette", null)?.split(",")?.mapNotNull { it.toFloatOrNull() } ?: defaultPalette.toList()

    private fun fillSwatches() {
        swatchRow.removeAllViews()
        savedHues().forEach { h ->
            swatchRow.addView(View(this).apply {
                background = circle(Color.HSVToColor(floatArrayOf(h, 1f, 1f)))
                setOnClickListener {
                    animate().scaleX(0.8f).scaleY(0.8f).setDuration(90).withEndAction {
                        animate().scaleX(1f).scaleY(1f).setDuration(160).start()
                    }.start()
                    dial.setHue(h); updateSubtitle(); apply()
                }
                setOnLongClickListener {
                    prefs.edit().putString("palette", (savedHues() - h).joinToString(",")).apply()
                    fillSwatches(); true
                }
            }, LinearLayout.LayoutParams(dp(46), dp(46)).apply { setMargins(dp(4), dp(8), dp(8), dp(8)) })
        }
    }

    private fun settingsPanel(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(8), dp(4), 0) }
        box.addView(caption("Velocidade do efeito"))
        box.addView(SeekBar(this).apply {
            max = 9; progress = prefs.getInt("speed", 5) - 1
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { dial.speed = p + 1; updateSubtitle() }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) = apply()
            })
        })
        box.addView(caption("Dica: arraste para cima/baixo no centro do anel para mudar o brilho. Segure uma cor salva para apagá-la."))
        return box
    }

    private fun tabBar(): View {
        val bar = FrameLayout(this).apply { background = pill(0xFF10131A.toInt()); setPadding(dp(10), dp(6), dp(10), dp(10)) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabs = listOf("Efeitos", "Paleta", "Sequências", "Apps", "Ajustes").mapIndexed { i, name ->
            TextView(this).apply {
                text = name; textSize = 13.5f; gravity = Gravity.CENTER
                setPadding(dp(9), dp(10), dp(9), dp(8))
                setOnClickListener { selectTab(i) }
                row.addView(this)
            }
        }
        bar.addView(row)
        tabDot = View(this).apply { background = pill(Color.WHITE) }
        bar.addView(tabDot, FrameLayout.LayoutParams(dp(14), dp(4)).apply { gravity = Gravity.BOTTOM })
        bar.post { selectTab(0, animate = false) }
        return bar
    }

    private fun selectTab(i: Int, animate: Boolean = true) {
        tabs.forEachIndexed { j, t ->
            t.setTextColor(if (i == j) Color.WHITE else 0x77FFFFFF)
            t.typeface = Typeface.create("sans-serif-medium", if (i == j) Typeface.BOLD else Typeface.NORMAL)
        }
        panels.forEachIndexed { j, p ->
            if (j == i && p.visibility != View.VISIBLE) {
                p.alpha = 0f; p.translationY = dp(12).toFloat(); p.visibility = View.VISIBLE
                p.animate().alpha(1f).translationY(0f).setDuration(260).start()
            } else if (j != i) p.visibility = View.GONE
        }
        val t = tabs[i]
        val x = t.left + t.width / 2f - dp(7)
        if (animate) tabDot.animate().translationX(x).setDuration(280).start() else tabDot.translationX = x
    }


    // ------------------------------------------------------------------ sequences

    private fun scroll(v: View) = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(v) }

    private fun sequencePanel(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(12)) }
        box.addView(caption("Escolha cor e efeito no anel e toque em + Passo. Os passos tocam um depois do outro, em loop."))
        stepsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(stepsRow) })

        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        val dur = chip("⏱ ${stepSeconds}s") {}
        dur.setOnClickListener {
            stepSeconds = when (stepSeconds) { 2 -> 3; 3 -> 5; 5 -> 10; 10 -> 20; else -> 2 }
            dur.text = "⏱ ${stepSeconds}s"
        }
        controls.addView(dur)
        controls.addView(chip("+ Passo") {
            draft += Step(dial.effect, dial.hue, stepSeconds); drawDraft()
        })
        controls.addView(chip("▶ Testar") {
            if (draft.isEmpty()) { toast("Adicione passos primeiro"); return@chip }
            startSequence(Sequence(-1, "Rascunho", draft.toList()))
        })
        controls.addView(chip("Salvar") {
            if (draft.isEmpty()) { toast("Adicione passos primeiro"); return@chip }
            val list = store.sequences()
            store.saveSequences(list + Sequence(System.currentTimeMillis(), "Sequência ${list.size + 1}", draft.toList()))
            draft.clear(); drawDraft(); refreshSequences(); toast("Sequência salva")
        })
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(controls) })

        box.addView(caption("Salvas · toque para tocar, segure para apagar"))
        savedSeqs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(savedSeqs)
        drawDraft()
        return box
    }

    private fun startSequence(seq: Sequence) {
        if (!dial.power) { dial.setPower(true); persistMain() }
        Ring.playSequence(seq, dial.brightness, dial.speed)
        subtitle.text = "▶ ${seq.name} · ${seq.steps.size} passos"
    }

    private fun drawDraft() {
        stepsRow.removeAllViews()
        if (draft.isEmpty()) {
            stepsRow.addView(TextView(this).apply { text = "Nenhum passo ainda"; textSize = 13f; setTextColor(0x55FFFFFF); setPadding(0, dp(10), 0, dp(10)) })
            return
        }
        draft.forEachIndexed { i, st ->
            stepsRow.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(12), dp(8)); background = pill(0xFF141821.toInt())
                addView(View(context).apply { background = circle(st.color) }, LinearLayout.LayoutParams(dp(14), dp(14)))
                addView(TextView(context).apply {
                    text = "${st.effect.label} · ${st.seconds}s"; textSize = 12.5f; setTextColor(Color.WHITE); setPadding(dp(8), 0, 0, 0)
                })
                setOnClickListener { draft.removeAt(i); drawDraft() }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { setMargins(0, dp(6), dp(8), dp(6)) })
            if (i < draft.size - 1) stepsRow.addView(TextView(this).apply { text = "→"; setTextColor(0x66FFFFFF); setPadding(0, 0, dp(8), 0) })
        }
    }

    private fun refreshSequences() {
        savedSeqs.removeAllViews()
        val list = store.sequences()
        if (list.isEmpty()) savedSeqs.addView(caption("Nenhuma sequência salva."))
        list.forEach { seq ->
            savedSeqs.addView(row(strip(seq.steps.map { it.color }), seq.name,
                seq.steps.joinToString(" → ") { it.effect.label }, onClick = { startSequence(seq) },
                onLong = {
                    store.saveSequences(store.sequences().filter { it.id != seq.id })
                    store.saveProfiles(store.profiles().filterValues { !(it.kind == "sequence" && it.sequenceId == seq.id) })
                    refreshSequences(); refreshProfiles()
                }))
        }
    }

    // ------------------------------------------------------------------ per-app profiles

    private fun appsPanel(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(12)) }
        autoSwitch = switchRow(box, "Automação por app", "Troca o anel conforme o app aberto", store.automation) { on ->
            if (on && !GlintService.hasUsageAccess(this)) {
                toast("Permita o acesso de uso para o Glint")
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
            if (on && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            store.automation = on; GlintService.sync(this); drawBackgroundCard()
        }
        switchRow(box, "Ritmo inteligente em apps de música", "Pulsa com a batida no Spotify, YouTube Music…", store.musicAuto) { on ->
            if (on) askMic()
            store.musicAuto = on; GlintService.sync(this)
        }
        bgCard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(bgCard)
        box.addView(chip("+ Adicionar app") { pickApp() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(10) })
        box.addView(caption("Perfis · segure para remover"))
        profileList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(profileList)
        return box
    }

    private fun askMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("O ritmo precisa ouvir o áudio do celular")
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
        }
    }

    private fun batteryFree() =
        getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    /** HyperOS freezes background apps; per-app profiles need these two standard permissions. */
    private fun drawBackgroundCard() {
        bgCard.removeAllViews()
        if (!store.automation) return
        bgCard.addView(caption("Para os perfis funcionarem com o Glint fechado, o HyperOS precisa deixar ele rodar em segundo plano:"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(chip(if (batteryFree()) "✓ Bateria sem restrições" else "Bateria: sem restrições") {
            if (!batteryFree()) runCatching {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:$packageName")))
            }
        })
        row.addView(chip("Início automático") {
            val miui = Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
            runCatching { startActivity(miui) }.onFailure {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
            }
            toast("Ative o Glint na lista")
        })
        bgCard.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })
    }

    private fun refreshProfiles() {
        if (!::profileList.isInitialized) return
        drawBackgroundCard()
        autoSwitch.isChecked = store.automation && GlintService.hasUsageAccess(this)
        profileList.removeAllViews()
        val pm = packageManager
        val map = store.profiles()
        if (map.isEmpty()) profileList.addView(caption("Nenhum app configurado."))
        map.forEach { (pkg, look) ->
            val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
            val icon = ImageView(this).apply { info?.let { setImageDrawable(pm.getApplicationIcon(it)) } }
            profileList.addView(row(icon, info?.loadLabel(pm)?.toString() ?: pkg, describe(look), onClick = {},
                onLong = { store.saveProfiles(store.profiles() - pkg); refreshProfiles(); GlintService.sync(this) }))
        }
    }

    private fun describe(l: Look) = when (l.kind) {
        "music" -> "♫ Ritmo da música"
        "sequence" -> "▶ " + (store.sequence(l.sequenceId)?.name ?: "Sequência")
        else -> "${l.effect.label} · ${l.hue.toInt()}°"
    }

    private fun pickApp() {
        val pm = packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != packageName }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Escolha o app")
            .setItems(apps.map { it.second }.toTypedArray()) { _, i -> pickLook(apps[i].first, apps[i].second) }
            .show()
    }

    private fun pickLook(pkg: String, name: String) {
        val seqs = store.sequences()
        val options = listOf("Cor e efeito atuais (${dial.effect.label})", "♫ Ritmo da música") + seqs.map { "▶ ${it.name}" }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(name)
            .setItems(options.toTypedArray()) { _, i ->
                val look = when (i) {
                    0 -> Look("effect", dial.effect, dial.hue, dial.brightness, dial.speed)
                    1 -> { askMic(); Look("music", brightness = dial.brightness) }
                    else -> Look("sequence", brightness = dial.brightness, speed = dial.speed, sequenceId = seqs[i - 2].id)
                }
                store.saveProfiles(store.profiles() + (pkg to look))
                if (!store.automation) { store.automation = true; autoSwitch.isChecked = true }
                if (!GlintService.hasUsageAccess(this)) {
                    toast("Permita o acesso de uso para o Glint")
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }
                refreshProfiles(); GlintService.sync(this)
            }
            .show()
    }

    // ------------------------------------------------------------------ small widgets

    private fun chip(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t; textSize = 13.5f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setPadding(dp(16), dp(10), dp(16), dp(10)); background = pill(0xFF161A24.toInt())
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) }
        setOnClickListener { onClick() }
    }

    private fun strip(colors: List<Int>) = View(this).apply {
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            (if (colors.size == 1) colors + colors else colors).toIntArray()).apply { cornerRadius = dp(10).toFloat() }
    }

    private fun row(lead: View, title: String, sub: String, onClick: () -> Unit, onLong: () -> Unit) =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10)); background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xFF10131A.toInt()) }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(8) }
            addView(lead, LinearLayout.LayoutParams(dp(36), dp(36)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
                addView(TextView(context).apply { text = title; textSize = 14.5f; setTextColor(Color.WHITE) })
                addView(TextView(context).apply { text = sub; textSize = 12f; setTextColor(0x88FFFFFF.toInt()); maxLines = 1 })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            setOnClickListener { onClick() }
            setOnLongClickListener { onLong(); true }
        }

    private fun switchRow(parent: LinearLayout, title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit): Switch {
        val sw = Switch(this).apply { isChecked = checked; setOnCheckedChangeListener { b, on -> if (b.isPressed) onChange(on) } }
        parent.addView(row(View(this), title, sub, onClick = { sw.isChecked = !sw.isChecked; onChange(sw.isChecked) }, onLong = {}).apply {
            removeViewAt(0)
            addView(sw)
        })
        return sw
    }

    // ------------------------------------------------------------------ state

    private fun restore() {
        dial.setHue(prefs.getFloat("hue", 190f))
        dial.effect = runCatching { Effect.valueOf(prefs.getString("effect", "SOLID")!!) }.getOrDefault(Effect.SOLID)
        dial.speed = prefs.getInt("speed", 5)
        dial.setBrightness(store.main.brightness)
        dial.setPower(store.power, animate = false)
        cards.forEach { it.selectedCard = it.effect == dial.effect }
        fillSwatches()
        updateSubtitle()
        refreshSequences()
        refreshProfiles()
    }

    override fun onRequestPermissionsResult(rc: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(rc, perms, res)
        refreshProfiles()
    }


    // ------------------------------------------------------------------ helpers

    private fun caption(t: String) = TextView(this).apply { text = t; textSize = 13f; setTextColor(0x88FFFFFF.toInt()); setPadding(0, dp(6), 0, dp(6)) }
    private fun circle(c: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) }
    private fun pill(c: Int) = GradientDrawable().apply { cornerRadius = dp(40).toFloat(); setColor(c) }
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
}

