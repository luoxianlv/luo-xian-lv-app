package app.luoxianlv.ensemble

import android.os.Bundle
import app.luoxianlv.hot.contract.SharedRealtime
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EnsembleCommandsTest {
    private data class Sent(val id: String, val type: String, val body: JSONObject)

    /** 依次用预设回复应答每条命令，并记录实际发出的命令。 */
    private class ScriptedBridge(vararg replies: Pair<Boolean, String>) : SharedRealtime.Bridge {
        private val pending = ArrayDeque(replies.toList())
        val sent = mutableListOf<Sent>()

        override fun send(
            id: String,
            topic: String,
            type: String,
            json: String,
            completion: SharedRealtime.Completion,
        ): AutoCloseable {
            assertEquals("ensemble", topic)
            sent += Sent(id, type, JSONObject(json))
            val (ok, text) = pending.removeFirst()
            completion.complete(ok, text)
            return AutoCloseable {}
        }

        override fun state() = Bundle()

        override fun clock() = Bundle()

        override fun prepareRun(runId: String) = Unit

        override fun stopScheduled() = Unit

        override fun schedule(
            plan: Bundle,
            execute: SharedRealtime.Execution,
            completion: SharedRealtime.Completion,
        ) = AutoCloseable {}

        override fun observe(listener: SharedRealtime.Listener) = AutoCloseable {}

        override fun account(accessToken: String) = Unit

        override fun room(active: Boolean, performing: Boolean) = Unit
    }

    private val unconfirmed = false to """{"unconfirmed":true}"""

    @Test
    fun returnsTheServerReply() = runBlocking {
        val bridge = ScriptedBridge(true to """{"room":{"id":"r"}}""")
        val reply = EnsembleCommands(bridge).send("join", JSONObject().put("code", "123456"))
        assertEquals("r", reply.getJSONObject("room").getString("id"))
        assertEquals("join", bridge.sent.single().type)
        assertEquals("123456", bridge.sent.single().body.getString("code"))
    }

    @Test
    fun unconfirmedWritesAreLookedUpByTheOriginalIdInsteadOfResent() = runBlocking {
        val bridge = ScriptedBridge(unconfirmed, true to """{"ok":true}""")
        val reply = EnsembleCommands(bridge, connected = { true }).send("start", JSONObject())
        assertEquals(true, reply.getBoolean("ok"))
        val (first, lookup) = bridge.sent
        assertEquals("start", first.type)
        assertEquals("commandResult", lookup.type)
        assertEquals(first.id, lookup.body.getString("commandId"))
        assertNotEquals(first.id, lookup.id)
    }

    @Test
    fun unconfirmedWhileDisconnectedFailsWithoutLookup() {
        val bridge = ScriptedBridge(unconfirmed)
        val failure =
            assertThrows(IllegalStateException::class.java) {
                runBlocking {
                    EnsembleCommands(bridge, connected = { false }).send("stop", JSONObject())
                }
            }
        assertEquals("操作未确认，请重新同步", failure.message)
        assertEquals(1, bridge.sent.size)
    }

    @Test
    fun anUnconfirmedLookupIsNotLookedUpAgain() {
        val bridge = ScriptedBridge(unconfirmed)
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                EnsembleCommands(bridge, connected = { true })
                    .send("commandResult", JSONObject().put("commandId", "x"))
            }
        }
        assertEquals(1, bridge.sent.size)
    }

    @Test
    fun rejectionsSurfaceTheServerMessage() {
        val bridge = ScriptedBridge(false to """{"message":"房间已满"}""")
        val failure =
            assertThrows(IllegalStateException::class.java) {
                runBlocking { EnsembleCommands(bridge).send("join", JSONObject()) }
            }
        assertEquals("房间已满", failure.message)
    }

    @Test
    fun withoutARealtimeBridgeEnsembleIsUnavailable() {
        val failure =
            assertThrows(IllegalStateException::class.java) {
                runBlocking { EnsembleCommands(null).send("create", JSONObject()) }
            }
        assertEquals("当前版本尚未开放多人合奏", failure.message)
    }
}
