package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.content.Context
import androidx.core.content.edit
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** 待编译应用。 */
data class DexoptApp(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
)

enum class DexoptScope(
    private val labelZh: String,
    private val descriptionZh: String,
    val includeSystem: Boolean,
) {
    CURRENT_USER("用户应用", "只编译第三方（非系统）应用", false),
    ALL_USERS_SYSTEM("全部应用", "包含系统应用，耗时更长", true);

    val label: String get() = T(labelZh)
    val description: String get() = T(descriptionZh)
}

enum class DexoptMode(val cmd: String, private val labelZh: String, private val descriptionZh: String) {
    QUICKEN("quicken", "快速", "只做必要的校验与快速编译，速度最快"),
    SPEED_PROFILE("speed-profile", "热点", "按配置文件编译热点代码，日常推荐"),
    SPEED("speed", "全量", "全量 AOT 编译，占用空间最大、启动最快");

    val label: String get() = T(labelZh)
    val description: String get() = T(descriptionZh)
}

enum class DexoptThreads(val value: Int, private val labelZh: String) {
    // 注意：所有成员都只能保存中文原文，由 getter 在读取时翻译。
    // 不能在构造参数里写 T("…")：枚举是静态单例，初始化时求值一次，切换语言后不会再变。
    SYSTEM(-1, "系统档位"),
    TWO(2, "2 线程"),
    FOUR(4, "4 线程"),
    EIGHT(8, "8 线程"),
    ALL(0, "全开");

    val label: String get() = T(labelZh)
}

/** 一次编译任务；持久化到 files/dexopt/job.json，中断后可继续。 */
data class DexoptJob(
    val id: String,
    val packages: List<String>,
    val labels: Map<String, String>,
    val mode: String,
    val threads: Int,
    val scope: String,
    val done: List<String> = emptyList(),
    val failed: Map<String, String> = emptyMap(),
    val startedAt: Long = System.currentTimeMillis(),
    val status: String = "running",
) {
    val finished: Boolean get() = status == "finished"
    fun remaining(): List<String> = packages.filterNot { it in done || failed.containsKey(it) }
}

data class DexoptRuntime(
    val running: Boolean = false,
    val jobId: String? = null,
    val total: Int = 0,
    val done: Int = 0,
    val failed: Int = 0,
    val currentLabel: String? = null,
    val currentPackage: String? = null,
    val message: String? = null,
    val finishedAt: Long? = null,
    /** 线程设置的实际结果：`setprop` 失败时提示「该 ROM 可能忽略」，而不是假装生效。 */
    val threadNote: String? = null,
)

object DexoptStore {

    private fun file(context: Context): File =
        File(context.filesDir, "dexopt").apply { mkdirs() }.resolve("job.json")

    fun load(context: Context): DexoptJob? = runCatching {
        val f = file(context)
        if (!f.isFile) return null
        val json = JSONObject(f.readText())
        val packages = json.optJSONArray("packages")?.let { array ->
            (0 until array.length()).map { array.optString(it) }
        }.orEmpty()
        if (packages.isEmpty()) return null
        val labels = json.optJSONObject("labels")?.let { obj ->
            buildMap { obj.keys().forEach { put(it, obj.optString(it)) } }
        }.orEmpty()
        val done = json.optJSONArray("done")?.let { array ->
            (0 until array.length()).map { array.optString(it) }
        }.orEmpty()
        val failed = json.optJSONObject("failed")?.let { obj ->
            buildMap { obj.keys().forEach { put(it, obj.optString(it)) } }
        }.orEmpty()
        DexoptJob(
            id = json.optString("id"),
            packages = packages,
            labels = labels,
            mode = json.optString("mode", "speed-profile"),
            threads = json.optInt("threads", -1),
            scope = json.optString("scope", "CURRENT_USER"),
            done = done,
            failed = failed,
            startedAt = json.optLong("startedAt"),
            status = json.optString("status", "paused"),
        )
    }.getOrNull()

    fun save(context: Context, job: DexoptJob) {
        runCatching {
            val json = JSONObject().apply {
                put("id", job.id)
                put("mode", job.mode)
                put("threads", job.threads)
                put("scope", job.scope)
                put("startedAt", job.startedAt)
                put("status", job.status)
                put("packages", org.json.JSONArray(job.packages))
                put("done", org.json.JSONArray(job.done))
                put("labels", JSONObject().apply { job.labels.forEach { (k, v) -> put(k, v) } })
                put("failed", JSONObject().apply { job.failed.forEach { (k, v) -> put(k, v) } })
            }
            file(context).writeText(json.toString())
        }
    }

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }
}

/** 列出可编译的应用（含系统应用）。 */
suspend fun listDexoptApps(context: Context, includeSystem: Boolean): List<DexoptApp> {
    val pm = context.packageManager
    @Suppress("DEPRECATION")
    val packages = pm.getInstalledPackages(0)
    return packages.mapNotNull { info ->
        val appInfo: ApplicationInfo = info.applicationInfo ?: return@mapNotNull null
        val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        if (isSystem && !includeSystem) return@mapNotNull null
        DexoptApp(
            packageName = info.packageName,
            label = runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault(info.packageName),
            isSystem = isSystem,
        )
    }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
}

/**
 * dex2oat 编译执行器：`cmd package compile` + 临时 `setprop dalvik.vm.dex2oat-threads`。
 * 任务逐包执行并持久化，中断后可从剩余包继续。
 */
object DexoptRunner {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(DexoptRuntime())
    val state: StateFlow<DexoptRuntime> = _state.asStateFlow()

    private var runningJob: Job? = null

    @Volatile
    private var cancelled = false

    /**
     * 「还在跑」要包括 cancel 之后的收尾阶段。
     *
     * `Job.cancel()` 之后 isActive 立刻变 false，但旧协程可能还阻塞在 `Shell.su` 的
     * `waitFor`（最长 600s）里；直到那条 su 返回才会进 finally 还原属性、写 job.json。
     * 收尾期若放行新任务，旧协程迟到的 finally 会覆盖新任务的属性/状态/报告 ——
     * 所以这里用 isCompleted（真正跑完才算结束），new start 必须等旧任务彻底收尾。
     */
    fun isRunning(): Boolean = runningJob?.let { !it.isCompleted } ?: false

    /**
     * 启动编译任务。上一轮还在收尾（取消后阻塞在 su 里）时返回 false，调用方需要提示用户稍候。
     */
    fun start(context: Context, job: DexoptJob): Boolean {
        if (isRunning()) return false
        cancelled = false
        val appContext = context.applicationContext
        // 落盘放进 IO 协程：start() 由界面线程调用，不能在这里同步读写 job.json。
        // 状态判定与 runningJob 赋值仍在调用线程同步完成，快速连点不会并发穿透。
        runningJob = scope.launch {
            withContext(Dispatchers.IO) { DexoptStore.save(appContext, job.copy(status = "running")) }
            runJob(appContext, job)
        }
        return true
    }

    suspend fun cancel(context: Context) {
        cancelled = true
        runningJob?.cancel()
        _state.value = _state.value.copy(running = false, message = T("已暂停"))
        // job.json 读写放到 IO：取消操作可能来自界面线程。
        withContext(Dispatchers.IO) {
            val job = DexoptStore.load(context)
            if (job != null) DexoptStore.save(context, job.copy(status = "paused"))
        }
    }

    private suspend fun runJob(context: Context, initial: DexoptJob) {
        val mode = DexoptMode.entries.firstOrNull { it.name == initial.mode } ?: DexoptMode.SPEED_PROFILE
        val threads = DexoptThreads.entries.firstOrNull { it.value == initial.threads } ?: DexoptThreads.SYSTEM

        val packages = initial.remaining()
        val total = packages.size

        val threadValue = when (threads) {
            DexoptThreads.SYSTEM -> null
            DexoptThreads.ALL -> Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            else -> threads.value
        }
        // 原值必须走 root 读：应用身份读 dalvik.* 属性可能被 SELinux 拒掉，拿不到原值就只能瞎猜 0。
        // 读失败（null）就不动属性 —— 避免「改了却还原不回去」；空串（""）是合法的「未设置」。
        val originalThreads: String? = if (threadValue != null) readPropAsRoot(THREADS_PROP) else null
        // setprop 不是所有 ROM 都生效，这里读一下真实结果；失败要在界面上说清楚。
        val threadNote: String? = when {
            threadValue == null -> null
            originalThreads == null -> {
                DiagLog.warn("dexopt", "读取 $THREADS_PROP 失败，已跳过线程设置")
                T("无法读取当前线程属性，已跳过线程档位（不影响编译）")
            }
            else -> {
                // 先落盘「待还原」记录：进程被杀时会在下次启动补写回去，不会一直停在本次档位。
                savePendingThreadsRestore(context, originalThreads)
                val applied = Shell.su("setprop $THREADS_PROP ${shQuote(threadValue.toString())}")
                if (applied.ok) {
                    null
                } else {
                    clearPendingThreadsRestore(context)
                    DiagLog.warn("dexopt", "线程设置未生效：${applied.brief()}")
                    T("线程设置未生效，该 ROM 可能忽略 dalvik.vm.dex2oat-threads")
                }
            }
        }

        // su 超时只会杀掉本端的 su 客户端，root 侧命令还会继续跑（多个 dex2oat 并发）。
        // 用 toybox timeout 让 root 侧进程自己到点被 KILL；设备没有 timeout 时退回原命令。
        val timeoutProbe = Shell.su("command -v timeout >/dev/null 2>&1 && echo YES || echo NO")
        val timeoutPrefix = if (timeoutProbe.ok && !timeoutProbe.truncated && timeoutProbe.out.contains("YES")) {
            "timeout -s KILL 600 "
        } else {
            ""
        }

        // 本次运行的计数从 0 开始；job.done/failed 保持历史累计用于持久化。
        // 若直接沿用 initial.done.size，继续任务时会出现「已完成 > 需要编译」。
        var doneCount = 0
        var failedCount = 0
        _state.value = DexoptRuntime(
            running = true,
            jobId = initial.id,
            total = total,
            done = 0,
            failed = 0,
            message = tf("准备编译 %s 个应用", packages.size),
            threadNote = threadNote,
        )

        var job = initial
        try {
            for ((index, pkg) in packages.withIndex()) {
                if (cancelled) break
                val label = job.labels[pkg] ?: pkg
                _state.value = _state.value.copy(
                    currentPackage = pkg,
                    currentLabel = label,
                    done = doneCount,
                    failed = failedCount,
                )
                var lastError: String? = null
                // `cmd package compile` 不支持 `--user`（会报 unknown option 导致每次都失败），
                // 去掉后默认编译当前用户，命令才能真正执行。
                val result = Shell.su(
                    "${timeoutPrefix}cmd package compile -m ${shQuote(mode.cmd)} -f ${shQuote(pkg)}",
                    timeoutMs = 630_000L,
                )
                if (!result.ok) lastError = result.brief().take(400)
                job = if (lastError == null) {
                    doneCount++
                    job.copy(done = job.done + pkg)
                } else {
                    failedCount++
                    job.copy(failed = job.failed + (pkg to lastError))
                }
                // 节流落盘：几百个包时逐个写 job.json 没有意义，每 5 个 + 结束各写一次即可。
                if ((index + 1) % 5 == 0 || index == packages.lastIndex) {
                    DexoptStore.save(context, job)
                }
                _state.value = _state.value.copy(
                    done = doneCount,
                    failed = failedCount,
                    message = tf("已处理 %s/%s", index + 1, packages.size),
                )
            }
        } finally {
            if (threadValue != null && originalThreads != null) {
                // 用户取消时协程已不 active，suspend 的 Shell.su 会立刻抛 CancellationException，
                // 还原语句被跳过 → dalvik.vm.dex2oat-threads 停留在本次档位。用 NonCancellable 保证写回去。
                withContext(NonCancellable) {
                    restoreThreadsProp(originalThreads)
                    clearPendingThreadsRestore(context)
                }
            }
            val finalJob = job.copy(status = if (cancelled) "paused" else "finished")
            DexoptStore.save(context, finalJob)
            if (!cancelled) {
                // 编译完成：写入一份报告，记录本次任务的完整情况。
                DexoptReportStore.append(
                    context,
                    DexoptReport(
                        id = finalJob.id.toLongOrNull() ?: System.currentTimeMillis(),
                        startedAt = finalJob.startedAt,
                        finishedAt = System.currentTimeMillis(),
                        scope = finalJob.scope,
                        mode = finalJob.mode,
                        threads = finalJob.threads,
                        total = finalJob.packages.size,
                        done = finalJob.done.size,
                        failed = finalJob.failed.size,
                        failedDetail = finalJob.failed,
                    ),
                )
            }
            _state.value = _state.value.copy(
                running = false,
                currentLabel = null,
                currentPackage = null,
                finishedAt = System.currentTimeMillis(),
                message = if (cancelled) T("已暂停") else T("编译完成"),
            )
        }
    }

    private const val THREADS_PROP = "dalvik.vm.dex2oat-threads"
    private const val PREFS_NAME = "dexopt_prefs"
    private const val KEY_PENDING_THREADS = "dex2oat_threads_pending_restore"

    /** root 身份读属性：返回 null = 读取失败（此时不动属性）；"" = 属性未设置（合法状态）。 */
    private suspend fun readPropAsRoot(name: String): String? {
        val r = Shell.su("getprop $name")
        // 截断 / 超时的输出不能当原值用，否则还原时会写回一个残缺值。
        if (!r.ok || r.truncated) return null
        return r.out.trim()
    }

    private fun pendingPrefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun savePendingThreadsRestore(context: Context, original: String) {
        pendingPrefs(context).edit { putString(KEY_PENDING_THREADS, original) }
    }

    private fun clearPendingThreadsRestore(context: Context) {
        pendingPrefs(context).edit { remove(KEY_PENDING_THREADS) }
    }

    /**
     * 把 [THREADS_PROP] 还原为原值。原值是空串（设备本来没设这个属性）时写回空串；
     * 若该 ROM 拒绝写空串，退回写 0（自动档）并记一条日志。
     */
    private suspend fun restoreThreadsProp(original: String) {
        val quoted = if (original.isEmpty()) "''" else shQuote(original)
        Shell.su("setprop $THREADS_PROP $quoted")
        val now = readPropAsRoot(THREADS_PROP)
        if (now == null) {
            DiagLog.warn("dexopt", "线程属性还原后回读失败（期望 ${original.ifEmpty { "<未设置>" }}）")
            if (original.isEmpty()) Shell.su("setprop $THREADS_PROP 0")
            return
        }
        if (now == original) {
            DiagLog.info("dexopt", "线程属性已还原 ${original.ifEmpty { "<未设置>" }}")
        } else {
            DiagLog.warn("dexopt", "线程属性还原不一致：期望 ${original.ifEmpty { "<未设置>" }}，实际 $now")
            if (original.isEmpty()) Shell.su("setprop $THREADS_PROP 0")
        }
    }

    /**
     * 进程被杀时 finally 没跑到，会留下「待还原」记录 —— 下次启动时补写回去，
     * 避免设备的线程档位一直停在本次设置上（直到重启都影响后续 dex2oat）。
     */
    fun recoverPendingThreadsRestore(context: Context) {
        val prefs = pendingPrefs(context)
        if (!prefs.contains(KEY_PENDING_THREADS)) return
        val original = prefs.getString(KEY_PENDING_THREADS, null) ?: return
        scope.launch {
            if (isRunning()) return@launch
            withContext(NonCancellable) {
                restoreThreadsProp(original)
                clearPendingThreadsRestore(context)
            }
        }
    }
}

/** dex2oat 的编译参数（范围 / 模式 / 线程）持久化，下次进入页面恢复上次选择。 */
object DexoptPrefs {
    private const val NAME = "dexopt_prefs"

    fun loadScope(context: Context): DexoptScope =
        DexoptScope.entries.firstOrNull { it.name == prefs(context).getString("scope", null) }
            ?: DexoptScope.CURRENT_USER

    fun loadMode(context: Context): DexoptMode =
        DexoptMode.entries.firstOrNull { it.name == prefs(context).getString("mode", null) }
            ?: DexoptMode.SPEED_PROFILE

    fun loadThreads(context: Context): DexoptThreads =
        DexoptThreads.entries.firstOrNull { it.value == prefs(context).getInt("threads", -1) }
            ?: DexoptThreads.SYSTEM

    fun save(context: Context, scope: DexoptScope, mode: DexoptMode, threads: DexoptThreads) {
        prefs(context).edit {
            putString("scope", scope.name)
            putString("mode", mode.name)
            putInt("threads", threads.value)
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
}

/** 一次编译的完成报告。 */
data class DexoptReport(
    val id: Long,
    val startedAt: Long,
    val finishedAt: Long,
    val scope: String,
    val mode: String,
    val threads: Int,
    val total: Int,
    val done: Int,
    val failed: Int,
    val failedDetail: Map<String, String> = emptyMap(),
)

/** 编译报告持久化，最多保留最近 50 条。 */
object DexoptReportStore {
    private fun file(context: Context): File =
        File(context.filesDir, "dexopt").apply { mkdirs() }.resolve("reports.json")

    fun load(context: Context): List<DexoptReport> = runCatching {
        val f = file(context)
        if (!f.isFile) return emptyList()
        val arr = org.json.JSONArray(f.readText())
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val failedDetail = o.optJSONObject("failedDetail")?.let { obj ->
                buildMap { obj.keys().forEach { put(it, obj.optString(it)) } }
            }.orEmpty()
            DexoptReport(
                id = o.optLong("id"),
                startedAt = o.optLong("startedAt"),
                finishedAt = o.optLong("finishedAt"),
                scope = o.optString("scope"),
                mode = o.optString("mode"),
                threads = o.optInt("threads"),
                total = o.optInt("total"),
                done = o.optInt("done"),
                failed = o.optInt("failed"),
                failedDetail = failedDetail,
            )
        }
    }.getOrDefault(emptyList()).let { list ->
        // 旧版本在同一个任务「中断后继续」时会写入多条同 id 的报告，
        // 同 id 的列表项在 LazyColumn 里 key 重复会直接闪退。
        // 这里按 id 去重并保留最后一条（最新状态），历史脏数据也能正常显示。
        list.reversed().distinctBy { it.id }.reversed()
    }

    fun append(context: Context, report: DexoptReport) {
        runCatching {
            // 同一个任务「暂停后继续」再完成一次时，报告 id 会和上次相同。
            // 直接追加会让列表出现重复 key，LazyColumn 组合时抛
            // "Key ... was already used" 并闪退，所以这里按 id 覆盖。
            val list = (load(context).filterNot { it.id == report.id } + report).takeLast(50)
            val arr = org.json.JSONArray()
            list.forEach { r ->
                arr.put(org.json.JSONObject().apply {
                    put("id", r.id)
                    put("startedAt", r.startedAt)
                    put("finishedAt", r.finishedAt)
                    put("scope", r.scope)
                    put("mode", r.mode)
                    put("threads", r.threads)
                    put("total", r.total)
                    put("done", r.done)
                    put("failed", r.failed)
                    put("failedDetail", org.json.JSONObject().apply { r.failedDetail.forEach { (k, v) -> put(k, v) } })
                })
            }
            file(context).writeText(arr.toString())
        }
    }
}
