package cc.alinko.eaime

import android.content.Context
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

internal data class Word(val text: String, val remaining: String, val pinned: Boolean)
internal data class Composition(
    val choices: List<Word> = emptyList(),
    val backspace: String? = null,
    val finalized: String = "",
    val full: Boolean = false
)

internal object Native {
    init { System.loadLibrary("eaime_android") }
    @JvmStatic external fun checkUpdate(metadata: String, version: String): String?
    @JvmStatic private external fun lookup(input: String, pinned: String): String?
    fun compose(input: String, pin: String = ""): Composition {
        if (input.isEmpty()) return Composition()
        return lookup(input, pin)?.let { json.fromJson(it, Composition::class.java) }
            ?: Composition(backspace = "", finalized = input)
    }
    @JvmStatic external fun project(snapshot: String, group: String): String?
    @JvmStatic external fun plan(base: String, additions: String): String?
}

// Signed-out library only. Never infer consent to upload the demo or imports from sign-in.
internal class Library(context: Context) {
    private companion object { val writes = Any() }
    private val prefs = context.getSharedPreferences("favorites", Context.MODE_PRIVATE)
    private val empty = """{"version":0,"roots":[],"entries":{}}"""
    val count get() = JSONObject(prefs.getString("local", "{}")!!).length()
    val hasSource get() = prefs.contains("source")

    fun replace(source: String): Boolean = synchronized(writes) {
        if (Native.project(source, "") == null) return false
        val payload = JSONObject(source)
        if (payload.getJSONObject("entries").length() + count > 10_000) return false
        prefs.edit().putString("source", payload.toString()).commit()
    }

    fun clearSource() = prefs.edit().remove("source").apply()
    fun clearLocal() = prefs.edit().remove("local").apply()

    // Never include imported snapshots or demo fixtures in a user-requested migration.
    fun localAdditions(): List<Addition> {
        val local = JSONObject(prefs.getString("local", "{}")!!)
        return local.keys().asSequence().map { key ->
            val r = local.getJSONObject(key).getJSONObject("record")
            Addition(r.getString("bodyText"), r.getString("id"), r.getString("createTime"))
        }.toList()
    }

    fun project(group: String): JSONObject {
        val snapshot = JSONObject(prefs.getString("source", empty)!!)
        val entries = snapshot.getJSONObject("entries")
        val local = JSONObject(prefs.getString("local", "{}")!!)
        for (key in local.keys()) {
            if (!entries.has(key)) entries.put(key, local.get(key))
        }
        return JSONObject(checkNotNull(Native.project(snapshot.toString(), group)))
    }

    fun save(text: String): Boolean = synchronized(writes) {
        val local = JSONObject(prefs.getString("local", "{}")!!)
        val source = JSONObject(prefs.getString("source", empty)!!).getJSONObject("entries")
        if (local.length() + source.length() >= 10_000) return false
        val id = UUID.randomUUID().toString().replace("-", "")
        val now = Instant.now().toString()
        val record = JSONObject().put("id", id).put("kind", "TextClipItem").put("isFolder", false)
            .put("bodyText", text).put("name", text.trim().lineSequence().first().take(40))
            .put("createTime", now).put("updateTime", now)
        local.put("favor/$id", JSONObject().put("format", 1).put("record", record))
        val encoded = local.toString()
        if (encoded.toByteArray().size > 1024 * 1024) return false
        prefs.edit().putString("local", encoded).commit()
    }
}
