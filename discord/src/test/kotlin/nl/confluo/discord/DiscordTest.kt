package nl.confluo.discord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiscordTest {
    @Test fun parsesDocumentedResponses() {
        val user = DiscordApi.parseUser("""{"id":"80","username":"nelly","global_name":null,"avatar":null}""")
        assertEquals("nelly", user.displayName)
        assertNull(user.avatarUrl)
        val guild = DiscordApi.parseGuilds("""[{"id":"1","name":"Club","icon":"abc","owner":true,"permissions":"2056"}]""").single()
        assertEquals(listOf("Beheerder", "Berichten sturen"), guild.permissions)
    }
}
