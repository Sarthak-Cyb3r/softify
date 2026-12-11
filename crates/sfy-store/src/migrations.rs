//! Versioned SQLite migrations for Softify user data.
//! Caches (lyrics, artwork, metadata) are kept separate from user data so only user data is backed up.

use rusqlite::Connection;
use sfy_domain::StoreError;

pub const LATEST_VERSION: u32 = 3;

pub struct Migration {
    pub version: u32,
    pub sql: &'static str,
}

pub const MIGRATIONS: &[Migration] = &[
    Migration {
        version: 1,
        sql: r#"
            CREATE TABLE IF NOT EXISTS track (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                artists_json TEXT NOT NULL,
                album TEXT,
                duration_ms INTEGER,
                artwork_url TEXT,
                explicit INTEGER NOT NULL DEFAULT 0,
                isrc TEXT
            );

            CREATE TABLE IF NOT EXISTS provider_ref (
                provider TEXT NOT NULL,
                provider_track_id TEXT NOT NULL,
                track_id TEXT NOT NULL REFERENCES track(id) ON DELETE CASCADE,
                PRIMARY KEY (provider, provider_track_id)
            );

            CREATE TABLE IF NOT EXISTS playlist (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                created_at INTEGER NOT NULL DEFAULT (strftime('%s','now'))
            );

            CREATE TABLE IF NOT EXISTS playlist_item (
                playlist_id TEXT NOT NULL REFERENCES playlist(id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                track_id TEXT NOT NULL REFERENCES track(id) ON DELETE CASCADE,
                PRIMARY KEY (playlist_id, position)
            );

            CREATE TABLE IF NOT EXISTS favorite (
                track_id TEXT PRIMARY KEY REFERENCES track(id) ON DELETE CASCADE,
                added_at INTEGER NOT NULL DEFAULT (strftime('%s','now'))
            );

            CREATE TABLE IF NOT EXISTS history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                track_id TEXT NOT NULL REFERENCES track(id) ON DELETE CASCADE,
                played_at INTEGER NOT NULL DEFAULT (strftime('%s','now'))
            );

            CREATE TABLE IF NOT EXISTS queue_state (
                position INTEGER PRIMARY KEY,
                track_id TEXT NOT NULL REFERENCES track(id) ON DELETE CASCADE
            );

            CREATE TABLE IF NOT EXISTS playback_state (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                current_track_id TEXT,
                position_ms INTEGER NOT NULL DEFAULT 0,
                repeat_mode TEXT NOT NULL DEFAULT 'off',
                shuffle INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS audio_settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS eq_preset (
                name TEXT PRIMARY KEY,
                preamp_db REAL NOT NULL DEFAULT 0.0,
                bands_json TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS import_job (
                id TEXT PRIMARY KEY,
                source TEXT NOT NULL,
                state TEXT NOT NULL,
                total_items INTEGER NOT NULL DEFAULT 0,
                processed_items INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS import_item (
                job_id TEXT NOT NULL REFERENCES import_job(id) ON DELETE CASCADE,
                idx INTEGER NOT NULL,
                query TEXT NOT NULL,
                status TEXT NOT NULL,
                matched_track_id TEXT,
                PRIMARY KEY (job_id, idx)
            );
        "#,
    },
    Migration {
        version: 2,
        sql: r#"
            CREATE VIRTUAL TABLE IF NOT EXISTS track_fts USING fts5(
                track_id UNINDEXED,
                title,
                artists,
                album
            );

            INSERT INTO track_fts (track_id, title, artists, album)
            SELECT id, title, artists_json, COALESCE(album, '') FROM track
            WHERE id NOT IN (SELECT track_id FROM track_fts);
        "#,
    },
    Migration {
        version: 3,
        sql: r#"
            CREATE TABLE IF NOT EXISTS lyrics (
                track_id TEXT PRIMARY KEY,
                source TEXT NOT NULL,
                synced_lrc TEXT,
                plain_text TEXT,
                offset_ms INTEGER NOT NULL DEFAULT 0,
                user_corrected INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL DEFAULT (strftime('%s','now'))
            );
        "#,
    },
];

pub fn apply_migrations(conn: &mut Connection) -> Result<(), StoreError> {
    let current: u32 = conn
        .pragma_query_value(None, "user_version", |r| r.get(0))
        .map_err(|e| StoreError::Migration(e.to_string()))?;

    for m in MIGRATIONS {
        if m.version > current {
            let tx = conn
                .transaction()
                .map_err(|e| StoreError::Migration(e.to_string()))?;
            tx.execute_batch(m.sql)
                .map_err(|e| StoreError::Migration(format!("v{}: {e}", m.version)))?;
            tx.pragma_update(None, "user_version", m.version)
                .map_err(|e| StoreError::Migration(e.to_string()))?;
            tx.commit()
                .map_err(|e| StoreError::Migration(e.to_string()))?;
        }
    }
    Ok(())
}
