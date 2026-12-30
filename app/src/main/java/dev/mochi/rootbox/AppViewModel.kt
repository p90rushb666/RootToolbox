package dev.mochi.rootbox

import dev.mochi.rootbox.i18n.I18n
import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.app.Application
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.mochi.rootbox.core.BackupEntry
import dev.mochi.rootbox.core.BackupScan
import dev.mochi.rootbox.core.BackupStore
import dev.mochi.rootbox.core.DexoptApp
import dev.mochi.rootbox.core.DexoptJob
import dev.mochi.rootbox.core.DexoptMode
import dev.mochi.rootbox.core.DexoptPrefs
import dev.mochi.rootbox.core.DexoptReport
import dev.mochi.rootbox.core.DexoptReportStore
import dev.mochi.rootbox.core.DexoptRunner
import dev.mochi.rootbox.core.Formats
import dev.mochi.rootbox.core.DexoptRuntime
import dev.mochi.rootbox.core.DexoptScope
import dev.mochi.rootbox.core.DexoptService
import dev.mochi.rootbox.core.DexoptStore
import dev.mochi.rootbox.core.DexoptThreads
import dev.mochi.rootbox.core.DiagLog
import dev.mochi.rootbox.core.listDexoptApps
import dev.mochi.rootbox.core.InstallResult
import dev.mochi.rootbox.core.isKeepAliveComponent
import dev.mochi.rootbox.core.keepAliveShortComponent
import dev.mochi.rootbox.core.KeyboxDetail
import dev.mochi.rootbox.core.KeyboxExpiryPlanner
import dev.mochi.rootbox.core.KeyboxExpiryReminder
import dev.mochi.rootbox.core.KeyboxInspector
import dev.mochi.rootbox.core.KeyboxInstaller
import dev.mochi.rootbox.core.KeyboxMeta
import dev.mochi.rootbox.core.KeyboxParser
import dev.mochi.rootbox.core.KeyboxSecurityLevel
import dev.mochi.rootbox.core.ModuleLoadChecker
import dev.mochi.rootbox.core.ModuleLoadStatus
import dev.mochi.rootbox.core.ModuleFamily
import dev.mochi.rootbox.core.TargetAutoSelector
import dev.mochi.rootbox.core.TargetDecision
import dev.mochi.rootbox.core.ModuleUpdateChecker
import dev.mochi.rootbox.core.CatalogDownload
import dev.mochi.rootbox.core.CatalogDownloadStore
import dev.mochi.rootbox.core.CatalogIndex
import dev.mochi.rootbox.core.CatalogModule
import dev.mochi.rootbox.core.ModuleCatalogStore
import dev.mochi.rootbox.core.ModuleRelease
import dev.mochi.rootbox.core.ModuleUpdateItem
import dev.mochi.rootbox.core.RevocationStore
import dev.mochi.rootbox.core.RkpBrand
import dev.mochi.rootbox.core.RkpProtocol
import dev.mochi.rootbox.core.RkpRunResult
import dev.mochi.rootbox.core.RkpSelfSign
import dev.mochi.rootbox.core.RkpUi
import dev.mochi.rootbox.core.DownloadedModule
import dev.mochi.rootbox.core.ModuleDownloadStore
import dev.mochi.rootbox.core.AppUpdateChecker
import dev.mochi.rootbox.core.AttestationAdvice
import dev.mochi.rootbox.core.AttestationChecker
import dev.mochi.rootbox.core.AttestationResult
import dev.mochi.rootbox.core.RootChecker
import dev.mochi.rootbox.core.RootInfo
import dev.mochi.rootbox.core.Shell
import dev.mochi.rootbox.core.TrickyStoreScan
import dev.mochi.rootbox.core.TrickyStoreScanner
import dev.mochi.rootbox.data.AppLanguage
import dev.mochi.rootbox.data.AppSettings
import dev.mochi.rootbox.data.AppearanceStyle
import dev.mochi.rootbox.data.DarkMode
import dev.mochi.rootbox.data.PaletteAlgorithm
import dev.mochi.rootbox.data.TopBarStyle
import dev.mochi.rootbox.data.DownloadCancelledException
import dev.mochi.rootbox.data.Http
import dev.mochi.rootbox.data.friendlyNetworkError
import dev.mochi.rootbox.data.InstallPreview
import dev.mochi.rootbox.data.KeyboxCacheStore
import dev.mochi.rootbox.data.KeyboxFavoritesStore
import dev.mochi.rootbox.data.KeyboxItem
import dev.mochi.rootbox.data.KeyboxRepository
import dev.mochi.rootbox.data.KeyboxSecurityRecord
import dev.mochi.rootbox.data.KeyboxSecurityStore
import dev.mochi.rootbox.data.SettingsStore
import dev.mochi.rootbox.data.SourceResult
import dev.mochi.rootbox.data.keyboxSecurityFingerprint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Locale

/** 密钥检测刷新按钮的最短旋转时间：缓存命中时也要转够这么久，避免「点了没刷新」的错觉。 */
private const val MIN_ATTEST_SPIN_MS = 800L

data class InstallUi(    val uid: String,
    val name: String,
    val phase: String,
    val fraction: Float,
    val running: Boolean,
    val result: InstallResult? = null,
    /** 替换 / 恢复成功后的自动认证验证（不落盘，仅本次会话）。 */
    val attestation: InstallAttestationUi? = null,
)

/** 安装或备份恢复后的自动认证验证状态。 */
data class InstallAttestationUi(
    val running: Boolean = true,
    /** 本次操作前会话内已有的最后一次检测结果；仅用于前后对比，不落盘。 */
    val before: AttestationResult? = null,
    val after: AttestationResult? = null,
    val advice: List<String> = emptyList(),
    val error: String? = null,
)

/** 模块更新检查页的完整状态。 */
data class ModuleUpdateUi(
    val items: List<ModuleUpdateItem> = emptyList(),
    val loading: Boolean = false,
    /** 检查进度：已完成 / 总数，用于实时进度条。 */
    val checked: Int = 0,
    val total: Int = 0,
    val error: String? = null,
    val checkedAt: Long? = null,
    val files: List<DownloadedModule> = emptyList(),
    /** 正在下载的模块 id -> 进度。 */
    val downloading: Map<String, DownloadProgress> = emptyMap(),
)

/** dex2oat 编译页的状态。 */
data class DexoptUi(
    /** 全部应用（含系统），编译对象按 [scope] 过滤。 */
    val apps: List<DexoptApp> = emptyList(),
    val loadingApps: Boolean = false,
    val scope: DexoptScope = DexoptScope.CURRENT_USER,
    val mode: DexoptMode = DexoptMode.SPEED_PROFILE,
    val threads: DexoptThreads = DexoptThreads.SYSTEM,
    val runtime: DexoptRuntime = DexoptRuntime(),
    val savedJob: DexoptJob? = null,
    val reports: List<DexoptReport> = emptyList(),
    val error: String? = null,
) {
    /** 当前范围要编译的应用。 */
    val scopedApps: List<DexoptApp> get() = apps.filter { scope.includeSystem || !it.isSystem }
}

/** 模块下载页的状态。 */
data class CatalogUi(
    val index: CatalogIndex = CatalogIndex(1, null, emptyList(), emptyList()),
    val indexSource: String = T("内置"),
    val indexAt: Long = 0L,
    val loadingIndex: Boolean = false,
    /** 索引文件是否已就绪（本地缓存 / 内置副本 / 联网更新任一完成）；就绪前分类不可进入。 */
    val indexReady: Boolean = false,
    val releases: Map<String, ModuleRelease> = emptyMap(),
    val loadingReleases: Boolean = false,
    val releaseChecked: Int = 0,
    val releaseTotal: Int = 0,
    val error: String? = null,
    val downloading: Map<String, DownloadProgress> = emptyMap(),
    val files: List<CatalogDownload> = emptyList(),
)

data class DownloadProgress(
    val name: String,
    val read: Long,
    val total: Long,
    val fraction: Float,
)

/** 密钥详情页对某一条目的解析状态（按条目 uid 缓存，避免每次进入都重新下载解析）。 */
sealed interface KeyboxDetailState {
    data object Loading : KeyboxDetailState

    /** 解析成功；[bytes] 是下载到的原始文件，用于安装、分享与保存。 */
    data class Ready(
        val detail: dev.mochi.rootbox.core.KeyboxDetail,
        val bytes: ByteArray,
    ) : KeyboxDetailState {
        val xml: String get() = bytes.toString(Charsets.UTF_8)
    }

    /** 该来源不提供直链（页面需人机验证），应用内拿不到 keybox.xml 原文。 */
    data object Unavailable : KeyboxDetailState

    data class Error(val message: String) : KeyboxDetailState
}

/** 密钥库列表中 evoker 条目的安全等级解析状态；只影响列表的小徽章，不阻塞列表揭晓。 */
sealed interface KeyboxSecurityState {
    data object Loading : KeyboxSecurityState

    /** 已解析完成；[level] 为 null 表示格式/字段无法识别（不是网络失败）。 */
    data class Resolved(val level: KeyboxSecurityLevel?) : KeyboxSecurityState
}

/** 替换目标自动判定需要用户介入的情况。 */
enum class TargetAlert { CONFLICT, DUAL_ENABLED }

data class AppState(
    val rootChecking: Boolean = true,
    val root: RootInfo? = null,
    val scanning: Boolean = false,
    val scan: TrickyStoreScan? = null,
    val targetPath: String? = null,
    /** 需要用户确认的目标异常；非空时由根部弹窗，确认后用 consumeTargetAlert 清除。 */
    val targetAlert: TargetAlert? = null,
    val currentMeta: KeyboxMeta? = null,
    /** 当前设备 keybox 的完整解析（证书链 + RKP 字段），供「与当前设备对比」使用。 */
    val currentDetail: KeyboxDetail? = null,
    /** 正在读取/解析当前 keybox：首页合并卡片在首次启动时显示填充动画。 */
    val keyboxLoading: Boolean = false,
    val currentError: String? = null,
    val sources: List<SourceResult> = emptyList(),
    val keysLoading: Boolean = false,
    val keysLoadedOnce: Boolean = false,
    val refreshDone: Int = 0,
    val refreshTotal: Int = 2,
    /** 密钥库加载进度：已加载完成（含机型来源解析）/ 全部条目数；keysTotal=0 表示还在拉来源列表。 */
    val keysReady: Int = 0,
    val keysTotal: Int = 0,
    val showArchived: Boolean = false,
    /** 密钥详情页：uid → 解析状态。 */
    val keyboxDetails: Map<String, KeyboxDetailState> = emptyMap(),
    /** 密钥库列表：favoriteKey → 安全等级状态（仅 evoker，后台渐进解析，不阻塞首屏）。 */
    val keyboxSecurity: Map<String, KeyboxSecurityState> = emptyMap(),
    /** 收藏的密钥稳定键集合（见 KeyboxItem.favoriteKey）。 */
    val keyboxFavorites: Set<String> = emptySet(),
    /** 离线缓存统计：条目数 / 占用字节数。 */
    val keyboxCacheCount: Int = 0,
    val keyboxCacheBytes: Long = 0L,
    val install: InstallUi? = null,
    val message: String? = null,
    /** 阶段 A 产物：预览中就绪但尚未写入。 */
    val preview: InstallPreview? = null,
    val previewLoading: Boolean = false,
    val backups: BackupScan? = null,
    val backupsLoading: Boolean = false,
    val moduleLoad: ModuleLoadStatus? = null,
    val moduleLoadChecking: Boolean = false,
    val attestation: AttestationResult? = null,
    val attestationRunning: Boolean = false,
    /** 当前 keybox 到期提醒的下一次触发时间；未开启或读不到 keybox 时为 null。 */
    val expiryReminderNextAt: Long? = null,
    /** 吊销列表缓存：最近一次成功拉取的时间与条目数（0 表示从未拉取）。 */
    val revocationAt: Long = 0L,
    val revocationCount: Int = 0,
    val revocationUpdating: Boolean = false,
    /** 关于页「检查更新」状态。 */
    val appUpdate: dev.mochi.rootbox.core.AppUpdateUi = dev.mochi.rootbox.core.AppUpdateUi(),
    /** 冷启动自动检查到的新版本；全局弹窗关闭后清空，与关于页手动检查互不干扰。 */
    val startupUpdate: dev.mochi.rootbox.core.AppRelease? = null,
    val moduleUpdates: ModuleUpdateUi = ModuleUpdateUi(),
    val catalog: CatalogUi = CatalogUi(),
    val dexopt: DexoptUi = DexoptUi(),
    val rkp: RkpUi = RkpUi(),
) {
    val allItems: List<KeyboxItem> get() = sources.flatMap { it.items }
}

/** 模块安装包常见 10~30 MB；沿用默认 8 MB 上限会把多数真实模块挡在门外。 */
private const val MODULE_DOWNLOAD_MAX_BYTES = 256L * 1024 * 1024

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsStore = SettingsStore(application)

    private val _settings = MutableStateFlow(settingsStore.load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _state = MutableStateFlow(
        AppState(
            showArchived = _settings.value.showArchivedByDefault,
            rkp = RkpUi(autoOverwrite = _settings.value.rkpAutoOverwrite),
        ),
)
    val state: StateFlow<AppState> = _state.asStateFlow()

    /**
     * 系统设置（无障碍、通知等）可能被 Root 或用户在系统设置里改动，页面需要重新读一次真实状态。
     *
     * 单独用一条 StateFlow 而不是塞进 [AppState]：这个信号变化频率低，但语义上只服务少数页面，
     * 混进 AppState 会让所有订阅者跟着重组。
     */
    private val _systemStateTick = MutableStateFlow(0)
    val systemStateTick: StateFlow<Int> = _systemStateTick.asStateFlow()

    private fun bumpSystemState() {
        _systemStateTick.update { it + 1 }
    }

    /** 预览阶段下载的字节只存在这里，不落盘、不写日志。 */
    private var pendingBytes: ByteArray? = null

    /** 最近一次成功写入的 SHA-256，用于模块加载检测的对照。 */

    init {
        // 恢复上次的编译参数与报告。读盘全部放 IO：init 跑在主线程，而且不能在
        // _state.update {} 的 lambda 里读盘（CAS 重试会重复执行、重复读盘）。
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val scope0 = DexoptPrefs.loadScope(app)
            val mode0 = DexoptPrefs.loadMode(app)
            val threads0 = DexoptPrefs.loadThreads(app)
            val reports0 = DexoptReportStore.load(app)
            // 首页的「N 大类 · M 个模块」来自索引：先把内置/缓存索引读进来（不联网），
            // 否则首页在用户第一次打开模块下载前拿不到分类与模块数量。
            val cachedIndex = runCatching { ModuleCatalogStore.loadIndex(app) }.getOrNull()
            val favorites0 = KeyboxFavoritesStore.load(app)
            val cacheStats0 = KeyboxCacheStore.stats(app)
            val settings0 = _settings.value
            val reminderNext0 = KeyboxExpiryReminder.rescheduleFromStore(
                app,
                settings0.keyboxExpiryReminder,
                settings0.keyboxReminderDays,
            )
            _state.update {
                it.copy(
                    keyboxFavorites = favorites0,
                    keyboxCacheCount = cacheStats0.count,
                    keyboxCacheBytes = cacheStats0.bytes,
                    expiryReminderNextAt = reminderNext0,
                    dexopt = it.dexopt.copy(
                        scope = scope0,
                        mode = mode0,
                        threads = threads0,
                        reports = reports0,
                    ),
                    catalog = if (cachedIndex != null && it.catalog.index.modules.isEmpty()) {
                        it.catalog.copy(
                            index = cachedIndex.index,
                            indexSource = cachedIndex.source,
                            indexAt = cachedIndex.fetchedAt,
                        )
                    } else {
                        it.catalog
                    },
                )
            }
        }
        // dex2oat 执行器是单例，界面只镜像它的状态；编译结束（running 由 true 变 false）时刷新报告。
        viewModelScope.launch {
            var wasRunning = false
            DexoptRunner.state.collect { runtime ->
                _state.update { it.copy(dexopt = it.dexopt.copy(runtime = runtime)) }
                if (wasRunning && !runtime.running) {
                    val reports = withContext(Dispatchers.IO) { DexoptReportStore.load(getApplication()) }
                    _state.update { it.copy(dexopt = it.dexopt.copy(reports = reports)) }
                }
                wasRunning = runtime.running
            }
        }
    }

    private var started = false

    /** 只接受两个固定替换目标；旧版本保存的自定义路径一律忽略，回退到自动选择。 */
    private fun validSavedTarget(): String? = _settings.value.savedTarget?.takeIf {
        it == dev.mochi.rootbox.core.TrickyStoreScanner.TS_TARGET ||
            it == dev.mochi.rootbox.core.TrickyStoreScanner.OMK_TARGET
    }

    /** 记录上次界面语言，语言切换导致 Activity 重建后刷新已缓存的本地化状态。 */
    private var localeSyncedLang: I18n.Lang? = null

    fun syncLocaleStateIfNeeded() {
        val lang = I18n.language
        val previous = localeSyncedLang
        localeSyncedLang = lang
        if (previous == null || previous == lang) return
        // 状态里缓存了已翻译文案的字段（提示消息、keybox 错误、模块检测结论）必须清掉，
        // 否则切换语言后重建界面仍会看到上一种语言的旧文本；进入对应页面时会按新语言重算。
        _state.update { it.copy(message = null, currentError = null, moduleLoad = null) }
        if (started || _state.value.root != null) {
            refreshRoot()
            if (_state.value.attestation != null && !_state.value.attestationRunning) runAttestation()
        }
    }

    fun start() {
        // 配置变化/重组会再次调用 start；用一次性标记保证只有真正的冷启动才自动检测。
        if (started) return
        started = true
        refreshRevocationInfo()
        if (_settings.value.autoCheckUpdate) checkUpdateOnStartup()
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { DexoptStore.load(getApplication()) }
            _state.update { it.copy(dexopt = it.dexopt.copy(savedJob = saved)) }
        }
        if (_settings.value.autoCheckRoot) {
            refreshRoot()
            runAttestation()
        } else {
            viewModelScope.launch { prepareWithoutRootProbe() }
        }
    }

    /** 第一次进入密钥库时按需拉取，之后不再重复触发。 */
    fun ensureKeysLoaded() {
        if (_state.value.keysLoadedOnce || _state.value.keysLoading) return
        loadKeys()
    }

    private suspend fun prepareWithoutRootProbe() {
        _state.update { it.copy(rootChecking = false, root = null) }
        scanModule(false)
    }

    fun refreshRoot() {
        viewModelScope.launch { refreshAll() }
    }

    suspend fun refreshAll() {
        _state.update { it.copy(rootChecking = true) }
        val info = RootChecker.detect()
        _state.update { it.copy(rootChecking = false, root = info) }
        scanModule(info.granted)
    }

    fun rescan() {
        // 单飞：扫描/模块检测进行中再点不重复起协程（按钮同时会禁用并转圈）。
        if (_state.value.scanning || _state.value.moduleLoadChecking || _state.value.rootChecking) return
        if (_state.value.root?.granted != true) {
            // 之前可能还没授权 / 授权超时：重新检测一次 Root，别拿旧的「未授权」去查模块。
            _state.update { it.copy(rootChecking = true) }
            viewModelScope.launch { refreshAll() }
        } else {
            viewModelScope.launch { scanModule(true) }
        }
    }

    private suspend fun scanModule(granted: Boolean) {
        if (!granted) {
            val empty = TrickyStoreScan(
                module = dev.mochi.rootbox.core.ModuleInfo(false, null, null, null, null, null),
                candidates = emptyList(),
                defaultTarget = TrickyStoreScanner.PRIMARY_TARGET,
                warnings = listOf(T("未获得 Root 权限，无法读取 /data/adb")),
            )
            val saved = validSavedTarget()
            _state.update {
                it.copy(
                    scan = empty,
                    scanning = false,
                    keyboxLoading = false,
                    targetPath = saved ?: empty.defaultTarget,
                    targetAlert = null,
                    message = T("无法确认当前生效的模块家族，替换目标保持不变"),
                    currentMeta = null,
                    currentDetail = null,
                )
            }
            // 未授权时也刷新模块状态（给出当前语言下的原因），避免「重新检测」没有反馈。
            checkModuleLoad()
            return
        }
        if (_state.value.scanning) return
        _state.update { it.copy(scanning = true, moduleLoadChecking = true, keyboxLoading = true) }
        try {
            // 模块安装/启用/运行状态只由 ModuleLoadChecker 检测一次；
            // 候选 keybox 与模块信息都复用这一次结果，不再各自跑一套 pid / module.prop 逻辑。
            val load = ModuleLoadChecker.check(_state.value.root)
            _state.update { it.copy(moduleLoad = load, moduleLoadChecking = false) }
            val scan = TrickyStoreScanner.scan(load)
            val previousFamily = _settings.value.lastRunningFamily
            when (val decision = TargetAutoSelector.decide(load)) {
                is TargetDecision.Active -> {
                    val changed = previousFamily != null && previousFamily != decision.family
                    val label = if (decision.family == ModuleFamily.TRICKY_STORE) load.tsLabel else load.omkLabel
                    if (_settings.value.savedTarget != decision.path || previousFamily != decision.family) {
                        updateSettings {
                            it.copy(
                                savedTarget = decision.path,
                                lastRunningFamily = decision.family,
                            )
                        }
                    }
                    _state.update {
                        it.copy(
                            scan = scan,
                            targetPath = decision.path,
                            targetAlert = if (load.bothEnabled) TargetAlert.DUAL_ENABLED else null,
                            message = if (changed) tf("已根据运行中的模块自动切换替换目标：%s", label) else it.message,
                        )
                    }
                    loadCurrentKeybox(decision.path)
                }
                TargetDecision.Conflict -> {
                    val target = validSavedTarget()
                        ?: _state.value.targetPath?.takeIf { KeyboxInstaller.targetPathError(it) == null }
                        ?: scan.defaultTarget
                    _state.update {
                        it.copy(
                            scan = scan,
                            targetPath = target,
                            targetAlert = TargetAlert.CONFLICT,
                        )
                    }
                    loadCurrentKeybox(target)
                }
                TargetDecision.Uncertain -> {
                    val target = validSavedTarget()
                        ?: _state.value.targetPath?.takeIf { KeyboxInstaller.targetPathError(it) == null }
                        ?: scan.defaultTarget
                    _state.update {
                        it.copy(
                            scan = scan,
                            targetPath = target,
                            targetAlert = if (load.bothEnabled) TargetAlert.DUAL_ENABLED else null,
                            message = T("无法确认当前生效的模块家族，替换目标保持不变"),
                        )
                    }
                    loadCurrentKeybox(target)
                }
            }
        } finally {
            _state.update { it.copy(scanning = false, moduleLoadChecking = false) }
        }
    }

    private suspend fun loadCurrentKeybox(path: String) {
        _state.update { it.copy(keyboxLoading = true) }
        try {
            // 必须走 base64 二进制通道：`cat` 经 String(UTF-8) 时非法 UTF-8 字节会被替换成 U+FFFD，
            // 解析结果与摘要都会失真。sensitive：输出是完整 keybox（含私钥），不进诊断日志。
            val result = Shell.su("base64 ${quotePath(path)} 2>/dev/null | tr -d '\\n'", sensitive = true)
            if (!result.ok || result.truncated) {
                val reason = if (result.truncated) T("读取输出超过上限") else result.brief()
                _state.update { it.copy(currentMeta = null, currentDetail = null, currentError = tf("读取失败：%s", reason)) }
                return
            }
            if (result.out.isBlank()) {
                _state.update { it.copy(currentMeta = null, currentDetail = null, currentError = T("文件为空或不存在")) }
                return
            }
            // 解码 + 解析（含私钥↔证书签名验签）都放到 IO，别压主线程。
            // 同时生成详情解析（证书链 / RKP 字段），供「与当前设备对比」使用。
            val parsed = withContext(Dispatchers.IO) {
                val bytes = runCatching {
                    android.util.Base64.decode(result.out.trim(), android.util.Base64.DEFAULT)
                }.getOrNull()
                if (bytes == null || bytes.isEmpty()) {
                    null
                } else {
                    val meta = KeyboxParser.parse(bytes)
                    meta to runCatching { KeyboxInspector.inspect(bytes) }.getOrNull()
                }
            }
            if (parsed == null) {
                _state.update { it.copy(currentMeta = null, currentDetail = null, currentError = T("读取失败：内容不是有效的 base64")) }
                return
            }
            val (meta, detail) = parsed
            _state.update { it.copy(currentMeta = meta, currentDetail = detail, currentError = meta.error) }
        } finally {
            _state.update { it.copy(keyboxLoading = false) }
            // 当前 keybox 可能被替换/续期/删除：同步到期提醒（指纹变化会重置已提醒档位）。
            syncKeyboxExpiryReminder()
        }
    }

    /** 切换写入目标；路径不合法时返回 false（原因已写进 state.message 自动弹出）。 */
    fun selectTarget(path: String): Boolean {
        // 写入目标是 root 级路径，这里先拦一道；真正的写入边界（KeyboxInstaller.install）
        // 会用同一份规则再校验一次（targetPathError），UI 不再是唯一防线。
        val error = KeyboxInstaller.targetPathError(path)
        if (error != null) {
            _state.update { it.copy(message = tf("路径不合法：%s", error)) }
            return false
        }
        updateSettings { it.copy(savedTarget = path) }
        _state.update { it.copy(targetPath = path) }
        viewModelScope.launch {
            loadCurrentKeybox(path)
            loadBackups()
        }
        return true
    }

    fun loadKeys() {
        if (_state.value.keysLoading) return
        viewModelScope.launch { refreshKeys() }
    }

    suspend fun refreshKeys() {
        if (_state.value.keysLoading) return
        _state.update {
            it.copy(
                keysLoading = true,
                refreshDone = 0,
                refreshTotal = 2,
                keysReady = 0,
                keysTotal = 0,
            )
        }
        val loaded = KeyboxRepository.loadAll { done, total ->
            _state.update { it.copy(refreshDone = done, refreshTotal = total) }
        }

        // 机型来源在临时数据上补全，全部就绪后再一次性写进 state：
        // 冷启动不会先出现没品牌的密钥，手动刷新也不会让品牌胶囊后补或闪加载块。
        val pending = loaded.flatMap { it.items }.filter { it.rkpBrand == null && it.rkpLookup != null }
        val total = loaded.sumOf { it.items.size }
        val readyBase = total - pending.size
        _state.update { it.copy(keysTotal = total, keysReady = readyBase) }

        val resolvedBrands = java.util.concurrent.ConcurrentHashMap<String, RkpBrand>()
        if (pending.isNotEmpty()) {
            val gate = Semaphore(BRAND_ENRICH_CONCURRENCY)
            val completed = java.util.concurrent.atomic.AtomicInteger(0)
            coroutineScope {
                pending.forEach { item ->
                    val lookup = item.rkpLookup ?: return@forEach
                    launch {
                        val brand = try {
                            gate.withPermit { KeyboxRepository.resolveBrand(lookup) }
                        } catch (t: kotlinx.coroutines.CancellationException) {
                            throw t
                        } catch (t: Throwable) {
                            DiagLog.warn("rkp", "补查设备来源异常（${item.name}）：${t.message}")
                            null
                        }
                        if (brand != null) resolvedBrands[item.uid] = brand
                        val loadedCount = (readyBase + completed.incrementAndGet()).coerceAtMost(total)
                        _state.update { it.copy(keysReady = loadedCount) }
                    }
                }
            }
        }

        val finalSources = if (resolvedBrands.isEmpty()) {
            loaded
        } else {
            loaded.map { source ->
                if (source.items.none { resolvedBrands.containsKey(it.uid) }) return@map source
                source.copy(
                    items = source.items.map { item ->
                        val brand = resolvedBrands[item.uid]
                        if (brand != null && item.rkpBrand == null) {
                            item.copy(rkpBrand = brand, rkpLookup = null)
                        } else {
                            item
                        }
                    },
                )
            }
        }
        _state.update {
            it.copy(
                sources = finalSources,
                keysLoading = false,
                keysLoadedOnce = true,
                keysReady = total,
                keysTotal = total,
            )
        }
        startKeyboxSecurityResolution(finalSources)
    }

    /**
     * 列表揭晓后在后台补全 evoker 条目的安全等级：先显示本地持久化结果，未命中的再逐条下载/读取缓存。
     *
     * 这里不放进 refreshKeys 的等待链：首屏仍只等列表与机型品牌，慢网络不会拖住密钥揭晓，也不影响冷启动。
     */
    private fun startKeyboxSecurityResolution(sources: List<SourceResult>) {
        keyboxSecurityJob?.cancel()
        val items = sources.flatMap { it.items }.filter {
            it.sourceId == KeyboxRepository.EVOKER_ID && it.downloadUrl != null
        }
        if (items.isEmpty()) {
            _state.update { it.copy(keyboxSecurity = emptyMap()) }
            return
        }
        val app = getApplication<Application>()
        keyboxSecurityJob = viewModelScope.launch {
            val stored = withContext(Dispatchers.IO) { KeyboxSecurityStore.load(app) }
            val fingerprints = items.associate { it.favoriteKey to keyboxSecurityFingerprint(it) }
            val initial = LinkedHashMap<String, KeyboxSecurityState>()
            val pending = ArrayList<KeyboxItem>()
            for (item in items) {
                val cached = stored[item.favoriteKey]
                if (cached != null && cached.fingerprint == fingerprints[item.favoriteKey]) {
                    initial[item.favoriteKey] = KeyboxSecurityState.Resolved(cached.level)
                } else {
                    initial[item.favoriteKey] = KeyboxSecurityState.Loading
                    pending.add(item)
                }
            }
            _state.update { it.copy(keyboxSecurity = initial) }
            if (pending.isEmpty()) return@launch
            val gate = Semaphore(KEYBOX_SECURITY_CONCURRENCY)
            coroutineScope {
                pending.forEach { item ->
                    launch {
                        gate.withPermit {
                            try {
                                val url = item.downloadUrl ?: return@withPermit
                                val bytes = withContext(Dispatchers.IO) {
                                    KeyboxCacheStore.read(app, item.favoriteKey)
                                } ?: Http.getBytes(url)
                                val detail = withContext(Dispatchers.IO) { KeyboxInspector.inspect(bytes) }
                                val record = KeyboxSecurityRecord(
                                    fingerprint = fingerprints[item.favoriteKey] ?: keyboxSecurityFingerprint(item),
                                    level = detail.securityLevel,
                                )
                                withContext(Dispatchers.IO) {
                                    KeyboxSecurityStore.update(app, item.favoriteKey, record)
                                }
                                _state.update {
                                    it.copy(
                                        keyboxSecurity = it.keyboxSecurity + (
                                            item.favoriteKey to KeyboxSecurityState.Resolved(record.level)
                                            ),
                                    )
                                }
                            } catch (t: CancellationException) {
                                throw t
                            } catch (t: Throwable) {
                                DiagLog.warn(
                                    "keybox",
                                    "Failed to resolve list security level for ${item.name}: ${t.javaClass.simpleName}: ${t.message}",
                                )
                                _state.update {
                                    if (it.keyboxSecurity[item.favoriteKey] is KeyboxSecurityState.Loading) {
                                        it.copy(keyboxSecurity = it.keyboxSecurity - item.favoriteKey)
                                    } else {
                                        it
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- 密钥详情

    private val keyboxDetailJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private var keyboxSecurityJob: Job? = null

    /**
     * 打开密钥详情：优先读本地离线缓存，没有才下载 keybox.xml（约 5KB）并解析证书链与 RKP 预配信息。
     *
     * 结果按条目 uid 缓存在 [AppState.keyboxDetails] 里，同一条目再次进入不重复下载；
     * 下载成功的原文同时写入磁盘缓存（[KeyboxCacheStore]，上限 16MB），断网也能进详情；
     * [force] 跳过缓存重新下载。没有直链的来源（kowx712 需人机验证）直接标为 Unavailable。
     */
    fun loadKeyboxDetail(item: KeyboxItem, force: Boolean = false) {
        val existing = _state.value.keyboxDetails[item.uid]
        if (!force && existing != null && existing !is KeyboxDetailState.Error) return
        val url = item.downloadUrl
        if (url == null) {
            if (existing !is KeyboxDetailState.Unavailable) {
                _state.update {
                    it.copy(keyboxDetails = it.keyboxDetails + (item.uid to KeyboxDetailState.Unavailable))
                }
            }
            return
        }
        if (keyboxDetailJobs[item.uid]?.isActive == true) return
        _state.update {
            it.copy(keyboxDetails = it.keyboxDetails + (item.uid to KeyboxDetailState.Loading))
        }
        keyboxDetailJobs[item.uid] = viewModelScope.launch {
            val app = getApplication<Application>()
            try {
                // 1) 非强制刷新时先查离线缓存：命中则直接解析，不再联网。
                if (!force) {
                    val cached = withContext(Dispatchers.IO) { KeyboxCacheStore.read(app, item.favoriteKey) }
                    if (cached != null) {
                        val detail = withContext(Dispatchers.IO) { KeyboxInspector.inspect(cached) }
                        _state.update {
                            it.copy(keyboxDetails = it.keyboxDetails + (item.uid to KeyboxDetailState.Ready(detail, cached)))
                        }
                        rememberKeyboxSecurity(app, item, detail.securityLevel)
                        DiagLog.info("keybox", "详情命中离线缓存 ${item.name}（${cached.size}B）")
                        return@launch
                    }
                }
                // 2) 联网下载并解析，成功后写入离线缓存（并按上限淘汰最久未用条目）。
                val bytes = Http.getBytes(url)
                val (detail, stats) = withContext(Dispatchers.IO) {
                    val d = KeyboxInspector.inspect(bytes)
                    d to KeyboxCacheStore.write(app, item.favoriteKey, bytes)
                }
                _state.update {
                    it.copy(
                        keyboxDetails = it.keyboxDetails + (item.uid to KeyboxDetailState.Ready(detail, bytes)),
                        keyboxCacheCount = stats.count,
                        keyboxCacheBytes = stats.bytes,
                    )
                }
                rememberKeyboxSecurity(app, item, detail.securityLevel)
            } catch (t: CancellationException) {
                throw t
            } catch (t: Throwable) {
                DiagLog.warn("keybox", "读取详情失败 ${item.name}：${t.javaClass.simpleName}: ${t.message}")
                _state.update {
                    it.copy(
                        keyboxDetails = it.keyboxDetails + (
                            item.uid to KeyboxDetailState.Error(friendlyNetworkError(t))
                            ),
                    )
                }
            }
        }
    }

    /** 详情解析出的安全等级同步到列表并持久化，避免用户已经打开详情后列表还要再下载一次。 */
    private suspend fun rememberKeyboxSecurity(app: Application, item: KeyboxItem, level: KeyboxSecurityLevel?) {
        if (item.sourceId != KeyboxRepository.EVOKER_ID) return
        val record = KeyboxSecurityRecord(keyboxSecurityFingerprint(item), level)
        withContext(Dispatchers.IO) { KeyboxSecurityStore.update(app, item.favoriteKey, record) }
        _state.update {
            it.copy(keyboxSecurity = it.keyboxSecurity + (item.favoriteKey to KeyboxSecurityState.Resolved(level)))
        }
    }

    /** 收藏 / 取消收藏：按稳定键保存在本地，列表分组内置顶显示。 */
    fun toggleKeyboxFavorite(item: KeyboxItem) {
        val key = item.favoriteKey
        val current = _state.value.keyboxFavorites
        val next = if (key in current) current - key else current + key
        val app = getApplication<Application>()
        _state.update { it.copy(keyboxFavorites = next, message = if (key in next) tf("已收藏 %s", item.name) else tf("已取消收藏 %s", item.name)) }
        viewModelScope.launch(Dispatchers.IO) { KeyboxFavoritesStore.save(app, next) }
    }

    /** 清理磁盘上的离线缓存（内存里本次会话已解析的数据不受影响）。 */
    fun clearKeyboxCache() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val (count, bytes) = withContext(Dispatchers.IO) { KeyboxCacheStore.clear(app) }
            _state.update {
                it.copy(
                    keyboxCacheCount = 0,
                    keyboxCacheBytes = 0L,
                    message = if (count > 0) tf("已清理离线缓存：%s 个文件，释放 %s", count, Formats.byteCount(bytes)) else T("离线缓存已经是空的"),
                )
            }
            DiagLog.info("keybox", "清理离线缓存：$count 个文件 ${bytes}B")
        }
    }


    /** 刷新缓存统计（设置页进入时读取一次最新值）。 */
    fun refreshKeyboxCacheStats() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) { KeyboxCacheStore.stats(app) }
            _state.update { it.copy(keyboxCacheCount = stats.count, keyboxCacheBytes = stats.bytes) }
        }
    }


    // ---------------------------------------------------------------- 安装预览（阶段 A）

    /** 下载 + 解析 + 校验，只读；不产生任何设备写入。 */
    fun prepareInstall(item: KeyboxItem) {
        val url = item.downloadUrl
        if (url == null) {
            _state.update { it.copy(message = tf("%s 需要人机验证，请用浏览器打开", item.sourceTitle)) }
            return
        }
        if (_state.value.previewLoading || _state.value.install?.running == true) {
            _state.update { it.copy(message = T("正在处理上一个安装任务，请稍候")) }
            return
        }
        val target = _state.value.targetPath
        if (target.isNullOrBlank()) {
            _state.update { it.copy(message = T("尚未确定替换目标，请先在首页选择路径")) }
            return
        }

        viewModelScope.launch {
            _state.update {
                it.copy(
                    previewLoading = true,
                    install = InstallUi(item.uid, item.name, T("下载中"), 0.02f, running = true),
                )
            }
            try {
                val bytes = Http.getBytes(url) { read, total ->
                    val fraction = if (total > 0) (read.toFloat() / total.toFloat()) * 0.9f else 0.02f
                    val label = if (total > 0) {
                        tf("下载中 %sKB / %sKB", read / 1024, total / 1024)
                    } else {
                        tf("下载中 %sKB", read / 1024)
                    }
                    _state.update { state ->
                        state.install?.let {
                            state.copy(install = it.copy(phase = label, fraction = fraction.coerceIn(0.02f, 0.9f)))
                        } ?: state
                    }
                }
                val preview = buildPreview(
                    bytes = bytes,
                    origin = item.sourceTitle,
                    fileName = item.name.ifBlank { "keybox.xml" },
                    expectedSha256 = item.sha256,
                    item = item,
                    target = target,
                )
                pendingBytes = bytes.takeIf { preview.canConfirm }
                _state.update { it.copy(previewLoading = false, install = null, preview = preview) }
                DiagLog.info("preview", "预览已生成 可确认=${preview.canConfirm} 问题=${preview.issues.size}")
            } catch (t: Throwable) {
                DiagLog.error("preview", "下载失败", t)
                _state.update {
                    it.copy(
                        previewLoading = false,
                        install = null,
                        message = tf("下载失败：%s: %s", t.javaClass.simpleName, t.message),
                    )
                }
            }
        }
    }

    /** 本地导入：用户自己选一个 xml 文件，同样先走预览。 */
    fun prepareLocalImport(uri: Uri) {
        if (_state.value.previewLoading || _state.value.install?.running == true) return
        val target = _state.value.targetPath
        if (target.isNullOrBlank()) {
            _state.update { it.copy(message = T("尚未确定替换目标，请先在首页选择路径")) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(previewLoading = true) }
            try {
                val bytes = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                        val buffer = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val read = stream.read(chunk)
                            if (read < 0) break
                            total += read
                            if (total > MAX_IMPORT_BYTES) error(tf("文件超过 %sMB", MAX_IMPORT_BYTES / 1024 / 1024))
                            buffer.write(chunk, 0, read)
                        }
                        buffer.toByteArray()
                    } ?: error(T("无法读取所选文件"))
                }
                val name = uri.lastPathSegment?.substringAfterLast('/') ?: "keybox.xml"
                val preview = buildPreview(
                    bytes = bytes,
                    origin = T("本地文件"),
                    fileName = name,
                    expectedSha256 = null,
                    item = null,
                    target = target,
                )
                pendingBytes = bytes.takeIf { preview.canConfirm }
                _state.update { it.copy(previewLoading = false, preview = preview) }
            } catch (t: Throwable) {
                DiagLog.error("preview", "本地导入失败", t)
                _state.update {
                    it.copy(
                        previewLoading = false,
                        message = tf("导入失败：%s: %s", t.javaClass.simpleName, t.message),
                    )
                }
            }
        }
    }

    /**
     * 阶段 A 的可复用前置流程：解析字节 -> 与索引哈希比对 -> 汇总预览与问题清单。
     * 任何一项不通过都会写进 [InstallPreview.issues]，让 UI 禁止进入确认态。
     */
    private suspend fun buildPreview(
        bytes: ByteArray,
        origin: String,
        fileName: String,
        expectedSha256: String?,
        item: KeyboxItem?,
        target: String,
    ): InstallPreview {
        val meta = withContext(Dispatchers.IO) { KeyboxParser.parse(bytes) }
        val current = _state.value.currentMeta
        val currentSha = readCurrentSha(target)
        val issues = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (bytes.size > MAX_IMPORT_BYTES) issues += tf("文件过大（%sKB），超出可接受范围。", bytes.size / 1024)
        if (!meta.valid) issues += tf("结构无效：%s", meta.error ?: T("未知错误"))
        if (expectedSha256.isNullOrBlank()) {
            warnings += T("来源未提供校验值，本次只做了结构与证书校验，无法确认下载内容与索引一致。")
        } else if (!expectedSha256.equals(meta.sha256, ignoreCase = true)) {
            issues += tf("SHA-256 与来源索引不一致（索引 %s… / 实际 %s…）。", expectedSha256.take(16), meta.sha256.take(16))
        }
        if (current != null && current.deviceId != null && meta.deviceId != null &&
            current.deviceId != meta.deviceId
        ) {
            warnings += tf("DeviceID 将发生变化：%s → %s。", current.deviceId, meta.deviceId)
        }
        if (current != null && current.sha256.equals(meta.sha256, ignoreCase = true)) {
            warnings += T("内容与设备上现有文件完全一致，替换不会改变任何东西。")
        }
        if (currentSha == null) {
            warnings += T("读取不到设备上的当前文件，替换时将新建。")
        }

        return InstallPreview(
            origin = origin,
            fileName = fileName,
            targetPath = target,
            meta = meta,
            expectedSha256 = expectedSha256,
            indexItem = item,
            currentMeta = current,
            currentSha = currentSha,
            issues = issues,
            warnings = warnings,
            sourceItemUid = item?.uid,
        )
    }

    private suspend fun readCurrentSha(path: String): String? {
        if (_state.value.root?.granted != true) return null
        // 同 loadCurrentKeybox：base64 二进制通道 + 截断判定，避免非法 UTF-8 字节让摘要失真。
        val result = Shell.su("base64 ${quotePath(path)} 2>/dev/null | tr -d '\\n'", sensitive = true)
        if (!result.ok || result.truncated || result.out.isBlank()) return null
        // 解码与哈希都在 IO 线程：buildPreview 的调用链可能跑在 Main dispatcher 上。
        return withContext(Dispatchers.IO) {
            val bytes = runCatching {
                android.util.Base64.decode(result.out.trim(), android.util.Base64.DEFAULT)
            }.getOrNull()
            if (bytes == null || bytes.isEmpty()) null else KeyboxMeta.sha256Hex(bytes)
        }
    }

    fun cancelPreview() {
        pendingBytes = null
        _state.update { it.copy(preview = null) }
        DiagLog.info("preview", "用户取消了预览，未写入任何内容")
    }


    /**
     * 把当前预览的 keybox 另存到公共 `Download` 目录，默认文件名 `keybox<年月日-时分秒>.xml`。
     *
     * 安全提醒：keybox 内含私钥，写到公共目录后任何具备存储读取权限的应用都可能读到它，
     * 只建议用于自己的备份 / 换机迁移；界面上的按钮旁会给出同样的提示。
     */
    fun savePreviewToDownloads() {
        val bytes = pendingBytes
        if (bytes == null) {
            _state.update { it.copy(message = T("预览内容已失效，请重新选择")) }
            return
        }
        viewModelScope.launch {
            val stamp = Formats.fileStampSeconds()
            val outcome = withContext(Dispatchers.IO) {
                // 同一秒内多次导出仍可能撞名：查一下 Download 已有文件名，冲突时追加 -2 / -3 …
                writeXmlToDownloads(bytes) { resolver -> uniqueDownloadName(resolver, "keybox$stamp") }
            }
            outcome.onSuccess { name ->
                DiagLog.info("preview", "keybox 已另存到 Download/$name（${bytes.size}B）")
                _state.update { it.copy(message = tf("已保存到 Download/%s", name)) }
            }.onFailure { t ->
                DiagLog.warn("preview", "另存到 Download 失败：${t.message}")
                _state.update { it.copy(message = tf("保存失败：%s", t.message ?: T("未知错误"))) }
            }
        }
    }

    /** 把 XML 写入公共 Download；文件名由 [nameFor] 在 IO 线程查重，失败时清理未发布文件。 */
    private fun writeXmlToDownloads(
        bytes: ByteArray,
        nameFor: (android.content.ContentResolver) -> String,
    ): Result<String> = runCatching {
        val resolver = getApplication<Application>().contentResolver
        val fileName = nameFor(resolver)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/xml")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            // 先标记 pending，写完再发布，避免其它应用读到半截文件。
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error(T("无法在 Download 目录创建文件"))
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: error(T("无法写入文件"))
            resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null,
                null,
            )
        } catch (t: Throwable) {
            // 写失败就把半成品删掉，别在 Download 里留一个坏文件。
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
        fileName
    }

    /** 公共 Download 目录里已存在的文件名集合（查询失败时返回空集合，退回基础名）。 */
    private fun downloadNames(resolver: android.content.ContentResolver): Set<String> {
        val existing = mutableSetOf<String>()
        runCatching {
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
                arrayOf("${Environment.DIRECTORY_DOWNLOADS}/"),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    cursor.getString(0)?.let { existing += it }
                }
            }
        }
        return existing
    }

    /**
     * 在公共 Download 目录里找一个不重名的文件名。
     * 查询失败（少数 ROM 不支持按 RELATIVE_PATH 过滤）时退回基础名。
     */
    private fun uniqueDownloadName(resolver: android.content.ContentResolver, base: String): String {
        val existing = downloadNames(resolver)
        if ("$base.xml" !in existing) return "$base.xml"
        var index = 2
        while ("$base-$index.xml" in existing) index++
        return "$base-$index.xml"
    }

    /**
     * 详情页「保存到 Download」用：保留官网下载的原始文件名（如 evokerrkey82.xml），
     * 重名时追加 " (1)"、" (2)" 序号。
     */
    private fun uniqueOriginalDownloadName(resolver: android.content.ContentResolver, preferred: String): String {
        val existing = downloadNames(resolver)
        if (preferred !in existing) return preferred
        val dot = preferred.lastIndexOf('.')
        val stem = if (dot > 0) preferred.substring(0, dot) else preferred
        val ext = if (dot > 0) preferred.substring(dot) else ""
        var index = 1
        while ("$stem ($index)$ext" in existing) index++
        return "$stem ($index)$ext"
    }

    /** 清洗文件名：去路径、替换文件系统非法字符，保证以 .xml 结尾。 */
    private fun sanitizeKeyboxFileName(raw: String): String {
        val cleaned = raw.substringAfterLast('/')
            .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_")
            .trim()
            .trim('.')
        val base = cleaned.ifBlank { "keybox.xml" }
        return if (base.endsWith(".xml", ignoreCase = true)) base else "$base.xml"
    }

    /**
     * 详情页「保存」：把已预下载的 keybox 原样保存到公共 Download 根目录，
     * 文件名沿用官网文件名，重名自动追加 " (1)"、" (2)"。
     */
    fun saveKeyboxToDownloads(item: KeyboxItem) {
        val ready = _state.value.keyboxDetails[item.uid] as? KeyboxDetailState.Ready
        if (ready == null) {
            _state.update { it.copy(message = T("文件尚未下载完成")) }
            return
        }
        val bytes = ready.bytes
        val preferred = sanitizeKeyboxFileName(item.name)
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                writeXmlToDownloads(bytes) { resolver -> uniqueOriginalDownloadName(resolver, preferred) }
            }
            outcome.onSuccess { name ->
                DiagLog.info("keybox", "已保存到 Download/$name（${bytes.size}B）")
                _state.update { it.copy(message = tf("已保存到 Download/%s", name)) }
            }.onFailure { t ->
                DiagLog.warn("keybox", "保存到 Download 失败：${t.message}")
                _state.update { it.copy(message = tf("保存失败：%s", t.message ?: T("未知错误"))) }
            }
        }
    }

    /** RKP 自签发成功后把内存中的 keybox 另存到公共 Download。 */
    fun saveRkpKeyboxToDownloads() {
        val result = _state.value.rkp.result
        val xml = result?.keyboxXml
        if (result?.success != true || xml.isNullOrBlank()) {
            _state.update { it.copy(message = T("当前没有可导出的 keybox")) }
            return
        }
        val bytes = xml.toByteArray(Charsets.UTF_8)
        viewModelScope.launch {
            val stamp = Formats.fileStampSeconds()
            val outcome = withContext(Dispatchers.IO) {
                writeXmlToDownloads(bytes) { resolver -> uniqueDownloadName(resolver, "rkp-keybox-$stamp") }
            }
            outcome.onSuccess { name ->
                DiagLog.info("rkp", "keybox 已另存到 Download/$name（${bytes.size}B）")
                _state.update { it.copy(message = tf("已保存到 Download/%s", name)) }
            }.onFailure { t ->
                DiagLog.warn("rkp", "另存到 Download 失败：${t.message}")
                _state.update { it.copy(message = tf("保存失败：%s", t.message ?: T("未知错误"))) }
            }
        }
    }

    /**
     * 详情页点「安装」：用点击时预下载好的字节生成校验预览（不重新下载），
     * 结果写进 [AppState.preview]，由详情页弹确认框展示；确认后复用 [confirmPreview] 写入流程。
     */
    fun prepareInstallFromCache(item: KeyboxItem) {
        val ready = _state.value.keyboxDetails[item.uid] as? KeyboxDetailState.Ready
        if (ready == null) {
            _state.update { it.copy(message = T("文件尚未下载完成")) }
            return
        }
        if (_state.value.previewLoading || _state.value.install?.running == true) {
            _state.update { it.copy(message = T("正在处理上一个安装任务，请稍候")) }
            return
        }
        val target = _state.value.targetPath
        if (target.isNullOrBlank()) {
            _state.update { it.copy(message = T("尚未确定替换目标，请先在首页选择路径")) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(previewLoading = true) }
            try {
                val preview = withContext(Dispatchers.IO) {
                    buildPreview(
                        bytes = ready.bytes,
                        origin = item.sourceTitle,
                        fileName = item.name.ifBlank { "keybox.xml" },
                        expectedSha256 = item.sha256,
                        item = item,
                        target = target,
                    )
                }
                pendingBytes = ready.bytes.takeIf { preview.canConfirm }
                _state.update { it.copy(previewLoading = false, preview = preview) }
                DiagLog.info("preview", "详情页预览已生成 可确认=${preview.canConfirm} 问题=${preview.issues.size}")
            } catch (t: Throwable) {
                DiagLog.error("preview", "详情页生成预览失败", t)
                _state.update {
                    it.copy(
                        previewLoading = false,
                        message = tf("生成预览失败：%s: %s", t.javaClass.simpleName, t.message),
                    )
                }
            }
        }
    }

    /** 阶段 B：用户确认后才真正落盘，仍走 KeyboxInstaller 的备份 -> 写入 -> 校验 -> 回滚。 */
    fun confirmPreview() {
        val preview = _state.value.preview ?: return
        val bytes = pendingBytes
        if (bytes == null) {
            _state.update { it.copy(message = T("预览内容已失效，请重新选择")) }
            return
        }
        if (!preview.canConfirm) {
            _state.update { it.copy(message = T("预览未通过校验，无法写入")) }
            return
        }
        if (_state.value.install?.running == true) return

        _state.update { it.copy(preview = null) }
        viewModelScope.launch {
            // 写入流程不能被 ViewModel 的取消打断：Activity 销毁（返回键退出、划掉任务）时
            // viewModelScope 会取消协程；停在任何两步之间都可能留下 .tmp 或「已替换未校验」。
            withContext(NonCancellable) {
                _state.update {
                    it.copy(
                        install = InstallUi(
                        uid = preview.sourceItemUid ?: "local",
                        name = preview.fileName,
                        phase = T("准备写入"),
                        fraction = 0.02f,
                        running = true,
                    ),
                )
            }
            try {
                val result = KeyboxInstaller.install(preview.targetPath, bytes) { progress ->
                    updateInstall(progress.phase, 0.05f + progress.fraction * 0.85f)
                }
                pendingBytes = null
                _state.update {
                    it.copy(
                        install = it.install?.copy(
                            running = false,
                            fraction = 1f,
                            phase = if (result.success) T("完成") else result.title,
                            result = result,
                        ),
                        message = if (result.success) T("替换完成") else result.title,
                    )
                }
                DiagLog.info("install", "结果 ${result.title}")
                scanModule(true)
                loadBackups()
                // 写入成功且校验通过后，自动跑一次认证验证（失败不阻断安装结果展示）。
                if (result.success) {
                    verifyAfterInstall(preview.sourceItemUid ?: "local", preview.fileName)
                }
                } catch (t: Throwable) {
                    DiagLog.error("install", "写入异常", t)
                    _state.update {
                        it.copy(
                            install = it.install?.copy(running = false, phase = tf("失败：%s", t.message), result = null),
                            message = tf("失败：%s: %s", t.javaClass.simpleName, t.message),
                        )
                    }
                }
            }
        }
    }

    private fun updateInstall(phase: String, fraction: Float, running: Boolean = true) {
        _state.update { state ->
            state.install?.let { state.copy(install = it.copy(phase = phase, fraction = fraction, running = running)) } ?: state
        }
    }

    /**
     * 替换 keybox 或从备份恢复成功后：自动调用与「密钥检测」页同一套 [AttestationChecker]，
     * 把结果写回安装卡片（结论 / 建议 / 会话内前后对比）并同步全局密钥检测结果。
     * 只保留本次会话内存中的对比基线，不落盘，重启即失效。
     */
    private suspend fun verifyAfterInstall(uid: String, label: String) {
        val before = _state.value.attestation
        _state.update { s ->
            val current = s.install
            if (current == null || current.uid != uid) {
                s
            } else {
                s.copy(
                    install = current.copy(
                        attestation = InstallAttestationUi(running = true, before = before),
                    ),
                    attestationRunning = true,
                )
            }
        }
        val timeoutMs = _settings.value.attestationTimeoutSec * 1000L
        val result = runCatching { AttestationChecker.check(getApplication(), timeoutMs) }
            .onFailure { DiagLog.error("attest", "替换后自动验证异常", it) }
            .getOrNull()
        _state.update { s ->
            val current = s.install
            val updatedInstall = if (current != null && current.uid == uid) {
                current.copy(
                    attestation = if (result != null) {
                        InstallAttestationUi(
                            running = false,
                            before = before,
                            after = result,
                            advice = AttestationAdvice.advice(result),
                        )
                    } else {
                        InstallAttestationUi(
                            running = false,
                            before = before,
                            error = T("认证检测异常，请到「密钥检测」页手动重试。"),
                        )
                    },
                )
            } else {
                current
            }
            s.copy(
                install = updatedInstall,
                attestation = result ?: s.attestation,
                attestationRunning = false,
                revocationAt = result?.revocationAt ?: s.revocationAt,
                revocationCount = result?.revocationCount ?: s.revocationCount,
            )
        }
        DiagLog.info(
            "attest",
            tf("替换后自动验证「%s」结论=%s 等级=%s 错误=%s", label, result?.verdict, result?.grade, result?.error),
        )
        refreshRevocationInfo()
    }

    fun dismissInstall() {
        if (_state.value.install?.running == true) return
        _state.update { it.copy(install = null) }
    }

    // ---------------------------------------------------------------- 备份中心

    fun loadBackups() {
        if (_state.value.backupsLoading) return
        viewModelScope.launch { refreshBackups() }
    }

    suspend fun refreshBackups() {
        if (_state.value.backupsLoading) return
        _state.update { it.copy(backupsLoading = true) }
        val scan = BackupStore.scan(
            targetPath = _state.value.targetPath,
            savedTarget = validSavedTarget(),
            rootAvailable = _state.value.root?.granted == true,
        )
        _state.update { it.copy(backups = scan, backupsLoading = false) }
    }

    fun restoreBackup(entry: BackupEntry) {
        if (_state.value.install?.running == true) return
        val target = _state.value.targetPath ?: return
        // 跨模块恢复（例如 TS 的备份写进 OMK 目标）允许，但必须留痕；界面确认框里会明确警告。
        val sourceModule = BackupStore.moduleOf(entry.targetPath)
        val targetModule = BackupStore.moduleOf(target)
        if (sourceModule != null && targetModule != null && sourceModule != targetModule) {
            DiagLog.warn("backup", "跨模块恢复：${entry.path}（$sourceModule）-> $target（$targetModule）")
        }
        viewModelScope.launch {
            // 同 confirmPreview：恢复也要跑完，不能被 ViewModel 销毁中途取消。
            withContext(NonCancellable) {
                _state.update {
                    it.copy(
                        install = InstallUi(
                            uid = entry.path,
                            name = entry.fileName,
                            phase = T("从备份恢复"),
                            fraction = 0.02f,
                            running = true,
                        ),
                    )
                }
                val result = BackupStore.restore(target, entry) { progress ->
                    updateInstall(progress.phase, 0.05f + progress.fraction * 0.85f)
                }
                _state.update {
                    it.copy(
                        install = it.install?.copy(
                            running = false,
                            fraction = 1f,
                            phase = if (result.success) T("恢复完成") else result.title,
                            result = result,
                        ),
                        message = if (result.success) T("已从备份恢复") else result.title,
                    )
                }
                loadCurrentKeybox(target)
                refreshBackups()
                checkModuleLoad()
                if (result.success) verifyAfterInstall(entry.path, entry.fileName)
            }
        }
    }

    fun deleteBackups(entries: List<BackupEntry>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            val (removed, failures) = BackupStore.delete(entries)
            refreshBackups()
            _state.update {
                it.copy(
                    message = if (failures.isEmpty()) {
                        tf("已删除 %s 个备份", removed)
                    } else {
                        tf("删除 %s 个，%s 个失败：%s", removed, failures.size, failures.first())
                    },
                )
            }
        }
    }

    fun pruneBackups() {
        val entries = _state.value.backups?.entries.orEmpty()
        if (entries.isEmpty()) {
            _state.update { it.copy(message = T("没有可清理的备份")) }
            return
        }
        val keep = _settings.value.keepBackups
        viewModelScope.launch {
            val (removed, kept, failures) = BackupStore.prune(entries, keep)
            refreshBackups()
            _state.update {
                it.copy(
                    message = if (removed == 0) {
                        tf("各目录备份数量均未超过 %s 个，无需清理", keep)
                    } else if (failures.isEmpty()) {
                        tf("已清理 %s 个，各目录保留最新 %s 个（共 %s 个）", removed, keep, kept)
                    } else {
                        tf("清理 %s 个，%s 个失败", removed, failures.size)
                    },
                )
            }
        }
    }

    // ---------------------------------------------------------------- 模块加载状态

    fun checkModuleLoad() {
        // Root 检测还没结束时先不查（拿到的 root 还是 null，会误判成「未获得 Root 权限」）；
        // refreshAll 拿到结果后会自动走 scanModule → checkModuleLoad。
        if (_state.value.rootChecking || _state.value.moduleLoadChecking) return
        // 同步占位，避免扫描流程与进入页面同时触发两次 su 检测。
        _state.update { it.copy(moduleLoadChecking = true) }
        viewModelScope.launch {
            val status = ModuleLoadChecker.check(_state.value.root)
            _state.update { it.copy(moduleLoad = status, moduleLoadChecking = false) }
        }
    }

    // ---------------------------------------------------------------- 密钥认证

    /** 只在冷启动或用户手动点「重新检测」时调用；切换后台不会触发。 */
    fun runAttestation() {
        if (_state.value.attestationRunning) return
        viewModelScope.launch {
            val started = System.currentTimeMillis()
            _state.update { it.copy(attestationRunning = true) }

            // 吊销列表的读取/联网策略由 AttestationChecker.check 负责：有缓存（哪怕过期）先用，
            // 无缓存用内置快照；两者都不可用才尝试联网拉一次（最多 8 秒）。
            // 这里不再拦截检测 —— 列表过期时照常出结论，由结果页顶部的醒目提示告知「需要更新吊销列表」。
            val timeoutMs = _settings.value.attestationTimeoutSec * 1000L
            val result = AttestationChecker.check(getApplication(), timeoutMs)
            // 缓存命中时检测可能几十毫秒就结束，刷新图标一闪而过会让人以为没刷新。
            awaitMinSpin(started)
            _state.update {
                it.copy(
                    attestation = result,
                    attestationRunning = false,
                    revocationAt = result.revocationAt ?: 0L,
                    revocationCount = result.revocationCount ?: 0,
                )
            }
            refreshRevocationInfo()
        }
    }

    /** 刷新按钮至少转这么久，避免「点了没反应」的错觉。 */
    private suspend fun awaitMinSpin(startedAt: Long) {
        val elapsed = System.currentTimeMillis() - startedAt
        if (elapsed < MIN_ATTEST_SPIN_MS) delay(MIN_ATTEST_SPIN_MS - elapsed)
    }

    /** 读取本地缓存的元信息（更新时间 / 条数），不联网。 */
    fun refreshRevocationInfo() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                RevocationStore.load(getApplication())
            }
            _state.update {
                it.copy(
                    revocationAt = snapshot?.fetchedAt ?: 0L,
                    revocationCount = snapshot?.count ?: 0,
                )
            }
        }
    }

    private var revocationJob: kotlinx.coroutines.Job? = null

    /**
     * 手动获取最新吊销列表（设置页 / 检测页的「获取最新」）。
     * 需要访问 Google 服务器，国内网络可能需要 VPN；失败时保留原缓存；可取消。
     */
    fun refreshRevocationList() {
        if (_state.value.revocationUpdating) return
        revocationJob = viewModelScope.launch {
            _state.update { it.copy(revocationUpdating = true) }
            try {
                val snapshot = withContext(Dispatchers.IO) { RevocationStore.fetch(getApplication()) }
                _state.update {
                    it.copy(
                        revocationAt = snapshot.fetchedAt,
                        revocationCount = snapshot.count,
                        message = tf("吊销列表已更新：%s 条", snapshot.count),
                    )
                }
                // 列表变了就重新算一次结论；之前被「列表过期」拦下没出结果的，也在这里恢复检测。
                runAttestation()
            } catch (t: kotlinx.coroutines.CancellationException) {
                // 用户主动取消：不报错、不改状态。
                throw t
            } catch (t: Throwable) {
                _state.update {
                    it.copy(message = tf("获取失败：%s（已保留原缓存）", t.message ?: T("网络不可用")))
                }
            } finally {
                _state.update { it.copy(revocationUpdating = false) }
            }
        }
    }

    /** 取消进行中的吊销列表获取。 */
    fun cancelRevocationRefresh() {
        revocationJob?.cancel()
        revocationJob = null
        _state.update { it.copy(revocationUpdating = false) }
    }

    // ---------------------------------------------------------------- dex2oat 编译

    /** 应用列表上次加载时间；5 分钟内进页面直接复用，不重复扫几百个包。 */
    private var dexoptAppsLoadedAt = 0L

    fun loadDexoptApps(force: Boolean = false) {
        if (_state.value.dexopt.loadingApps) return
        val cached = _state.value.dexopt.apps
        val fresh = cached.isNotEmpty() &&
            System.currentTimeMillis() - dexoptAppsLoadedAt < 5 * 60_000L
        if (!force && fresh) return
        viewModelScope.launch {
            _state.update { it.copy(dexopt = it.dexopt.copy(loadingApps = true, error = null)) }
            val apps = withContext(Dispatchers.IO) {
                runCatching { listDexoptApps(getApplication(), includeSystem = true) }
            }
            if (apps.isSuccess) dexoptAppsLoadedAt = System.currentTimeMillis()
            _state.update { state ->
                val list = apps.getOrNull().orEmpty()
                state.copy(
                    dexopt = state.dexopt.copy(
                        apps = list,
                        loadingApps = false,
                        error = apps.exceptionOrNull()?.let { tf("读取应用列表失败：%s", it.message) },
                    ),
                )
            }
        }
    }

    fun setDexoptScope(scope: DexoptScope) {
        _state.update { it.copy(dexopt = it.dexopt.copy(scope = scope)) }
        persistDexoptPrefs()
    }

    fun setDexoptMode(mode: DexoptMode) {
        _state.update { it.copy(dexopt = it.dexopt.copy(mode = mode)) }
        persistDexoptPrefs()
    }

    fun setDexoptThreads(threads: DexoptThreads) {
        _state.update { it.copy(dexopt = it.dexopt.copy(threads = threads)) }
        persistDexoptPrefs()
    }

    private fun persistDexoptPrefs() {
        val d = _state.value.dexopt
        DexoptPrefs.save(getApplication(), d.scope, d.mode, d.threads)
    }

    fun startDexopt() {
        val ui = _state.value.dexopt
        if (ui.runtime.running) return
        if (_state.value.root?.granted != true) {
            _state.update { it.copy(message = T("dex2oat 需要 Root 权限")) }
            return
        }
        val packages = ui.scopedApps.map { it.packageName }
        if (packages.isEmpty()) {
            _state.update { it.copy(message = T("没有可编译的应用")) }
            return
        }
        val labels = ui.scopedApps.associate { it.packageName to it.label }
        val job = DexoptJob(
            id = System.currentTimeMillis().toString(),
            packages = packages,
            labels = labels,
            mode = ui.mode.name,
            threads = ui.threads.value,
            scope = ui.scope.name,
        )
        if (DexoptRunner.isRunning()) {
            _state.update { it.copy(message = T("上一轮任务正在收尾，请稍候再试")) }
            return
        }
        startDexoptService()
        if (!DexoptRunner.start(getApplication(), job)) {
            _state.update { it.copy(message = T("上一轮任务正在收尾，请稍候再试")) }
            return
        }
        _state.update { it.copy(dexopt = it.dexopt.copy(savedJob = job, error = null)) }
    }

    /** 启动前台服务；失败（如后台启动限制）要提示用户，编译本身仍会继续。 */
    private fun startDexoptService() {
        DexoptService.start(getApplication()).onFailure { t ->
            DiagLog.warn("dexopt", "无法启动前台服务：${t.javaClass.simpleName}: ${t.message}")
            _state.update {
                it.copy(message = tf("无法启动前台通知（%s）；编译仍会继续，但切到后台可能被系统回收", t.message ?: t.javaClass.simpleName))
            }
        }
    }

    fun pauseDexopt() {
        viewModelScope.launch {
            DexoptRunner.cancel(getApplication())
            val saved = withContext(Dispatchers.IO) { DexoptStore.load(getApplication()) }
            _state.update { it.copy(dexopt = it.dexopt.copy(savedJob = saved)) }
        }
    }

    /**
     * 无障碍保活自动恢复：**第一次必须由用户手动开启**；只有曾经手动开启过（[AppSettings.accessibilityEverEnabled]）
     * 且之后被系统关闭，才用 Root 写回 Settings.Secure，无需再手动进设置页。
     */
    private var accessibilityJob: Job? = null

    /**
     * 用 Root 把无障碍保活写回系统设置。
     *
     * 幂等：已经开启时只记下「开启过」；同时只允许一个任务在跑，避免「进入页面」与「Root 就绪」
     * 两个时机同时触发。无论结果如何都会通知页面重读一次——否则会出现「系统已写入、
     * 界面仍显示未开启」。
     */
    fun autoEnableAccessibility() {
        if (_state.value.root?.granted != true) return
        // 用户可在设置里关掉自动恢复：显式关闭无障碍服务后，下次进入页面不应被静默打开。
        if (!_settings.value.autoRestoreAccessibility) return
        if (accessibilityJob?.isActive == true) return
        accessibilityJob = viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                // 必须用系统写入的短形式（pkg/.core.KeepAliveService）：旧代码用长形式做 == 比较，
                // 永远不相等 → 页面显示未开启、自动恢复还会追加重复项。
                val component = keepAliveShortComponent(app.packageName)
                // 用 root 读完整列表：应用身份读不到时不能当空串处理，
                // 否则「只含自己」的列表会把用户其它已开启的无障碍服务整体覆盖掉。
                val read = Shell.su("settings get secure enabled_accessibility_services")
                if (!read.ok || read.truncated) {
                    // 截断 / 超时读到的不完整列表不能当全集：否则会把用户其它无障碍服务覆盖掉。
                    DiagLog.warn("accessibility", "读取无障碍列表失败，已跳过自动恢复：${read.brief()}")
                    return@launch
                }
                val current = read.out.trim().let { if (it == "null") "" else it }
                if (current.split(':').any { isKeepAliveComponent(it, app.packageName) }) {
                    // 服务已经开着 → 说明用户手动开启过；记下来，以后被系统关闭才允许自动恢复。
                    markAccessibilityEverEnabled()
                    return@launch
                }
                // 从未手动开启过 → 不静默打开（第一次必须用户自己在系统设置里开）。
                if (!_settings.value.accessibilityEverEnabled) return@launch
                val merged = if (current.isBlank()) component else "$current:$component"
                // 必须用 shQuote 包裹：内容来自系统设置，里面若带单引号会闭合引号并注入额外命令。
                val result = Shell.su(
                    "settings put secure enabled_accessibility_services ${quotePath(merged)} && " +
                        "settings put secure accessibility_enabled 1",
                )
                if (result.ok) {
                    DiagLog.info("accessibility", "已用 Root 自动开启无障碍保活")
                } else {
                    DiagLog.warn("accessibility", "自动开启无障碍失败：${result.brief()}")
                }
            } finally {
                // 成功、失败、本来就开着，都让页面重新读一次系统状态。
                bumpSystemState()
            }
        }
    }

    /** 观察到服务处于开启状态时调用：记下「用户曾开启过」，供以后被系统关闭时自动恢复。 */
    private fun markAccessibilityEverEnabled() {
        if (_settings.value.accessibilityEverEnabled) return
        updateSettings { it.copy(accessibilityEverEnabled = true) }
    }

    /** 继续上次中断的任务（只跑还没完成的包）。 */
    fun resumeDexopt() {
        viewModelScope.launch {
            // job.json 读取放 IO，不在主线程做磁盘 IO。
            val job = withContext(Dispatchers.IO) { DexoptStore.load(getApplication()) } ?: return@launch
            if (job.remaining().isEmpty()) {
                _state.update { it.copy(message = T("上次的任务已经完成")) }
                return@launch
            }
            if (_state.value.root?.granted != true) {
                _state.update { it.copy(message = T("dex2oat 需要 Root 权限")) }
                return@launch
            }
            if (DexoptRunner.isRunning()) {
                _state.update { it.copy(message = T("上一轮任务正在收尾，请稍候再试")) }
                return@launch
            }
            startDexoptService()
            if (!DexoptRunner.start(getApplication(), job.copy(status = "running"))) {
                _state.update { it.copy(message = T("上一轮任务正在收尾，请稍候再试")) }
                return@launch
            }
            _state.update { it.copy(dexopt = it.dexopt.copy(savedJob = job)) }
        }
    }

    fun clearDexoptJob() {
        // 删除 job.json 属于磁盘 IO：放到 IO 线程，UI 状态先立即清空。
        viewModelScope.launch(Dispatchers.IO) { DexoptStore.clear(getApplication()) }
        _state.update { it.copy(dexopt = it.dexopt.copy(savedJob = null)) }
    }

    // ---------------------------------------------------------------- 模块下载

    /**
     * 打开「模块&软件下载」时只用内置 / 缓存索引与本地缓存的版本信息填充，不自动联网查询。
     * 版本查询（GitHub Release，共 30+ 个仓库）改为手动刷新：用户点刷新才更新索引并强制重查全部版本，
     * 避免每次进页面都消耗大量 GitHub API 配额。列表与详情页都会提示用户下载前先手动刷新一次。
     */
    fun loadCatalog(force: Boolean = false) {
        if (_state.value.catalog.loadingIndex || _state.value.catalog.loadingReleases) return
        viewModelScope.launch {
            val local = withContext(Dispatchers.IO) { ModuleCatalogStore.loadIndex(getApplication()) }
            val cachedReleases = withContext(Dispatchers.IO) { ModuleCatalogStore.loadReleases(getApplication()) }
            _state.update {
                it.copy(
                    catalog = it.catalog.copy(
                        index = local.index,
                        indexSource = local.source,
                        indexAt = local.fetchedAt,
                        // 内置/缓存索引立即就绪，分类直接可进，不再自动联网刷新
                        indexReady = true,
                        // 只读本地缓存的版本信息（上次手动刷新的结果），没有就保持空 → 界面提示先刷新
                        releases = cachedReleases,
                    ),
                )
            }
            refreshCatalogFiles()
            if (!force) return@launch
            // 手动刷新：版本查询（界面展示进度）与索引更新（后台静默）并行。
            // 索引地址是 raw.githubusercontent / jsDelivr，在部分网络下连接要等十几秒甚至不通；
            // 不能让它拖住或卡住版本查询的进度与按钮，失败也静默回退到内置/缓存副本。
            if (catalogIndexJob?.isActive != true) {
                catalogIndexJob = viewModelScope.launch {
                    val refreshed = withContext(Dispatchers.IO) {
                        runCatching { ModuleCatalogStore.refreshIndex(getApplication()) }
                    }
                    _state.update { state ->
                        val result = refreshed.getOrNull() ?: return@update state
                        state.copy(
                            catalog = state.catalog.copy(
                                index = result.index,
                                indexSource = result.source,
                                indexAt = result.fetchedAt,
                            ),
                        )
                    }
                }
            }
            fetchCatalogReleases(force = true)
        }
    }

    private suspend fun fetchCatalogReleases(force: Boolean) {
        val repos = _state.value.catalog.index.modules.map { it.repo }
        if (repos.isEmpty()) return
        _state.update {
            it.copy(
                catalog = it.catalog.copy(
                    loadingReleases = true,
                    releaseChecked = 0,
                    releaseTotal = repos.size,
                ),
            )
        }
        val cached = withContext(Dispatchers.IO) { ModuleCatalogStore.loadReleases(getApplication()) }
        _state.update { it.copy(catalog = it.catalog.copy(releases = cached)) }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                ModuleCatalogStore.refreshReleases(getApplication(), repos, force) { done, total ->
                    _state.update { state ->
                        state.copy(
                            catalog = state.catalog.copy(
                                releaseChecked = done,
                                releaseTotal = total,
                                releases = ModuleCatalogStore.loadReleases(getApplication()),
                            ),
                        )
                    }
                }
            }
        }
        _state.update { state ->
            state.copy(
                catalog = state.catalog.copy(
                    loadingReleases = false,
                    releases = result.getOrNull() ?: state.catalog.releases,
                    // 版本查询失败静默（保留缓存 / 显示「暂不可用」），不弹网络错误文案。
                ),
            )
        }
    }

    fun refreshCatalogFiles() {
        viewModelScope.launch {
            val files = withContext(Dispatchers.IO) { CatalogDownloadStore.list(getApplication()) }
            _state.update { it.copy(catalog = it.catalog.copy(files = files)) }
        }
    }

    /** 下载模块 / 管理器安装包到 app 私有目录，支持取消与实时进度。 */
    fun downloadCatalogModule(module: CatalogModule) {
        val release = _state.value.catalog.releases[module.repo] ?: return
        val asset = release.asset ?: return
        val id = module.id
        if (_state.value.catalog.downloading.containsKey(id)) return
        val fileName = CatalogDownloadStore.fileName(id, release.tag, asset.name)
        val job = viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            _state.update { state ->
                state.copy(
                    catalog = state.catalog.copy(
                        downloading = state.catalog.downloading + (
                            id to DownloadProgress(fileName, 0, asset.size, 0f)
                        ),
                    ),
                )
            }
            try {
                // 流式写盘：不再把整包读进内存（256MB 上限下 ByteArray 复制很容易 OOM）。
                val dest = CatalogDownloadStore.fileFor(getApplication(), fileName)
                val sha = Http.downloadToFile(
                    asset.url,
                    dest,
                    maxBytes = MODULE_DOWNLOAD_MAX_BYTES,
                    totalTimeoutMs = 30 * 60_000L,
                ) { read, total ->
                    val fraction = if (total > 0) read.toFloat() / total.toFloat() else 0f
                    _state.update { state ->
                        val current = state.catalog.downloading[id] ?: return@update state
                        state.copy(
                            catalog = state.catalog.copy(
                                downloading = state.catalog.downloading + (
                                    id to current.copy(read = read, total = total, fraction = fraction)
                                ),
                            ),
                        )
                    }
                }
                if (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == false) {
                    throw DownloadCancelledException()
                }
                CatalogDownloadStore.writeSidecar(dest, sha)
                _state.update { state ->
                    state.copy(
                        catalog = state.catalog.copy(
                            downloading = state.catalog.downloading - id,
                            files = CatalogDownloadStore.list(getApplication()),
                        ),
                        message = tf("已下载 %s", fileName),
                    )
                }
            } catch (t: DownloadCancelledException) {
                _state.update { state ->
                    state.copy(catalog = state.catalog.copy(downloading = state.catalog.downloading - id))
                }
            } catch (t: kotlinx.coroutines.CancellationException) {
                _state.update { state ->
                    state.copy(catalog = state.catalog.copy(downloading = state.catalog.downloading - id))
                }
            } catch (t: Throwable) {
                DiagLog.error("catalog", "$id 下载失败", t)
                _state.update { state ->
                    state.copy(
                        catalog = state.catalog.copy(downloading = state.catalog.downloading - id),
                        message = tf("下载失败：%s: %s", t.javaClass.simpleName, t.message),
                    )
                }
            } finally {
                val self = kotlinx.coroutines.currentCoroutineContext().job
                catalogJobs.remove(id, self)
            }
        }
        catalogJobs[id] = job
        job.start()
    }

    fun cancelCatalogDownload(id: String) {
        val job = catalogJobs.remove(id) ?: return
        job.cancel()
        _state.update { state ->
            state.copy(catalog = state.catalog.copy(downloading = state.catalog.downloading - id))
        }
    }

    fun deleteCatalogFile(file: CatalogDownload) {
        if (CatalogDownloadStore.delete(file.path)) {
            _state.update { state ->
                state.copy(
                    catalog = state.catalog.copy(files = CatalogDownloadStore.list(getApplication())),
                    message = tf("已删除 %s", file.name),
                )
            }
        } else {
            _state.update { it.copy(message = tf("删除失败：%s", file.name)) }
        }
    }

    fun clearCatalogFiles() {
        val count = CatalogDownloadStore.clear(getApplication())
        _state.update { state ->
            state.copy(
                catalog = state.catalog.copy(files = CatalogDownloadStore.list(getApplication())),
                message = tf("已清空 %s 个文件", count),
            )
        }
    }

    // ---------------------------------------------------------------- 模块更新检查

    /** 只列本地已下载的 zip：不联网、不扫描模块，进入页面时刷新即可。 */
    fun refreshDownloadedFiles() {
        viewModelScope.launch {
            val files = withContext(Dispatchers.IO) { ModuleDownloadStore.list(getApplication()) }
            _state.update { state ->
                state.copy(moduleUpdates = state.moduleUpdates.copy(files = files))
            }
        }
    }

    fun loadModuleUpdates() {
        if (_state.value.moduleUpdates.loading) return
        viewModelScope.launch { checkModuleUpdates() }
    }

    private suspend fun checkModuleUpdates() {
        _state.update {
            it.copy(moduleUpdates = it.moduleUpdates.copy(loading = true, error = null, checked = 0, total = 0))
        }
        val (modules, scanError) = ModuleUpdateChecker.scan(_state.value.root?.granted == true)
        if (scanError != null) {
            _state.update {
                it.copy(
                    moduleUpdates = it.moduleUpdates.copy(
                        items = emptyList(), loading = false, error = scanError,
                        files = ModuleDownloadStore.list(getApplication()),
                    ),
                )
            }
            return
        }
        // 先把扫到的模块名摆进列表：对照版本时这些文字会按组件库的方式模糊，
        // 结束后再一次性替换成结果，用户能看到「每个模块正在被检查」。
        _state.update {
            it.copy(
                moduleUpdates = it.moduleUpdates.copy(
                    items = modules
                        .sortedWith(
                            compareByDescending<dev.mochi.rootbox.core.InstalledModule> {
                                if (it.updateJson.isNullOrBlank()) 0 else 1
                            }.thenBy { it.name.lowercase() },
                        )
                        .map { ModuleUpdateItem(it) },
                    total = modules.size,
                    checked = 0,
                ),
            )
        }
        val items = ModuleUpdateChecker.check(modules) { done, total ->
            _state.update { state ->
                state.copy(
                    moduleUpdates = state.moduleUpdates.copy(checked = done, total = total),
                )
            }
        }
        _state.update {
            it.copy(
                moduleUpdates = it.moduleUpdates.copy(
                    items = items,
                    loading = false,
                    checkedAt = System.currentTimeMillis(),
                    files = ModuleDownloadStore.list(getApplication()),
                ),
            )
        }
    }

    /** 下载中的 Job，按模块 id 存；IO 线程会读取消集合，所以用并发容器。 */
    private val downloadJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val catalogJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    /** 后台静默刷新远程索引的任务（不显示进度，不阻塞版本查询）。 */
    private var catalogIndexJob: Job? = null

    /** 下载 zip 到 app 私有目录，UI 展示实时进度。 */
    fun downloadModuleUpdate(item: ModuleUpdateItem) {
        val url = item.zipUrl ?: return
        val id = item.module.id
        if (_state.value.moduleUpdates.downloading.containsKey(id)) return
        val fileName = ModuleDownloadStore.safeFileName(id, item.latestVersion)
        val job = viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            _state.update { state ->
                state.copy(
                    moduleUpdates = state.moduleUpdates.copy(
                        downloading = state.moduleUpdates.downloading + (
                            id to DownloadProgress(fileName, 0, -1, 0f)
                        ),
                    ),
                )
            }
            try {
                // 流式写盘：不再把整包读进内存（256MB 上限下 ByteArray 复制很容易 OOM）。
                val dest = ModuleDownloadStore.fileFor(getApplication(), fileName)
                val sha = Http.downloadToFile(
                    url,
                    dest,
                    maxBytes = MODULE_DOWNLOAD_MAX_BYTES,
                    totalTimeoutMs = 30 * 60_000L,
                ) { read, total ->
                        val fraction = if (total > 0) read.toFloat() / total.toFloat() else 0f
                        _state.update { state ->
                            val current = state.moduleUpdates.downloading[id] ?: return@update state
                            state.copy(
                                moduleUpdates = state.moduleUpdates.copy(
                                    downloading = state.moduleUpdates.downloading + (
                                        id to current.copy(read = read, total = total, fraction = fraction)
                                    ),
                                ),
                            )
                        }
                    }
                // 取消点与落盘之间再判一次，避免取消瞬间把半成品写进目录。
                if (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == false) {
                    throw DownloadCancelledException()
                }
                ModuleDownloadStore.writeSidecar(dest, sha)
                _state.update { state ->
                    state.copy(
                        moduleUpdates = state.moduleUpdates.copy(
                            downloading = state.moduleUpdates.downloading - id,
                            files = ModuleDownloadStore.list(getApplication()),
                        ),
                        message = tf("已下载 %s", fileName),
                    )
                }
            } catch (t: DownloadCancelledException) {
                _state.update { state ->
                    state.copy(
                        moduleUpdates = state.moduleUpdates.copy(
                            downloading = state.moduleUpdates.downloading - id,
                        ),
                    )
                }
            } catch (t: kotlinx.coroutines.CancellationException) {
                _state.update { state ->
                    state.copy(
                        moduleUpdates = state.moduleUpdates.copy(
                            downloading = state.moduleUpdates.downloading - id,
                        ),
                    )
                }
            } catch (t: Throwable) {
                DiagLog.error("update", "$id 下载失败", t)
                _state.update { state ->
                    state.copy(
                        moduleUpdates = state.moduleUpdates.copy(
                            downloading = state.moduleUpdates.downloading - id,
                        ),
                        message = tf("下载失败：%s: %s", t.javaClass.simpleName, t.message),
                    )
                }
            } finally {
                // 只移除自己：用户取消后立刻重新下载时，旧协程的 finally 不能删掉新 Job。
                val self = kotlinx.coroutines.currentCoroutineContext().job
                downloadJobs.remove(id, self)
            }
        }
        // LAZY：先把 Job 放进表再启动，保证协程内任何时刻读到的表状态都是完整的。
        downloadJobs[id] = job
        job.start()
    }

    /** 用户点「取消下载」：标记取消并 cancel 协程，让 getBytes 断开连接、不落盘。 */
    fun cancelModuleDownload(id: String) {
        if (!downloadJobs.containsKey(id)) return
        val job = downloadJobs.remove(id)
        job?.cancel()
        _state.update { state ->
            state.copy(
                moduleUpdates = state.moduleUpdates.copy(
                    downloading = state.moduleUpdates.downloading - id,
                ),
                message = T("已取消下载"),
            )
        }
    }

    fun deleteDownloaded(file: DownloadedModule) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { ModuleDownloadStore.delete(file.path) }
            _state.update { state ->
                state.copy(
                    moduleUpdates = state.moduleUpdates.copy(
                        files = ModuleDownloadStore.list(getApplication()),
                    ),
                    message = if (ok) tf("已删除 %s", file.name) else T("删除失败"),
                )
            }
        }
    }

    fun clearDownloaded() {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) { ModuleDownloadStore.clear(getApplication()) }
            _state.update { state ->
                state.copy(
                    moduleUpdates = state.moduleUpdates.copy(
                        files = ModuleDownloadStore.list(getApplication()),
                    ),
                    message = tf("已清空 %s 个临时文件", count),
                )
            }
        }
    }

    // ---------------------------------------------------------------- 设置

    fun setDarkMode(mode: DarkMode) = updateSettings { it.copy(darkMode = mode) }

    fun setMonet(enabled: Boolean) = updateSettings { it.copy(monet = enabled) }

    fun setKeyColor(color: Long?) = updateSettings { it.copy(keyColor = color) }

    /** 从 MochiSeedPalette 选种子色：同时退出壁纸取色，改用该种子在同样明暗下生成静态配色。 */
    fun selectSeedColor(color: Long) = updateSettings { it.copy(keyColor = color, monet = false) }

    fun resetKeyColor() = updateSettings { it.copy(keyColor = null, monet = false) }

    fun setAppearanceStyle(style: AppearanceStyle) = updateSettings { it.copy(appearanceStyle = style) }

    fun setNothingPalette(enabled: Boolean) = updateSettings { it.copy(nothingPalette = enabled) }

    fun setPaletteAlgorithm(algorithm: PaletteAlgorithm) =
        updateSettings { it.copy(paletteAlgorithm = algorithm) }

    fun setLiquidGlass(enabled: Boolean) = updateSettings { it.copy(liquidGlass = enabled) }

    fun setFrostedGlass(enabled: Boolean) = updateSettings { it.copy(frostedGlass = enabled) }

    fun setLegacyFullLiquidGlass(enabled: Boolean) =
        updateSettings { it.copy(legacyFullLiquidGlass = enabled) }

    fun setTopBarStyle(style: TopBarStyle) = updateSettings { it.copy(topBarStyle = style) }

    fun setSerifTitles(enabled: Boolean) = updateSettings { it.copy(serifTitles = enabled) }

    fun setPredictiveBack(enabled: Boolean) = updateSettings { it.copy(predictiveBack = enabled) }

    fun setAutoCheckRoot(enabled: Boolean) = updateSettings { it.copy(autoCheckRoot = enabled) }

    fun setAutoCheckUpdate(enabled: Boolean) = updateSettings { it.copy(autoCheckUpdate = enabled) }


    /** 打开 / 关闭当前 keybox 的到期本地提醒。 */
    fun setKeyboxExpiryReminder(enabled: Boolean) {
        updateSettings { it.copy(keyboxExpiryReminder = enabled) }
        syncKeyboxExpiryReminder()
    }

    /** 勾选 / 取消一个提前提醒天数档位（到期当天固定提醒）。 */
    fun toggleKeyboxReminderDay(day: Int) {
        if (day !in KeyboxExpiryPlanner.ALLOWED_DAYS) return
        updateSettings {
            val next = if (day in it.keyboxReminderDays) it.keyboxReminderDays - day else it.keyboxReminderDays + day
            it.copy(keyboxReminderDays = next)
        }
        syncKeyboxExpiryReminder()
    }

    /** 在后台重新计算并安排下一次到期提醒；结果写回 [AppState.expiryReminderNextAt] 供设置页展示。 */
    private fun syncKeyboxExpiryReminder() {
        val settings = _settings.value
        val meta = _state.value.currentMeta
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) {
                KeyboxExpiryReminder.sync(
                    getApplication(),
                    settings.keyboxExpiryReminder,
                    settings.keyboxReminderDays,
                    meta,
                )
            }
            _state.update { it.copy(expiryReminderNextAt = next) }
        }
    }

    /** 给界面层弹一条 toast 的轻量入口（设置页没有 showToast 参数时使用）。 */
    fun showMessage(message: String) {
        _state.update { it.copy(message = message) }
    }

    fun setKeepBackups(count: Int) = updateSettings { it.copy(keepBackups = count.coerceIn(1, 50)) }

    fun setRequireCredential(enabled: Boolean) = updateSettings { it.copy(requireCredential = enabled) }

    fun setAttestationShowDetails(enabled: Boolean) =
        updateSettings { it.copy(attestationShowDetails = enabled) }

    fun setAttestationTimeout(seconds: Int) =
        updateSettings { it.copy(attestationTimeoutSec = seconds.coerceIn(5, 30)) }

    fun setSecureScreen(enabled: Boolean) = updateSettings { it.copy(secureScreen = enabled) }

    fun setAutoRestoreAccessibility(enabled: Boolean) =
        updateSettings { it.copy(autoRestoreAccessibility = enabled) }

    fun setOnboardingDone(done: Boolean = true) = updateSettings { it.copy(onboardingDone = done) }

    fun setReduceMotion(enabled: Boolean) = updateSettings { it.copy(reduceMotion = enabled) }

    fun setPowerSaver(enabled: Boolean) = updateSettings { it.copy(powerSaver = enabled) }

    fun setScrollBlur(enabled: Boolean) = updateSettings { it.copy(scrollBlur = enabled) }

    fun setRkpProtocol(protocol: RkpProtocol) {
        if (_state.value.rkp.running) return
        _state.update { it.copy(rkp = it.rkp.copy(protocol = protocol)) }
    }

    fun setRkpAutoOverwrite(enabled: Boolean) {
        if (_state.value.rkp.running) return
        updateSettings { it.copy(rkpAutoOverwrite = enabled) }
        _state.update { it.copy(rkp = it.rkp.copy(autoOverwrite = enabled)) }
    }

    /**
     * Duck 的 RKP 签发在独立 duckd 进程里执行；生成结果只留在内存，是否覆盖当前密钥库由用户
     * 事先显式开启，且覆盖仍走普通安装的备份/校验/失败回滚流程。
     */
    fun runRkpSelfSign() {
        if (_state.value.rkp.running) return
        val protocol = _state.value.rkp.protocol
        val auto = _settings.value.rkpAutoOverwrite
        _state.update {
            it.copy(rkp = it.rkp.copy(running = true, result = null, log = ""))
        }
        viewModelScope.launch {
            val result = try {
                RkpSelfSign.sign(
                    context = getApplication(),
                    protocol = protocol,
                    autoOverwrite = auto,
                    installTarget = _state.value.targetPath,
                    onLog = { text ->
                        _state.update { current ->
                            if (current.rkp.running) {
                                current.copy(rkp = current.rkp.copy(log = text))
                            } else {
                                current
                            }
                        }
                    },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                val liveLog = _state.value.rkp.log
                val errorLine = "unexpected error: ${t.javaClass.simpleName}"
                RkpRunResult(
                    success = false,
                    protocol = protocol.wire,
                    error = tf("自签发发生异常：%s", t.message ?: t.javaClass.simpleName),
                    errorCode = "unexpected_error",
                    log = if (liveLog.isBlank()) errorLine else "$liveLog\n$errorLine",
                )
            }
            _state.update {
                it.copy(
                    rkp = it.rkp.copy(
                        running = false,
                        result = result,
                        protocol = protocol,
                        autoOverwrite = auto,
                        log = result.log,
                    ),
                )
            }
            DiagLog.info("rkp", "自签签发结束：success=${result.success} protocol=${result.protocol ?: protocol.wire} " +
                "attempts=${result.attempts.size} errorCode=${result.errorCode ?: "-"} " +
                "install=${result.install?.success?.toString() ?: "-"} generated=${result.keyboxXml != null}")
            val installedTarget = result.install?.target ?: _state.value.targetPath
            if (result.install?.success == true && installedTarget != null) {
                runCatching { loadCurrentKeybox(installedTarget) }
            }
        }
    }

    /** 应用内语言切换：持久化后由界面调用 recreate，资源与 T/tf 词条同时切换。 */
    fun setAppLanguage(language: AppLanguage) = updateSettings { it.copy(appLanguage = language) }

    /** 关于页「检查更新」：查询 GitHub 最新 Release 并与当前版本比较。 */
    fun checkAppUpdate() {
        if (_state.value.appUpdate.loading) return
        _state.update { it.copy(appUpdate = it.appUpdate.copy(loading = true, error = null)) }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            try {
                val release = AppUpdateChecker.latest()
                val hasUpdate = AppUpdateChecker.isNewer(BuildConfig.VERSION_NAME, release.version)
                _state.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            loading = false,
                            checkedAt = now,
                            release = release,
                            hasUpdate = hasUpdate,
                            error = null,
                        ),
                    )
                }
            } catch (t: CancellationException) {
                throw t
            } catch (t: Throwable) {
                DiagLog.warn("update", "检查应用更新失败：${t.message}")
                _state.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            loading = false,
                            checkedAt = now,
                            error = AppUpdateChecker.friendlyError(t),
                        ),
                    )
                }
            }
        }
    }

    /** 冷启动自动检查：只在开关开启且发现新版本时弹窗；失败静默，不打断启动流程。 */
    private fun checkUpdateOnStartup() {
        viewModelScope.launch {
            try {
                val release = AppUpdateChecker.latest()
                if (!_settings.value.autoCheckUpdate) return@launch
                val update = AppUpdateChecker.startupUpdate(BuildConfig.VERSION_NAME, release) ?: return@launch
                _state.update { it.copy(startupUpdate = update) }
            } catch (t: CancellationException) {
                throw t
            } catch (t: Throwable) {
                DiagLog.warn("update", "启动时检查更新失败：${t.message}")
            }
        }
    }

    fun consumeStartupUpdate() {
        _state.update { it.copy(startupUpdate = null) }
    }

    fun setShowArchivedDefault(enabled: Boolean) {
        updateSettings { it.copy(showArchivedByDefault = enabled) }
        _state.update { it.copy(showArchived = enabled) }
    }

    private fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        settingsStore.save(next)
    }

    fun toggleArchived() {
        _state.update { it.copy(showArchived = !it.showArchived) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun consumeTargetAlert() {
        _state.update { it.copy(targetAlert = null) }
    }

    fun clearLog() = DiagLog.clear()

    private companion object {
        const val MAX_IMPORT_BYTES = 5 * 1024 * 1024
        /** RKP 品牌补查并发上限：站点都是小文件，但不要一次把几十个请求全砸过去。 */
        const val BRAND_ENRICH_CONCURRENCY = 6
        const val KEYBOX_SECURITY_CONCURRENCY = 6
    }
}

/** Quotes a path for the `su -c` shell. */
internal fun quotePath(path: String): String = "'" + path.replace("'", "'\\''") + "'"
