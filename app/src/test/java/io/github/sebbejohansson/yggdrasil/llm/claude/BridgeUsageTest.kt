package io.github.sebbejohansson.yggdrasil.llm.claude

import android.app.Application
import io.github.sebbejohansson.yggdrasil.llm.LlmMessage
import io.github.sebbejohansson.yggdrasil.llm.LlmRequest
import io.github.sebbejohansson.yggdrasil.llm.LlmRole
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a `/v1/complete` answer used, as the bridge passes on claude's own words, and the usage row made of it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BridgeUsageTest {
    @Test
    fun `adds the cache to the input, as Sindri counts it`() {
        val a = BridgeClient.parseAnswer(JSONObject("""{"text":"hi",
            "usage":{"input_tokens":12,"output_tokens":34,"cache_read_input_tokens":1000,"cache_creation_input_tokens":200},
            "costUsd":0.0123,"model":"some-model"}"""))
        assertEquals("hi", a.text)
        assertEquals(BridgeUsage(tokensIn = 1212, cacheRead = 1000, cacheWrite = 200, tokensOut = 34, costUsd = 0.0123, model = "some-model"), a.usage)
    }

    @Test
    fun `an older bridge says nothing of it, and a partial answer reads`() {
        assertNull(BridgeClient.parseAnswer(JSONObject("""{"text":"hi"}""")).usage)
        val partial = BridgeClient.parseAnswer(JSONObject("""{"text":"hi","usage":{"output_tokens":3}}""")).usage!!
        assertEquals(0L, partial.tokensIn)
        assertEquals(3L, partial.tokensOut)
        assertEquals(0.0, partial.costUsd, 0.0)
        assertEquals("", partial.model)
    }

    @Test
    fun `makes the usage row with the chat's session and the request's purpose`() {
        val request = LlmRequest(listOf(LlmMessage(LlmRole.USER, "hi")), purpose = "chat", session = "phone-4")
        val used = BridgeUsage(1212, 1000, 200, 34, 0.0123, "some-model")
        val row = ClaudeBridgeProvider.row(request, used, at = 99, ref = "ref-1")!!
        assertEquals("ref-1", row.ref)
        assertEquals(99L, row.at)
        assertEquals("claude", row.engine)
        assertEquals("some-model", row.model)
        assertEquals("phone-4", row.session)
        assertEquals("chat", row.feature)
        assertEquals(1212L, row.tokensIn)
        assertEquals(1000L, row.cacheRead)
        assertEquals(200L, row.cacheWrite)
        assertEquals(34L, row.tokensOut)
        assertEquals(0.0123, row.costUsd, 1e-9)
        assertEquals(false, row.sent)
        assertEquals("", ClaudeBridgeProvider.row(request.copy(session = null, purpose = "jobs"), used, 1, "r")!!.session)
        assertNull(ClaudeBridgeProvider.row(request, null, 1, "r"))
    }
}
