package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Adds the per-workspace agent permission profile (READ_ONLY / SAFE / FULL_AUTO). */
val Migration_35_36 = object : Migration(35, 36) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE workspaces ADD COLUMN permission_profile TEXT NOT NULL DEFAULT 'SAFE'"
        )
    }
}
