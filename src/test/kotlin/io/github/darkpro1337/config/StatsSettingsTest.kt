package io.github.darkpro1337.config

import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StatsSettingsTest {
    @Test
    fun `defaults to loopback and stays down without a token`() {
        val settings = StatsSettings.parse(null, null, null, null, null)
        assertTrue(settings.enabled)
        assertEquals("127.0.0.1", settings.host)
        assertEquals(8765, settings.port)
        assertFalse(settings.httpConfigured)
        assertTrue(settings.adminIds.isEmpty())
        assertEquals(ZoneId.of("GMT+4"), settings.zone)
    }

    @Test
    fun `parses bind port token and admin ids`() {
        val settings = StatsSettings.parse(
            enabledRaw = "true",
            hostRaw = "10.8.0.1",
            portRaw = "9100",
            tokenRaw = "secret",
            adminIdsRaw = "10, 20,10",
        )
        assertTrue(settings.httpConfigured)
        assertEquals("10.8.0.1", settings.host)
        assertEquals(9100, settings.port)
        assertEquals(setOf(10L, 20L), settings.adminIds)
    }

    @Test
    fun `rejects a disabled misspell and a bad admin id`() {
        assertFailsWith<IllegalStateException> {
            StatsSettings.parse("yes", null, null, "t", null)
        }
        assertFailsWith<IllegalStateException> {
            StatsSettings.parse(null, null, null, "t", "nope")
        }
        assertFailsWith<IllegalStateException> {
            StatsSettings.parse(null, null, null, null, null, "Not/AZone")
        }
        val disabled = StatsSettings.parse("false", null, null, "t", null)
        assertFalse(disabled.enabled)
        assertFalse(disabled.httpConfigured)
    }
}
