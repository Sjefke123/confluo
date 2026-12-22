package nl.confluo.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AssistantTest {
    @Test fun buildsAValidRequest() {
        val o = JSONObject(Assistant.request("claude-opus-5-6", Task.SUMMARIZE, "hallo"))
        assertEquals("claude-opus-5-6", o.getString("model"))
        assertEquals("default", o.getString("fallbacks"))
        assertFalse(o.has("thinking"))
        assertFalse(JSONObject(Assistant.request("claude-haiku-5-5", Task.REPLY, "x")).has("fallbacks"))
    }

    @Test fun readsOnlyTextBlocks() {
        assertEquals("klaar", Assistant.parse("""{"stop_reason":"end_turn","content":[{"type":"thinking","thinking":""},{"type":"text","text":"klaar"}]}"""))
    }

    @Test(expected = IllegalStateException::class) fun surfacesRefusals() {
        Assistant.parse("""{"stop_reason":"refusal","content":[]}""")
    }

    @Test fun longTextKeepsStartAndMostRecentPart() {
        val short = Assistant.shorten("a".repeat(5000) + "b".repeat(5000), 4000)
        org.junit.Assert.assertTrue(short.startsWith("a") && short.endsWith("b") && short.length < 4100)
        org.junit.Assert.assertEquals("kort", Assistant.shorten("kort"))
    }

    @Test fun thinkingIsNotShown() {
        org.junit.Assert.assertEquals("Ja.", Assistant.answerOnly("<think>\nhm\n</think>\n\nJa."))
        org.junit.Assert.assertEquals("Ja.", Assistant.answerOnly("Ja."))
    }
}
