package com.theveloper.pixelplay.data.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * `pixelplay_database` 6 to 7 on a device: the animated-cover table is added and validated against the exported
 * schema 7, and a row round-trips. Needs a device or emulator:
 * `./gradlew :app:connectedDebugAndroidTest --tests "*AnimatedCoverMigrationTest"`.
 */
@RunWith(AndroidJUnit4::class)
class AnimatedCoverMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        PixelPlayDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migrates6To7AddingTheAnimatedCoverTable() {
        helper.createDatabase(DB, 6).close()

        val db = helper.runMigrationsAndValidate(DB, 7, true, PixelPlayDatabase.MIGRATION_6_7)
        db.execSQL(
            "INSERT INTO animated_cover_cache (isrc, source_id, found, resolved_at, expires_at) " +
                "VALUES ('USUG12601729', 'catalog', 0, 1, 2)"
        )
        val count = db.query("SELECT COUNT(*) FROM animated_cover_cache").use { c -> c.moveToFirst(); c.getInt(0) }
        assertEquals(1, count)
        db.close()
    }

    private companion object {
        const val DB = "animated_cover_migration_test.db"
    }
}
