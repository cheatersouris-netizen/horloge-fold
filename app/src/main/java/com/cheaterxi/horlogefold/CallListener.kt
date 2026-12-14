package com.cheaterxi.horlogefold

import android.app.Notification
import android.app.Person
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.preference.PreferenceManager
import java.util.concurrent.CopyOnWriteArraySet

/** Un appel ou un minuteur, lu depuis la notification de l'appli concernée. */
data class CallInfo(
    val key: String,
    val app: String,
    val title: String,
    val text: String,
    val startedAt: Long?,
    val incoming: Boolean,
    val actions: List<Notification.Action>,
    val isTimer: Boolean = false,
    val endAt: Long? = null,
    val more: Int = 0
)

object CallState {
    @Volatile var current: CallInfo? = null
        private set
    @Volatile var timer: CallInfo? = null
        private set
    private val observers = CopyOnWriteArraySet<(CallInfo?) -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun set(call: CallInfo?, t: CallInfo?) {
        current = call
        timer = t
        main.post { observers.forEach { it(current) } }
    }

    fun observe(o: (CallInfo?) -> Unit) { observers += o }
    fun remove(o: (CallInfo?) -> Unit) { observers -= o }
}

/** Ne garde que les notifications d'appel et de minuteur. */
class CallListener : NotificationListenerService() {

    private fun prefs() = PreferenceManager.getDefaultSharedPreferences(this)
    private fun callsOn() = prefs().getBoolean("call_preview", true)
    private fun timersOn() = prefs().getBoolean("timer_preview", true)

    override fun onListenerConnected() {
        if (!callsOn() && !timersOn()) {
            CallState.set(null, null)
            requestUnbind()
            return
        }
        scan()
    }

    override fun onListenerDisconnected() = CallState.set(null, null)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (isCall(sbn) || isTimer(sbn)) scan()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (isCall(sbn) || isTimer(sbn) ||
            CallState.current?.key == sbn.key || CallState.timer?.key == sbn.key
        ) scan()
    }

    private fun isCall(sbn: StatusBarNotification) =
        sbn.notification.category == Notification.CATEGORY_CALL

    private val timerWords = Regex("minuteur|timer|temporizador|kurzzeitwecker|countdown|compte à rebours", RegexOption.IGNORE_CASE)

    /** Décompte en cours (n'importe quelle appli), ou minuteur en pause / terminé de l'appli Horloge. */
    private fun isTimer(sbn: StatusBarNotification): Boolean {
        val ex = sbn.notification.extras
        if (ex.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)) return true
        val clockApp = sbn.packageName.contains("deskclock") || sbn.packageName.contains("clockpackage")
        if (!clockApp) return false
        val words = "${ex.getCharSequence(Notification.EXTRA_TITLE)} ${ex.getCharSequence(Notification.EXTRA_TEXT)} ${sbn.notification.channelId}"
        return timerWords.containsMatchIn(words)
    }

    private fun scan() {
        val list = try { activeNotifications } catch (_: Exception) { null } ?: emptyArray()
        val call = if (callsOn()) list.filter { isCall(it) }.maxByOrNull { it.postTime }?.let { toInfo(it) } else null
        var timer: CallInfo? = null
        if (timersOn()) {
            // Plusieurs minuteurs : on montre celui qui sonne ou qui finit le plus tôt
            val timers = list.filter { isTimer(it) && !isCall(it) && !isGroupSummary(it) }.map { toInfo(it, true) }
            timer = timers.sortedWith(compareBy({ it.endAt == null }, { it.endAt ?: Long.MAX_VALUE }))
                .firstOrNull()?.copy(more = (timers.size - 1).coerceAtLeast(0))
        }
        CallState.set(call, timer)
    }

    private fun isGroupSummary(sbn: StatusBarNotification) =
        sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0

    @Suppress("DEPRECATION")
    private fun toInfo(sbn: StatusBarNotification, timer: Boolean = false): CallInfo {
        val n = sbn.notification
        val ex = n.extras
        val person = ex.getParcelable<Person>(Notification.EXTRA_CALL_PERSON)
        val title = person?.name?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: if (timer) "Minuteur" else "Appel"
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val appInfo = ex.getParcelable<ApplicationInfo>("android.appInfo")
        val app = try { appInfo?.loadLabel(packageManager)?.toString() } catch (_: Exception) { null }
            ?: sbn.packageName
        val incoming = !timer && ex.getInt("android.callType", 0) == 1
        val chrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) && n.`when` > 0
        val countDown = ex.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        return CallInfo(
            key = sbn.key,
            app = app,
            title = title,
            text = text,
            startedAt = if (chrono && !countDown && !incoming && !timer) n.`when` else null,
            incoming = incoming,
            actions = n.actions?.toList().orEmpty().take(3),
            isTimer = timer,
            endAt = if (timer && chrono && countDown) n.`when` else null
        )
    }
}
