package dev.glint

import android.app.Activity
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
        setContentView(buildUi())
        restore()
    }

    // ------------------------------------------------------------------ actions

    private fun apply() {
        updateSubtitle()
        if (!dial.power) return
        if (!ready) { refreshStatus(); toast("Anel de LED não encontrado neste aparelho"); return }
        Ring.play(dial.effect, dial.color, dial.brightness, dial.speed)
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
                if (released || now - lastLive > 180) { lastLive = now; apply() }
            }
            onBrightness = { _, released -> updateSubtitle(); if (released) apply() }
            onPower = { on -> if (on) apply() else { Ring.off(); updateSubtitle() } }
        }
        root.addView(dial, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })

        // panels
        val panelHost = FrameLayout(this)
        panels = listOf(effectsPanel(), palettePanel(), settingsPanel())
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
        tabs = listOf("Efeitos", "Paleta", "Ajustes").mapIndexed { i, name ->
            TextView(this).apply {
                text = name; textSize = 16f; gravity = Gravity.CENTER
                setPadding(dp(16), dp(10), dp(16), dp(8))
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

    // ------------------------------------------------------------------ state

    private fun restore() {
        dial.setHue(prefs.getFloat("hue", 190f))
        dial.effect = runCatching { Effect.valueOf(prefs.getString("effect", "SOLID")!!) }.getOrDefault(Effect.SOLID)
        dial.speed = prefs.getInt("speed", 5)
        cards.forEach { it.selectedCard = it.effect == dial.effect }
        fillSwatches()
        updateSubtitle()
    }

    // ------------------------------------------------------------------ helpers

    private fun caption(t: String) = TextView(this).apply { text = t; textSize = 13f; setTextColor(0x88FFFFFF.toInt()); setPadding(0, dp(6), 0, dp(6)) }
    private fun circle(c: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) }
    private fun pill(c: Int) = GradientDrawable().apply { cornerRadius = dp(40).toFloat(); setColor(c) }
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
}

