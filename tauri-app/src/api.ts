import { invoke } from "@tauri-apps/api/core";
import { listen, type UnlistenFn } from "@tauri-apps/api/event";

export interface ArtistRef {
  id: string | null;
  name: string;
}

export interface TrackMeta {
  provider: string;
  provider_track_id: string;
  title: string;
  artists: ArtistRef[];
  album: string | null;
  album_id: string | null;
  duration_ms: number | null;
  artwork_url: string | null;
  explicit: boolean;
  isrc: string | null;
}

export interface AudioFormatReport {
  source_codec: string;
  source_bitrate_kbps: number | null;
  bitrate_source: string;
  source_sample_rate_hz: number;
  output_sample_rate_hz: number;
  output_device: string;
  resampled: boolean;
}

export interface ProviderDiagnostic {
  provider_id: string;
  status: string;
  result_count: number;
  error: string | null;
}

export interface PlaylistSummaryDto {
  id: string;
  name: string;
  track_count: number;
  artwork_url?: string | null;
}

export interface ArtistAlbumDto {
  title: string;
  artwork_url?: string | null;
  track_count: number;
}

export interface ArtistProfileDto {
  name: string;
  artwork_url?: string | null;
  top_tracks: TrackMeta[];
  albums: ArtistAlbumDto[];
}

export interface SpotifyWebPlaylistDto {
  id: string;
  name: string;
  owner: string;
  track_count: number;
  image_url: string | null;
  url: string;
}

export interface SpotifyWebSessionDto {
  display_name: string;
  access_token: string;
  playlists: SpotifyWebPlaylistDto[];
}

export interface ImportSummaryDto {
  playlist_id: string;
  playlist_name: string;
  total: number;
  matched: number;
  needs_review: number;
  failed: number;
}

export interface LyricLine {
  start_ms: number;
  end_ms: number | null;
  text: string;
}

export interface LyricsDocument {
  source: string;
  lines: LyricLine[];
  plain_text: string | null;
  synced_lrc: string | null;
  offset_ms: number;
  user_corrected: boolean;
}

export interface AppStateSnapshot {
  playback_status: "Stopped" | "Buffering" | "Playing" | "Paused" | "Error";
  position_ms: number;
  duration_ms: number | null;
  current_track: TrackMeta | null;
  active_provider: string | null;
  queue: TrackMeta[];
  queue_index: number | null;
  format_report: AudioFormatReport | null;
  last_error: string | null;
  provider_diagnostics: ProviderDiagnostic[];
  logs: string[];
  restored_from_backup: boolean;
  repeat_mode: string;
  shuffle: boolean;
  reduce_effects: boolean;
  favorites: TrackMeta[];
  history: TrackMeta[];
  playlists: PlaylistSummaryDto[];
  lyrics: LyricsDocument | null;
}

export function trackArtist(t: TrackMeta | null | undefined): string {
  if (!t || !t.artists.length) return "Unknown Artist";
  return t.artists.map((a) => a.name).join(", ");
}

export function trackKey(t: TrackMeta): string {
  return `${t.provider}:${t.provider_track_id}`;
}

export function formatMs(ms: number | null | undefined): string {
  const totalSec = Math.max(0, Math.floor((ms ?? 0) / 1000));
  const mins = Math.floor(totalSec / 60);
  const secs = totalSec % 60;
  return `${mins}:${secs.toString().padStart(2, "0")}`;
}

export const api = {
  getState: () => invoke<AppStateSnapshot>("get_state"),
  subscribe: (cb: (snap: AppStateSnapshot) => void): Promise<UnlistenFn> =>
    listen<AppStateSnapshot>("softify://state", (e) => cb(e.payload)),
  search: (query: string, limit = 25) =>
    invoke<TrackMeta[]>("search", { query, limit }),
  playTrack: (track: TrackMeta) => invoke<void>("play_track", { track }),
  playTracksBatch: (tracks: TrackMeta[], shuffle = false) =>
    invoke<void>("play_tracks_batch", { tracks, shuffle }),
  enqueue: (track: TrackMeta) => invoke<void>("enqueue", { track }),
  playNext: (track: TrackMeta) => invoke<void>("play_next", { track }),
  clearQueue: () => invoke<void>("clear_queue"),
  pause: () => invoke<void>("pause"),
  resume: () => invoke<void>("resume"),
  seek: (positionMs: number) => invoke<void>("seek", { positionMs }),
  next: () => invoke<void>("next"),
  prev: () => invoke<void>("prev"),
  setQualityMode: (mode: string) => invoke<void>("set_quality_mode", { mode }),
  setEqEnabled: (enabled: boolean) => invoke<void>("set_eq_enabled", { enabled }),
  setEqBands: (gainsDb: number[], preampDb: number) =>
    invoke<void>("set_eq_bands", { gainsDb, preampDb }),
  setMixConfig: (gapless: boolean, crossfadeMs: number) =>
    invoke<void>("set_mix_config", { gapless, crossfadeMs }),
  setSpatialConfig: (params: {
    wideningEnabled: boolean;
    widening3dPct: number;
    eightDEnabled: boolean;
    eightDSpeedHz: number;
    eightDDepthPct: number;
    reverbEnabled: boolean;
    reverbMixPct: number;
    reverbRoomPct: number;
    reverbDampPct: number;
    monoEnabled: boolean;
  }) => invoke<void>("set_spatial_config", params),
  importSpotifyPlaylist: (input: string, name?: string) =>
    invoke<ImportSummaryDto>("import_spotify_playlist", { input, name: name ?? null }),
  openSpotifyLogin: () => invoke<void>("open_spotify_login"),
  closeSpotifyLogin: () => invoke<void>("close_spotify_login"),
  fetchSpotifyWebPlaylists: (input: string) =>
    invoke<SpotifyWebSessionDto>("fetch_spotify_web_playlists", { input }),
  onSpotifySession: (
    cb: (session: SpotifyWebSessionDto) => void
  ): Promise<UnlistenFn> =>
    listen<SpotifyWebSessionDto>("softify://spotify-session", (e) =>
      cb(e.payload)
    ),
  onImportProgress: (
    cb: (progress: { done: number; total: number }) => void
  ): Promise<UnlistenFn> =>
    listen<{ done: number; total: number }>("softify://import-progress", (e) =>
      cb(e.payload)
    ),
  toggleFavorite: (track: TrackMeta) => invoke<boolean>("toggle_favorite", { track }),
  createPlaylist: (name: string) => invoke<string>("create_playlist", { name }),
  addToPlaylist: (playlistId: string, track: TrackMeta) =>
    invoke<void>("add_to_playlist", { playlistId, track }),
  playlistTracks: (playlistId: string) =>
    invoke<TrackMeta[]>("playlist_tracks", { playlistId }),
  renamePlaylist: (playlistId: string, name: string) =>
    invoke<void>("rename_playlist", { playlistId, name }),
  deletePlaylist: (playlistId: string) =>
    invoke<void>("delete_playlist", { playlistId }),
  removeFromPlaylist: (playlistId: string, track: TrackMeta) =>
    invoke<void>("remove_from_playlist", { playlistId, track }),
  getArtistProfile: (name: string) =>
    invoke<ArtistProfileDto>("get_artist_profile", { name }),
  toggleShuffle: () => invoke<void>("toggle_shuffle"),
  cycleRepeat: () => invoke<void>("cycle_repeat"),
  setReduceEffects: (enabled: boolean) =>
    invoke<void>("set_reduce_effects", { enabled }),
  adjustLyricsOffset: (deltaMs: number) =>
    invoke<void>("adjust_lyrics_offset", { deltaMs }),
  saveUserLyrics: (syncedLrc: string | null, plainText: string | null) =>
    invoke<void>("save_user_lyrics", { syncedLrc, plainText }),
  getOtaStatus: () => invoke<OtaStatus>("get_ota_status"),
  checkOtaUpdate: (manifestUrl?: string) =>
    invoke<OtaStatus>("check_ota_update", { manifestUrl: manifestUrl ?? null }),
  rollbackOta: () => invoke<OtaStatus>("rollback_ota"),
};

export interface OtaStatus {
  builtin_version: string;
  ota_version?: string | null;
  ota_active: boolean;
  entry_js?: string | null;
  entry_css?: string | null;
  update_available: boolean;
  last_error?: string | null;
}
