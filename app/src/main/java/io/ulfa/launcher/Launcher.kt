package io.ulfa.launcher

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.compose.runtime.*
import io.ulfa.launcher.data.*
import io.ulfa.launcher.logging.RuntimeLog
import io.ulfa.launcher.runtime.*
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID

// One owner per UI process, including while the Activity is recreated or behind the game.
internal class Launcher private constructor(private val app: Context) {
    companion object {
        private var instance: Launcher? = null
        fun get(context: Context) = instance ?: Launcher(context.applicationContext).also { instance = it }
    }
    private val root = app.filesDir
    val preferences by lazy { LauncherPreferences(app) }
    val dragSettings = io.ulfa.launcher.display.DragSettings(app)
    private val library = Library(root)
    private val installer = RuntimeInstaller(root)
    private val envFile = File(root, "environment.txt")
    private val log = RuntimeLog(root)
    private val work = File(root, ".import")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())
    private var job: Job? = null
    private var completion: CompletableDeferred<Unit>? = null
    private var request: Game? = null
    private var owner: ContainerSessionService? = null
    var screen by mutableStateOf<GameScreen?>(null)
        private set
    var games by mutableStateOf(emptyList<Game>())
        private set
    var global by mutableStateOf("")
        private set
    var version by mutableStateOf<String?>(null)
        private set
    var storage by mutableStateOf("")
        private set
    var busy by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
    var logs by mutableStateOf<String?>(null)
    var sessionId by mutableStateOf<String?>(null)
        private set
    var started by mutableLongStateOf(0L)
        private set
    var phase by mutableStateOf<LaunchPhase?>(null)
        private set
    var pending by mutableStateOf<GameScreen?>(null)
    var stopping by mutableStateOf(false)
        private set

    private fun operation(label: String, task: suspend () -> Unit) {
        if (busy != null || job?.isCompleted == false) return
        busy = label
        notice = null
        job = scope.launch {
            try {
                task()
            } catch (e: Exception) {
                notice = e.message ?: e.javaClass.simpleName
            } finally {
                busy = null
            }
        }
    }

    private suspend fun refresh() {
        games = withContext(Dispatchers.IO) { library.list() }
        storage = withContext(Dispatchers.IO) {
            listOf("运行时" to "ulfalib", "游戏" to "games", "前缀" to "prefixes").joinToString("  ·  ") { (label, path) ->
                val dir = File(root, path)
                "$label ${Formatter.formatFileSize(app, if (dir.exists()) dir.bytesUsed() else 0)}"
            }
        }
    }

    init {
        operation("正在读取游戏库") {
            global = withContext(Dispatchers.IO) {
                RuntimeProcessGuard.clear(app)
                installer.recover()
                if (work.exists()) work.removeTree()
                if (envFile.isFile) envFile.readText() else ""
            }
            refresh()
            if (File(root, "ulfalib").isDirectory) {
                busy = "正在校验 ULFAlib"
                version = withContext(Dispatchers.IO) { installer.verify() }
            }
        }
    }

    fun verify() = operation("正在校验 ULFAlib") {
        version = null
        version = withContext(Dispatchers.IO) { installer.verify() }
    }

    fun save(game: Game) = operation("正在保存配置") {
        withContext(Dispatchers.IO) { library.save(game) }
        games = games.map { if (it.id == game.id) game else it }
    }

    fun remove(game: Game) = operation("正在删除游戏") {
        withContext(Dispatchers.IO) { library.delete(game) }
        refresh()
    }

    fun saveGlobal(value: String) = operation("正在保存环境变量") {
        Session.environment(value)
        withContext(Dispatchers.IO) { atomicText(envFile, value) }
        global = value
        notice = "已保存全局环境变量"
    }

    fun readLogs() = operation("正在读取日志") { logs = withContext(Dispatchers.IO) { log.tail() } }
    fun clearLogs() = operation("正在清空日志") {
        withContext(Dispatchers.IO) { log.clear() }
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

    fun install(uri: Uri, runtime: Boolean) = operation(if (runtime) "正在导入并校验运行时" else "正在解压并识别游戏") {
        val defaults = preferences.value
        if (runtime) version = null
        try {
            val status = withContext(Dispatchers.IO) {
                RuntimeProcessGuard.clear(app)
                if (work.exists()) work.removeTree()
                check(work.mkdir())
                try {
                    val archive = copy(uri)
                    if (runtime) installer.install(archive, work) else {
                        val game = library.install(archive, work, defaults.input, defaults.filter)
                        "已导入 ${game.entry.title}" + if (game.entry.hasWinhttpLoader)
                            "，检测到 winhttp.dll，可在游戏配置中开启 BepInEx / Doorstop" else ""
                    }
                } finally {
                    work.removeTree()
                }
            }
            if (runtime) version = status else notice = status
        } finally {
            refresh()
        }
    }

    fun play(game: Game) = operation(game.entry.title) {
        check(version != null) { "请先导入并校验运行时" }
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Unit>()
        completion = done
        request = game
        started = SystemClock.elapsedRealtime()
        sessionId = id
        try {
            ContainerSessionService.start(app, id)
            done.await()
        } finally {
            pending = null
            screen = null
            sessionId = null
            request = null
            completion = null
            owner = null
            phase = null
            stopping = false
            refresh()
        }
    }

    fun claim(id: String, service: ContainerSessionService): Game? {
        if (sessionId != id || owner != null || stopping) return null
        owner = service
        return request
    }

    fun progress(id: String, next: LaunchPhase) = main.post {
        if (sessionId == id && !stopping) phase = next
    }

    fun ready(value: GameScreen) {
        screen = value
        pending = value
    }

    fun ended(id: String, error: Throwable?) {
        if (sessionId != id) return
        if (!stopping && error != null) notice = error.message ?: error.javaClass.simpleName
        completion?.complete(Unit)
    }

    fun stop(id: String) {
        if (sessionId != id || stopping) return
        stopping = true
        pending = null
        owner?.end() ?: ended(id, null)
    }
}
