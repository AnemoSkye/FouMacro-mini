package com.foumacro.mini.vk

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

data class BiomeItem(val key: String, val label: String, val color: Int)
data class BiomeGroup(val title: String, val items: List<BiomeItem>)
data class TimeModeOption(val key: String, val label: String, val elevation: Float)
data class CloudStyleOption(val key: String, val label: String)

data class BestAura(val name: String, val odds: Long)
data class TimelineSegment(val from: Long, val to: Long, val biome: String, val pretty: String, val color: Int)
data class WeatherHistoryItem(val at: Long, val biome: String, val pretty: String, val color: Int)

data class ReportData(
    val workingS: Long = 0,
    val uptime: Float = 0f,
    val fish: Int = 0,
    val fishPerHour: Float = 0f,
    val biomesStarted: Int = 0,
    val itemsUsed: Int = 0,
    val itemsBreakdown: Map<String, Int> = emptyMap(),
    val merchants: Map<String, Int> = emptyMap(),
    val bestAura: BestAura? = null,
    val rolls: Int = 0,
    val rareRolls: Int = 0,
    val reconnects: Int = 0,
    val lost: Int = 0,
    val biomeS: Map<String, Long> = emptyMap(),
    val timeline: List<TimelineSegment> = emptyList(),
)

data class MacroStatus(
    val pc: String = "Anemo Desktop",
    val state: String = "running", // idle | running | paused | stopping | terminated
    val stateLabel: String = "Running",
    val active: Boolean = true,
    val biome: String = "NORMAL",
    val biomeElapsedS: Long = 0,
    val biomeRemainingS: Long = 0,
    val gameTime: String = "Daytime",
    val gameClock: String = "07:04",
    val solarDeg: Float = Float.NaN,
    val solarPm: Boolean = false,
    val aura: String = "Aquatic",
    val inMenu: Boolean = false,
    val runningS: Long = 0,
    val report: ReportData = ReportData(),
    val weatherHistory: List<WeatherHistoryItem> = emptyList(),
)

data class PreviewState(
    val enabled: Boolean = false,
    val biome: String = "NORMAL",
    val timeMode: String = "Daytime",
    val cloudStyle: String = "CIRRUS",
    val autoCycle: Boolean = false,
)

data class LockScreenContext(
    val status: MacroStatus,
    val effectiveBiome: String,
    val effectiveGameTime: String,
    val isTerminated: Boolean,
    val stateLabel: String,
    val nowMs: Long,
)

data class TopSlotOption(val key: String, val label: String, val desc: String)
data class ClockModeOption(val key: String, val label: String, val desc: String, val icon: String)
data class ClockSizeOption(val key: String, val label: String, val heightDp: Float, val fontSizeSp: Float)
data class WidgetDef(
    val id: String,
    val size: Int, // 1 = circle, 2 = pill, 4 = wide
    val kind: String,
    val title: String,
    val category: String,
    val icon: String,
)

data class ClockDisplay(val text: String, val isDash: Boolean, val label: String)
data class LockScreenConfig(
    val topSlot: String = "status_biome",
    val clockMode: String = "runtime",
    val clockSize: String = "standard",
    val clockHeightDp: Float = 224f,
    val widgets: List<String> = listOf("session_rect", "biomes_circle"),
)

data class WidgetRow(val items: List<WidgetDef>, val used: Int)
data class SummaryCell(val label: String, val value: String, val sub: String)
data class RecentBiomeSlot(val label: String, val biome: String, val gameTime: String)

sealed class WidgetData {
    data class Simple(val value: String, val subtitle: String, val accentColor: Int? = null) : WidgetData()
    data class Timeline(val title: String, val segments: List<TimelineSegment>, val biomes: List<Pair<String, Long>>) : WidgetData()
    data class Recent(val items: List<RecentBiomeSlot>) : WidgetData()
    data class Summary(val cells: List<SummaryCell>) : WidgetData()
}

object LockScreenModel {
    private const val PREFS_NAME = "foumacro_lockscreen_v1"
    private const val KEY_CONFIG = "config_json"
    const val MAX_WIDGET_UNITS = 8

    val DEFAULT_CONFIG = LockScreenConfig()

    val BIOME_GROUPS = listOf(
        BiomeGroup(
            "Stock iOS 27",
            listOf(
                BiomeItem("NORMAL", "Normal", Color.parseColor("#3B9EFF")),
                BiomeItem("WINDY", "Windy", Color.parseColor("#9ED9FF")),
                BiomeItem("RAINY", "Rainy", Color.parseColor("#4A7BD0")),
                BiomeItem("SNOWY", "Snowy", Color.parseColor("#DCEBFF")),
                BiomeItem("SAND STORM", "Sand Storm", Color.parseColor("#E0A85A")),
            ),
        ),
        BiomeGroup(
            "Custom Shaders",
            listOf(
                BiomeItem("AURORA", "Aurora", Color.parseColor("#2CFF9B")),
                BiomeItem("HELL", "Hell", Color.parseColor("#FF5500")),
                BiomeItem("STARFALL", "Starfall", Color.parseColor("#1D4799")),
                BiomeItem("CORRUPTION", "Corruption", Color.parseColor("#8E44AD")),
                BiomeItem("NULL", "Null", Color.parseColor("#B4BAC2")),
                BiomeItem("HEAVEN", "Heaven", Color.parseColor("#FFE89A")),
                BiomeItem("GLITCHED", "Glitched", Color.parseColor("#3BE37A")),
                BiomeItem("LOST FOREST", "Lost Forest", Color.parseColor("#2E8B57")),
                BiomeItem("DREAMSPACE", "Dreamspace", Color.parseColor("#F472B6")),
                BiomeItem("CYBERSPACE", "Cyberspace", Color.parseColor("#2FD3FF")),
                BiomeItem("THE RADIANT FOREST", "Radiant Forest", Color.parseColor("#FFF1A8")),
                BiomeItem("SINGULARITY", "Singularity", Color.parseColor("#FF7A1A")),
            ),
        ),
        BiomeGroup(
            "Gradient Placeholders",
            listOf(
                BiomeItem("GRAVEYARD", "Graveyard", Color.parseColor("#5E6B5A")),
                BiomeItem("PUMPKIN MOON", "Pumpkin Moon", Color.parseColor("#FF7A1A")),
                BiomeItem("BLOOD RAIN", "Blood Rain", Color.parseColor("#8B0A1A")),
                BiomeItem("うっせぇわ", "Ado: うっせぇわ", Color.parseColor("#FF2336")),
                BiomeItem("唱", "Ado: 唱", Color.parseColor("#FFB226")),
                BiomeItem("踊", "Ado: 踊", Color.parseColor("#2DD5FF")),
                BiomeItem("ビバリウム", "Ado: ビバリウム", Color.parseColor("#99D2EB")),
                BiomeItem("モンストロ", "Ado: モンストロ", Color.parseColor("#D742FF")),
            ),
        ),
    )

    val ALL_BIOMES: List<BiomeItem> = BIOME_GROUPS.flatMap { it.items }

    val TIME_MODES = listOf(
        TimeModeOption("Daytime", "Day", 56f),
        TimeModeOption("Sunrise", "Sunrise", 3f),
        TimeModeOption("Sunset", "Sunset", 178f),
        TimeModeOption("Nighttime", "Night", 232f),
    )

    val CLOUD_STYLES = listOf(
        CloudStyleOption("CIRRUS", "Cirrus"),
        CloudStyleOption("CUMULUS", "Cumulus"),
        CloudStyleOption("ALTOSTRATUS", "Altostratus"),
        CloudStyleOption("CLEAR", "Clear"),
    )

    val TOP_SLOT_OPTIONS = listOf(
        TopSlotOption("status_biome", "Status & Biome", "Running • Normal Biome"),
        TopSlotOption("best_roll", "Best Roll", "Best aura pulled this session"),
        TopSlotOption("session_duration", "Session Duration", "How long this session has run"),
        TopSlotOption("equipped_aura", "Equipped Aura", "Current aura on your avatar"),
        TopSlotOption("sols_time", "Sol's RNG Time", "In-game clock & day/night"),
        TopSlotOption("fish_caught", "Fish Caught", "Total catches & hourly rate"),
        TopSlotOption("biomes_seen", "Biomes Seen", "Total biomes started"),
        TopSlotOption("merchants_items", "Merchants & Items", "Items used and merchants seen"),
        TopSlotOption("rolls_session", "Session Rolls", "Total & rare rolls counted"),
    )

    val CLOCK_MODE_OPTIONS = listOf(
        ClockModeOption("runtime", "Macro Runtime", "Elapsed session HH:MM", "timer"),
        ClockModeOption("sols", "Sol's RNG Clock", "In-game day/night time", "schedule"),
        ClockModeOption("world", "Real World Clock", "Your phone local time", "access-time"),
        ClockModeOption("rolls", "Session Rolls", "Rolls counted this session", "casino"),
        ClockModeOption("fish", "Fish Caught", "Total fish this session", "phishing"),
        ClockModeOption("biome", "Biome Timer", "Active biome elapsed / left", "cloud"),
    )

    val CLOCK_SIZE_OPTIONS = listOf(
        ClockSizeOption("compact", "Compact", 150f, 166f),
        ClockSizeOption("standard", "Standard", 224f, 210f),
        ClockSizeOption("tall", "Tall", 306f, 252f),
    )

    val WIDGET_CATALOG = listOf(
        // Circular (1 unit)
        WidgetDef("biomes_circle", 1, "circle", "Biomes Seen", "Report", "public"),
        WidgetDef("fish_circle", 1, "circle", "Fish Caught", "Report", "set-meal"),
        WidgetDef("items_circle", 1, "circle", "Items Used", "Report", "inventory-2"),
        WidgetDef("rolls_circle", 1, "circle", "Session Rolls", "Report", "casino"),
        WidgetDef("uptime_circle", 1, "circle", "Uptime %", "Report", "speed"),
        WidgetDef("merchants_circle", 1, "circle", "Merchants", "Report", "storefront"),
        WidgetDef("reconnects_circle", 1, "circle", "Reconnects", "System", "wifi"),
        // Pill / Rect (2 units)
        WidgetDef("session_rect", 2, "rect", "Session Duration", "Report", "timer"),
        WidgetDef("best_aura_rect", 2, "rect", "Best Aura", "Auras", "auto-awesome"),
        WidgetDef("aura_rect", 2, "rect", "Aura Equipped", "Auras", "stars"),
        WidgetDef("fish_rate_rect", 2, "rect", "Fish & Rate", "Report", "trending-up"),
        WidgetDef("items_rect", 2, "rect", "Items Breakdown", "Report", "build"),
        WidgetDef("merchants_rect", 2, "rect", "Merchants Seen", "Report", "shopping-bag"),
        WidgetDef("biome_timer_rect", 2, "rect", "Active Biome", "World", "wb-cloudy"),
        // Wide (4 units)
        WidgetDef("sky_timeline_wide", 4, "wide", "Sky Timeline", "Report", "timeline"),
        WidgetDef("recent_biomes_wide", 4, "wide", "Recent Biomes", "World", "history"),
        WidgetDef("report_summary_wide", 4, "wide", "Report Summary", "Report", "assessment"),
    )

    val WIDGET_MAP: Map<String, WidgetDef> = WIDGET_CATALOG.associateBy { it.id }

    fun prettyBiome(key: String?): String {
        val k = (key ?: "NORMAL").trim().uppercase(Locale.US)
        ALL_BIOMES.firstOrNull { it.key == k }?.let { return it.label }
        return k.lowercase(Locale.US)
            .split(' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { it.replaceFirstChar { ch -> ch.uppercaseChar() } }
    }

    private val SOLS_CLOCK_RE = Regex("\\b([0-2]?\\d)\\s*[:.;]\\s*([0-5]\\d)(?:\\s*(am|pm))?\\b", RegexOption.IGNORE_CASE)
    private val SOLS_OCR_O_RE = Regex("(?<![A-Za-z])[Oo](?=\\d|[:.;])|(?<=\\d[:.;])[Oo](?=\\d)|(?<=[:.;]\\d)[Oo](?![A-Za-z])")

    /** Parse Sol's RNG HUD clock string ('HH:MM', optional AM/PM, tolerating OCR O->0) to minutes 0..1439. */
    fun parseGameClockMinutes(raw: String?): Int? {
        val text = (raw ?: "").trim()
        if (text.isEmpty()) return null
        val norm = SOLS_OCR_O_RE.replace(text, "0")
        val m = SOLS_CLOCK_RE.find(norm) ?: return null
        var hh = m.groupValues[1].toIntOrNull() ?: return null
        val mm = m.groupValues[2].toIntOrNull() ?: return null
        val ampm = m.groupValues[3].lowercase(Locale.US)
        if (ampm == "pm" && hh < 12) hh += 12
        else if (ampm == "am" && hh == 12) hh = 0
        if (hh !in 0..23 || mm !in 0..59) return null
        return hh * 60 + mm
    }

    /** Wrap any solar angle cleanly into [-90, 270). */
    fun wrapSolarDeg(deg: Float): Float {
        if (!deg.isFinite()) return 56f
        var u = deg
        while (u >= 270f) u -= 360f
        while (u < -90f) u += 360f
        return u
    }

    /** Convert continuous fractional Sol's RNG minutes [0, 1440) to unwrapped solar angle [-90, 270). */
    fun unwrappedDegFromExactMinutes(mins: Double): Float {
        val m = ((mins % 1440.0) + 1440.0) % 1440.0
        return wrapSolarDeg(((m / 60.0 - 6.0) * 15.0).toFloat())
    }

    /** Convert minutes of day (0..1439) to unwrapped solar angle: 00:00->-90, 06:00->0, 12:00->90, 18:00->180. */
    fun unwrappedDegFromMinutes(mins: Int): Float =
        wrapSolarDeg((mins.coerceIn(0, 1439) / 60f) * 15f - 90f)

    fun parseGameClockToUnwrappedDeg(raw: String?): Float =
        parseGameClockMinutes(raw)?.let { unwrappedDegFromMinutes(it) } ?: Float.NaN

    fun phaseForUnwrappedDeg(deg: Float): String {
        val u = wrapSolarDeg(deg)
        val hours = (u + 90f) / 15f
        return when {
            hours >= 5.5f && hours < 7.0f -> "Sunrise"
            hours >= 7.0f && hours < 17.5f -> "Daytime"
            hours >= 17.5f && hours < 19.0f -> "Sunset"
            else -> "Nighttime"
        }
    }

    fun formatClockFromUnwrappedDeg(deg: Float): String {
        val u = wrapSolarDeg(deg)
        val totalMins = (((u + 90f) / 360f) * 1440f).roundToInt().mod(1440)
        return String.format(Locale.US, "%02d:%02d", totalMins / 60, totalMins % 60)
    }

    /** Current local real-world solar angle in [-90, 270) for immersive Welcome skies. */
    fun currentRealWorldSolarDeg(): Float {
        val cal = java.util.Calendar.getInstance()
        val hours = cal.get(java.util.Calendar.HOUR_OF_DAY) +
            cal.get(java.util.Calendar.MINUTE) / 60f +
            cal.get(java.util.Calendar.SECOND) / 3600f
        return wrapSolarDeg(hours * 15f - 90f)
    }

    fun elevationForTimeMode(key: String): Float {
        return TIME_MODES.firstOrNull { it.key.equals(key, ignoreCase = true) }?.elevation ?: 56f
    }

    fun rollWeightedCloudRegime(): String {
        val r = Math.random()
        return when {
            r < 0.45 -> "CIRRUS"
            r < 0.67 -> "CUMULUS"
            r < 0.87 -> "ALTOSTRATUS"
            else -> "CLEAR"
        }
    }

    fun demoStatus(): MacroStatus {
        val now = System.currentTimeMillis() / 1000L
        val start = now - 3600L
        return MacroStatus(
            pc = "Anemo Desktop",
            state = "running",
            stateLabel = "Running",
            active = true,
            biome = "NORMAL",
            biomeElapsedS = 424L,
            biomeRemainingS = 0L,
            gameTime = "Daytime",
            gameClock = "09:30",
            aura = "Aquatic",
            runningS = 8L * 3600L + 13L * 60L,
            report = ReportData(
                workingS = 29580L,
                uptime = 0.99f,
                fish = 239,
                fishPerHour = 239f,
                biomesStarted = 32,
                itemsUsed = 3,
                itemsBreakdown = linkedMapOf("Strange Controller" to 2, "Biome Randomizer" to 1),
                merchants = linkedMapOf("Mari" to 2),
                bestAura = BestAura("Lunar", 5_000_000L),
                rolls = 1428,
                rareRolls = 14,
                reconnects = 0,
                lost = 0,
                biomeS = linkedMapOf("Normal" to 2280L, "Sand Storm" to 660L, "Hell" to 660L),
                timeline = listOf(
                    TimelineSegment(start, start + 1200, "NORMAL", "Normal", Color.parseColor("#B4BAC2")),
                    TimelineSegment(start + 1200, start + 1860, "HELL", "Hell", Color.parseColor("#C83B2B")),
                    TimelineSegment(start + 1860, start + 2940, "NORMAL", "Normal", Color.parseColor("#B4BAC2")),
                    TimelineSegment(start + 2940, start + 3600, "SAND STORM", "Sand Storm", Color.parseColor("#E0A85A")),
                ),
            ),
            weatherHistory = listOf(
                WeatherHistoryItem(now - 120, "NORMAL", "Normal", Color.parseColor("#3B9EFF")),
                WeatherHistoryItem(now - 300, "WINDY", "Windy", Color.parseColor("#9ED9FF")),
                WeatherHistoryItem(now - 480, "RAINY", "Rainy", Color.parseColor("#4A7BD0")),
                WeatherHistoryItem(now - 900, "STARFALL", "Starfall", Color.parseColor("#1D4799")),
                WeatherHistoryItem(now - 1320, "HELL", "Hell", Color.parseColor("#FF5500")),
            ),
        )
    }

    fun formatOdds(odds: Long): String {
        if (odds <= 0L) return "—"
        return when {
            odds >= 1_000_000_000L -> {
                val v = odds / 1_000_000_000.0
                if (odds % 1_000_000_000L == 0L) String.format(Locale.US, "1 in %.0fB", v)
                else String.format(Locale.US, "1 in %.1fB", v)
            }
            odds >= 1_000_000L -> {
                val v = odds / 1_000_000.0
                if (odds % 1_000_000L == 0L) String.format(Locale.US, "1 in %.0fM", v)
                else String.format(Locale.US, "1 in %.1fM", v)
            }
            odds >= 1_000L -> {
                val v = odds / 1_000.0
                if (odds % 1_000L == 0L) String.format(Locale.US, "1 in %.0fK", v)
                else String.format(Locale.US, "1 in %.1fK", v)
            }
            else -> "1 in ${NumberFormat.getIntegerInstance(Locale.US).format(odds)}"
        }
    }

    fun formatCompactInt(value: Int): String {
        return when {
            value >= 1_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000.0).replace(".0M", "M")
            value >= 10_000 -> "${(value / 1_000.0).roundToInt()}K"
            value >= 1_000 -> String.format(Locale.US, "%.1fK", value / 1_000.0).replace(".0K", "K")
            else -> value.toString()
        }
    }

    fun formatHm(seconds: Long): String {
        val s = max(0L, seconds)
        val h = s / 3600L
        val m = (s % 3600L) / 60L
        return when {
            h > 0 -> String.format(Locale.US, "%02dh %02dm", h, m)
            m > 0 -> String.format(Locale.US, "%dm %02ds", m, s % 60L)
            else -> "${s}s"
        }
    }

    fun formatDuration(seconds: Long): String {
        val s = max(0L, seconds)
        val h = s / 3600L
        val m = (s % 3600L) / 60L
        val rem = s % 60L
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m ${rem}s"
            else -> "${rem}s"
        }
    }

    fun formatClockHHMM(seconds: Long): String {
        val s = max(0L, seconds)
        val h = s / 3600L
        val m = (s % 3600L) / 60L
        val rem = s % 60L
        return if (h >= 1) String.format(Locale.US, "%02d:%02d", h, m)
        else String.format(Locale.US, "%02d:%02d", m, rem)
    }

    fun formatWorldClock(nowMs: Long): String {
        return SimpleDateFormat("hh:mm", Locale.US).format(Date(nowMs))
    }

    fun formatShortTime(unixSeconds: Long): String {
        return SimpleDateFormat("h:mma", Locale.US).format(Date(unixSeconds * 1000L)).lowercase(Locale.US)
    }

    fun formatAgo(unixSeconds: Long): String {
        val diff = max(0L, System.currentTimeMillis() / 1000L - unixSeconds)
        return when {
            diff < 60 -> "${diff}s ago"
            diff < 3600 -> "${diff / 60}m ago"
            else -> {
                val h = diff / 3600
                val m = (diff % 3600) / 60
                if (m > 0) "${h}h ${m}m ago" else "${h}h ago"
            }
        }
    }

    fun evaluateTopSlot(slotKey: String, ctx: LockScreenContext): String {
        val rep = ctx.status.report
        val biomeDisplay = if (ctx.isTerminated) "" else prettyBiome(ctx.effectiveBiome)
        return when (slotKey) {
            "best_roll" -> {
                val best = rep.bestAura
                if (best != null) "Best • ${best.name} (${formatOdds(best.odds)})"
                else "Best • None this session"
            }
            "session_duration" -> if (ctx.isTerminated) "${ctx.stateLabel} • Session Ended"
            else "Session • ${formatHm(rep.workingS.takeIf { it > 0 } ?: ctx.status.runningS)}"
            "equipped_aura" -> "Aura • ${ctx.status.aura.ifEmpty { if (ctx.status.inMenu) "Main Menu" else "None" }}"
            "sols_time" -> "${ctx.status.gameClock.ifEmpty { "--:--" }} • ${ctx.effectiveGameTime}"
            "fish_caught" -> {
                val rate = rep.fishPerHour.roundToInt()
                if (rate > 0) "Fish • ${rep.fish} ($rate/hr)" else "Fish • ${rep.fish} caught"
            }
            "biomes_seen" -> "${rep.biomesStarted} Biomes • ${biomeDisplay.ifEmpty { ctx.stateLabel }}"
            "merchants_items" -> {
                val mTotal = rep.merchants.values.sum()
                "Items ${rep.itemsUsed} • Merchants $mTotal"
            }
            "rolls_session" -> {
                val rStr = NumberFormat.getIntegerInstance(Locale.US).format(rep.rolls)
                if (rep.rareRolls > 0) "$rStr Rolls • ${rep.rareRolls} Rare" else "$rStr Rolls"
            }
            else -> if (ctx.isTerminated) ctx.stateLabel else "${ctx.stateLabel}  •  $biomeDisplay Biome"
        }
    }

    fun evaluateClockDisplay(clockMode: String, ctx: LockScreenContext): ClockDisplay {
        val rep = ctx.status.report
        if (ctx.isTerminated && (clockMode == "runtime" || clockMode == "biome")) {
            return ClockDisplay("--", isDash = true, label = "Terminated")
        }
        return when (clockMode) {
            "sols" -> ClockDisplay(ctx.status.gameClock.ifEmpty { "--:--" }, ctx.status.gameClock.isEmpty(), "Sol's RNG Time")
            "world" -> ClockDisplay(formatWorldClock(ctx.nowMs), false, "Local Time")
            "rolls" -> ClockDisplay(formatCompactInt(rep.rolls), false, "Session Rolls")
            "fish" -> ClockDisplay(formatCompactInt(rep.fish), false, "Fish Caught")
            "biome" -> {
                val t = if (ctx.status.biomeRemainingS > 0) ctx.status.biomeRemainingS else ctx.status.biomeElapsedS
                ClockDisplay(formatClockHHMM(t), false, "Biome Timer")
            }
            else -> ClockDisplay(formatClockHHMM(ctx.status.runningS), false, "Macro Runtime")
        }
    }

    fun evaluateWidget(widgetId: String, ctx: LockScreenContext): WidgetData {
        val rep = ctx.status.report
        val runningS = rep.workingS.takeIf { it > 0 } ?: ctx.status.runningS
        val uptimePct = (rep.uptime * 100f).roundToInt()
        val mTotal = rep.merchants.values.sum()
        val fishRate = rep.fishPerHour.roundToInt()
        val best = rep.bestAura

        return when (widgetId) {
            "biomes_circle" -> WidgetData.Simple(formatCompactInt(rep.biomesStarted), "Biomes\nSeen")
            "fish_circle" -> WidgetData.Simple(formatCompactInt(rep.fish), "Fish\nCaught")
            "items_circle" -> WidgetData.Simple(formatCompactInt(rep.itemsUsed), "Items\nUsed")
            "rolls_circle" -> WidgetData.Simple(formatCompactInt(rep.rolls), "Session\nRolls")
            "uptime_circle" -> WidgetData.Simple("${uptimePct}%", "Macro\nUptime")
            "merchants_circle" -> WidgetData.Simple(formatCompactInt(mTotal), "Merchants\nSeen")
            "reconnects_circle" -> WidgetData.Simple(
                rep.reconnects.toString(),
                if (rep.reconnects == 0) "Clean\nRun" else "Reconnects",
            )
            "session_rect" -> WidgetData.Simple(
                if (ctx.isTerminated) "--" else formatHm(runningS),
                "This session duration",
            )
            "best_aura_rect" -> WidgetData.Simple(
                best?.name ?: "None yet",
                if (best != null) formatOdds(best.odds) else "Waiting for rare pull",
                accentColor = if (best != null) Color.parseColor("#FFE599") else null,
            )
            "aura_rect" -> WidgetData.Simple(
                ctx.status.aura.ifEmpty { if (ctx.status.inMenu) "Main Menu" else "None" },
                "Aura equipped",
            )
            "fish_rate_rect" -> WidgetData.Simple(
                "${rep.fish} fish",
                if (fishRate > 0) "$fishRate an hour" else "Keep fishing for rate",
            )
            "items_rect" -> {
                val summary = if (rep.itemsBreakdown.isEmpty()) "Controller · Randomizer"
                else rep.itemsBreakdown.keys.joinToString(", ") {
                    it.replace("Strange ", "").replace("Biome ", "")
                }
                WidgetData.Simple("${rep.itemsUsed} used", summary)
            }
            "merchants_rect" -> {
                val summary = if (rep.merchants.isEmpty()) "No merchants yet"
                else rep.merchants.entries.joinToString(", ") { "${it.key} ${it.value}x" }
                WidgetData.Simple("$mTotal seen", summary)
            }
            "biome_timer_rect" -> {
                val sub = if (ctx.status.biomeRemainingS > 0) "${formatDuration(ctx.status.biomeRemainingS)} left"
                else "On for ${formatDuration(ctx.status.biomeElapsedS)}"
                WidgetData.Simple(if (ctx.isTerminated) "Offline" else prettyBiome(ctx.effectiveBiome), sub)
            }
            "sky_timeline_wide" -> WidgetData.Timeline(
                "The sky over this time",
                rep.timeline,
                rep.biomeS.entries.take(3).map { it.key to it.value },
            )
            "recent_biomes_wide" -> {
                val items = ArrayList<RecentBiomeSlot>(5)
                items.add(RecentBiomeSlot("Now", ctx.effectiveBiome, ctx.effectiveGameTime))
                ctx.status.weatherHistory.take(4).forEach { h ->
                    items.add(RecentBiomeSlot(formatWorldClock(h.at * 1000L), h.biome, ctx.effectiveGameTime))
                }
                WidgetData.Recent(items)
            }
            "report_summary_wide" -> WidgetData.Summary(
                listOf(
                    SummaryCell("Working", formatHm(runningS), "${uptimePct}%"),
                    SummaryCell("Fish", formatCompactInt(rep.fish), if (fishRate > 0) "$fishRate/hr" else "—"),
                    SummaryCell("Biomes", formatCompactInt(rep.biomesStarted), "started"),
                    SummaryCell("Best", best?.name ?: "—", if (best != null) formatOdds(best.odds) else "none"),
                ),
            )
            else -> WidgetData.Simple("—", "")
        }
    }

    fun layoutWidgetRows(widgetIds: List<String>): List<WidgetRow> {
        val rows = ArrayList<WidgetRow>()
        var current = ArrayList<WidgetDef>()
        var used = 0
        for (id in widgetIds) {
            val def = WIDGET_MAP[id] ?: continue
            if (used + def.size > 4 && current.isNotEmpty()) {
                rows.add(WidgetRow(current, used))
                current = ArrayList()
                used = 0
            }
            current.add(def)
            used += def.size
        }
        if (current.isNotEmpty()) {
            rows.add(WidgetRow(current, used))
        }
        return rows
    }

    fun totalWidgetUnits(widgetIds: List<String>): Int =
        widgetIds.sumOf { WIDGET_MAP[it]?.size ?: 0 }

    fun loadConfig(context: Context): LockScreenConfig {
        return try {
            val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_CONFIG, null) ?: return DEFAULT_CONFIG
            val o = JSONObject(raw)
            val wArr = o.optJSONArray("widgets")
            val widgets = ArrayList<String>()
            if (wArr != null) {
                for (i in 0 until wArr.length()) {
                    val id = wArr.optString(i)
                    if (WIDGET_MAP.containsKey(id)) widgets.add(id)
                }
            } else {
                widgets.addAll(DEFAULT_CONFIG.widgets)
            }
            val topSlot = o.optString("topSlot", DEFAULT_CONFIG.topSlot)
                .takeIf { k -> TOP_SLOT_OPTIONS.any { it.key == k } } ?: DEFAULT_CONFIG.topSlot
            val clockMode = o.optString("clockMode", DEFAULT_CONFIG.clockMode)
                .takeIf { k -> CLOCK_MODE_OPTIONS.any { it.key == k } } ?: DEFAULT_CONFIG.clockMode
            val clockSize = o.optString("clockSize", DEFAULT_CONFIG.clockSize)
                .takeIf { k -> CLOCK_SIZE_OPTIONS.any { it.key == k } } ?: DEFAULT_CONFIG.clockSize
            val defaultHeight = CLOCK_SIZE_OPTIONS.firstOrNull { it.key == clockSize }?.heightDp
                ?: DEFAULT_CONFIG.clockHeightDp
            val clockHeightDp = if (o.has("clockHeightDp")) {
                o.optDouble("clockHeightDp", defaultHeight.toDouble()).toFloat().coerceIn(120f, 345f)
            } else {
                defaultHeight
            }
            LockScreenConfig(topSlot, clockMode, clockSize, clockHeightDp, widgets)
        } catch (_: Exception) {
            DEFAULT_CONFIG
        }
    }

    fun saveConfig(context: Context, cfg: LockScreenConfig) {
        try {
            val o = JSONObject().apply {
                put("topSlot", cfg.topSlot)
                put("clockMode", cfg.clockMode)
                put("clockSize", cfg.clockSize)
                put("clockHeightDp", cfg.clockHeightDp.coerceIn(120f, 345f).toDouble())
                val arr = JSONArray()
                cfg.widgets.forEach { arr.put(it) }
                put("widgets", arr)
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CONFIG, o.toString())
                .apply()
        } catch (_: Exception) {
        }
    }
}
