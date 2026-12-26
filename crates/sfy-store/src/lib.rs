//! SQLite store for Softify with WAL, FTS5, versioned migrations, rotating backups, and corruption recovery.

pub mod migrations;

use rusqlite::{params, Connection, OpenFlags};
use sfy_domain::{
    ArtistRef, PlaylistId, ProviderId, ProviderTrackId, StoreError, TrackId, TrackMeta,
};
use sfy_ports::{CachedLyrics, PlaylistSummary, SavedPlaybackState, Store};
use std::path::{Path, PathBuf};
use std::sync::Mutex;

pub struct SqliteStore {
    conn: Mutex<Connection>,
    db_path: PathBuf,
    backup_dir: PathBuf,
    /// Set to `true` if startup detected corruption and restored from a backup (for UI notice).
    pub restored_from_backup: bool,
}

impl SqliteStore {
    /// Open or create the user database at `db_path`, running `PRAGMA quick_check` and migrations.
    /// If `quick_check` fails or the file is unreadable as SQLite, restores from the newest valid backup.
    pub fn open(
        db_path: impl AsRef<Path>,
        backup_dir: impl AsRef<Path>,
    ) -> Result<Self, StoreError> {
        let db_path = db_path.as_ref().to_path_buf();
        let backup_dir = backup_dir.as_ref().to_path_buf();
        if let Some(parent) = db_path.parent() {
            std::fs::create_dir_all(parent).map_err(|e| StoreError::Backend(e.to_string()))?;
        }
        std::fs::create_dir_all(&backup_dir).map_err(|e| StoreError::Backend(e.to_string()))?;

        let mut restored_from_backup = false;
        let conn_res = Self::try_open_and_check(&db_path);
        let mut conn = match conn_res {
            Ok(c) => c,
            Err(err) => {
                tracing::warn!(error = %err, "database check failed; attempting backup restore");
                if Self::restore_latest_backup(&db_path, &backup_dir)? {
                    restored_from_backup = true;
                    Self::try_open_and_check(&db_path)?
                } else {
                    return Err(err);
                }
            }
        };

        conn.pragma_update(None, "journal_mode", "WAL")
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        conn.pragma_update(None, "foreign_keys", "ON")
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        migrations::apply_migrations(&mut conn)?;

        Ok(Self {
            conn: Mutex::new(conn),
            db_path,
            backup_dir,
            restored_from_backup,
        })
    }

    /// Open an in-memory store (for tests).
    pub fn open_in_memory() -> Result<Self, StoreError> {
        let mut conn =
            Connection::open_in_memory().map_err(|e| StoreError::Backend(e.to_string()))?;
        conn.pragma_update(None, "foreign_keys", "ON")
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        migrations::apply_migrations(&mut conn)?;
        Ok(Self {
            conn: Mutex::new(conn),
            db_path: PathBuf::from(":memory:"),
            backup_dir: PathBuf::new(),
            restored_from_backup: false,
        })
    }

    fn try_open_and_check(path: &Path) -> Result<Connection, StoreError> {
        let conn = Connection::open_with_flags(
            path,
            OpenFlags::SQLITE_OPEN_READ_WRITE | OpenFlags::SQLITE_OPEN_CREATE,
        )
        .map_err(|e| StoreError::Corrupted(e.to_string()))?;

        let check: String = conn
            .pragma_query_value(None, "quick_check", |r| r.get(0))
            .map_err(|e| StoreError::Corrupted(e.to_string()))?;
        if check != "ok" {
            return Err(StoreError::Corrupted(check));
        }
        Ok(conn)
    }

    /// Create a consistent backup using `VACUUM INTO`, keeping at most `keep` rotating backups.
    pub fn create_backup(&self, keep: usize) -> Result<PathBuf, StoreError> {
        if self.backup_dir.as_os_str().is_empty() {
            return Err(StoreError::Backend(
                "no backup directory for in-memory store".into(),
            ));
        }
        let ts = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map_err(|e| StoreError::Backend(e.to_string()))?
            .as_millis();
        let target = self.backup_dir.join(format!("softify-backup-{ts}.sqlite"));
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let escaped = target.to_string_lossy().replace('\'', "''");
        conn.execute(&format!("VACUUM INTO '{escaped}'"), [])
            .map_err(|e| StoreError::Backend(e.to_string()))?;

        let mut backups = Self::sorted_backups(&self.backup_dir)?;
        while backups.len() > keep.max(1) {
            if let Some(oldest) = backups.first().cloned() {
                let _ = std::fs::remove_file(oldest);
                backups.remove(0);
            }
        }
        Ok(target)
    }

    fn sorted_backups(dir: &Path) -> Result<Vec<PathBuf>, StoreError> {
        let mut files: Vec<PathBuf> = std::fs::read_dir(dir)
            .map_err(|e| StoreError::Backend(e.to_string()))?
            .filter_map(|e| e.ok().map(|x| x.path()))
            .filter(|p| p.extension().and_then(|s| s.to_str()) == Some("sqlite"))
            .collect();
        files.sort();
        Ok(files)
    }

    fn restore_latest_backup(db_path: &Path, backup_dir: &Path) -> Result<bool, StoreError> {
        let mut backups = Self::sorted_backups(backup_dir)?;
        backups.reverse();
        for b in backups {
            if Self::try_open_and_check(&b).is_ok() {
                // Remove stale WAL/SHM sidecars if present before replacing.
                let _ = std::fs::remove_file(format!("{}-wal", db_path.display()));
                let _ = std::fs::remove_file(format!("{}-shm", db_path.display()));
                std::fs::copy(&b, db_path).map_err(|e| StoreError::Backend(e.to_string()))?;
                return Ok(true);
            }
        }
        Ok(false)
    }

    pub fn db_path(&self) -> &Path {
        &self.db_path
    }
}

impl Store for SqliteStore {
    fn schema_version(&self) -> Result<u32, StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        conn.pragma_query_value(None, "user_version", |r| r.get(0))
            .map_err(|e| StoreError::Backend(e.to_string()))
    }

    fn save_track(&self, canonical_id: &TrackId, meta: &TrackMeta) -> Result<(), StoreError> {
        let mut conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let tx = conn
            .transaction()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let artists_json =
            serde_json::to_string(&meta.artists).map_err(|e| StoreError::Backend(e.to_string()))?;
        let artists_text = meta
            .artists
            .iter()
            .map(|a| a.name.as_str())
            .collect::<Vec<_>>()
            .join(", ");

        tx.execute(
            r#"INSERT INTO track (id, title, artists_json, album, duration_ms, artwork_url, explicit, isrc)
               VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
               ON CONFLICT(id) DO UPDATE SET
                 title = excluded.title,
                 artists_json = excluded.artists_json,
                 album = excluded.album,
                 duration_ms = excluded.duration_ms,
                 artwork_url = excluded.artwork_url,
                 explicit = excluded.explicit,
                 isrc = excluded.isrc"#,
            params![
                canonical_id.0,
                meta.title,
                artists_json,
                meta.album,
                meta.duration_ms.map(|d| d as i64),
                meta.artwork_url,
                meta.explicit as i32,
                meta.isrc,
            ],
        )
        .map_err(|e| StoreError::Backend(e.to_string()))?;

        tx.execute(
            r#"INSERT OR REPLACE INTO provider_ref (provider, provider_track_id, track_id)
               VALUES (?1, ?2, ?3)"#,
            params![meta.provider.0, meta.provider_track_id.0, canonical_id.0],
        )
        .map_err(|e| StoreError::Backend(e.to_string()))?;

        tx.execute(
            "DELETE FROM track_fts WHERE track_id = ?1",
            params![canonical_id.0],
        )
        .map_err(|e| StoreError::Backend(e.to_string()))?;
        tx.execute(
            "INSERT INTO track_fts (track_id, title, artists, album) VALUES (?1, ?2, ?3, ?4)",
            params![
                canonical_id.0,
                meta.title,
                artists_text,
                meta.album.as_deref().unwrap_or("")
            ],
        )
        .map_err(|e| StoreError::Backend(e.to_string()))?;

        tx.commit().map_err(|e| StoreError::Backend(e.to_string()))
    }

    fn search_tracks(
        &self,
        query: &str,
        limit: u32,
    ) -> Result<Vec<(TrackId, TrackMeta)>, StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let mut stmt = conn
            .prepare(
                r#"SELECT t.id, t.title, t.artists_json, t.album, t.duration_ms, t.artwork_url, t.explicit, t.isrc,
                          COALESCE(pr.provider, 'local'), COALESCE(pr.provider_track_id, t.id)
                   FROM track_fts f
                   JOIN track t ON t.id = f.track_id
                   LEFT JOIN provider_ref pr ON pr.track_id = t.id
                   WHERE track_fts MATCH ?1
                   GROUP BY t.id
                   LIMIT ?2"#,
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;

        let rows = stmt
            .query_map(params![query, limit], |row| {
                let artists_json: String = row.get(2)?;
                let artists: Vec<ArtistRef> =
                    serde_json::from_str(&artists_json).unwrap_or_default();
                let dur: Option<i64> = row.get(4)?;
                let explicit_int: i32 = row.get(6)?;
                let id: String = row.get(0)?;
                Ok((
                    TrackId(id),
                    TrackMeta {
                        provider: ProviderId(row.get(8)?),
                        provider_track_id: ProviderTrackId(row.get(9)?),
                        title: row.get(1)?,
                        artists,
                        album: row.get(3)?,
                        album_id: None,
                        duration_ms: dur.map(|d| d as u64),
                        artwork_url: row.get(5)?,
                        explicit: explicit_int != 0,
                        isrc: row.get(7)?,
                    },
                ))
            })
            .map_err(|e| StoreError::Backend(e.to_string()))?;

        rows.collect::<Result<Vec<_>, _>>()
            .map_err(|e| StoreError::Backend(e.to_string()))
    }

    fn create_playlist(&self, id: &PlaylistId, name: &str) -> Result<(), StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        conn.execute(
            "INSERT OR REPLACE INTO playlist (id, name) VALUES (?1, ?2)",
            params![id.0, name],
        )
        .map_err(|e| StoreError::Backend(e.to_string()))?;
        Ok(())
    }

    fn rename_playlist(&self, id: &PlaylistId, new_name: &str) -> Result<(), StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        conn.execute(
            "UPDATE playlist SET name = ?2 WHERE id = ?1",
            params![id.0, new_name],
        )
        .map_err(|e| StoreError::Backend(e.to_string()))?;
        Ok(())
    }

    fn delete_playlist(&self, id: &PlaylistId) -> Result<(), StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        conn.execute(
            "DELETE FROM playlist_item WHERE playlist_id = ?1",
            params![id.0],
        )
        .map_err(|e| StoreError::Backend(e.to_string()))?;
        conn.execute("DELETE FROM playlist WHERE id = ?1", params![id.0])
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        Ok(())
    }

    fn add_to_playlist(
        &self,
        playlist_id: &PlaylistId,
        track_id: &TrackId,
    ) -> Result<(), StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let next_pos: i64 = conn
            .query_row(
                "SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_item WHERE playlist_id = ?1",
                params![playlist_id.0],
                |r| r.get(0),
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        conn.execute(
            "INSERT INTO playlist_item (playlist_id, position, track_id) VALUES (?1, ?2, ?3)",
            params![playlist_id.0, next_pos, track_id.0],
        )
        .map_err(|e| StoreError::Backend(e.to_string()))?;
        Ok(())
    }

    fn remove_from_playlist(
        &self,
        playlist_id: &PlaylistId,
        track_id: &TrackId,
    ) -> Result<(), StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        conn.execute(
            "DELETE FROM playlist_item WHERE playlist_id = ?1 AND track_id = ?2",
            params![playlist_id.0, track_id.0],
        )
        .map_err(|e| StoreError::Backend(e.to_string()))?;
        Ok(())
    }

    fn list_playlist_tracks(&self, playlist_id: &PlaylistId) -> Result<Vec<TrackId>, StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let mut stmt = conn
            .prepare(
                "SELECT track_id FROM playlist_item WHERE playlist_id = ?1 ORDER BY position ASC",
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let rows = stmt
            .query_map(params![playlist_id.0], |r| Ok(TrackId(r.get(0)?)))
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        rows.collect::<Result<Vec<_>, _>>()
            .map_err(|e| StoreError::Backend(e.to_string()))
    }

    fn list_playlists(&self) -> Result<Vec<PlaylistSummary>, StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let mut stmt = conn
            .prepare(
                r#"SELECT p.id, p.name, COUNT(pi.track_id),
                          (SELECT t.artwork_url
                           FROM playlist_item pi2
                           JOIN track t ON t.id = pi2.track_id
                           WHERE pi2.playlist_id = p.id AND t.artwork_url IS NOT NULL
                           ORDER BY pi2.position ASC LIMIT 1)
                   FROM playlist p
                   LEFT JOIN playlist_item pi ON pi.playlist_id = p.id
                   GROUP BY p.id
                   ORDER BY p.created_at DESC"#,
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let rows = stmt
            .query_map([], |r| {
                let count: i64 = r.get(2)?;
                Ok(PlaylistSummary {
                    id: PlaylistId(r.get(0)?),
                    name: r.get(1)?,
                    track_count: count.max(0) as u32,
                    artwork_url: r.get(3)?,
                })
            })
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        rows.collect::<Result<Vec<_>, _>>()
            .map_err(|e| StoreError::Backend(e.to_string()))
    }

    fn list_playlist_track_metas(
        &self,
        playlist_id: &PlaylistId,
    ) -> Result<Vec<TrackMeta>, StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let mut stmt = conn
            .prepare(
                r#"SELECT t.id, t.title, t.artists_json, t.album, t.duration_ms, t.artwork_url, t.explicit, t.isrc,
                          COALESCE(pr.provider, 'local'), COALESCE(pr.provider_track_id, t.id)
                   FROM playlist_item pi
                   JOIN track t ON t.id = pi.track_id
                   LEFT JOIN provider_ref pr ON pr.track_id = t.id
                   WHERE pi.playlist_id = ?1
                   GROUP BY pi.position
                   ORDER BY pi.position ASC"#,
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let rows = stmt
            .query_map(params![playlist_id.0], row_to_track_meta)
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        rows.collect::<Result<Vec<_>, _>>()
            .map_err(|e| StoreError::Backend(e.to_string()))
    }

    fn set_favorite(
        &self,
        track_id: &TrackId,
        meta: &TrackMeta,
        liked: bool,
    ) -> Result<(), StoreError> {
        self.save_track(track_id, meta)?;
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        if liked {
            conn.execute(
                "INSERT OR IGNORE INTO favorite (track_id) VALUES (?1)",
                params![track_id.0],
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        } else {
            conn.execute(
                "DELETE FROM favorite WHERE track_id = ?1",
                params![track_id.0],
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        }
        Ok(())
    }

    fn is_favorite(&self, track_id: &TrackId) -> Result<bool, StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let count: i64 = conn
            .query_row(
                "SELECT COUNT(1) FROM favorite WHERE track_id = ?1",
                params![track_id.0],
                |r| r.get(0),
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        Ok(count > 0)
    }

    fn list_favorites(&self, limit: u32) -> Result<Vec<TrackMeta>, StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let mut stmt = conn
            .prepare(
                r#"SELECT t.id, t.title, t.artists_json, t.album, t.duration_ms, t.artwork_url, t.explicit, t.isrc,
                          COALESCE(pr.provider, 'local'), COALESCE(pr.provider_track_id, t.id)
                   FROM favorite f
                   JOIN track t ON t.id = f.track_id
                   LEFT JOIN provider_ref pr ON pr.track_id = t.id
                   GROUP BY t.id
                   ORDER BY f.added_at DESC
                   LIMIT ?1"#,
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let rows = stmt
            .query_map(params![limit], row_to_track_meta)
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        rows.collect::<Result<Vec<_>, _>>()
            .map_err(|e| StoreError::Backend(e.to_string()))
    }

    fn record_history(&self, track_id: &TrackId, meta: &TrackMeta) -> Result<(), StoreError> {
        self.save_track(track_id, meta)?;
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let target_norm = normalized_track_identity(&meta.title, &meta.artists);

        let mut stmt = conn
            .prepare(
                r#"SELECT h.id, h.track_id, t.title, t.artists_json,
                          (h.played_at >= strftime('%s','now') - 300) AS is_recent
                   FROM history h
                   JOIN track t ON t.id = h.track_id
                   ORDER BY h.played_at DESC, h.id DESC
                   LIMIT 10"#,
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let rows = stmt
            .query_map([], |row| {
                Ok((
                    row.get::<_, i64>(0)?,
                    row.get::<_, String>(1)?,
                    row.get::<_, String>(2)?,
                    row.get::<_, String>(3)?,
                    row.get::<_, bool>(4)?,
                ))
            })
            .map_err(|e| StoreError::Backend(e.to_string()))?;

        let mut match_id: Option<i64> = None;
        for (idx, row) in rows.enumerate() {
            let (hid, h_tid, h_title, h_artists_json, is_recent) =
                row.map_err(|e| StoreError::Backend(e.to_string()))?;
            let h_artists: Vec<ArtistRef> =
                serde_json::from_str(&h_artists_json).unwrap_or_default();
            let same_track = h_tid == track_id.0
                || normalized_track_identity(&h_title, &h_artists) == target_norm;
            if same_track && (idx == 0 || is_recent) {
                match_id = Some(hid);
                break;
            }
        }
        drop(stmt);

        if let Some(existing_id) = match_id {
            conn.execute(
                "UPDATE history SET track_id = ?1, played_at = strftime('%s','now') WHERE id = ?2",
                params![track_id.0, existing_id],
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        } else {
            conn.execute(
                "INSERT INTO history (track_id) VALUES (?1)",
                params![track_id.0],
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        }
        Ok(())
    }

    fn list_history(&self, limit: u32) -> Result<Vec<TrackMeta>, StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let fetch_limit = limit.saturating_mul(3).max(50);
        let mut stmt = conn
            .prepare(
                r#"SELECT t.id, t.title, t.artists_json, t.album, t.duration_ms, t.artwork_url, t.explicit, t.isrc,
                          COALESCE(pr.provider, 'local'), COALESCE(pr.provider_track_id, t.id)
                   FROM history h
                   JOIN track t ON t.id = h.track_id
                   LEFT JOIN provider_ref pr ON pr.track_id = t.id
                   GROUP BY h.id
                   ORDER BY h.played_at DESC, h.id DESC
                   LIMIT ?1"#,
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let rows = stmt
            .query_map(params![fetch_limit], row_to_track_meta)
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let mut out: Vec<TrackMeta> = Vec::with_capacity(limit as usize);
        let mut prev_key: Option<(String, String)> = None;
        for row in rows {
            let meta = row.map_err(|e| StoreError::Backend(e.to_string()))?;
            let key = normalized_track_identity(&meta.title, &meta.artists);
            if prev_key.as_ref() == Some(&key) {
                continue;
            }
            prev_key = Some(key);
            out.push(meta);
            if out.len() >= limit as usize {
                break;
            }
        }
        Ok(out)
    }

    fn save_playback_state(&self, state: &SavedPlaybackState) -> Result<(), StoreError> {
        for t in &state.queue {
            let tid = TrackId(format!("{}:{}", t.provider.0, t.provider_track_id.0));
            self.save_track(&tid, t)?;
        }
        let mut conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let tx = conn
            .transaction()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        tx.execute("DELETE FROM queue_state", [])
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        for (idx, t) in state.queue.iter().enumerate() {
            let tid = format!("{}:{}", t.provider.0, t.provider_track_id.0);
            tx.execute(
                "INSERT INTO queue_state (position, track_id) VALUES (?1, ?2)",
                params![idx as i64, tid],
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        }
        tx.execute(
            r#"INSERT INTO playback_state (id, current_track_id, position_ms, repeat_mode, shuffle)
               VALUES (1, ?1, ?2, ?3, ?4)
               ON CONFLICT(id) DO UPDATE SET
                 current_track_id = excluded.current_track_id,
                 position_ms = excluded.position_ms,
                 repeat_mode = excluded.repeat_mode,
                 shuffle = excluded.shuffle"#,
            params![
                state.current_index.map(|i| i.to_string()),
                state.position_ms as i64,
                state.repeat_mode,
                state.shuffle as i32,
            ],
        )
        .map_err(|e| StoreError::Backend(e.to_string()))?;
        tx.commit().map_err(|e| StoreError::Backend(e.to_string()))
    }

    fn load_playback_state(&self) -> Result<SavedPlaybackState, StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let mut stmt = conn
            .prepare(
                r#"SELECT t.id, t.title, t.artists_json, t.album, t.duration_ms, t.artwork_url, t.explicit, t.isrc,
                          COALESCE(pr.provider, 'local'), COALESCE(pr.provider_track_id, t.id)
                   FROM queue_state qs
                   JOIN track t ON t.id = qs.track_id
                   LEFT JOIN provider_ref pr ON pr.track_id = t.id
                   GROUP BY qs.position
                   ORDER BY qs.position ASC"#,
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let queue = stmt
            .query_map([], row_to_track_meta)
            .map_err(|e| StoreError::Backend(e.to_string()))?
            .collect::<Result<Vec<_>, _>>()
            .map_err(|e| StoreError::Backend(e.to_string()))?;

        let meta_row: Result<(Option<String>, i64, String, i32), _> = conn.query_row(
            "SELECT current_track_id, position_ms, repeat_mode, shuffle FROM playback_state WHERE id = 1",
            [],
            |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?)),
        );
        match meta_row {
            Ok((idx_str, pos_ms, repeat_mode, shuffle)) => Ok(SavedPlaybackState {
                queue,
                current_index: idx_str.and_then(|s| s.parse().ok()),
                position_ms: pos_ms.max(0) as u64,
                repeat_mode,
                shuffle: shuffle != 0,
            }),
            Err(rusqlite::Error::QueryReturnedNoRows) => Ok(SavedPlaybackState::default()),
            Err(e) => Err(StoreError::Backend(e.to_string())),
        }
    }

    fn get_setting(&self, key: &str) -> Result<Option<String>, StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        match conn.query_row(
            "SELECT value FROM settings WHERE key = ?1",
            params![key],
            |r| r.get(0),
        ) {
            Ok(v) => Ok(Some(v)),
            Err(rusqlite::Error::QueryReturnedNoRows) => Ok(None),
            Err(e) => Err(StoreError::Backend(e.to_string())),
        }
    }

    fn set_setting(&self, key: &str, value: &str) -> Result<(), StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        conn.execute(
            "INSERT INTO settings (key, value) VALUES (?1, ?2) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            params![key, value],
        )
        .map_err(|e| StoreError::Backend(e.to_string()))?;
        Ok(())
    }

    fn get_lyrics(&self, track_id: &TrackId) -> Result<Option<CachedLyrics>, StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let mut stmt = conn
            .prepare(
                "SELECT track_id, source, synced_lrc, plain_text, offset_ms, user_corrected FROM lyrics WHERE track_id = ?1",
            )
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        let mut rows = stmt
            .query(params![track_id.0])
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        if let Some(row) = rows
            .next()
            .map_err(|e| StoreError::Backend(e.to_string()))?
        {
            let uc: i64 = row.get(5).map_err(|e| StoreError::Backend(e.to_string()))?;
            Ok(Some(CachedLyrics {
                track_id: TrackId(row.get(0).map_err(|e| StoreError::Backend(e.to_string()))?),
                source: row.get(1).map_err(|e| StoreError::Backend(e.to_string()))?,
                synced_lrc: row.get(2).map_err(|e| StoreError::Backend(e.to_string()))?,
                plain_text: row.get(3).map_err(|e| StoreError::Backend(e.to_string()))?,
                offset_ms: row.get(4).map_err(|e| StoreError::Backend(e.to_string()))?,
                user_corrected: uc != 0,
            }))
        } else {
            Ok(None)
        }
    }

    fn save_lyrics(&self, entry: &CachedLyrics) -> Result<(), StoreError> {
        let conn = self
            .conn
            .lock()
            .map_err(|e| StoreError::Backend(e.to_string()))?;
        conn.execute(
            "INSERT INTO lyrics (track_id, source, synced_lrc, plain_text, offset_ms, user_corrected, updated_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, strftime('%s','now'))
             ON CONFLICT(track_id) DO UPDATE SET
                source = CASE WHEN lyrics.user_corrected = 1 AND excluded.user_corrected = 0 THEN lyrics.source ELSE excluded.source END,
                synced_lrc = CASE WHEN lyrics.user_corrected = 1 AND excluded.user_corrected = 0 THEN lyrics.synced_lrc ELSE excluded.synced_lrc END,
                plain_text = CASE WHEN lyrics.user_corrected = 1 AND excluded.user_corrected = 0 THEN lyrics.plain_text ELSE excluded.plain_text END,
                offset_ms = CASE WHEN lyrics.user_corrected = 1 AND excluded.user_corrected = 0 THEN lyrics.offset_ms ELSE excluded.offset_ms END,
                user_corrected = CASE WHEN lyrics.user_corrected = 1 THEN 1 ELSE excluded.user_corrected END,
                updated_at = strftime('%s','now')",
            params![
                entry.track_id.0,
                entry.source,
                entry.synced_lrc,
                entry.plain_text,
                entry.offset_ms,
                if entry.user_corrected { 1i64 } else { 0i64 },
            ],
        )
        .map_err(|e| StoreError::Backend(e.to_string()))?;
        Ok(())
    }
}

fn normalized_track_identity(title: &str, artists: &[ArtistRef]) -> (String, String) {
    let norm_title = title.trim().to_lowercase();
    let norm_artist = artists
        .first()
        .map(|a| a.name.trim().to_lowercase())
        .unwrap_or_default();
    (norm_title, norm_artist)
}

fn row_to_track_meta(row: &rusqlite::Row<'_>) -> rusqlite::Result<TrackMeta> {
    let artists_json: String = row.get(2)?;
    let artists: Vec<ArtistRef> = serde_json::from_str(&artists_json).unwrap_or_default();
    let dur: Option<i64> = row.get(4)?;
    let explicit_int: i32 = row.get(6)?;
    Ok(TrackMeta {
        provider: ProviderId(row.get(8)?),
        provider_track_id: ProviderTrackId(row.get(9)?),
        title: row.get(1)?,
        artists,
        album: row.get(3)?,
        album_id: None,
        duration_ms: dur.map(|d| d as u64),
        artwork_url: row.get(5)?,
        explicit: explicit_int != 0,
        isrc: row.get(7)?,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn temp_dir(label: &str) -> PathBuf {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let p = std::env::temp_dir().join(format!("softify-{label}-{nanos}"));
        std::fs::create_dir_all(&p).unwrap();
        p
    }

    fn sample_track(id: &str, title: &str) -> TrackMeta {
        TrackMeta {
            provider: ProviderId("jiosaavn".into()),
            provider_track_id: ProviderTrackId(id.into()),
            title: title.into(),
            artists: vec![ArtistRef {
                id: None,
                name: "Arijit Singh".into(),
            }],
            album: Some("Brahmastra".into()),
            album_id: None,
            duration_ms: Some(268_000),
            artwork_url: None,
            explicit: false,
            isrc: None,
        }
    }

    #[test]
    fn migrations_from_every_previous_version() {
        // Fresh -> latest
        let store = SqliteStore::open_in_memory().unwrap();
        assert_eq!(store.schema_version().unwrap(), migrations::LATEST_VERSION);

        // v1 -> latest
        let mut conn = Connection::open_in_memory().unwrap();
        conn.execute_batch(migrations::MIGRATIONS[0].sql).unwrap();
        conn.pragma_update(None, "user_version", 1u32).unwrap();
        migrations::apply_migrations(&mut conn).unwrap();
        let ver: u32 = conn
            .pragma_query_value(None, "user_version", |r| r.get(0))
            .unwrap();
        assert_eq!(ver, migrations::LATEST_VERSION);
    }

    #[test]
    fn fts5_search_and_playlists() {
        let store = SqliteStore::open_in_memory().unwrap();
        let tid = TrackId("t1".into());
        store
            .save_track(&tid, &sample_track("saavn-1", "Kesariya"))
            .unwrap();
        let found = store.search_tracks("Kesariya", 10).unwrap();
        assert_eq!(found.len(), 1);
        assert_eq!(found[0].0, tid);

        let pid = PlaylistId("p1".into());
        store.create_playlist(&pid, "Favorites").unwrap();
        store.add_to_playlist(&pid, &tid).unwrap();
        assert_eq!(store.list_playlist_tracks(&pid).unwrap(), vec![tid]);
    }

    #[test]
    fn corruption_recovery_restores_latest_backup() {
        let root = temp_dir("corrupt");
        let db_path = root.join("user.sqlite");
        let backup_dir = root.join("backups");

        {
            let store = SqliteStore::open(&db_path, &backup_dir).unwrap();
            assert!(!store.restored_from_backup);
            store
                .save_track(&TrackId("t1".into()), &sample_track("s1", "Tum Hi Ho"))
                .unwrap();
            store.create_backup(3).unwrap();
        }

        // Corrupt the primary DB file
        std::fs::write(&db_path, b"not a valid sqlite database header!!").unwrap();

        let recovered = SqliteStore::open(&db_path, &backup_dir).unwrap();
        assert!(recovered.restored_from_backup);
        let found = recovered.search_tracks("Tum", 10).unwrap();
        assert_eq!(found.len(), 1);

        let _ = std::fs::remove_dir_all(&root);
    }

    #[test]
    fn store_handles_5000_tracks_in_playlist() {
        let store = SqliteStore::open_in_memory().unwrap();
        let pid = PlaylistId("mega".into());
        store.create_playlist(&pid, "Mega 5000").unwrap();
        for i in 0..5000u32 {
            let tid = TrackId(format!("t-{i}"));
            let meta = sample_track(&format!("s-{i}"), &format!("Track {i}"));
            store.save_track(&tid, &meta).unwrap();
            store.add_to_playlist(&pid, &tid).unwrap();
        }
        let metas = store.list_playlist_track_metas(&pid).unwrap();
        assert_eq!(metas.len(), 5000);
    }

    #[test]
    fn lyrics_cache_persists_user_corrected_and_offset() {
        let store = SqliteStore::open_in_memory().unwrap();
        assert_eq!(store.schema_version().unwrap(), 3);
        let tid = TrackId("track-lyrics-1".into());
        store
            .save_lyrics(&CachedLyrics {
                track_id: tid.clone(),
                source: "lrclib".into(),
                synced_lrc: Some("[00:01.00] First".into()),
                plain_text: Some("First".into()),
                offset_ms: 0,
                user_corrected: false,
            })
            .unwrap();

        // User corrects lyrics and sets offset
        store
            .save_lyrics(&CachedLyrics {
                track_id: tid.clone(),
                source: "user".into(),
                synced_lrc: Some("[00:01.20] User First".into()),
                plain_text: Some("User First".into()),
                offset_ms: -500,
                user_corrected: true,
            })
            .unwrap();

        // Subsequent non-user refetch must NOT overwrite user_corrected or offset_ms
        store
            .save_lyrics(&CachedLyrics {
                track_id: tid.clone(),
                source: "betterlyrics".into(),
                synced_lrc: Some("[00:01.00] Refetched".into()),
                plain_text: Some("Refetched".into()),
                offset_ms: 0,
                user_corrected: false,
            })
            .unwrap();

        let loaded = store.get_lyrics(&tid).unwrap().unwrap();
        assert!(loaded.user_corrected);
        assert_eq!(loaded.offset_ms, -500);
        assert_eq!(loaded.source, "user");
        assert_eq!(loaded.synced_lrc.as_deref(), Some("[00:01.20] User First"));
    }

    #[test]
    fn record_history_deduplicates_consecutive_and_normalized_tracks() {
        let store = SqliteStore::open_in_memory().unwrap();
        let t1 = sample_track("s1", "Kesariya");
        let tid1 = TrackId("jiosaavn:s1".into());
        store.record_history(&tid1, &t1).unwrap();
        store.record_history(&tid1, &t1).unwrap();

        // Same normalized title + primary artist from another provider
        let mut t1_alt = sample_track("yt1", "  kesariya  ");
        t1_alt.provider = ProviderId("ytmusic".into());
        t1_alt.artists[0].name = "arijit singh".into();
        let tid1_alt = TrackId("ytmusic:yt1".into());
        store.record_history(&tid1_alt, &t1_alt).unwrap();

        let hist = store.list_history(10).unwrap();
        assert_eq!(hist.len(), 1);

        // Playing a different track creates a new entry
        let t2 = sample_track("s2", "Tum Hi Ho");
        let tid2 = TrackId("jiosaavn:s2".into());
        store.record_history(&tid2, &t2).unwrap();

        let hist2 = store.list_history(10).unwrap();
        assert_eq!(hist2.len(), 2);
        assert_eq!(hist2[0].title, "Tum Hi Ho");
    }
}
