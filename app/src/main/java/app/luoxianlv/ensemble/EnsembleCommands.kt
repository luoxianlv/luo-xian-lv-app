package app.luoxianlv.ensemble

import app.luoxianlv.hot.contract.SharedRealtime
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject

/**
 * 通过共享实时连接发送合奏命令。
 *
 * 服务端回报结果未确认且连接仍在时，只按原命令编号查询一次幂等结果，不重新发送开始、退出等写操作。 失败以服务端给出的提示抛出 [IllegalStateException]；取消协程会释放请求。
 */
internal class EnsembleCommands(
    private val bridge: SharedRealtime.Bridge?,
    private val connected: () -> Boolean = { bridge?.state()?.getBoolean("connected") == true },
) {
    suspend fun send(type: String, body: JSONObject): JSONObject {
        val id = UUID.randomUUID().toString()
        return try {
            request(id, type, body)
        } catch (unknown: Unconfirmed) {
            if (type == "commandResult" || !connected()) throw unknown
            // 只查原幂等结果，不重新发送开始/退出/上传许可等写操作。
            request(
                UUID.randomUUID().toString(),
                "commandResult",
                JSONObject().put("commandId", id),
            )
        }
    }

    private class Unconfirmed : IllegalStateException("操作未确认，请重新同步")

    private suspend fun request(id: String, type: String, body: JSONObject): JSONObject =
        suspendCancellableCoroutine { continuation ->
            val selected = bridge
            if (selected == null) {
                continuation.resumeWithException(IllegalStateException("当前版本尚未开放多人合奏"))
                return@suspendCancellableCoroutine
            }
            val lease =
                selected.send(
                    id,
                    "ensemble",
                    type,
                    body.toString(),
                ) { ok, text ->
                    if (continuation.isActive) {
                        val result = runCatching { JSONObject(text) }
                        if (ok && result.isSuccess) continuation.resume(result.getOrThrow())
                        else if (result.getOrNull()?.optBoolean("unconfirmed") == true)
                            continuation.resumeWithException(Unconfirmed())
                        else
                            continuation.resumeWithException(
                                IllegalStateException(
                                    result.getOrNull()?.optString("message")?.takeIf {
                                        it.isNotBlank()
                                    } ?: "操作未确认，请重新同步"
                                )
                            )
                    }
                }
            continuation.invokeOnCancellation { lease.close() }
        }
}
