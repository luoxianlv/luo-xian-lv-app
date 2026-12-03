package app.luoxianlv.playback

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Handler
import android.view.Display
import app.luoxianlv.diagnostics.AppLog

/**
 * 读取默认显示状态，并在会话活跃期间监听它的变化。
 *
 * 系统监听只报告默认显示的变更；另有 150 毫秒轮询兜底，`onTick` 返回 false 时停止轮询。 回调都在 [handler] 所在线程执行。
 */
internal class PlaybackDisplayWatcher(
    private val context: Context,
    private val handler: Handler,
    private val onChanged: () -> Unit,
    private val onTick: () -> Boolean,
) {
    var watching = false
        private set

    private val poll =
        object : Runnable {
            override fun run() {
                if (onTick()) handler.postDelayed(this, POLL_MS)
            }
        }

    private val listener =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit

            override fun onDisplayRemoved(displayId: Int) = Unit

            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY) onChanged()
            }
        }

    fun state(): DisplayState {
        val display =
            context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val size = Point()
        @Suppress("DEPRECATION") display.getRealSize(size)
        return DisplayState(size.x, size.y, display.rotation)
    }

    fun start() {
        if (watching) return
        context
            .getSystemService(DisplayManager::class.java)
            .registerDisplayListener(listener, handler)
        watching = true
        handler.post(poll)
    }

    fun stop() {
        handler.removeCallbacks(poll)
        if (!watching) return
        watching = false
        runCatching {
            context.getSystemService(DisplayManager::class.java).unregisterDisplayListener(listener)
        }
            .onFailure { AppLog.w(PlaybackSession.TAG, "释放显示监听失败", it) }
    }

    private companion object {
        const val POLL_MS = 150L
    }
}
