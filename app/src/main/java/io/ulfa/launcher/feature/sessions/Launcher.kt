package io.ulfa.launcher.feature.sessions

import io.ulfa.launcher.core.coroutines.DispatcherProvider
import io.ulfa.launcher.core.util.*
import io.ulfa.launcher.feature.background.BackgroundPreferences
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.compose.runtime.*
import io.ulfa.launcher.core.model.*
import io.ulfa.launcher.core.data.*
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID

internal fun interface SessionOwner {
    fun end()
}

internal class Launcher(
    private val app: Context,
    private val library: GameRepository,
    private val installer: RuntimeRepository,
    preferences: Lazy<PreferencesRepository>,
    private val scope: CoroutineScope,
    val dispatchers: DispatcherProvider
) {
    private val root = app.filesDir
    val preferences by preferences
    val background by lazy { BackgroundPreferences(app) }
    val dragSettings = DragSettings(app)
    private val envFile = File(root, "environment.txt")
    private val log = RuntimeLog(root)
    private val work = File(root, ".import")
    private val main = Handler(Looper.getMainLooper())
    private var job: Job? = null
    private var completion: CompletableDeferred<Unit>? = null
    private var request: Game? = null
    private var owner: SessionOwner? = null
    private var session by mutableStateOf<SessionState>(SessionState.Idle)
    val screen get() = when (val state = session) {
        SessionState.Idle, is SessionState.Starting -> null
        is SessionState.Running -> state.screen
        is SessionState.Stopping -> state.screen
    }
    var games by mutableStateOf(emptyList<Game>())
        private set
    var global by mutableStateOf("")
        private set
    private var runtimeState by mutableStateOf<RuntimeState>(RuntimeState.Missing)
    val version get() = when (val state = runtimeState) {
        RuntimeState.Missing, RuntimeState.Checking, is RuntimeState.Failed -> null
        is RuntimeState.Ready -> state.version
    }
    var storage by mutableStateOf("")
        private set
    var busy by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
    var logs by mutableStateOf<String?>(null)
    val sessionId get() = session.id
    var started by mutableLongStateOf(0L)
        private set
    var phase by mutableStateOf<LaunchPhase?>(null)
        private set
    var pending by mutableStateOf<GameScreen?>(null)
    val stopping get() = session is SessionState.Stopping

    private fun operation(label: String, task: suspend () -> Unit) {
        if (busy != null || job?.isCompleted == false) return
        busy = label
        notice = null
        job = scope.launch {
            try {
                when (val result = appResult { task() }) {
                    is AppResult.Success -> Unit
                    is AppResult.Failure -> {
                        if (runtimeState == RuntimeState.Checking) runtimeState = RuntimeState.Failed(result.error)
                        notice = result.error.message
                    }
                }
            } finally {
                if (runtimeState == RuntimeState.Checking) runtimeState = RuntimeState.Missing
                busy = null
            }
        }
    }

    private suspend fun refresh() {
        games = withContext(dispatchers.io) { library.list() }
        storage = withContext(dispatchers.io) {
            listOf("运行时" to "ulfalib", "游戏" to "games", "前缀" to "prefixes").joinToString("  ·  ") { (label, path) ->
                val dir = File(root, path)
                "$label ${Formatter.formatFileSize(app, if (dir.exists()) dir.bytesUsed() else 0)}"
            }
        }
    }

    init {
        operation("正在读取游戏库") {
            global = withContext(dispatchers.io) {
                RuntimeProcessGuard.clear(app)
                installer.recover()
                if (work.exists()) work.removeTree()
                if (envFile.isFile) envFile.readText() else ""
            }
            refresh()
            if (withContext(dispatchers.io) { File(root, "ulfalib").isDirectory }) {
                busy = "正在校验 ULFAlib"
                checkRuntime()
            }
        }
    }

    private suspend fun checkRuntime() {
        runtimeState = RuntimeState.Checking
        runtimeState = RuntimeState.Ready(withContext(dispatchers.io) { installer.verify() })
    }

    fun verify() = operation("正在校验 ULFAlib") { checkRuntime() }

    fun save(game: Game) = operation("正在保存配置") {
        withContext(dispatchers.io) { library.save(game) }
        games = games.map { if (it.id == game.id) game else it }
    }

    fun remove(game: Game) = operation("正在删除游戏") {
        withContext(dispatchers.io) { library.delete(game) }
        refresh()
    }

    fun saveGlobal(value: String) = operation("正在保存环境变量") {
        Session.environment(value)
        withContext(dispatchers.io) { atomicText(envFile, value) }
        global = value
        notice = "已保存全局环境变量"
    }

    fun readLogs() = operation("正在读取日志") { logs = withContext(dispatchers.io) { log.tail() } }
    fun clearLogs() = operation("正在清空日志") {
        withContext(dispatchers.io) { log.clear() }
        logs = null
        notice = "已清空本次及上次日志"
    }

    private fun copy(uri: Uri): File {
        val resolver = app.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }.orEmpty().lowercase()
        val ext = listOf(".zip", ".tar.gz", ".tgz", ".tar").firstOrNull { name.endsWith(it) }
            ?: error("请选择 ZIP、TAR.GZ、TGZ 或 TAR 压缩包")
        val dest = File(work, "package$ext")
        checkNotNull(resolver.openInputStream(uri)) { "无法读取所选文件" }.use { input ->
            dest.outputStream().use { input.copyTo(it, 65536) }
        }
        return dest
    }

    fun install(uri: Uri, target: ImportTarget) = operation(target.label) {
        val defaults = preferences.value
        if (target == ImportTarget.Runtime) runtimeState = RuntimeState.Checking
        try {
            val status = withContext(dispatchers.io) {
                RuntimeProcessGuard.clear(app)
                if (work.exists()) work.removeTree()
                check(work.mkdir())
                try {
                    val archive = copy(uri)
                    when (target) {
                        ImportTarget.Runtime -> ImportState.RuntimeInstalled(installer.install(archive, work))
                        ImportTarget.Game -> ImportState.GameInstalled(library.install(archive, work, defaults.input, defaults.filter))
                    }
                } finally {
                    work.removeTree()
                }
            }
            when (status) {
                is ImportState.RuntimeInstalled -> runtimeState = RuntimeState.Ready(status.version)
                is ImportState.GameInstalled -> {
                    val game = status.game
                    notice = "已导入 ${game.entry.title}" + if (game.entry.hasWinhttpLoader)
                        "，检测到 winhttp.dll，可在游戏配置中开启 BepInEx / Doorstop" else ""
                }
            }
        } finally {
            refresh()
        }
    }

    fun play(game: Game, start: (Context, String) -> Unit) = operation(game.entry.title) {
        check(version != null) { "请先导入并校验运行时" }
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Unit>()
        completion = done
        request = game
        started = SystemClock.elapsedRealtime()
        session = SessionState.Starting(id)
        try {
            start(app, id)
            done.await()
        } finally {
            pending = null
            session = SessionState.Idle
            request = null
            completion = null
            owner = null
            phase = null
            refresh()
        }
    }

    fun claim(id: String, service: SessionOwner): Game? {
        if (sessionId != id || owner != null || stopping) return null
        owner = service
        return request
    }

    fun progress(id: String, next: LaunchPhase) = main.post {
        if (sessionId == id && !stopping) phase = next
    }

    fun ready(value: GameScreen) {
        val starting = session as? SessionState.Starting ?: return
        session = SessionState.Running(starting.id, value)
        pending = value
    }

    fun ended(id: String, error: Throwable?) {
        if (sessionId != id) return
        if (!stopping && error != null) notice = error.message ?: error.javaClass.simpleName
        completion?.complete(Unit)
    }

    fun stop(id: String) {
        if (sessionId != id || stopping) return
        session = SessionState.Stopping(id, screen)
        pending = null
        owner?.end() ?: ended(id, null)
    }
}
