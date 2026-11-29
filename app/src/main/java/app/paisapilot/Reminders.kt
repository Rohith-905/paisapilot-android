package app.paisapilot

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.work.*
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.concurrent.TimeUnit

@EntryPoint @InstallIn(SingletonComponent::class)
interface ReminderStore { fun db(): PilotDb }

fun scheduleReminders(context: Context) {
    WorkManager.getInstance(context).enqueueUniquePeriodicWork("paisa-reminders", ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<ReminderWorker>(12, TimeUnit.HOURS).build())
}

class ReminderWorker(private val context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            return Result.success()
        val preferences = context.preferences.data.first()
        if (preferences[started] == null) return Result.success()
        val dao = EntryPointAccessors.fromApplication(context, ReminderStore::class.java).db().dao()
        val today = LocalDate.now()
        val (start, end) = cycle(today, preferences[resetKey] ?: 1)
        val entries = dao.entries().first().filter { it.day in start.toEpochDay() until end.toEpochDay() }
        val items = dao.items().first()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("planning", "Financial reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val tap = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun reminder(key: String, title: String) {
            manager.notify(key.hashCode(), NotificationCompat.Builder(context, "planning")
                .setSmallIcon(R.drawable.pilot).setContentTitle(title).setContentText("Open PaisaPilot for details.")
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(tap).build())
        }
        fun threshold(amount: Long, budget: Long): Int? = if (budget <= 0) null else
            (preferences[alertsKey] ?: "75,90,100").split(',').mapNotNull { it.trim().toIntOrNull() }
                .filter { amount.toDouble() / budget >= it / 100.0 }.maxOrNull()
        val alerts = mutableMapOf<String, String>()
        threshold(entries.map(Entry::posting).totals().expenses, preferences[budgetKey] ?: 0)?.let {
            alerts["$start/monthly/$it"] = "Monthly budget alert"
        }
        items.filter { it.type == "Category budgets" }.forEach { item ->
            threshold(entries.filter { it.category.equals(item.label, true) }.map(Entry::posting).totals().expenses, item.amount)?.let {
                alerts["$start/category/${item.id}/$it"] = "Category budget alert"
            }
        }
        if (items.any { it.type in setOf("Bills", "Subscriptions", "Card payments", "Loans and EMIs") &&
                it.due != null && it.due <= today.plusDays(3).toEpochDay() && it.progress < it.amount })
            alerts["$today/bill"] = "Upcoming or overdue payment"
        val salary = preferences[salaryKey] ?: 0
        if (salary > 0 && today.dayOfMonth == minOf(salary, today.lengthOfMonth())) alerts["$today/salary"] = "Scheduled salary day"
        val sentKey = stringPreferencesKey("sent_reminders")
        val known = preferences[sentKey].orEmpty().split('|').filter { it.startsWith(start.toString()) || it.startsWith(today.toString()) }
        val fresh = alerts.filterKeys { it !in known }
        fresh.forEach(::reminder)
        if (fresh.isNotEmpty()) context.preferences.edit { it[sentKey] = (known + fresh.keys).joinToString("|") }
        return Result.success()
    }
}
