package com.camryhu.companion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.camryhu.launcher.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Same-process handle to the running brain, for ViewModels and other in-app renderers. */
object CompanionHub {
    internal val _brain = MutableStateFlow<CompanionBrain?>(null)
    val brain: StateFlow<CompanionBrain?> = _brain
}

/**
 * Foreground service that keeps the companion alive while you drive: owns the brain and the
 * autonomous scheduler. The LLM is NOT here: it runs in LlmWorkerService's ":llm" process.
 *
 * Send commands from anywhere (another activity, a key mapper, adb):
 *   adb shell am startservice -n com.camryhu.launcher/com.camryhu.companion.CompanionService -a com.camryhu.companion.CMD --es cmd joke
 */
class CompanionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var brain: CompanionBrain
    private lateinit var scheduler: AutonomousScheduler

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, notification())
        brain = CompanionBrain(applicationContext, CompanionConfig(), scope)
        scheduler = AutonomousScheduler(brain, scope)
        CompanionHub._brain.value = brain
        scheduler.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CMD -> intent.getStringExtra("cmd")?.let { brain.command(it) }
            ACTION_DOWNLOAD -> scope.launch { brain.models.downloadMissing(); brain.setStatus("models: ready check done") }
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
        }
        return START_STICKY
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        brain.trimMemory(critical = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
    }

    override fun onDestroy() {
        scheduler.stop()
        brain.release()
        CompanionHub._brain.value = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Car buddy", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, CompanionActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_fg)
            .setContentTitle("Pip is riding along")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val CHANNEL = "companion"
        const val NOTIFICATION_ID = 4107
        const val ACTION_CMD = "com.camryhu.companion.CMD"
        const val ACTION_DOWNLOAD = "com.camryhu.companion.DOWNLOAD"
        const val ACTION_STOP = "com.camryhu.companion.STOP"

        fun start(context: Context) = context.startForegroundService(Intent(context, CompanionService::class.java))

        fun send(context: Context, action: String, cmd: String? = null) = context.startForegroundService(
            Intent(context, CompanionService::class.java).setAction(action).apply { cmd?.let { putExtra("cmd", it) } })
    }
}
