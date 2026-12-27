package io.legado.app.base

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import io.legado.app.ui.theme.initLegadoComposeTheme
import io.legado.app.ui.theme.refreshLegadoThemeInPlace
import io.legado.app.ui.theme.setLegadoContent

/**
 * Compose Activity 基类。
 *
 * 统一处理所有 Compose 页面必备的初始化流程，子类只需覆写 [ComposeContent]。
 *
 * ## 生命周期
 * ```
 * initLegadoComposeTheme()   // 必须在 super.onCreate 之前
 *   → super.onCreate()
 *     → observeLiveBus()     // 子类注册 LiveBus 事件
 *     → onActivityCreated()  // 子类创建 ViewModel、初始化状态
 *     → setLegadoContent { ComposeContent() }  // 包裹 LegadoTheme + 背景图 + 系统栏
 * ```
 *
 * ## 各层职责
 * - **initLegadoComposeTheme**: 根据全局主题配置设置 XML theme（暗色/亮色/跟随系统）
 * - **setLegadoContent**: 内部 → system bar 设置、背景图加载、edge-to-edge、
 *   LegadoTheme 包裹、ReadAloud mini bar、DebugFloatingBall 生命周期
 * - **onActivityCreated**: 创建 ViewModel、注册 ActivityResult 等
 * - **ComposeContent**: 纯 Compose UI，已在 LegadoTheme 内，直接用 MaterialTheme.colorScheme
 *
 * @see io.legado.app.ui.theme.setLegadoContent
 * @see io.legado.app.ui.theme.LegadoTheme
 */
abstract class BaseComposeActivity : AppCompatActivity() {

    private var recreateRequested = false

    /** 非前台时收到的重建请求（如被阅读页盖住时 AppCompat 因日夜切换回调 recreate），延后到回到前台执行 */
    private var recreatePending = false

    /**
     * 主题/日夜模式变化时是否原地跟随（不重建 Activity、不重拉数据、不动滚动位置）。
     *
     * 默认 false：走下方 recreate() 的统一「全新启动重建」。
     * 返回 true 的页面（如发现书单页）在收到 recreate() 时不重建：
     * Compose 颜色由 LegadoTheme 读 ThemeStateStore.version 自动重组，
     * 这里只原地刷新窗口背景与系统栏图标明暗（见 [refreshLegadoThemeInPlace]）。
     */
    protected open val followThemeInPlace: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // 必须在 super.onCreate 之前调用 setTheme()
        initLegadoComposeTheme()
        super.onCreate(savedInstanceState)
        observeLiveBus()
        onActivityCreated(savedInstanceState)
        setLegadoContent(overlayAlpha = composeOverlayAlpha()) {
            ComposeContent()
        }
    }

    /**
     * 重建统一走「销毁 + 全新 startActivity」。
     *
     * 两点原因：
     * 1. 合并同一实例周期内的多次重建请求。一次配置变更（应用主题/顶栏/底栏等）可能同时
     *    被 AppCompat 模式切换、事件总线、onConfigurationChanged 等多路触发，竞态双重建
     *    会在部分 ROM 上破坏窗口/输入状态（见 docs/archive/主题列表应用主题后UI卡死根因分析.md）。
     * 2. 原地 `super.recreate()` 走的是 ActivityTaskManager 的「原地重启动」，重建出的
     *    Compose 实例存在缺陷：输入与状态写入正常，但重组/重绘调度不再触发
     *    （见 `docs/project-rules/compose/theme-styles.md` §7.8.1）。全新启动的实例链路健康，
     *    因此这里接管为「先启动新实例、再销毁旧实例」，并透传原 intent 以保留启动参数。
     */
    override fun recreate() {
        if (recreateRequested || isFinishing || isDestroyed) return
        if (followThemeInPlace) {
            // 原地跟随新主题：不重建窗口，页面内容与滚动位置原样保留
            recreatePending = false
            refreshLegadoThemeInPlace()
            return
        }
        // 后台（被阅读页等其他页面盖住）时 AppCompat 的日夜切换同样会对本页回调 recreate()。
        // 此时若立刻 startActivity，新实例会被压到任务栈顶，把用户正在看的页面顶掉
        // （从发现页进阅读切日夜被跳回「发现分类」列表即此因）。
        // 非前台只登记，等本页真正回到前台（onResume）再执行全新启动。
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            recreatePending = true
            return
        }
        recreateNow()
    }

    /**
     * 真正执行「先启动新实例、再销毁旧实例」。仅在前台（或被 onCreate/onResume 放行时）调用。
     */
    private fun recreateNow() {
        if (recreateRequested || isFinishing || isDestroyed) return
        recreateRequested = true
        startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
        finish()
    }

    override fun onResume() {
        super.onResume()
        if (recreatePending) {
            recreatePending = false
            recreateNow()
        }
    }

    /**
     * 模板方法：在 super.onCreate 之后、setContent 之前调用。
     *
     * 适合创建 ViewModel、注册 ActivityResult launcher、初始化 LiveData 观察者等。
     * 此时 Activity 已完全初始化，但 Compose 尚未开始组合。
     */
    open fun onActivityCreated(savedInstanceState: Bundle?) {}

    /**
     * 背景图覆盖透明度。
     *
     * 返回 null 则使用默认值：亮色背景 0.10f，暗色背景 0.18f。
     * 覆盖此方法可自定义，例如半透明页面可能需要更低的 alpha。
     */
    open fun composeOverlayAlpha(): Float? = null

    /**
     * 事件订阅入口（模板方法）。
     *
     * 子类覆写此方法，调用 observeEvent() 注册感兴趣的事件。
     * 观察者与 Activity 生命周期绑定，销毁时自动移除。
     *
     * 示例：
     * ```
     * override fun observeLiveBus() {
     *     observeEvent<String>(EventBus.SOME_EVENT) { handle(it) }
     * }
     * ```
     */
    open fun observeLiveBus() {}

    /**
     * Compose 内容入口。
     *
     * 此方法在 [setLegadoContent] 的 lambda 中调用，已被 [io.legado.app.ui.theme.LegadoTheme]
     * 包裹，可直接使用 MaterialTheme.colorScheme 获取当前主题色。
     */
    @Composable
    abstract fun ComposeContent()
}
