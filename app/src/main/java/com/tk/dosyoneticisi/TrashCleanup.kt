package com.tk.dosyoneticisi

import android.content.Context
import androidx.work.*
import java.util.Calendar
import java.util.concurrent.TimeUnit

object CleanupSettings {
    fun prefs(context: Context) = context.getSharedPreferences("tk_settings", Context.MODE_PRIVATE)
    fun schedule(context: Context) {
        val p = prefs(context)
        val manager = WorkManager.getInstance(context)
        if (!p.getBoolean("autoClean", false) || p.getInt("retention", 30) <= 0) {
            manager.cancelUniqueWork("trash.cleanup")
            return
        }
        val request = PeriodicWorkRequestBuilder<TrashCleanup>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiresCharging(p.getBoolean("chargeOnly", false)).build())
            .build()
        manager.enqueueUniquePeriodicWork("trash.cleanup", ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
class TrashCleanup(context: Context, params: WorkerParameters): Worker(context, params) {
    override fun doWork(): Result {
        val p = CleanupSettings.prefs(applicationContext)
        if (!p.getBoolean("autoClean", false) || !DeviceStorage.permitted(applicationContext)) return Result.success()
        val retention = p.getInt("retention", 30)
        if (retention <= 0) return Result.success()
        val now = Calendar.getInstance()
        val day = now.get(Calendar.DAY_OF_WEEK)
        val today = now.get(Calendar.YEAR) * 1000 + now.get(Calendar.DAY_OF_YEAR)
        val mask = p.getInt("cleanupDays", 127)
        val minutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val scheduled = p.getInt("cleanupHour", 3) * 60 + p.getInt("cleanupMinute", 0)
        if ((mask and (1 shl (day-1))) == 0 || minutes < scheduled || p.getInt("lastClean", 0) == today)
            return Result.success()
        return try {
            var deleted = 0
            DeviceStorage.roots(applicationContext).forEach {
                deleted += FileEngine(it).purgeExpired(now.timeInMillis, retention)
            }
            p.edit().putInt("lastClean", today).putInt("lastCleanCount", deleted)
                .putLong("lastCleanTime", now.timeInMillis).apply()
            Result.success()
        } catch (_: Exception) { Result.retry() }
    }
}
