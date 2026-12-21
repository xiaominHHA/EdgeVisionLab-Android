package pro.edgevision.lab

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import java.io.File

data class ProcessResourceSnapshot(
    val pid: Int,
    val cpuPercent: Double?,
    val pssMb: Double?,
    val threadCount: Int?,
)

data class ResourceTelemetry(
    val main: ProcessResourceSnapshot? = null,
    val worker: ProcessResourceSnapshot? = null,
    val cpuHistory: List<Float> = emptyList(),
    val sampledAtNs: Long? = null,
    val sampledMode: BackendMode? = null,
)

/**
 * Samples real Linux/Android per-process OS telemetry for processes owned by this application UID:
 * - CPU % from /proc/<pid>/stat (utime + stime delta over elapsed wall time)
 * - Kernel thread count from /proc/<pid>/status (Threads:)
 * - Memory PSS (MB) from Debug.getMemoryInfo / ActivityManager.getProcessMemoryInfo
 *
 * Returns null fields rather than fabricated defaults whenever a metric cannot be sampled yet.
 */
internal class ProcessResourceSampler(context: Context) {
    private val activityManager = context.getSystemService(ActivityManager::class.java)
    private val clockTicksPerSecond = runCatching {
        Os.sysconf(OsConstants._SC_CLK_TCK).takeIf { it > 0 }
    }.getOrNull()

    private data class CpuMark(val ticks: Long, val wallNs: Long)
    private val previousCpu = HashMap<Int, CpuMark>()

    fun sample(mainPid: Int, workerPid: Int?): Pair<ProcessResourceSnapshot, ProcessResourceSnapshot?> {
        val pids = if (workerPid != null && workerPid != mainPid) intArrayOf(mainPid, workerPid) else intArrayOf(mainPid)
        val pssByPid = readPssMb(pids)
        val mainSnap = sampleOne(mainPid, pssByPid[mainPid])
        val workerSnap = if (workerPid != null && workerPid != mainPid) {
            sampleOne(workerPid, pssByPid[workerPid])
        } else {
            null
        }
        // Evict stale worker PIDs from delta map
        previousCpu.keys.retainAll(pids.toSet())
        return mainSnap to workerSnap
    }

    private fun sampleOne(pid: Int, pssMb: Double?): ProcessResourceSnapshot {
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val ticks = readProcCpuTicks(pid)
        val cpuPct = if (ticks != null && clockTicksPerSecond != null) {
            val prev = previousCpu.put(pid, CpuMark(ticks, nowNs))
            if (prev != null && nowNs > prev.wallNs && ticks >= prev.ticks) {
                val deltaCpuSec = (ticks - prev.ticks).toDouble() / clockTicksPerSecond.toDouble()
                val deltaWallSec = (nowNs - prev.wallNs).toDouble() / 1_000_000_000.0
                (deltaCpuSec / deltaWallSec * 100.0).coerceAtLeast(0.0)
            } else {
                null
            }
        } else {
            previousCpu.remove(pid)
            null
        }
        val threads = readThreadCount(pid)
        return ProcessResourceSnapshot(
            pid = pid,
            cpuPercent = cpuPct,
            pssMb = pssMb,
            threadCount = threads,
        )
    }

    private fun readPssMb(pids: IntArray): Map<Int, Double> {
        val out = HashMap<Int, Double>(pids.size)
        if (pids.size == 1 && pids[0] == Process.myPid()) {
            val info = Debug.MemoryInfo()
            Debug.getMemoryInfo(info)
            if (info.totalPss > 0) out[pids[0]] = info.totalPss / 1024.0
            return out
        }
        val infos = runCatching { activityManager?.getProcessMemoryInfo(pids) }.getOrNull()
        if (infos != null && infos.size == pids.size) {
            for (i in pids.indices) {
                val pssKb = infos[i].totalPss
                if (pssKb > 0) out[pids[i]] = pssKb / 1024.0
            }
        } else if (Process.myPid() in pids) {
            val info = Debug.MemoryInfo()
            Debug.getMemoryInfo(info)
            if (info.totalPss > 0) out[Process.myPid()] = info.totalPss / 1024.0
        }
        return out
    }

    private fun readProcCpuTicks(pid: Int): Long? = runCatching {
        val text = File("/proc/$pid/stat").readText()
        val closeParen = text.lastIndexOf(')')
        if (closeParen < 0 || closeParen + 2 >= text.length) return null
        // Fields after ") " start at field 3 (state); utime is field 14 (index 11), stime is field 15 (index 12)
        val fields = text.substring(closeParen + 2).trim().split(' ')
        if (fields.size <= 12) return null
        val utime = fields[11].toLongOrNull() ?: return null
        val stime = fields[12].toLongOrNull() ?: return null
        utime + stime
    }.getOrNull()

    private fun readThreadCount(pid: Int): Int? = runCatching {
        File("/proc/$pid/status").useLines { lines ->
            lines.firstOrNull { it.startsWith("Threads:") }
                ?.substringAfter("Threads:")
                ?.trim()
                ?.toIntOrNull()
        }
    }.getOrNull()
}
