package com.henry.budgetmvp.service

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.henry.budgetmvp.data.BudgetDao
import com.henry.budgetmvp.data.CaptureStatus
import com.henry.budgetmvp.data.CapturedNotification
import com.henry.budgetmvp.util.BankNotificationParser
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

object NotificationCapturePrefs {
    private const val PREFS_NAME = "budget_prefs"
    private const val KEY_ENABLED = "notification_capture_enabled"

    fun isEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun hasSystemPermission(context: Context): Boolean {
        return try {
            NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.packageName)
        } catch (_: Exception) {
            false
        }
    }

    fun openSystemListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

@AndroidEntryPoint
class BankNotificationListenerService : NotificationListenerService() {

    @Inject
    lateinit var budgetDao: BudgetDao

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val captureMutex = Mutex()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == applicationContext.packageName) return
        if (!NotificationCapturePrefs.isEnabled(applicationContext)) return

        val notification = sbn.notification ?: return
        // Skip grouped summary notifications to avoid duplicate captures
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val text = if (bigText.length >= normalText.length) bigText else normalText

        val parsed = BankNotificationParser.parse(
            packageName = pkg,
            title = title,
            text = text,
            timestampMillis = sbn.postTime
        ) ?: return

        val appLabel = resolveAppLabel(pkg)

        serviceScope.launch {
            captureMutex.withLock {
                try {
                    if (budgetDao.hasCapturedDedupeKey(parsed.dedupeKey)) return@withLock

                    // Cross-app 30-minute sliding-window dedupe (catches bank push + email notice + store receipt)
                    val recentMatch = budgetDao.findRecentMatchingCapture(
                        parsedType = parsed.type,
                        amount = parsed.amount,
                        timestampMillis = sbn.postTime,
                        windowMillis = BankNotificationParser.DEDUPE_WINDOW_MILLIS
                    )
                    if (recentMatch != null) {
                        // If the existing alert is still pending and the duplicate carries a cleaner merchant name,
                        // upgrade the existing card in place instead of creating a second alert.
                        if (recentMatch.status == CaptureStatus.PENDING) {
                            val existingScore = BankNotificationParser.merchantQualityScore(recentMatch.parsedMerchant)
                            val newScore = BankNotificationParser.merchantQualityScore(parsed.merchant)
                            if (newScore > existingScore) {
                                budgetDao.upsertCapturedNotification(
                                    recentMatch.copy(parsedMerchant = parsed.merchant)
                                )
                            }
                        }
                        return@withLock
                    }

                    budgetDao.upsertCapturedNotification(
                        CapturedNotification(
                            packageName = pkg,
                            appLabel = appLabel,
                            title = title.take(120),
                            text = text.take(280),
                            parsedAmount = parsed.amount,
                            parsedMerchant = parsed.merchant,
                            parsedType = parsed.type,
                            capturedDate = parsed.date,
                            capturedAtMillis = sbn.postTime,
                            status = CaptureStatus.PENDING,
                            dedupeKey = parsed.dedupeKey
                        )
                    )
                } catch (_: Exception) {
                    // Never crash notification listener
                }
            }
        }
    }

    private fun resolveAppLabel(packageName: String): String {
        return try {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
