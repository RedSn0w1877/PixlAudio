package com.theveloper.pixelplay.data.database

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * The 6-to-7 migration of the main database (animated covers), held against the schema files Room exported
 * (`app/schemas/.../PixelPlayDatabase/6.json` and `7.json`), like [SearchHistorySchemaTest]: Room validates a
 * migrated database against its schema on open, so the CREATE statement has to be exactly what Room wrote.
 * The device-side test that migrates a real version 6 file is `AnimatedCoverMigrationTest`.
 */
class AnimatedCoverSchemaTest {

    private fun database(version: Int): JsonObject {
        val relative = "schemas/com.theveloper.pixelplay.data.database.PixelPlayDatabase/$version.json"
        val file = listOf(File(relative), File("app/$relative")).first { it.isFile }
        return Json.parseToJsonElement(file.readText()).jsonObject["database"]!!.jsonObject
    }

    private fun entities(version: Int): Map<String, JsonObject> =
        database(version)["entities"]!!.jsonArray.map { it.jsonObject }
            .associateBy { it["tableName"]!!.jsonPrimitive.content }

    @Test
    fun `schema 7 is version 7`() {
        assertEquals(7, database(7)["version"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `the migration creates the table exactly as Room declares it`() {
        val table = entities(7).getValue("animated_cover_cache")
        assertEquals(
            table["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", "animated_cover_cache"),
            PixelPlayDatabase.ANIMATED_COVER_CREATE_SQL,
        )
        assertEquals(0, table["indices"]?.jsonArray?.size ?: 0, "no indices to create")
    }

    @Test
    fun `version 7 only adds the animated cover table`() {
        val v6 = entities(6)
        val v7 = entities(7)
        assertEquals(setOf("animated_cover_cache"), v7.keys - v6.keys)
        assertEquals(v6.keys, v7.keys - "animated_cover_cache")
        for ((name, old) in v6) assertEquals(old, v7[name], "table $name is untouched")
        assertEquals(database(6)["views"], database(7)["views"])
    }
}
