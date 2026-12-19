package com.cheaterxi.horlogefold

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager

/**
 * Service léger : attend seulement que l'angle de la charnière change (capteur géré par la puce
 * basse consommation). Si le téléphone est en veille ou verrouillé et plié vers 90° pendant
 * 2 secondes, il lance l'horloge.
 */
class FoldWatchService : Service() {
    private var sensorManager: SensorManager? = null
    private val handler = Handler(Looper.getMainLooper())
    private var angle = -1f
    private var armed = true
    private var wakeLock: PowerManager.WakeLock? = null
    private val launchRunnable = Runnable { tryLaunch() }

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            angle = e.values[0]
            // Refermé juste après l'horloge (même si elle s'est déjà fermée) : portrait
            if (angle < 30f && android.os.SystemClock.elapsedRealtime() - ClockActivity.lastSeen < 10_000L) {
                ClockActivity.resetUserRotation(this@FoldWatchService)
                ClockActivity.scheduleRotationReset(this@FoldWatchService)
            }
            evaluate()
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) armed = true
            evaluate()
        }
    }

    override fun onCreate() {
        super.onCreate()
        goForeground()
        val sm = getSystemService(SensorManager::class.java)
        sensorManager = sm
        val s = sm?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE, true)
            ?: sm?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
        if (s != null) sm?.registerListener(listener, s, SensorManager.SENSOR_DELAY_NORMAL)
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(this, screenReceiver, f, ContextCompat.RECEIVER_EXPORTED)
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "horlogefold:pli")
            ?.apply { setReferenceCounted(false) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacks(launchRunnable)
        sensorManager?.unregisterListener(listener)
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }

    private fun inRange() = angle in 60f..120f

    private fun evaluate() {
        handler.removeCallbacks(launchRunnable)
        if (!inRange()) {
            armed = true
            return
        }
        if (!armed) return
        // Garde le processeur éveillé juste le temps de vérifier que le pli est stable
        wakeLock?.acquire(3_000L)
        handler.postDelayed(launchRunnable, 2_000L)
    }

    private fun tryLaunch() {
        if (!inRange() || !armed) return
        if (ClockActivity.visible || ClockDream.active) {
            armed = false
            return
        }
        val pm = getSystemService(PowerManager::class.java)
        val km = getSystemService(KeyguardManager::class.java)
        val idle = pm?.isInteractive == false || km?.isKeyguardLocked == true
        if (!idle) return // utilisé en ce moment : on réessaiera quand l'écran s'éteindra
        if (!Settings.canDrawOverlays(this)) return
        armed = false
        startActivity(
            Intent(this, ClockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(ClockActivity.EXTRA_AUTO, true)
        )
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Lancement automatique", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Notification obligatoire tant que la détection du pli est active. Tu peux la masquer."
                setShowBadge(false)
            }
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, SettingsActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Horloge prête")
            .setContentText("S'affiche quand le téléphone est plié à 90° et en veille")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    companion object {
        private const val CHANNEL = "pli"

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, FoldWatchService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, FoldWatchService::class.java))
        }

        fun startIfEnabled(ctx: Context) {
            if (PreferenceManager.getDefaultSharedPreferences(ctx).getBoolean("auto_fold", false)) {
                try { start(ctx) } catch (_: Exception) {}
            }
        }
    }
}
