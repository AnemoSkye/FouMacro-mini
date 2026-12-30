package com.foumacro.mini.vk

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

data class PairConfig(
    val url: String,
    val localUrl: String = "",
    val activeUrl: String = url,
    val token: String = "",
    val pc: String = "FouMacro PC",
    val deviceId: String = "",
)

data class ParsedPairUri(
    val url: String,
    val localUrl: String = "",
    val code: String,
)

data class SettingsPayload(
    val values: Map<String, Any?> = emptyMap(),
    val presets: List<String> = listOf("Idle", "Fishing", "Eden"),
    val activePreset: String = "Idle",
) {
    fun getBool(key: String): Boolean = when (val v = values[key]) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        is String -> v.equals("true", ignoreCase = true) || v == "1"
        else -> false
    }

    fun getString(key: String, fallback: String): String =
        (values[key] as? String)?.takeIf { it.isNotEmpty() } ?: fallback
}

class ApiException(message: String, val httpStatus: Int = 0) : Exception(message)

/**
 * Native Kotlin HTTP client for FouMacro desktop remote API (server.py).
 * Runs all network I/O on a background thread pool and delivers callbacks on the UI thread.
 */
object FouMacroApi {
    private const val PREFS_NAME = "foumacro_pair_v1"
    private const val KEY_PAIR = "pair_json"
    private const val TIMEOUT_MS = 8000

    private val executor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())

    // ------------------------------------------------------------------------ Persistence
    fun loadPair(context: Context): PairConfig? {
        return try {
            val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_PAIR, null) ?: return null
            val o = JSONObject(raw)
            val url = o.optString("url", "")
            val token = o.optString("token", "")
            if (url.isEmpty() || token.isEmpty()) return null
            PairConfig(
                url = url,
                localUrl = o.optString("localUrl", ""),
                activeUrl = o.optString("activeUrl", url),
                token = token,
                pc = o.optString("pc", "FouMacro PC"),
                deviceId = o.optString("deviceId", ""),
            )
        } catch (_: Exception) {
            null
        }
    }

    fun savePair(context: Context, pair: PairConfig) {
        val o = JSONObject().apply {
            put("url", pair.url)
            put("localUrl", pair.localUrl)
            put("activeUrl", pair.activeUrl)
            put("token", pair.token)
            put("pc", pair.pc)
            put("deviceId", pair.deviceId)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PAIR, o.toString())
            .apply()
    }

    fun clearPair(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_PAIR)
            .apply()
    }

    // ------------------------------------------------------------------------ URL Helpers
    fun normalizeBaseUrl(rawUrl: String?, fallbackPort: String = "8765"): String {
        var text = (rawUrl ?: "").trim().trimEnd('/')
        if (text.isEmpty()) return ""
        if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(text)) return text
        if (Regex("[a-z]", RegexOption.IGNORE_CASE).containsMatchIn(text) &&
            !Regex("^localhost(:\\d+)?$", RegexOption.IGNORE_CASE).matches(text)
        ) {
            return "https://$text"
        }
        if (!Regex(":\\d+$").containsMatchIn(text)) {
            text = "$text:${fallbackPort.trim().ifEmpty { "8765" }}"
        }
        return "http://$text"
    }

    fun isHttpsUrl(url: String?): Boolean =
        Regex("^https://", RegexOption.IGNORE_CASE).containsMatchIn(url ?: "")

    fun displayEndpoint(pair: PairConfig?): String = pair?.url ?: ""

    fun parsePairUri(raw: String?): ParsedPairUri? {
        val text = (raw ?: "").trim()
        if (!text.startsWith("foumacro://pair")) return null
        return try {
            val uri = Uri.parse(text)
            val code = (uri.getQueryParameter("code") ?: "").trim().uppercase(Locale.US)
            if (code.isEmpty()) return null
            val urlParam = uri.getQueryParameter("url")
            val localParam = uri.getQueryParameter("local")
            val hostParam = uri.getQueryParameter("host")
            val portParam = uri.getQueryParameter("port")
            when {
                !urlParam.isNullOrBlank() -> ParsedPairUri(
                    url = normalizeBaseUrl(urlParam),
                    localUrl = if (!localParam.isNullOrBlank()) normalizeBaseUrl(localParam) else "",
                    code = code,
                )
                !hostParam.isNullOrBlank() && !portParam.isNullOrBlank() -> ParsedPairUri(
                    url = normalizeBaseUrl("${hostParam.trim()}:${portParam.trim()}"),
                    localUrl = "",
                    code = code,
                )
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------------ HTTP Core
    private fun requestJson(
        fullUrl: String,
        method: String = "GET",
        token: String = "",
        body: JSONObject? = null,
    ): JSONObject {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                useCaches = false
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("ngrok-skip-browser-warning", "1")
                if (token.isNotEmpty()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
                if (body != null && method != "GET") {
                    doOutput = true
                    OutputStreamWriter(outputStream, Charsets.UTF_8).use { writer ->
                        writer.write(body.toString())
                        writer.flush()
                    }
                }
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
            val json = try {
                if (text.isNotBlank()) JSONObject(text) else JSONObject()
            } catch (_: Exception) {
                JSONObject()
            }
            if (code !in 200..299) {
                throw ApiException(json.optString("error", "HTTP $code"), code)
            }
            return json
        } catch (e: ApiException) {
            throw e
        } catch (e: java.net.SocketTimeoutException) {
            throw ApiException("Connection timed out. Check your internet or that FouMacro is running.", 0)
        } catch (e: Exception) {
            throw ApiException(e.message ?: "Network error", 0)
        } finally {
            conn?.disconnect()
        }
    }

    private fun requestWithFallback(
        pair: PairConfig,
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
    ): JSONObject {
        val primary = displayEndpoint(pair)
        val fallback = pair.localUrl.takeIf { it.isNotEmpty() && it != primary }
        return try {
            requestJson("$primary$path", method, pair.token, body)
        } catch (e: ApiException) {
            if (fallback != null && (e.httpStatus == 0 || e.httpStatus >= 502)) {
                requestJson("$fallback$path", method, pair.token, body)
            } else {
                throw e
            }
        }
    }

    private fun <T> runAsync(work: () -> T, onResult: (Result<T>) -> Unit) {
        executor.execute {
            val res = try {
                Result.success(work())
            } catch (e: Exception) {
                Result.failure(e)
            }
            mainHandler.post { onResult(res) }
        }
    }

    // ------------------------------------------------------------------------ Public Endpoints
    fun pairWithPc(
        url: String,
        localUrl: String = "",
        code: String,
        deviceName: String = "FouMacro mini VK",
        onResult: (Result<PairConfig>) -> Unit,
    ) {
        runAsync({
            val cleanCode = code.trim().uppercase(Locale.US)
            val primary = normalizeBaseUrl(url)
            val backup = if (localUrl.isNotBlank()) normalizeBaseUrl(localUrl) else ""
            if (primary.isEmpty() || cleanCode.isEmpty()) {
                throw ApiException("Enter your server URL (or PC IP) and pairing code.")
            }
            val payload = JSONObject().apply {
                put("code", cleanCode)
                put("name", deviceName)
            }
            var usedUrl = primary
            val data = try {
                requestJson("$primary/pair", "POST", "", payload)
            } catch (e: ApiException) {
                if (backup.isNotEmpty() && backup != primary && (e.httpStatus == 0 || e.httpStatus >= 502)) {
                    usedUrl = backup
                    requestJson("$backup/pair", "POST", "", payload)
                } else {
                    throw e
                }
            }
            val token = data.optString("token", "")
            if (token.isEmpty()) throw ApiException("Server returned an empty token.")
            PairConfig(
                url = primary,
                localUrl = if (backup != primary) backup else "",
                activeUrl = usedUrl,
                token = token,
                pc = data.optString("pc", "FouMacro PC"),
                deviceId = data.optString("device_id", ""),
            )
        }, onResult)
    }

    fun fetchStatus(pair: PairConfig, onResult: (Result<MacroStatus>) -> Unit) {
        runAsync({ parseStatus(requestWithFallback(pair, "/status")) }, onResult)
    }

    fun fetchSettings(pair: PairConfig, onResult: (Result<SettingsPayload>) -> Unit) {
        runAsync({ parseSettings(requestWithFallback(pair, "/settings")) }, onResult)
    }

    fun updateSettings(pair: PairConfig, updates: Map<String, Any?>, onResult: (Result<SettingsPayload>) -> Unit) {
        runAsync({
            val u = JSONObject()
            updates.forEach { (k, v) -> u.put(k, v) }
            val body = JSONObject().put("updates", u)
            parseSettings(requestWithFallback(pair, "/settings", "POST", body))
        }, onResult)
    }

    fun applyPreset(pair: PairConfig, preset: String, onResult: (Result<SettingsPayload>) -> Unit) {
        runAsync({
            val body = JSONObject().put("preset", preset)
            parseSettings(requestWithFallback(pair, "/settings", "POST", body))
        }, onResult)
    }

    fun sendAction(pair: PairConfig, action: String, onResult: (Result<Unit>) -> Unit) {
        runAsync({
            val body = JSONObject().put("action", action)
            requestWithFallback(pair, "/action", "POST", body)
            Unit
        }, onResult)
    }

    fun unpairFromPc(pair: PairConfig, onResult: (Result<Unit>) -> Unit) {
        runAsync({
            requestWithFallback(pair, "/unpair", "POST", JSONObject())
            Unit
        }, onResult)
    }

    // ------------------------------------------------------------------------ JSON Parsers
    private fun parseColorSafe(hex: String?, fallback: Int): Int {
        if (hex.isNullOrBlank()) return fallback
        return try {
            Color.parseColor(hex)
        } catch (_: Exception) {
            fallback
        }
    }

    private fun parseStatus(o: JSONObject): MacroStatus {
        val repObj = o.optJSONObject("report") ?: JSONObject()
        val itemsBreakdown = LinkedHashMap<String, Int>()
        repObj.optJSONObject("items_breakdown")?.let { ib ->
            val it = ib.keys()
            while (it.hasNext()) {
                val k = it.next()
                itemsBreakdown[k] = ib.optInt(k, 0)
            }
        }
        val merchants = LinkedHashMap<String, Int>()
        repObj.optJSONObject("merchants")?.let { m ->
            val it = m.keys()
            while (it.hasNext()) {
                val k = it.next()
                merchants[k] = m.optInt(k, 0)
            }
        }
        val biomeS = LinkedHashMap<String, Long>()
        repObj.optJSONObject("biome_s")?.let { bs ->
            val it = bs.keys()
            while (it.hasNext()) {
                val k = it.next()
                biomeS[k] = bs.optDouble(k, 0.0).toLong()
            }
        }
        val timeline = ArrayList<TimelineSegment>()
        repObj.optJSONArray("timeline")?.let { arr ->
            for (i in 0 until arr.length()) {
                val seg = arr.optJSONObject(i) ?: continue
                timeline.add(
                    TimelineSegment(
                        from = seg.optDouble("from", 0.0).toLong(),
                        to = seg.optDouble("to", 0.0).toLong(),
                        biome = seg.optString("biome", "NORMAL"),
                        pretty = seg.optString("pretty", "Normal"),
                        color = parseColorSafe(seg.optString("color"), Color.parseColor("#B4BAC2")),
                    ),
                )
            }
        }
        val bestObj = repObj.optJSONObject("best_aura")
        val bestAura = if (bestObj != null && bestObj.optString("name").isNotEmpty()) {
            BestAura(bestObj.optString("name"), bestObj.optLong("odds", 0L))
        } else null

        val report = ReportData(
            workingS = repObj.optDouble("working_s", 0.0).toLong(),
            uptime = repObj.optDouble("uptime", 0.0).toFloat(),
            fish = repObj.optInt("fish", 0),
            fishPerHour = repObj.optDouble("fish_per_hour", 0.0).toFloat(),
            biomesStarted = repObj.optInt("biomes_started", 0),
            itemsUsed = repObj.optInt("items_used", 0),
            itemsBreakdown = itemsBreakdown,
            merchants = merchants,
            bestAura = bestAura,
            rolls = repObj.optInt("rolls", 0),
            rareRolls = repObj.optInt("rare_rolls", 0),
            reconnects = repObj.optInt("reconnects", 0),
            lost = repObj.optInt("lost", 0),
            biomeS = biomeS,
            timeline = timeline,
        )

        val history = ArrayList<WeatherHistoryItem>()
        o.optJSONArray("weather_history")?.let { arr ->
            for (i in 0 until arr.length()) {
                val h = arr.optJSONObject(i) ?: continue
                history.add(
                    WeatherHistoryItem(
                        at = h.optDouble("at", 0.0).toLong(),
                        biome = h.optString("biome", "NORMAL"),
                        pretty = h.optString("pretty", "Normal"),
                        color = parseColorSafe(h.optString("color"), Color.parseColor("#3B9EFF")),
                    ),
                )
            }
        }

        val solarDeg = if (o.has("game_solar_deg") && !o.isNull("game_solar_deg")) {
            o.optDouble("game_solar_deg", Double.NaN).toFloat()
        } else Float.NaN

        return MacroStatus(
            pc = o.optString("pc", "FouMacro PC"),
            state = o.optString("state", "idle"),
            stateLabel = o.optString("state_label", "Offline"),
            active = o.optBoolean("active", false),
            biome = o.optString("biome", ""),
            biomeElapsedS = o.optDouble("biome_elapsed_s", 0.0).toLong(),
            biomeRemainingS = o.optDouble("biome_remaining_s", 0.0).toLong(),
            gameTime = o.optString("game_time", "Daytime"),
            gameClock = o.optString("game_clock", ""),
            solarDeg = solarDeg,
            solarPm = o.optBoolean("game_solar_pm", false),
            aura = o.optString("aura", ""),
            inMenu = o.optBoolean("in_menu", false),
            runningS = o.optDouble("running_s", 0.0).toLong(),
            report = report,
            weatherHistory = history,
        )
    }

    private fun parseSettings(o: JSONObject): SettingsPayload {
        val values = LinkedHashMap<String, Any?>()
        o.optJSONObject("values")?.let { vObj ->
            val it = vObj.keys()
            while (it.hasNext()) {
                val k = it.next()
                values[k] = if (vObj.isNull(k)) null else vObj.get(k)
            }
        }
        val presets = ArrayList<String>()
        val pArr: JSONArray? = o.optJSONArray("presets")
        if (pArr != null && pArr.length() > 0) {
            for (i in 0 until pArr.length()) {
                presets.add(pArr.optString(i))
            }
        } else {
            presets.addAll(listOf("Idle", "Fishing", "Eden"))
        }
        return SettingsPayload(
            values = values,
            presets = presets,
            activePreset = o.optString("active_preset", ""),
        )
    }
}
