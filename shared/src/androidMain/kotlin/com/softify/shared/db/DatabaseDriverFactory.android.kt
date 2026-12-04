package com.softify.shared.db

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver

object AndroidDatabaseContext {
    @Volatile
    var appContext: Context? = null
}

actual fun createDatabaseDriver(inMemory: Boolean): SqlDriver {
    val ctx = checkNotNull(AndroidDatabaseContext.appContext) {
        "AndroidDatabaseContext.appContext must be initialized in MainActivity.onCreate"
    }
    return AndroidSqliteDriver(
        schema = SoftifyDatabase.Schema,
        context = ctx,
        name = if (inMemory) null else "softify.db",
        callback = object : AndroidSqliteDriver.Callback(SoftifyDatabase.Schema) {
            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                runCatching {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS auth_tokens (
                            service TEXT NOT NULL PRIMARY KEY,
                            bearer_token TEXT,
                            cookie_header TEXT,
                            sapisid TEXT,
                            visitor_data TEXT,
                            music_user_token TEXT,
                            account_name TEXT,
                            account_email TEXT,
                            captured_at_ms INTEGER NOT NULL,
                            expires_at_ms INTEGER
                        )
                        """.trimIndent(),
                    )
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS cached_tracks (
                            track_id TEXT NOT NULL PRIMARY KEY,
                            local_path TEXT NOT NULL,
                            file_size_bytes INTEGER NOT NULL DEFAULT 0,
                            bitrate INTEGER NOT NULL DEFAULT 0,
                            container TEXT NOT NULL DEFAULT 'mp4',
                            cached_at_ms INTEGER NOT NULL,
                            last_accessed_ms INTEGER NOT NULL
                        )
                        """.trimIndent(),
                    )
                }
            }
        },
    )
}
