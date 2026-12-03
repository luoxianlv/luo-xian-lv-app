package app.luoxianlv.playback

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.SystemClock
import app.luoxianlv.diagnostics.AppLog
import app.luoxianlv.hot.contract.AccessibilityBinding

/**
 * 通过无障碍派发单次静态按键，并用看门狗限定等待时间。
 *
 * 每次请求最多回调一次结果；[dispatch] 的 `stale` 返回 true 时视为请求已过期，静默丢弃后续结果。 只在主线程调用。
 */
internal class AccessibilityTap(handler: Handler) : AutoCloseable {
    enum class Result {
        /** 系统确认手势完成。 */
        DONE,
        /** 系统接受后又取消了手势，通常是用户触摸打断。 */
        CANCELLED,
        /** 系统同步拒绝派发。 */
        REJECTED,
        /** 超过等待期限仍未得到系统结果。 */
        TIMED_OUT,
        /** 派发时抛出异常。 */
        FAILED,
    }

    private val wait = AccessibilityGestureWait(handler)

    val idle
        get() = wait.idle

    val released
        get() = wait.released

    /** 放弃当前等待；已派发的系统手势不会被撤回，其结果会被忽略。 */
    fun cancel() = wait.cancel()

    override fun close() = wait.close()

    fun dispatch(
        binding: AccessibilityBinding,
        px: Float,
        py: Float,
        durationMs: Long,
        stale: () -> Boolean,
        done: (Result) -> Unit,
    ) {
        // 每个音符发送一条完整静态手势；将长音拆成多次 dispatchGesture 在部分系统上会被取消。
        val length = durationMs.coerceIn(1, GestureDescription.getMaxGestureDuration())
        val path = Path().apply { moveTo(px, py) }
        val ticket =
            wait.start(length) {
                if (stale()) return@start
                done(Result.TIMED_OUT)
            }
        try {
            val stroke = GestureDescription.StrokeDescription(path, 0, length, false)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val accepted =
                binding.gesture(
                    gesture,
                    AccessibilityBinding.GestureCallback { success ->
                        AppLog.log(
                            "系统手势回调：请求=${ticket.id} 完成=$success " +
                                "等待=${SystemClock.uptimeMillis() - ticket.startedAt}毫秒 " +
                                "当前请求=${!stale()}"
                        )
                        if (stale() || !ticket.arrived(success)) return@GestureCallback
                        if (!ticket.complete()) return@GestureCallback
                        if (success) {
                            AppLog.log("手势完成：坐标=${px.toInt()},${py.toInt()}")
                            done(Result.DONE)
                        } else {
                            AppLog.log("手势被取消：坐标=${px.toInt()},${py.toInt()}")
                            done(Result.CANCELLED)
                        }
                    },
                )
            ticket.returned(accepted)
            AppLog.log(
                "系统手势派发返回：请求=${ticket.id} 接受=$accepted " +
                    "耗时=${SystemClock.uptimeMillis() - ticket.startedAt}毫秒"
            )
            if (!accepted) {
                if (!ticket.complete()) return
                AppLog.log("系统拒绝手势：坐标=${px.toInt()},${py.toInt()}")
                done(Result.REJECTED)
            } else if (ticket.expired()) {
                // 同步系统调用可能占住主线程；返回后仍按原截止时间处理。
                ticket.complete()
            }
        } catch (failure: Exception) {
            AppLog.w(PlaybackSession.TAG, "无法发送播放手势", failure)
            if (stale()) return
            if (ticket.expired()) {
                ticket.complete()
                return
            }
            ticket.cancel()
            done(Result.FAILED)
        }
    }
}
