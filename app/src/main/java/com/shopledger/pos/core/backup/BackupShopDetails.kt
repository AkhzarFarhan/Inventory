package com.shopledger.pos.core.backup

import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The shop details that ride along in a backup. They live in one extra table of the backup copy only: Room ignores
 * tables it does not know, so older app versions can still restore such a file, and the live database never has it
 * except for the moment between a restore and [readAndRemove].
 */
object BackupShopDetails {
    private const val TABLE = "backup_shop_details"

    fun write(copy: SQLiteDatabase, details: Map<String, String>) {
        copy.execSQL("DROP TABLE IF EXISTS `$TABLE`")
        if (details.isEmpty()) return
        copy.execSQL("CREATE TABLE `$TABLE` (`name` TEXT NOT NULL PRIMARY KEY, `value` TEXT NOT NULL)")
        details.forEach { (name, value) ->
            copy.execSQL("INSERT INTO `$TABLE` (`name`, `value`) VALUES (?, ?)", arrayOf(name, value))
        }
    }

    /** Returns the details a restored database carries (empty for older backups) and drops the table. */
    fun readAndRemove(restored: SupportSQLiteDatabase): Map<String, String> {
        val exists = restored.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = '$TABLE'")
            .use { it.moveToFirst() }
        if (!exists) return emptyMap()
        val details = restored.query("SELECT `name`, `value` FROM `$TABLE`").use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
        }
        restored.execSQL("DROP TABLE `$TABLE`")
        return details
    }
}
