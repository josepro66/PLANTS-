package com.relojv45.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Una noche de sueno, tal como la entrega el reloj. Los tiempos van en minutos. */
data class SleepNight(
    val date: String,
    val sleepDown: String,
    val sleepUp: String,
    val totalMin: Int,
    val deepMin: Int,
    val lightMin: Int,
    val wakeCount: Int,
    val quality: Int,
)

/** Bloque de media hora: pulso medio y pasos. */
data class HalfHour(val time: String, val bpm: Int, val steps: Int)

data class DayRecord(
    val date: String,
    val halfHours: List<HalfHour>,
    val sleep: SleepNight?,
) {
    val totalSteps: Int get() = halfHours.sumOf { it.steps }
    val avgBpm: Int
        get() = halfHours.filter { it.bpm > 0 }.map { it.bpm }.average().let { if (it.isNaN()) 0 else it.toInt() }
    val maxBpm: Int get() = halfHours.maxOfOrNull { it.bpm } ?: 0
    val minBpm: Int get() = halfHours.filter { it.bpm > 0 }.minOfOrNull { it.bpm } ?: 0
}

/**
 * Historial local. El reloj solo guarda unos 3 dias; aqui se acumula todo lo
 * que se va leyendo para no perderlo. Un archivo JSON por dia.
 */
object HistoryStore {
    private lateinit var dir: File

    fun init(context: Context) {
        dir = File(context.filesDir, "historial").apply { mkdirs() }
    }

    private fun fileFor(date: String) = File(dir, "$date.json")

    private fun readJson(date: String): JSONObject =
        fileFor(date).takeIf { it.exists() }?.let {
            runCatching { JSONObject(it.readText()) }.getOrNull()
        } ?: JSONObject().put("date", date)

    @Synchronized
    fun saveHalfHours(date: String, items: List<HalfHour>) {
        if (items.isEmpty()) return
        val json = readJson(date)
        val merged = LinkedHashMap<String, HalfHour>()
        parseHalfHours(json.optJSONArray("halfHours")).forEach { merged[it.time] = it }
        items.forEach { merged[it.time] = it }
        val arr = JSONArray()
        merged.values.sortedBy { it.time }.forEach {
            arr.put(JSONObject().put("t", it.time).put("bpm", it.bpm).put("steps", it.steps))
        }
        json.put("halfHours", arr)
        fileFor(date).writeText(json.toString())
    }

    @Synchronized
    fun saveSleep(night: SleepNight) {
        val json = readJson(night.date)
        json.put(
            "sleep",
            JSONObject()
                .put("down", night.sleepDown)
                .put("up", night.sleepUp)
                .put("total", night.totalMin)
                .put("deep", night.deepMin)
                .put("light", night.lightMin)
                .put("wakes", night.wakeCount)
                .put("quality", night.quality),
        )
        fileFor(night.date).writeText(json.toString())
    }

    private fun parseHalfHours(arr: JSONArray?): List<HalfHour> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            HalfHour(o.optString("t"), o.optInt("bpm"), o.optInt("steps"))
        }
    }

    @Synchronized
    fun loadAll(): List<DayRecord> =
        (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull { f ->
                runCatching {
                    val json = JSONObject(f.readText())
                    val date = json.optString("date", f.nameWithoutExtension)
                    val s = json.optJSONObject("sleep")
                    DayRecord(
                        date = date,
                        halfHours = parseHalfHours(json.optJSONArray("halfHours")),
                        sleep = s?.let {
                            SleepNight(
                                date, it.optString("down"), it.optString("up"), it.optInt("total"),
                                it.optInt("deep"), it.optInt("light"), it.optInt("wakes"), it.optInt("quality"),
                            )
                        },
                    )
                }.getOrNull()
            }
            .sortedByDescending { it.date }

    /** Exporta todo el historial a CSV (para Excel / Google Sheets). */
    fun exportCsv(context: Context): File {
        val out = File(context.cacheDir, "exportes").apply { mkdirs() }
        val file = File(out, "reloj_v45_historial.csv")
        val sb = StringBuilder()
        sb.append("fecha,hora,pulso_bpm,pasos\n")
        loadAll().sortedBy { it.date }.forEach { day ->
            day.halfHours.forEach { sb.append("${day.date},${it.time},${it.bpm},${it.steps}\n") }
        }
        sb.append("\nfecha,se_durmio,se_desperto,total_min,profundo_min,ligero_min,despertares,calidad\n")
        loadAll().sortedBy { it.date }.forEach { day ->
            day.sleep?.let {
                sb.append("${it.date},${it.sleepDown},${it.sleepUp},${it.totalMin},${it.deepMin},${it.lightMin},${it.wakeCount},${it.quality}\n")
            }
        }
        file.writeText(sb.toString())
        return file
    }
}
