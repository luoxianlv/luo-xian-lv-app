package app.luoxianlv.app

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.ViewGroup
import app.luoxianlv.business.ui.findActivity
import app.luoxianlv.hot.contract.OfficialResources
import app.luoxianlv.wallpaper.WebViewStartup
import kotlinx.coroutines.*

/** 一个业务加载器至多持有一个验证WebView；窗口共享结果，退役取消并释放所有回调。 */
internal object OfficialRendererGate {
    private var source: OfficialResources? = null
    private var job: OfficialRendererCheck? = null
    private var startup: Job? = null
    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var retired = false
    private var jsPassed = false
    private var visualPassed = false
    private var failure: Throwable? = null

    internal data class Waiter(
        val visual: Boolean,
        val parent: ViewGroup?,
        val activity: Activity?,
        val complete: (Throwable?) -> Unit,
    )

    private val waiters = linkedMapOf<Any, Waiter>()
    private val failures = linkedMapOf<Any, (Throwable?) -> Unit>()

    fun bind(resources: OfficialResources) {
        check(!retired)
        require(source == null || source === resources) { "官方资源不能跨代重绑定" }
        source = resources
    }

    fun required() = !retired && source?.mounted("wallpaperengine") == true

    fun resourcesReady() = !retired && (!required() || (visualPassed && failure == null))

    fun released() =
        job == null && startup?.isActive != true && waiters.isEmpty() && failures.isEmpty()

    fun verify(
        context: Context,
        parent: ViewGroup?,
        visual: Boolean,
        complete: (Throwable?) -> Unit,
    ): AutoCloseable {
        check(Looper.myLooper() == Looper.getMainLooper() && !retired)
        if (!required()) {
            complete(null)
            return AutoCloseable {}
        }
        failure?.let {
            complete(it)
            return AutoCloseable {}
        }
        val activity = context.findActivity()
        require(!visual || (activity != null && parent === activity.window.decorView)) {
            "官方渲染可见检查缺少实际Activity Decor"
        }
        val token = Any()
        failures[token] = complete
        if ((visual && visualPassed) || (!visual && jsPassed)) complete(null)
        else {
            waiters[token] = Waiter(visual, parent, activity, complete)
            if (job != null) job?.refreshWindow()
            else if (startup?.isActive != true)
                startup = startupScope.launch {
                    try {
                        WebViewStartup.await(context)
                        if (!retired && waiters.isNotEmpty()) {
                            job = OfficialRendererCheck(context, { waiters.values }, ::finish)
                            job?.start()
                            job?.refreshWindow()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        if (!retired && waiters.isNotEmpty()) finish(false, false, error)
                    } finally {
                        if (startup === coroutineContext[Job]) startup = null
                    }
                }
        }
        return AutoCloseable {
            waiters.remove(token)
            failures.remove(token)
            if (waiters.isEmpty()) {
                startup?.cancel()
                job?.close()
                job = null
            } else job?.refreshWindow()
        }
    }

    private fun finish(js: Boolean, visual: Boolean, error: Throwable? = null) {
        if (error != null) {
            failure = error
            jsPassed = false
            visualPassed = false
            val notify = failures.values.toList()
            waiters.clear()
            failures.clear()
            job?.close()
            job = null
            notify.forEach { it(error) }
        } else {
            jsPassed = jsPassed || js
            visualPassed = visualPassed || visual
            val notify = waiters.entries.filter { if (it.value.visual) visualPassed else jsPassed }
            notify.forEach { waiters.remove(it.key) }
            if (waiters.isEmpty()) {
                job?.close()
                job = null
            } else job?.refreshWindow()
            notify.forEach { it.value.complete(null) }
        }
    }

    fun retire() {
        retired = true
        startupScope.cancel()
        waiters.clear()
        failures.clear()
        job?.close()
        job = null
    }

    fun reject(error: Throwable) {
        visualPassed = false
        finish(false, false, error)
    }
}

// RENDERER_BUDGET_BEGIN：独立测试直接提取本段实际预算状态，不依赖Android或伪造ready。
internal class RendererValidationBudget(private val limitMs: Long) {
    private var spent = 0L
    private var activeAt: Long? = null
    private var closed = false

    init {
        require(limitMs > 0)
    }

    fun update(now: Long, eligible: Boolean): Long? {
        if (closed) return null
        require(now >= 0)
        activeAt?.let { at -> if (now >= at) spent += minOf(limitMs - spent, now - at) }
        activeAt = if (eligible) maxOf(now, activeAt ?: now) else null
        return if (eligible) limitMs - spent else null
    }

    fun close() {
        closed = true
        activeAt = null
    }
}
// RENDERER_BUDGET_END
