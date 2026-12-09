package com.ni7o.d878

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import java.math.RoundingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class FmMemoryPreset(val name: String, val rx: Long, val tx: Long, val tone: Int)

internal object RepeaterBook {
    const val PACKAGE = "com.zbm2.repeaterbook"
    private const val URI = "content://com.zbm2.repeaterbook.RBContentProvider/repeaters"
    private val fm = Regex("""\bFM\b""", RegexOption.IGNORE_CASE)

    data class Entry(val preset: FmMemoryPreset, val place: String)

    sealed interface Result {
        data class Matches(val entries: List<Entry>) : Result
        data object MissingApp : Result
        data object ConnectRequired : Result
        data object Unavailable : Result
    }

    suspend fun load(context: Context, latitude: Double?, longitude: Double?): Result = withContext(Dispatchers.IO) {
        try {
            context.packageManager.getPackageInfo(PACKAGE, PackageManager.PackageInfoFlags.of(0))
        } catch (_: PackageManager.NameNotFoundException) {
            return@withContext Result.MissingApp
        }
        val near = if (latitude != null && longitude != null) arrayOf(latitude.toString(), longitude.toString()) else null
        try {
            context.contentResolver.query(Uri.parse(URI), null, null, near, null)?.use { cursor ->
                val columns = listOf("Call", "RX", "TX", "ServiceTxt", "CTCSS", "DCS", "Location", "State")
                    .associateWith(cursor::getColumnIndex)
                if (listOf("RX", "TX", "ServiceTxt").any { columns.getValue(it) < 0 }) {
                    return@use Result.Unavailable
                }
                val entries = mutableListOf<Entry>()
                fun value(key: String) = columns.getValue(key).takeIf { it >= 0 }?.let(cursor::getString)
                while (entries.size < 100 && cursor.moveToNext()) {
                    val call = value("Call")
                    if (call?.trim()?.equals("RepeaterBook Connect Required", ignoreCase = true) == true) {
                        return@use Result.ConnectRequired
                    }
                    val preset = fmPreset(call, value("RX"), value("TX"), value("ServiceTxt"),
                        value("CTCSS"), value("DCS")) ?: continue
                    val place = listOfNotNull(value("Location")?.takeIf(String::isNotBlank),
                        value("State")?.takeIf(String::isNotBlank)).joinToString(", ")
                    entries.add(Entry(preset, place))
                }
                Result.Matches(entries.distinct())
            } ?: Result.Unavailable
        } catch (_: RuntimeException) {
            Result.Unavailable
        }
    }

    internal fun fmPreset(call: String?, rx: String?, tx: String?, services: String?, ctcss: String?, dcs: String?): FmMemoryPreset? {
        if (services == null || !fm.containsMatchIn(services)) return null
        if (!dcs.isNullOrBlank() && dcs != "-" && dcs.toDoubleOrNull()?.let { it <= 0 } != true) return null
        val receive = scaled(rx, 5)?.takeIf { it in 1..99_999_999 } ?: return null
        val transmit = scaled(tx, 5)?.takeIf { it in 1..99_999_999 } ?: return null
        val tone = if (ctcss.isNullOrBlank() || ctcss == "-") 0L else scaled(ctcss, 1) ?: return null
        if (tone != 0L && tone !in 670..2541) return null
        val name = call.orEmpty().filter { it in ' '..'~' }.trim().take(16).ifEmpty { "FM repeater" }
        return FmMemoryPreset(name, receive, transmit, tone.toInt())
    }

    private fun scaled(value: String?, places: Int): Long? = runCatching {
        value?.trim()?.toBigDecimalOrNull()?.movePointRight(places)?.setScale(0, RoundingMode.HALF_UP)?.longValueExact()
    }.getOrNull()
}
