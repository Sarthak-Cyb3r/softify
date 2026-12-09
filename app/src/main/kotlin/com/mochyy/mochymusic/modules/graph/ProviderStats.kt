// how often each provider in a slot was asked and how often it had an answer, so a stack can be sorted by what actually works on this phone

package com.mochyy.mochymusic.modules.graph

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

object ProviderStats {

    private class Count(var asked: Int, var answered: Int)

    private val counts = ConcurrentHashMap<String, Count>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null
    private var prefs: android.content.SharedPreferences? = null
    @Volatile
    private var since = 0L

    // read once at start; counts older than a month are dropped so a provider that got better isn't held back by its past
    fun load(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PrefsName, Context.MODE_PRIVATE)
        prefs = p
        since = p.getLong(SinceKey, 0L)
        if (since == 0L || System.currentTimeMillis() - since > MonthMs) {
            since = System.currentTimeMillis()
            p.edit { clear().putLong(SinceKey, since) }
            return
        }
        runCatching {
            val json = JSONObject(p.getString(CountsKey, "{}") ?: "{}")
            json.keys().forEach { key ->
                val pair = json.optJSONArray(key) ?: return@forEach
                counts[key] = Count(pair.optInt(0), pair.optInt(1))
            }
        }
    }

    fun record(slot: Slot, id: String, answered: Boolean) {
        val count = counts.getOrPut(keyOf(slot, id)) { Count(0, 0) }
        synchronized(count) {
            count.asked++
            if (answered) count.answered++
        }
        scheduleSave()
    }

    /** the share of asks it answered, null until it's been asked a few times */
    fun rate(slot: Slot, id: String): Float? {
        val count = counts[keyOf(slot, id)] ?: return null
        return synchronized(count) { if (count.asked < MinAsks) null else count.answered.toFloat() / count.asked }
    }

    private fun keyOf(slot: Slot, id: String) = "${slot.wire}|$id"

    // one write a few seconds after the last ask, so a burst of songs costs one save
    private fun scheduleSave() {
        val p = prefs ?: return
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(SaveDelayMs)
            val json = JSONObject()
            counts.forEach { (key, count) -> synchronized(count) { json.put(key, org.json.JSONArray(listOf(count.asked, count.answered))) } }
            p.edit { putString(CountsKey, json.toString()) }
        }
    }

    private const val PrefsName = "provider_stats"
    private const val CountsKey = "counts"
    private const val SinceKey = "since"
    private const val MinAsks = 5
    private const val SaveDelayMs = 5_000L
    private const val MonthMs = 30L * 24 * 60 * 60 * 1000
}
