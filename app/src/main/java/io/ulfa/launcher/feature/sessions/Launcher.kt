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
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.BufferOverflow
import io.ulfa.launcher.core.model.*
import io.ulfa.launcher.core.data.*
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID

internal fun interface SessionOwner {
    fun end()
}

internal data class LauncherState(
    val session: SessionState = SessionState.Idle,
    val runtime: RuntimeState = RuntimeState.Missing,
    val games: List<Game> = emptyList(),
    val global: String = "",
    val storage: String = "",
    val busy: String? = null,
    val logs: String? = null,
    val started: Long = 0L,
    val phase: LaunchPhase? = null,
    val pending: GameScreen? = null
) {
    val sessionId get() = session.id
    val stopping get() = session is SessionState.Stopping
    val screen get() = when (session) {
        SessionState.Idle, is SessionState.Starting -> null
        is SessionState.Running -> session.screen
        is SessionState.Stopping -> session.screen
    }
    val version get() = (runtime as? RuntimeState.Ready)?.version
}

internal class Launcher(
    private val app: Context,
    private val library: GameRepository,
    private val installer: RuntimeRepository,
    preferences: Lazy<PreferencesRepository>,
    private val scope: CoroutineScope,
    private val dispatchers: DispatcherProvider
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
    private val _state = MutableStateFlow(LauncherState())
    val state = _state.asStateFlow()
    private val current get() = state.value
    val global get() = current.global
    val screen get() = current.screen
    val stopping get() = current.stopping
    private val sessionId get() = current.sessionId

    private val messages = MutableSharedFlow<String?>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val notices = messages.asSharedFlow()
    fun notifyUser(text: String?) { messages.tryEmit(text) }
    fun dismissLogs() = _state.update { it.copy(logs = null) }

    // Replay the latest handoff across pause/recreation until the resumed host claims it.
    private val requests = MutableSharedFlow<GameScreen?>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val navigation = requests.asSharedFlow()
    fun showGame(value: GameScreen) {
        if (value !== screen || stopping || current.pending != null) return
        _state.update { it.copy(pending = value) }
        requests.tryEmit(value)
    }

    private fun clearRequest() {
        _state.update { it.copy(pending = null) }
        requests.tryEmit(null)
    }

    fun claimScreen(value: GameScreen): Boolean {
        if (value !== current.pending) return false
        clearRequest()
        return value === screen && !stopping
    }

    private fun operation(label: String, task: suspend () -> Unit) {
        if (current.busy != null || job?.isCompleted == false) return
        _state.update { it.copy(busy = label) }
        notifyUser(null)
        job = scope.launch {
            try {
                when (val result = appResult { task() }) {
                    is AppResult.Success -> Unit
                    is AppResult.Failure -> {
                        if (current.runtime == RuntimeState.Checking) _state.update { it.copy(runtime = RuntimeState.Failed(result.error)) }
                        notifyUser(result.error.message)
                    }
                }
            } finally {
                _state.update { it.copy(busy = null, runtime = if (it.runtime == RuntimeState.Checking) RuntimeState.Missing else it.runtime) }
            }
        }
    }

    private suspend fun refresh() {
        val games = withContext(dispatchers.io) { library.list() }
        _state.update { it.copy(games = games) }
        val storage = withContext(dispatchers.io) {
            listOf("运行时" to "ulfalib", "游戏" to "games", "前缀" to "prefixes").joinToString("  ·  ") { (label, path) ->
                val dir = File(root, path)
                "$label ${Formatter.formatFileSize(app, if (dir.exists()) dir.bytesUsed() else 0)}"
            }
        }
        _state.update { it.copy(storage = storage) }
    }

    init {
        operation("正在读取游戏库") {
            val global = withContext(dispatchers.io) {
                RuntimeProcessGuard.clear(app)
                installer.recover()
                if (work.exists()) work.removeTree()
                if (envFile.isFile) envFile.readText() else ""
            }
            _state.update { it.copy(global = global) }
            refresh()
            if (withContext(dispatchers.io) { File(root, "ulfalib").isDirectory }) {
                _state.update { it.copy(busy = "正在校验 ULFAlib") }
                checkRuntime()
            }
        }
    }

    private suspend fun checkRuntime() {
        _state.update { it.copy(runtime = RuntimeState.Checking) }
        val version = withContext(dispatchers.io) { installer.verify() }
        _state.update { it.copy(runtime = RuntimeState.Ready(version)) }
    }

    fun verify() = operation("正在校验 ULFAlib") { checkRuntime() }

    fun save(game: Game) = operation("正在保存配置") {
        withContext(dispatchers.io) { library.save(game) }
        _state.update { state -> state.copy(games = state.games.map { if (it.id == game.id) game else it }) }
    }

    fun remove(game: Game) = operation("正在删除游戏") {
        withContext(dispatchers.io) { library.delete(game) }
        refresh()
    }

    fun saveGlobal(value: String) = operation("正在保存环境变量") {
        Session.environment(value)
        withContext(dispatchers.io) { atomicText(envFile, value) }
        _state.update { it.copy(global = value) }
        notifyUser("已保存全局环境变量")
    }

    fun readLogs() = operation("正在读取日志") {
        val text = withContext(dispatchers.io) { log.tail() }
        _state.update { it.copy(logs = text) }
    }
    fun clearLogs() = operation("正在清空日志") {
        withContext(dispatchers.io) { log.clear() }
        dismissLogs()
        notifyUser("已清空本次及上次日志")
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
        if (target == ImportTarget.Runtime) _state.update { it.copy(runtime = RuntimeState.Checking) }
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
                is ImportState.RuntimeInstalled -> _state.update { it.copy(runtime = RuntimeState.Ready(status.version)) }
                is ImportState.GameInstalled -> {
                    val game = status.game
                    notifyUser("已导入 ${game.entry.title}" + if (game.entry.hasWinhttpLoader)
                        "，检测到 winhttp.dll，可在游戏配置中开启 BepInEx / Doorstop" else "")
                }
            }
        } finally {
            refresh()
        }
    }

    fun play(game: Game, start: (Context, String) -> Unit) = operation(game.entry.title) {
        check(current.version != null) { "请先导入并校验运行时" }
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Unit>()
        completion = done
        request = game
        val started = SystemClock.elapsedRealtime()
        _state.update { it.copy(started = started, session = SessionState.Starting(id)) }
        try {
            start(app, id)
            done.await()
        } finally {
            clearRequest()
            _state.update { it.copy(session = SessionState.Idle, phase = null) }
            request = null
            completion = null
            owner = null
            refresh()
        }
    }

    fun claim(id: String, service: SessionOwner): Game? {
        if (sessionId != id || owner != null || stopping) return null
        owner = service
        return request
    }

    fun progress(id: String, next: LaunchPhase) = main.post {
        if (sessionId == id && !stopping) _state.update { it.copy(phase = next) }
    }

    fun ready(value: GameScreen) {
        val starting = current.session as? SessionState.Starting ?: return
        _state.update { it.copy(session = SessionState.Running(starting.id, value)) }
        showGame(value)
    }

    fun ended(id: String, error: Throwable?) {
        if (sessionId != id) return
        if (!stopping && error != null) notifyUser(error.message ?: error.javaClass.simpleName)
        completion?.complete(Unit)
    }

    fun stop(id: String) {
        if (sessionId != id || stopping) return
        _state.update { it.copy(session = SessionState.Stopping(id, it.screen)) }
        clearRequest()
        owner?.end() ?: ended(id, null)
    }
}
