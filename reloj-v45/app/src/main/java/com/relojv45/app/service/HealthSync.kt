package com.relojv45.app.service

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import com.relojv45.app.data.HistoryStore
import com.relojv45.app.data.Prefs
import com.relojv45.app.watch.WatchManager
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Exporta pasos, pulso y sueno a Health Connect (Google Fit, Samsung Health, Strava… lo leen de ahi). */
object HealthSync {
    val PERMISSIONS = setOf(
        HealthPermission.getWritePermission(StepsRecord::class),
        HealthPermission.getWritePermission(HeartRateRecord::class),
        HealthPermission.getWritePermission(SleepSessionRecord::class),
    )

    fun available(context: Context): Boolean =
        HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    suspend fun hasPermissions(context: Context): Boolean = runCatching {
        HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions().containsAll(PERMISSIONS)
    }.getOrDefault(false)

    private val device get() = Device(Device.TYPE_WATCH, "Veepoo", Prefs.deviceName.ifBlank { "V45" })

    /** Devuelve el numero de registros escritos, o -1 si fallo. */
    suspend fun export(context: Context): Int {
        if (!available(context) || !hasPermissions(context)) {
            WatchManager.log("Health Connect: sin permiso o no disponible")
            return -1
        }
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val records = mutableListOf<Record>()
        val since = LocalDate.now().minusDays(10)

        HistoryStore.loadAll().filter { runCatching { !LocalDate.parse(it.date).isBefore(since) }.getOrDefault(false) }.forEach { day ->
            val date = LocalDate.parse(day.date)
            day.halfHours.forEach { hh ->
                val t = runCatching { LocalTime.parse(hh.time) }.getOrNull() ?: return@forEach
                val start = LocalDateTime.of(date, t).atZone(zone)
                val startI = start.toInstant()
                val endI = start.plusMinutes(30).toInstant().let { if (it.isAfter(now)) now else it }
                if (!startI.isBefore(endI)) return@forEach
                val off = start.offset
                if (hh.steps > 0) {
                    records += StepsRecord(
                        startI, off, endI, off, hh.steps.toLong(),
                        Metadata.autoRecorded(device, "pasos-${day.date}-${hh.time}", 1L),
                    )
                }
                if (hh.bpm in 30..230) {
                    records += HeartRateRecord(
                        startI, off, endI, off,
                        listOf(HeartRateRecord.Sample(startI, hh.bpm.toLong())),
                        Metadata.autoRecorded(device, "pulso-${day.date}-${hh.time}", 1L),
                    )
                }
            }
            day.sleep?.let { s ->
                val up = runCatching { LocalTime.parse(s.sleepUp) }.getOrNull() ?: return@let
                val down = runCatching { LocalTime.parse(s.sleepDown) }.getOrNull() ?: return@let
                val end = LocalDateTime.of(date, up).atZone(zone)
                var start = LocalDateTime.of(date, down).atZone(zone)
                if (!start.isBefore(end)) start = start.minusDays(1)
                records += SleepSessionRecord(
                    start.toInstant(), start.offset, end.toInstant(), end.offset,
                    Metadata.autoRecorded(device, "sueno-${s.date}", 1L),
                    "Sueño", "Profundo ${s.deepMin} min · ligero ${s.lightMin} min · despertares ${s.wakeCount}",
                    emptyList(),
                )
            }
        }
        if (records.isEmpty()) return 0
        return runCatching {
            val client = HealthConnectClient.getOrCreate(context)
            records.chunked(500).forEach { client.insertRecords(it) }
            Prefs.lastHealthExport = System.currentTimeMillis()
            WatchManager.log("Health Connect: ${records.size} registros exportados")
            records.size
        }.getOrElse {
            WatchManager.log("Health Connect falló: ${it.message}")
            -1
        }
    }
}
