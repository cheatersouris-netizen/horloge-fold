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

/** Un appel en cours ou entrant, lu depuis la notification de l'appli d'appel (Téléphone, WhatsApp…). */
data class CallInfo(
    val key: String,
    val app: String,
    val title: String,
    val text: String,
    val startedAt: Long?,
    val incoming: Boolean,
    val actions: List<Notification.Action>
)

object CallState {
    @Volatile var current: CallInfo? = null
        private set
    private val observers = CopyOnWriteArraySet<(CallInfo?) -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun set(info: CallInfo?) {
        current = info
        main.post { observers.forEach { it(current) } }
    }

    fun observe(o: (CallInfo?) -> Unit) { observers += o }
    fun remove(o: (CallInfo?) -> Unit) { observers -= o }
}

/** Ne regarde que les notifications de catégorie « appel ». */
class CallListener : NotificationListenerService() {

    private fun enabled() =
        PreferenceManager.getDefaultSharedPreferences(this).getBoolean("call_preview", true)

    override fun onListenerConnected() {
        if (!enabled()) {
            CallState.set(null)
            requestUnbind()
            return
        }
        scan()
    }

    override fun onListenerDisconnected() = CallState.set(null)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (isCall(sbn)) scan()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (isCall(sbn) || CallState.current?.key == sbn.key) scan()
    }

    private fun isCall(sbn: StatusBarNotification) =
        sbn.notification.category == Notification.CATEGORY_CALL

    private fun scan() {
        if (!enabled()) { CallState.set(null); return }
        val list = try { activeNotifications } catch (_: Exception) { null } ?: emptyArray()
        val best = list.filter { isCall(it) }.maxByOrNull { it.postTime }
        CallState.set(best?.let { toInfo(it) })
    }

    @Suppress("DEPRECATION")
    private fun toInfo(sbn: StatusBarNotification): CallInfo {
        val n = sbn.notification
        val ex = n.extras
        val person = ex.getParcelable<Person>(Notification.EXTRA_CALL_PERSON)
        val title = person?.name?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: "Appel"
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val appInfo = ex.getParcelable<ApplicationInfo>("android.appInfo")
        val app = try { appInfo?.loadLabel(packageManager)?.toString() } catch (_: Exception) { null }
            ?: sbn.packageName
        // EXTRA_CALL_TYPE : 1 = entrant, 2 = en cours, 3 = filtrage
        val incoming = ex.getInt("android.callType", 0) == 1
        val chrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) && n.`when` > 0
        return CallInfo(
            key = sbn.key,
            app = app,
            title = title,
            text = text,
            startedAt = if (chrono && !incoming) n.`when` else null,
            incoming = incoming,
            actions = n.actions?.toList().orEmpty().take(3)
        )
    }
}
