package dev.mytop.pythia.ui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PluginInventoryTest {
    private fun row(value: String) = Json.parseToJsonElement(value) as JsonObject

    @Test fun reportsOnlyObservedEnablementNotRunningOrPermission() {
        val rows = pluginInventory(listOf(
            row("""{"id":"a","display_name":"A","enabled":true,"origin":"Built-in","categories":["engine"]}"""),
            row("""{"id":"b","display_name":"B","enabled":false}"""),
            row("""{"id":"c","enabled":"true"}"""),
        ))
        assertEquals(listOf("Enabled", "Disabled", "Enablement unknown"), rows.map { it.status })
        assertEquals(listOf("engine"), rows[0].categories)
        assertTrue(rows[0].canChangeEnablement)
        assertFalse(rows[2].canChangeEnablement)
        assertNull(rows[2].enabled)
    }

    @Test fun duplicateOrExplicitConflictCannotSelectEitherInstance() {
        val rows = pluginInventory(listOf(
            row("""{"id":"a","display_name":"A","enabled":true,"origin":"Built-in"}"""),
            row("""{"id":"a","display_name":"Other","enabled":false,"origin":"Python package"}"""),
            row("""{"id":"b","enabled":true,"identity_conflict":true}"""),
            row("""{"id":"","enabled":true}"""),
        ))
        assertEquals(listOf("a", "b"), rows.map { it.id })
        rows.forEach {
            assertTrue(it.identityConflict)
            assertFalse(it.canChangeEnablement)
            assertNull(it.origin)
        }
    }
}
