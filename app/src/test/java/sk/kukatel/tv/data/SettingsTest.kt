package sk.kukatel.tv.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsTest {
    @Test
    fun orderRowsAppliesOrderAndHidesRows() {
        val rows = listOf("A", "B", "C", "D")
        assertEquals(listOf("C", "A", "B", "D"), orderRows(rows, { it }, listOf("C", "A"), emptySet()))
        assertEquals(listOf("C", "B", "D"), orderRows(rows, { it }, listOf("C", "A"), setOf("A")))
        // Unknown entries in the saved order are ignored.
        assertEquals(rows, orderRows(rows, { it }, listOf("X"), emptySet()))
    }

    @Test
    fun backupSurvivesRoundTripAndToleratesMissingFields() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }
        val b = Backup(
            language = "sk",
            settings = AppSettings(player = PLAYER_VLC, audioLang = "cs", hiddenRows = setOf("Upcoming")),
            tmdbToken = "tok",
            modules = listOf(BackupModule("https://x/manifest.json", false)),
        )
        assertEquals(b, json.decodeFromString(Backup.serializer(), json.encodeToString(Backup.serializer(), b)))
        // An old or hand-written file with only a version still imports with defaults.
        assertEquals(Backup(), json.decodeFromString(Backup.serializer(), """{"version":1}"""))
    }
}
