package com.softify.shared.db

import app.cash.sqldelight.db.SqlDriver

expect fun createDatabaseDriver(inMemory: Boolean = false): SqlDriver

internal fun ensureUpgradeTables(driver: SqlDriver) {
    runCatching {
        driver.execute(
            identifier = null,
            sql = """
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
                );
            """.trimIndent(),
            parameters = 0,
        )
    }
    runCatching {
        driver.execute(
            identifier = null,
            sql = """
                CREATE TABLE IF NOT EXISTS cached_tracks (
                    track_id TEXT NOT NULL PRIMARY KEY,
                    local_path TEXT NOT NULL,
                    file_size_bytes INTEGER NOT NULL DEFAULT 0,
                    bitrate INTEGER NOT NULL DEFAULT 0,
                    container TEXT NOT NULL DEFAULT 'mp4',
                    cached_at_ms INTEGER NOT NULL,
                    last_accessed_ms INTEGER NOT NULL
                );
            """.trimIndent(),
            parameters = 0,
        )
    }
}
