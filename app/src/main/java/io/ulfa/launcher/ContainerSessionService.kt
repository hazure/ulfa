package io.ulfa.launcher

import io.ulfa.launcher.app.AppContainer
import io.ulfa.launcher.display.GameDisplayActivity
import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import io.ulfa.launcher.core.model.Game
import io.ulfa.launcher.feature.sessions.*
import io.ulfa.launcher.core.data.Engine
import io.ulfa.launcher.core.data.RuntimeProcessGuard
import io.ulfa.launcher.core.data.Session
import kotlinx.coroutines.*

internal fun GameScreen.intent(context: Context) = Intent(context, GameDisplayActivity::class.java)
    .putExtra("sessionId", display.sessionId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

class ContainerSessionService : Service(), SessionOwner {
    companion object {
        private const val CHANNEL = "container"
        private const val STOP = "io.ulfa.launcher.END"
        private const val NOTIFICATION = 71
        fun start(context: Context, id: String) {
            val intent = Intent(context, ContainerSessionService::class.java).putExtra("sessionId", id)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }
    }

    private val dispatchers = AppContainer.dispatchers
    private val scope = dispatchers.mainSupervisorScope()
    private var lease: SessionLease? = null
    private var engine: Engine? = null
    private var current: GameScreen? = null
    private var cleanup: Job? = null
    override fun onBind(intent: Intent) = null

    private fun foreground(game: Game, id: String) {
        val manager = getSystemService(NotificationManager::class.java)
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "游戏会话", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, CHANNEL)
        } else Notification.Builder(this)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val show = current?.intent(this) ?: Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val stop = Intent(this, javaClass).setAction(STOP).putExtra("sessionId", id)
        val action = PendingIntent.getService(this, id.hashCode(), stop, flags)
        startForeground(NOTIFICATION, builder.setSmallIcon(R.drawable.mark).setContentTitle(game.entry.title)
            .setContentText(if (current == null) "正在启动游戏" else "点按返回游戏")
            .setContentIntent(PendingIntent.getActivity(this, id.hashCode(), show, flags))
            .setOnlyAlertOnce(true).setOngoing(true).addAction(R.drawable.mark, "结束会话", action).build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("sessionId")
        val model = AppContainer.get(this)
        if (intent?.action == STOP) {
            if (lease?.accepts(id) == true) model.stop(requireNotNull(id))
            if (engine == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        val game = id?.let { model.claim(it, this) }
        if (game == null || id == null) {
            if (engine == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        val session = Engine(filesDir)
        engine = session
        scope.launch {
            var failure: Throwable? = null
            try {
                foreground(game, id)
                val lock = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ULFA:Container")
                lease = SessionLease(id, { lock.acquire() }, { if (lock.isHeld) lock.release() })
                val config = Session.json(filesDir, game, id, model.global)
                withContext(dispatchers.io) {
                    RuntimeProcessGuard.clear(applicationContext)
                    session.launch(config, { model.progress(id, it) }) { display ->
                        scope.launch {
                            if (lease?.accepts(id) == true && !model.stopping && current == null) {
                                val screen = GameScreen(game, display)
                                current = screen
                                screen.client.start()
                                model.ready(screen)
                                runCatching { foreground(game, id) }.onFailure {
                                    if (it is CancellationException) throw it
                                    model.notifyUser(it.message)
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            } finally {
                try {
                    cleanup?.join()
                    withContext(dispatchers.io) { RuntimeProcessGuard.clear(applicationContext) }
                } finally {
                    current?.close()
                    current = null
                    lease?.close()
                    lease = null
                    engine = null
                    cleanup = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    model.ended(id, failure)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun end() {
        val session = engine ?: return
        if (cleanup == null) cleanup = scope.launch(dispatchers.io) {
            session.stop()
            RuntimeProcessGuard.clear(applicationContext)
        }
    }

    override fun onDestroy() {
        lease?.close()
        super.onDestroy()
    }
}
