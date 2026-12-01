package com.example.dewpointmonitor

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import java.util.concurrent.TimeUnit

class DewPointCheckWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = context.getSharedPreferences("dew_prefs", Context.MODE_PRIVATE)
        val lat = prefs.getFloat("lat", 45.4642f).toDouble()
        val lon = prefs.getFloat("lon", 9.1900f).toDouble()
        val threshold = prefs.getFloat("alarm_threshold", 16.0f).toDouble()

        val repo = WeatherMultiSourceRepository(context)
        val dao = AppDatabase.getDatabase(context).dewPointDao()

        return try {
            val currentData = repo.fetchFromMultipleSites(lat, lon)
            val previous = dao.getLastReading()

            val delta = if (previous != null) {
                currentData.avgDewPoint - previous.averageDewPoint
            } else 0.0

            val trend = when {
                delta > 0.3 -> Trend.IN_AUMENTO
                delta < -0.3 -> Trend.IN_CALO
                else -> Trend.STABILE
            }

            val newReading = DewPointReading(
                averageDewPoint = currentData.avgDewPoint,
                temperature = currentData.avgTemp,
                sourcesDetail = currentData.details,
                deltaFromPrevious = delta,
                trend = trend
            )
            dao.insert(newReading)

            val spread = currentData.avgTemp - currentData.avgDewPoint
            if (currentData.avgDewPoint >= threshold || spread <= 1.5) {
                triggerAlarmNotification(newReading, threshold, spread)
            }

            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    private fun triggerAlarmNotification(reading: DewPointReading, threshold: Double, spread: Double) {
        val channelId = "DEW_POINT_ALARM_CHANNEL"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Allarmi Punto di Rugiada",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifiche critiche sul punto di rugiada e rischio condensa"
                enableVibration(true)
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val trendSymbol = when (reading.trend) {
            Trend.IN_AUMENTO -> "↗ In aumento (+%.1f°C)".format(reading.deltaFromPrevious)
            Trend.IN_CALO -> "↘ In calo (%.1f°C)".format(reading.deltaFromPrevious)
            Trend.STABILE -> "→ Stabile"
        }

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("⚠️ Allarme Punto di Rugiada: %.1f°C".format(reading.averageDewPoint))
            .setContentText("Trend: $trendSymbol | Scarto T-Td: %.1f°C".format(spread))
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Rilevato %.1f°C (Soglia: %.1f°C)\nTrend: $trendSymbol\nFonti: ${reading.sourcesDetail}"
                        .format(reading.averageDewPoint, threshold)
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(1001, notification)
    }

    companion object {
        private const val WORK_NAME = "DewPointPeriodicMonitor"

        fun scheduleEvery3Hours(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val periodicRequest = PeriodicWorkRequestBuilder<DewPointCheckWorker>(
                3, TimeUnit.HOURS,
                15, TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                periodicRequest
            )
        }

        fun runImmediateCheck(context: Context) {
            val oneTime = OneTimeWorkRequestBuilder<DewPointCheckWorker>().build()
            WorkManager.getInstance(context).enqueue(oneTime)
        }
    }
}
