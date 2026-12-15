//! Linux desktop platform integration: XDG data/cache paths and MPRIS2 over D-Bus (`zbus`).

use sfy_ports::PlatformServices;
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use zbus::zvariant::{ObjectPath, OwnedValue, Value};
use zbus::{interface, Connection, SignalContext};

pub struct LinuxPlatformServices {
    app_name: String,
}

impl LinuxPlatformServices {
    pub fn new(app_name: impl Into<String>) -> Self {
        Self {
            app_name: app_name.into(),
        }
    }

    fn xdg_dir(&self, env_var: &str, fallback_sub: &str) -> PathBuf {
        if let Ok(val) = std::env::var(env_var) {
            if !val.is_empty() {
                return PathBuf::from(val).join(&self.app_name);
            }
        }
        let home = std::env::var("HOME").unwrap_or_else(|_| "/tmp".into());
        PathBuf::from(home).join(fallback_sub).join(&self.app_name)
    }
}

impl PlatformServices for LinuxPlatformServices {
    fn data_dir(&self) -> String {
        self.xdg_dir("XDG_DATA_HOME", ".local/share")
            .to_string_lossy()
            .into()
    }

    fn cache_dir(&self) -> String {
        self.xdg_dir("XDG_CACHE_HOME", ".cache")
            .to_string_lossy()
            .into()
    }
}

#[derive(Debug, Clone)]
pub enum MprisCommand {
    Play,
    Pause,
    PlayPause,
    Next,
    Previous,
    Stop,
    SeekOffsetMicros(i64),
    SetPositionMicros(i64),
    Raise,
    Quit,
}

#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct MprisState {
    pub playback_status: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub art_url: String,
    pub track_id: String,
    pub length_micros: i64,
    pub position_micros: i64,
}

struct MprisRoot {
    tx: tokio::sync::mpsc::Sender<MprisCommand>,
}

#[interface(name = "org.mpris.MediaPlayer2")]
impl MprisRoot {
    async fn raise(&self) {
        let _ = self.tx.send(MprisCommand::Raise).await;
    }
    async fn quit(&self) {
        let _ = self.tx.send(MprisCommand::Quit).await;
    }

    #[zbus(property)]
    fn can_quit(&self) -> bool {
        true
    }
    #[zbus(property)]
    fn can_raise(&self) -> bool {
        true
    }
    #[zbus(property)]
    fn has_track_list(&self) -> bool {
        false
    }
    #[zbus(property)]
    fn identity(&self) -> &'static str {
        "Softify"
    }
    #[zbus(property)]
    fn desktop_entry(&self) -> &'static str {
        "softify"
    }
    #[zbus(property)]
    fn supported_uri_schemes(&self) -> Vec<&'static str> {
        vec!["https"]
    }
    #[zbus(property)]
    fn supported_mime_types(&self) -> Vec<&'static str> {
        vec!["audio/mp4", "audio/mpeg", "audio/flac", "audio/ogg"]
    }
}

fn sanitize_track_object_path(raw: &str) -> String {
    let alnum: String = raw.chars().filter(|c| c.is_ascii_alphanumeric()).collect();
    if alnum.is_empty() {
        "/org/mpris/MediaPlayer2/Track/none".to_string()
    } else {
        format!("/org/mpris/MediaPlayer2/Track/{alnum}")
    }
}

struct MprisPlayer {
    state: Arc<Mutex<MprisState>>,
    tx: tokio::sync::mpsc::Sender<MprisCommand>,
}

#[interface(name = "org.mpris.MediaPlayer2.Player")]
impl MprisPlayer {
    async fn play(&self) {
        let _ = self.tx.send(MprisCommand::Play).await;
    }
    async fn pause(&self) {
        let _ = self.tx.send(MprisCommand::Pause).await;
    }
    async fn play_pause(&self) {
        let _ = self.tx.send(MprisCommand::PlayPause).await;
    }
    async fn next(&self) {
        let _ = self.tx.send(MprisCommand::Next).await;
    }
    async fn previous(&self) {
        let _ = self.tx.send(MprisCommand::Previous).await;
    }
    async fn stop(&self) {
        let _ = self.tx.send(MprisCommand::Stop).await;
    }
    async fn seek(&self, offset: i64) {
        let _ = self.tx.send(MprisCommand::SeekOffsetMicros(offset)).await;
    }
    async fn set_position(&self, _track_id: ObjectPath<'_>, position: i64) {
        let _ = self
            .tx
            .send(MprisCommand::SetPositionMicros(position))
            .await;
    }

    #[zbus(signal)]
    async fn seeked(ctxt: &SignalContext<'_>, position: i64) -> zbus::Result<()>;

    #[zbus(property)]
    fn playback_status(&self) -> String {
        let st = self.state.lock().unwrap();
        if st.playback_status.is_empty() {
            "Stopped".into()
        } else {
            st.playback_status.clone()
        }
    }

    #[zbus(property)]
    fn position(&self) -> i64 {
        self.state.lock().unwrap().position_micros
    }

    #[zbus(property)]
    fn metadata(&self) -> HashMap<String, OwnedValue> {
        let st = self.state.lock().unwrap();
        let mut map = HashMap::new();
        if let Ok(path) = ObjectPath::try_from(sanitize_track_object_path(&st.track_id)) {
            if let Ok(v) = Value::from(path).try_into() {
                map.insert("mpris:trackid".into(), v);
            }
        }
        if !st.title.is_empty() {
            if let Ok(v) = Value::from(st.title.clone()).try_into() {
                map.insert("xesam:title".into(), v);
            }
        }
        if !st.artist.is_empty() {
            if let Ok(v) = Value::from(vec![st.artist.clone()]).try_into() {
                map.insert("xesam:artist".into(), v);
            }
        }
        if !st.album.is_empty() {
            if let Ok(v) = Value::from(st.album.clone()).try_into() {
                map.insert("xesam:album".into(), v);
            }
        }
        if !st.art_url.is_empty() {
            if let Ok(v) = Value::from(st.art_url.clone()).try_into() {
                map.insert("mpris:artUrl".into(), v);
            }
        }
        if st.length_micros > 0 {
            if let Ok(v) = Value::from(st.length_micros).try_into() {
                map.insert("mpris:length".into(), v);
            }
        }
        map
    }

    #[zbus(property)]
    fn can_go_next(&self) -> bool {
        true
    }
    #[zbus(property)]
    fn can_go_previous(&self) -> bool {
        true
    }
    #[zbus(property)]
    fn can_play(&self) -> bool {
        true
    }
    #[zbus(property)]
    fn can_pause(&self) -> bool {
        true
    }
    #[zbus(property)]
    fn can_seek(&self) -> bool {
        true
    }
    #[zbus(property)]
    fn can_control(&self) -> bool {
        true
    }
}

/// Handle to the running MPRIS2 D-Bus service for pushing live state updates and signals.
pub struct MprisHandle {
    conn: Connection,
    state: Arc<Mutex<MprisState>>,
}

impl MprisHandle {
    pub async fn update(&self, next: MprisState) {
        let (status_changed, metadata_changed, seeked, next_pos) = {
            let mut guard = self.state.lock().unwrap();
            let status_changed = guard.playback_status != next.playback_status;
            let metadata_changed = guard.title != next.title
                || guard.artist != next.artist
                || guard.album != next.album
                || guard.art_url != next.art_url
                || guard.track_id != next.track_id
                || guard.length_micros != next.length_micros;
            let pos_delta = (guard.position_micros - next.position_micros).abs();
            let seeked = !metadata_changed && pos_delta > 2_000_000;
            let next_pos = next.position_micros;
            *guard = next;
            (status_changed, metadata_changed, seeked, next_pos)
        };

        if !status_changed && !metadata_changed && !seeked {
            return;
        }

        if let Ok(iface_ref) = self
            .conn
            .object_server()
            .interface::<_, MprisPlayer>("/org/mpris/MediaPlayer2")
            .await
        {
            let ctxt = iface_ref.signal_context();
            let iface = iface_ref.get().await;
            if status_changed {
                let _ = iface.playback_status_changed(ctxt).await;
            }
            if metadata_changed {
                let _ = iface.metadata_changed(ctxt).await;
            }
            if seeked {
                let _ = MprisPlayer::seeked(ctxt, next_pos).await;
            }
        }
    }
}

/// Start the MPRIS2 D-Bus service on the user's session bus.
pub async fn start_mpris(
    state: Arc<Mutex<MprisState>>,
    tx: tokio::sync::mpsc::Sender<MprisCommand>,
) -> Result<MprisHandle, zbus::Error> {
    let conn = zbus::ConnectionBuilder::session()?
        .name("org.mpris.MediaPlayer2.softify")?
        .serve_at("/org/mpris/MediaPlayer2", MprisRoot { tx: tx.clone() })?
        .serve_at(
            "/org/mpris/MediaPlayer2",
            MprisPlayer {
                state: state.clone(),
                tx,
            },
        )?
        .build()
        .await?;
    Ok(MprisHandle { conn, state })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn xdg_paths_resolve_cleanly() {
        let svc = LinuxPlatformServices::new("softify");
        assert!(svc.data_dir().ends_with("softify"));
        assert!(svc.cache_dir().ends_with("softify"));
    }
}
