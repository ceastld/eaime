package cc.alinko.eaime

import android.app.KeyguardManager
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings

internal class Capture(private val ime: Keyboard, private val changed: () -> Unit) :
    ClipboardManager.OnPrimaryClipChangedListener, SharedPreferences.OnSharedPreferenceChangeListener {
    private val prefs = ime.getSharedPreferences("keyboard", Context.MODE_PRIVATE)
    private val system = ime.getSystemService(ClipboardManager::class.java)
    private val lock = ime.getSystemService(KeyguardManager::class.java)
    private val history = mutableListOf<String>()
    val rows: List<String> get() = history
    val enabled get() = prefs.getBoolean("listen", false)
    val locked get() = lock.isDeviceLocked || lock.isKeyguardLocked
    var privateEditor = false

    fun start() {
        prefs.registerOnSharedPreferenceChangeListener(this)
        if (enabled) system.addPrimaryClipChangedListener(this)
    }
    fun stop() {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        system.removePrimaryClipChangedListener(this)
        history.clear()
    }
    fun clear() { history.clear(); changed() }

    override fun onSharedPreferenceChanged(p: SharedPreferences, key: String?) {
        if (key != "listen") return
        if (enabled) system.addPrimaryClipChangedListener(this)
        else { system.removePrimaryClipChangedListener(this); clear() }
    }

    override fun onPrimaryClipChanged() {
        if (!enabled || privateEditor || locked) return
        val active = Settings.Secure.getString(ime.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        if (active == null || ComponentName.unflattenFromString(active) != ComponentName(ime, Keyboard::class.java)) return
        val clip = try { system.primaryClip } catch (_: SecurityException) { null } ?: return
        if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
        if (clip.itemCount == 0) return
        val text = clip.getItemAt(0).text ?: return
        if (text.length !in 1..16384 || text.isBlank()) return
        val value = text.toString()
        // Only a display history. Do not produce sync events from this coalesced list.
        if (history.firstOrNull() == value) return
        history.remove(value)
        history.add(0, value)
        if (history.size > 20) history.removeAt(history.lastIndex)
        changed()
    }
}
