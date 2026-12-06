package com.genshin.ambient

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

enum class TimeSlot(val label: String) {
    MORNING("朝"),
    DAY("昼"),
    EVENING("夕方"),
    NIGHT("夜"),
    SLEEP("停止時間")
}

enum class WeatherType(val label: String) {
    SUNNY("晴れ"),
    CLOUDY("曇り"),
    RAIN("雨"),
    SNOW("雪")
}

data class TrackItem(
    val uri: String,
    val title: String,
    val timeSlots: Set<TimeSlot> = emptySet(),
    val weathers: Set<WeatherType> = emptySet()
)

data class ScheduleConfig(
    val morningMin: Int = 6 * 60,
    val dayMin: Int = 10 * 60,
    val eveningMin: Int = 16 * 60,
    val nightMin: Int = 19 * 60,
    val stopMin: Int = 23 * 60,
    val autoStopEnabled: Boolean = true,
    val rainAutoOnWeather: Boolean = true,
    val btKeepAlive: Boolean = true
)

fun formatMinutes(totalMin: Int): String {
    val h = (totalMin / 60) % 24
    val m = totalMin % 60
    return "%02d:%02d".format(h, m)
}

fun getCurrentTimeSlot(config: ScheduleConfig): TimeSlot {
    val cal = Calendar.getInstance()
    val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)

    val boundaries = mutableListOf(
        config.morningMin to TimeSlot.MORNING,
        config.dayMin to TimeSlot.DAY,
        config.eveningMin to TimeSlot.EVENING,
        config.nightMin to TimeSlot.NIGHT
    )
    if (config.autoStopEnabled) {
        boundaries.add(config.stopMin to TimeSlot.SLEEP)
    }
    boundaries.sortBy { it.first }

    val active = boundaries.lastOrNull { it.first <= nowMin } ?: boundaries.last()
    return active.second
}

object AppStorage {
    private const val PREF_NAME = "genshin_ambient_prefs"
    private const val KEY_TRACKS = "tracks_json"
    private const val KEY_CONFIG = "config_json"

    fun loadTracks(context: Context): List<TrackItem> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_TRACKS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val tArr = obj.optJSONArray("timeSlots") ?: JSONArray()
                val wArr = obj.optJSONArray("weathers") ?: JSONArray()
                val slots = (0 until tArr.length()).mapNotNull {
                    runCatching { TimeSlot.valueOf(tArr.getString(it)) }.getOrNull()
                }.toSet()
                val weathers = (0 until wArr.length()).mapNotNull {
                    runCatching { WeatherType.valueOf(wArr.getString(it)) }.getOrNull()
                }.toSet()
                TrackItem(
                    uri = obj.getString("uri"),
                    title = obj.getString("title"),
                    timeSlots = slots,
                    weathers = weathers
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveTracks(context: Context, tracks: List<TrackItem>) {
        val arr = JSONArray()
        tracks.forEach { t ->
            val obj = JSONObject()
            obj.put("uri", t.uri)
            obj.put("title", t.title)
            obj.put("timeSlots", JSONArray(t.timeSlots.map { it.name }))
            obj.put("weathers", JSONArray(t.weathers.map { it.name }))
            arr.put(obj)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_TRACKS, arr.toString()).apply()
    }

    fun loadConfig(context: Context): ScheduleConfig {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CONFIG, null) ?: return ScheduleConfig()
        return try {
            val o = JSONObject(raw)
            ScheduleConfig(
                morningMin = o.optInt("morningMin", 6 * 60),
                dayMin = o.optInt("dayMin", 10 * 60),
                eveningMin = o.optInt("eveningMin", 16 * 60),
                nightMin = o.optInt("nightMin", 19 * 60),
                stopMin = o.optInt("stopMin", 23 * 60),
                autoStopEnabled = o.optBoolean("autoStopEnabled", true),
                rainAutoOnWeather = o.optBoolean("rainAutoOnWeather", true),
                btKeepAlive = o.optBoolean("btKeepAlive", true)
            )
        } catch (_: Exception) {
            ScheduleConfig()
        }
    }

    fun saveConfig(context: Context, config: ScheduleConfig) {
        val o = JSONObject().apply {
            put("morningMin", config.morningMin)
            put("dayMin", config.dayMin)
            put("eveningMin", config.eveningMin)
            put("nightMin", config.nightMin)
            put("stopMin", config.stopMin)
            put("autoStopEnabled", config.autoStopEnabled)
            put("rainAutoOnWeather", config.rainAutoOnWeather)
            put("btKeepAlive", config.btKeepAlive)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_CONFIG, o.toString()).apply()
    }
}

object WeatherFetcher {
    // 札幌の緯度経度（Open-Meteo API・キー不要）
    private const val API_URL =
        "https://api.open-meteo.com/v1/forecast?latitude=43.0618&longitude=141.3545&current_weather=true"

    suspend fun fetchSapporoWeather(): WeatherType = withContext(Dispatchers.IO) {
        try {
            val conn = URL(API_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val code = JSONObject(text).getJSONObject("current_weather").getInt("weathercode")
            when (code) {
                0, 1 -> WeatherType.SUNNY
                2, 3, 45, 48 -> WeatherType.CLOUDY
                in 51..67, in 80..82, in 95..99 -> WeatherType.RAIN
                in 71..77, 85, 86 -> WeatherType.SNOW
                else -> WeatherType.CLOUDY
            }
        } catch (_: Exception) {
            WeatherType.CLOUDY
        }
    }
}
