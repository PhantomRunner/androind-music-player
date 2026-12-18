package dev.violet.music.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.violet.music.core.model.catalogueSearchKey

val MIGRATION_5_6 =
    object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE tracks ADD COLUMN discNumber INTEGER")
            db.execSQL("ALTER TABLE tracks ADD COLUMN trackNumber INTEGER")
            backfillSearchColumns(
                db,
                table = "tracks",
                source = listOf("title", "artistName", "albumTitle", "COALESCE(albumArtistName, artistName)"),
                target = listOf("searchTitle", "searchArtist", "searchAlbum", "searchAlbumArtist"),
            )
            for (table in listOf("artists", "playlists")) {
                backfillSearchColumns(db, table, listOf("name"), listOf("searchName"))
            }
        }
    }

private fun backfillSearchColumns(
    db: SupportSQLiteDatabase,
    table: String,
    source: List<String>,
    target: List<String>,
) {
    for (column in target) {
        db.execSQL("ALTER TABLE $table ADD COLUMN $column TEXT NOT NULL DEFAULT ''")
    }
    val assignments = target.joinToString { "$it = ?" }
    db.compileStatement("UPDATE $table SET $assignments WHERE id = ?").use { update ->
        var after = ""
        while (true) {
            val rows = db.query(
                SimpleSQLiteQuery(
                    "SELECT id, ${source.joinToString()} FROM $table WHERE id > ? ORDER BY id LIMIT 128",
                    arrayOf(after),
                )
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(List(source.size + 1, cursor::getString))
                    }
                }
            }
            if (rows.isEmpty()) return
            for (row in rows) {
                for (index in source.indices) {
                    update.bindString(index + 1, catalogueSearchKey(row[index + 1]))
                }
                update.bindString(source.size + 1, row[0])
                update.executeUpdateDelete()
            }
            after = rows.last()[0]
        }
    }
}
