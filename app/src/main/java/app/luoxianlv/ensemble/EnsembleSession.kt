package app.luoxianlv.ensemble

import android.content.Context

/** 当前业务代次唯一的合奏控制器；页面与悬浮窗共用同一房间状态。 */
internal object EnsembleSession {
    var current: EnsembleController? = null
        private set

    fun open(context: Context) {
        if (current == null) current = EnsembleController(context)
    }

    fun suspendWork() {
        current?.suspendWork()
    }

    fun resumeWork() {
        current?.resumeWork()
    }

    fun close() {
        current?.close()
        current = null
    }
}
