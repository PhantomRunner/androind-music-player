package dev.violet.music

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.violet.music.core.database.ALL_MIGRATIONS
import dev.violet.music.core.database.MusicDatabase
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

/** Guards what an installed app needs to accept the next version and keep its data. */
@RunWith(AndroidJUnit4::class)
class UpgradeCompatibilityTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    /**
     * Schemas that are already on phones. Add a line for each new version and never change an old one:
     * Room refuses to open a database whose schema changed without a new version.
     */
    private val released = mapOf(
        1 to "c39afd5e9558751f6ac9a8c85cf2f714",
        2 to "b46c9b8136d6a815c06e1f9448e3db7c",
        3 to "bc55be9b65ce22b85ba843ee24e5d769",
        4 to "0f03c27383e54c002d20970187d03816",
        5 to "e3b4f61c9568c99f9c6cf324a141845d",
        6 to "cbf4233abc821cff28a42d365e012306",
        7 to "54a9c4b1e0eae6f1f56e38f51921ea4e",
        8 to "1cc7816e8184e3c4b0fbdf06bc20c182",
    )

    @Test
    fun packageIdentityNeverChanges() {
        val identities = mapOf("observer" to "dev.violet.music", "standard" to "dev.violet.player")
        assertEquals(identities[BuildConfig.FLAVOR], BuildConfig.APPLICATION_ID)
        // Version 0.4.0 used code 5.
        assertTrue(BuildConfig.VERSION_CODE > 5)
        val (major, minor, patch) = BuildConfig.VERSION_NAME.split('.').map(String::toInt)
        assertEquals(major * 10_000 + minor * 100 + patch, BuildConfig.VERSION_CODE)
    }

    @Test
    fun shortcutsOpenThisEdition() {
        val parser = context.resources.getXml(R.xml.shortcuts)
        val targets = buildList {
            while (parser.next() != XmlPullParser.END_DOCUMENT)
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == "intent")
                    add(Intent.parseIntent(context.resources, parser, parser).component)
        }
        assertEquals(List(3) { ComponentName(context, MainActivity::class.java) }, targets)
    }

    @Test
    fun releasedSchemasAreUnchanged() {
        assertEquals(released, released.mapValues { (version, _) -> schema(version).getString("identityHash") })
    }

    @Test
    fun everyReleasedDatabaseOpensWithItsData() {
        for (version in released.keys) {
            val name = "upgrade-$version.db"
            val tables = create(name, version)
            val room = Room.databaseBuilder(context, MusicDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
            try {
                // Opening runs the migrations and compares the result with the current entities.
                val database = room.openHelper.writableDatabase
                assertEquals("A schema is missing from the list above", released.keys.max(), database.version)
                for (table in tables) database.query("SELECT COUNT(*) FROM `$table`").use {
                    it.moveToFirst()
                    assertTrue("$table lost its row when upgrading from $version", it.getInt(0) >= 1)
                }
                database.query("PRAGMA foreign_key_check").use { assertEquals("From $version", 0, it.count) }
            } finally {
                room.close()
            }
        }
    }

    /** One row in every table. Equal keys everywhere keep all references valid. */
    private fun create(name: String, version: Int): List<String> {
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        val schema = schema(version)
        return SQLiteDatabase.openOrCreateDatabase(file, null).use { database ->
            schema.getJSONArray("setupQueries").strings().forEach(database::execSQL)
            val entities = schema.getJSONArray("entities").objects().map { entity ->
                val table = entity.getString("tableName")
                database.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                entity.optJSONArray("indices")?.objects()?.forEach {
                    database.execSQL(it.getString("createSql").replace("\${TABLE_NAME}", table))
                }
                val fields = entity.getJSONArray("fields").objects()
                database.execSQL(
                    "INSERT INTO `$table` (${fields.joinToString { "`${it.getString("columnName")}`" }}) VALUES " +
                        "(${fields.joinToString { if (it.getString("affinity") == "TEXT") "'x'" else "1" }})"
                )
                table
            }
            database.version = version
            entities
        }
    }

    private fun schema(version: Int) =
        JSONObject(File("schemas/${MusicDatabase::class.java.name}/$version.json").readText()).getJSONObject("database")

    private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)

    private fun JSONArray.strings() = (0 until length()).map(::getString)
}
