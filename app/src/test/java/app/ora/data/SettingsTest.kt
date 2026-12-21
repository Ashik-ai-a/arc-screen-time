package app.ora.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {

    @Test
    fun `turning the notification off keeps the island and limits running`() {
        val off = Settings(indicatorOn = false)
        assertFalse(off.runs)
        assertTrue(off.copy(islandOn = true).runs)
        assertTrue(off.copy(liquidOn = true, limits = mapOf("com.instagram.android" to 60)).runs)
    }

    @Test
    fun `limits with no apps chosen don't count`() {
        assertFalse(Settings(liquidOn = true).limitsActive)
        assertFalse(Settings(indicatorOn = false, liquidOn = true).runs)
    }

    @Test
    fun `pause stops everything`() {
        assertFalse(Settings(paused = true, indicatorOn = true, islandOn = true).runs)
    }
}
