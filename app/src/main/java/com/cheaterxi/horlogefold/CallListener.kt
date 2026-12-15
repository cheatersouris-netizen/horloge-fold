package com.cheaterxi.horlogefold

import android.app.Notification
import android.app.Person
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Icon
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.FrameLayout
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
    val more: Int = 0,
    val isAlarm: Boolean = false
)

object CallState {
    @Volatile var current: CallInfo? = null
        private set
    @Volatile var timer: CallInfo? = null
        private set
    @Volatile var alarm: CallInfo? = null
        private set
    @Volatile var icons: List<Icon> = emptyList()
        private set
    private val observers = CopyOnWriteArraySet<(CallInfo?) -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun set(call: CallInfo?, t: CallInfo?, a: CallInfo? = null, i: List<Icon> = emptyList()) {
        current = call
        timer = t
        alarm = a
        icons = i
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
    private fun alarmsOn() = prefs().getBoolean("alarm_screen", true)
    private fun iconsOn() = prefs().getBoolean("notif_icons", false)

    override fun onListenerConnected() {
        if (!callsOn() && !timersOn() && !alarmsOn() && !iconsOn()) {
            CallState.set(null, null)
            requestUnbind()
            return
        }
        scan()
    }

    override fun onListenerDisconnected() = CallState.set(null, null)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (iconsOn() || isCall(sbn) || isTimer(sbn) || isAlarm(sbn)) scan()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (iconsOn() || isCall(sbn) || isTimer(sbn) || isAlarm(sbn) ||
            CallState.current?.key == sbn.key || CallState.timer?.key == sbn.key ||
            CallState.alarm?.key == sbn.key
        ) scan()
    }

    /** Réveil en train de sonner : catégorie alarme avec écran plein écran (pas un minuteur). */
    private fun isAlarm(sbn: StatusBarNotification) =
        sbn.notification.category == Notification.CATEGORY_ALARM &&
            sbn.notification.fullScreenIntent != null && !isTimer(sbn)

    private val hiddenCategories = setOf(
        Notification.CATEGORY_CALL, Notification.CATEGORY_ALARM, Notification.CATEGORY_TRANSPORT,
        Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE, Notification.CATEGORY_STATUS,
        Notification.CATEGORY_SYSTEM, Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_STOPWATCH
    )

    /** Notification « à lire » : effaçable, pas en cours, pas système. */
    private fun isUnread(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if (sbn.packageName == packageName || sbn.packageName == "android") return false
        if (!sbn.isClearable || sbn.isOngoing) return false
        if (n.category in hiddenCategories) return false
        return !isTimer(sbn)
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
        val alarm = if (alarmsOn()) list.filter { isAlarm(it) }.maxByOrNull { it.postTime }
            ?.let { toInfo(it).copy(isAlarm = true) } else null
        val icons = if (iconsOn()) list.filter { isUnread(it) }
            .sortedByDescending { it.postTime }
            .distinctBy { it.packageName }
            .mapNotNull { it.notification.smallIcon }
            .take(6) else emptyList()
        CallState.set(call, timer, alarm, icons)
    }

    private val pauseWords = Regex("pause|pausa|anhalten", RegexOption.IGNORE_CASE)

    /**
     * L'appli Horloge dessine le décompte dans sa propre vue : on la reconstruit
     * pour lire le chronomètre (fin du minuteur s'il tourne, sinon le temps affiché).
     */
    @Suppress("DEPRECATION")
    private fun readCustomChrono(n: Notification): Pair<Long?, String?> {
        for (rv in listOf(n.contentView, n.bigContentView, n.headsUpContentView)) {
            if (rv == null) continue
            try {
                val v = rv.apply(this, FrameLayout(this))
                val ch = findChrono(v) ?: continue
                val running = n.actions?.any { pauseWords.containsMatchIn(it.title ?: "") } == true
                val end = if (ch.isCountDown && running)
                    System.currentTimeMillis() + (ch.base - SystemClock.elapsedRealtime()) else null
                return end to ch.text?.toString()
            } catch (_: Exception) {
            }
        }
        return null to null
    }

    private fun findChrono(v: View): Chronometer? {
        if (v is Chronometer) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findChrono(v.getChildAt(i))?.let { return it }
        return null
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
        var endAt = if (timer && chrono && countDown) n.`when` else null
        var shownText = text
        if (timer && endAt == null) {
            val (e, t) = readCustomChrono(n)
            endAt = e
            if (!t.isNullOrEmpty()) shownText = t
        }
        return CallInfo(
            key = sbn.key,
            app = app,
            title = title,
            text = shownText,
            startedAt = if (chrono && !countDown && !incoming && !timer) n.`when` else null,
            incoming = incoming,
            actions = n.actions?.toList().orEmpty().take(3),
            isTimer = timer,
            endAt = endAt
        )
    }
}
