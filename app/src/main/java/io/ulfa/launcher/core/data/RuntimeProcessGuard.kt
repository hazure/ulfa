package io.ulfa.launcher.core.data

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import io.ulfa.launcher.core.util.AppLogger
import java.io.File
import kotlinx.coroutines.delay

internal object RuntimeProcessGuard {
    private const val TAG = "ULFA_PROCESS_GUARD"
    private data class Target(val pid: Int, val name: String, val start: String)

    internal fun matches(pid: Int, uid: Int, self: Int, owner: Int, game: String, names: List<String>): String? {
        if (pid <= 1 || pid == self || uid != owner) return null
        if (game.removeSuffix(":game") in names) return null
        return names.map { it.substringAfterLast('/').trim() }.firstOrNull { name ->
            name == game || name == "libulfa.so" || name.startsWith("wine", true)
        }
    }

    suspend fun clear(context: Context) {
        val uid = Process.myUid()
        val self = Process.myPid()
        val game = context.packageName + ":game"
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val proc = File("/proc")
        fun inspect(pid: Int, knownGame: Boolean): Target? {
            if (pid <= 1 || pid == self) return null
            val dir = File(proc, pid.toString())
            fun read(name: String) = runCatching { File(dir, name).readText() }.getOrNull()
            val status = read("status") ?: run {
                val owned = runCatching { Os.stat(dir.path).st_uid == uid }.getOrDefault(false)
                check(!owned && (!knownGame || !dir.exists())) { "无法核验游戏进程 UID，已中止操作" }
                return null
            }
            val ids = status.lineSequence().firstOrNull { it.startsWith("Uid:") }?.substringAfter(':')
                ?.trim()?.split(Regex("\\s+")) ?: return null
            if (ids.size < 2 || ids.any { it.toIntOrNull() != uid }) return null
            val comm = read("comm").orEmpty().trim()
            val args = read("cmdline").orEmpty().split('\u0000')
            val name = matches(pid, uid, self, uid, game, listOf(comm, args.first()) +
                if (knownGame) listOf(game) else emptyList()) ?: return null
            val start = read("stat")?.substringAfterLast(") ")?.split(' ')?.getOrNull(19)
            check(start != null || !dir.exists()) { "无法核验进程 $pid，已中止操作" }
            return Target(pid, name, start ?: return null)
        }
        val deadline = SystemClock.elapsedRealtime() + 3000
        var empty = false
        while (true) {
            val known = am.runningAppProcesses.orEmpty().filter { it.uid == uid && it.pid != self && it.processName == game }
                .map { it.pid }.toSet()
            val pids = checkNotNull(proc.list()) { "无法检查残留进程，已中止操作" }.mapNotNull { it.toIntOrNull() }.toSet()
            check(self in pids) { "无法枚举应用进程，已中止操作" }
            val targets = (pids + known).mapNotNull { inspect(it, it in known) }
            if (targets.isEmpty() && empty) {
                AppLogger.i(TAG, "已确认没有残留游戏进程")
                return
            }
            empty = targets.isEmpty()
            for (target in targets) {
                if (inspect(target.pid, target.pid in known) != target) continue
                try {
                    Os.kill(target.pid, OsConstants.SIGKILL)
                    AppLogger.i(TAG, "SIGKILL pid=${target.pid} name=${target.name}")
                } catch (e: android.system.ErrnoException) {
                    if (e.errno != OsConstants.ESRCH && inspect(target.pid, target.pid in known) == target) {
                        AppLogger.w(TAG, "killProcess pid=${target.pid} name=${target.name}", e)
                        Process.killProcess(target.pid)
                    }
                }
            }
            val left = deadline - SystemClock.elapsedRealtime()
            check(left > 0) { "清理游戏进程超时，已中止操作：${targets.joinToString { "${it.pid} ${it.name}" }}" }
            delay(minOf(100L, left))
        }
    }
}
