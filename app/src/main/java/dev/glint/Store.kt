package dev.glint

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

/** One step of a sequence: play [effect] in [hue] for [seconds]. */
data class Step(val effect: Effect, val hue: Float, val seconds: Int) {
    val color get() = Color.HSVToColor(floatArrayOf(hue, 1f, 1f))
    fun json() = JSONObject().put("e", effect.name).put("h", hue.toDouble()).put("s", seconds)
    companion object {
        fun of(o: JSONObject) = Step(Effect.valueOf(o.getString("e")), o.getDouble("h").toFloat(), o.getInt("s"))
    }
}

data class Sequence(val id: Long, val name: String, val steps: List<Step>) {
    fun json() = JSONObject().put("id", id).put("name", name)
        .put("steps", JSONArray().apply { steps.forEach { put(it.json()) } })
    companion object {
        fun of(o: JSONObject) = Sequence(o.getLong("id"), o.getString("name"),
            o.getJSONArray("steps").let { a -> List(a.length()) { Step.of(a.getJSONObject(it)) } })
    }
}

/** What the ring should do: a single effect, a sequence, or react to music. */
data class Look(
    val kind: String,                 // "effect" | "sequence" | "music"
    val effect: Effect = Effect.SOLID,
    val hue: Float = 190f,
    val brightness: Int = 100,
    val speed: Int = 5,
    val sequenceId: Long = 0,
) {
    val color get() = Color.HSVToColor(floatArrayOf(hue, 1f, 1f))
    fun json() = JSONObject().put("k", kind).put("e", effect.name).put("h", hue.toDouble())
        .put("b", brightness).put("v", speed).put("q", sequenceId)
    companion object {
        fun of(o: JSONObject) = Look(o.getString("k"), Effect.valueOf(o.optString("e", "SOLID")),
            o.optDouble("h", 190.0).toFloat(), o.optInt("b", 100), o.optInt("v", 5), o.optLong("q", 0))
    }
}

class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("glint", Context.MODE_PRIVATE)

    // ---- sequences
    fun sequences(): List<Sequence> = runCatching {
        JSONArray(p.getString("sequences", "[]")).let { a -> List(a.length()) { Sequence.of(a.getJSONObject(it)) } }
    }.getOrDefault(emptyList())

    fun saveSequences(list: List<Sequence>) =
        p.edit().putString("sequences", JSONArray().apply { list.forEach { put(it.json()) } }.toString()).apply()

    fun sequence(id: Long) = sequences().firstOrNull { it.id == id }

    // ---- per-app profiles: package -> look
    fun profiles(): Map<String, Look> = runCatching {
        val o = JSONObject(p.getString("profiles", "{}")!!)
        o.keys().asSequence().associateWith { Look.of(o.getJSONObject(it)) }
    }.getOrDefault(emptyMap())

    fun saveProfiles(m: Map<String, Look>) =
        p.edit().putString("profiles", JSONObject().apply { m.forEach { (k, v) -> put(k, v.json()) } }.toString()).apply()

    // ---- automation switches
    var automation: Boolean
        get() = p.getBoolean("automation", false)
        set(v) = p.edit().putBoolean("automation", v).apply()
    var musicAuto: Boolean
        get() = p.getBoolean("musicAuto", true)
        set(v) = p.edit().putBoolean("musicAuto", v).apply()

    var hideSystemLight: Boolean
        get() = p.getBoolean("hideSystemLight", true)
        set(v) = p.edit().putBoolean("hideSystemLight", v).apply()

    // ---- what the user set on the main screen (restored when leaving a profiled app)
    var power: Boolean
        get() = p.getBoolean("power", false)
        set(v) = p.edit().putBoolean("power", v).apply()
    var main: Look
        get() = runCatching { Look.of(JSONObject(p.getString("main", null)!!)) }.getOrDefault(Look("effect"))
        set(v) = p.edit().putString("main", v.json().toString()).apply()
}
