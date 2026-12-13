import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  ChevronDown,
  Edit3,
  Heart,
  ListMusic,
  Mic2,
  Pause,
  Play,
  Repeat,
  Repeat1,
  Shuffle,
  SkipBack,
  SkipForward,
  X,
} from "lucide-react";
import {
  api,
  formatMs,
  trackArtist,
  trackKey,
  type AppStateSnapshot,
  type LyricsDocument,
  type TrackMeta,
} from "../api";
import { Artwork, ArtworkBackdrop } from "./Artwork";

export type PlayerSkin = "Flagship" | "Turntable" | "Cassette" | "Click-Wheel" | "Minimal";

function useSmoothPositionMs(status: string, positionMs: number): number {
  const [smooth, setSmooth] = useState(positionMs);
  useEffect(() => {
    setSmooth(positionMs);
    if (status !== "Playing") return;
    const start = performance.now();
    const id = window.setInterval(() => {
      setSmooth(positionMs + (performance.now() - start));
    }, 50);
    return () => window.clearInterval(id);
  }, [status, positionMs]);
  return smooth;
}

function getActiveLineIndex(lyrics: LyricsDocument | null, posMs: number): number {
  if (!lyrics || !lyrics.lines.length || !lyrics.synced_lrc) return -1;
  const eff = Math.max(0, posMs + lyrics.offset_ms);
  let idx = -1;
  for (let i = 0; i < lyrics.lines.length; i++) {
    if (lyrics.lines[i].start_ms <= eff) idx = i;
    else break;
  }
  return idx;
}

export function NowPlayingOverlay({
  state,
  initialSkin,
  onDismiss,
  onOpenQueue,
  onOpenLyrics,
}: {
  state: AppStateSnapshot;
  initialSkin: PlayerSkin;
  onDismiss: () => void;
  onOpenQueue: () => void;
  onOpenLyrics: () => void;
}) {
  const [skin, setSkin] = useState<PlayerSkin>(initialSkin);
  const track = state.current_track;
  const smoothPos = useSmoothPositionMs(state.playback_status, state.position_ms);
  const isFav = track ? state.favorites.some((f) => trackKey(f) === trackKey(track)) : false;
  const upNext =
    state.queue_index !== null ? state.queue[state.queue_index + 1] ?? null : null;
  const dur = Math.max(1, state.duration_ms ?? 1);
  const activeIdx = useMemo(
    () => getActiveLineIndex(state.lyrics, smoothPos),
    [state.lyrics, smoothPos]
  );
  const activeRef = useRef<HTMLButtonElement | null>(null);
  useEffect(() => {
    activeRef.current?.scrollIntoView({ behavior: "smooth", block: "center" });
  }, [activeIdx]);

  return (
    <div className="fixed inset-0 z-40 bg-[#0B0D12] flex flex-col justify-between p-6 overflow-hidden">
      <ArtworkBackdrop
        url={track?.artwork_url}
        title={track?.title ?? "Softify"}
        reduceEffects={state.reduce_effects}
      />

      <header className="relative z-10 flex items-center justify-between gap-4">
        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={onDismiss}
            className="w-10 h-10 rounded-full bg-[#131722]/80 border border-[#1D2230] flex items-center justify-center text-[#F4F6FA] hover:bg-[#1B202E]"
          >
            <ChevronDown className="w-5 h-5" />
          </button>
          <div className="hidden md:flex items-center gap-1 p-1 rounded-full bg-[#131722]/80 border border-[#1D2230]">
            {(["Flagship", "Turntable", "Cassette", "Click-Wheel", "Minimal"] as PlayerSkin[]).map(
              (m) => (
                <button
                  key={m}
                  type="button"
                  onClick={() => setSkin(m)}
                  className={`px-3 py-1 rounded-full text-xs font-medium transition-colors ${
                    skin === m
                      ? "bg-[#F4F6FA] text-[#0B0D12]"
                      : "text-[#9BA3B4] hover:text-[#F4F6FA]"
                  }`}
                >
                  {m}
                </button>
              )
            )}
          </div>
        </div>

        <div className="flex items-center gap-2">
          {state.format_report && (
            <span className="font-mono-tech text-[11px] px-3 py-1 rounded-full bg-[#1F2536] text-[#E2E8F5] border border-[#262C3D]">
              {state.format_report.source_bitrate_kbps ?? 0} kbps{" "}
              {state.format_report.source_codec.toUpperCase()}
            </span>
          )}
          <button
            type="button"
            disabled={!track}
            onClick={onOpenLyrics}
            className={`w-10 h-10 rounded-full bg-[#131722]/80 border border-[#1D2230] flex items-center justify-center ${
              state.lyrics ? "text-[#F4F6FA]" : "text-[#9BA3B4]"
            } hover:bg-[#1B202E]`}
          >
            <Mic2 className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={onOpenQueue}
            className="w-10 h-10 rounded-full bg-[#131722]/80 border border-[#1D2230] flex items-center justify-center text-[#F4F6FA] hover:bg-[#1B202E]"
          >
            <ListMusic className="w-4 h-4" />
          </button>
        </div>
      </header>

      <main className="relative z-10 flex-1 max-w-6xl w-full mx-auto grid grid-cols-1 lg:grid-cols-2 gap-10 items-center py-4 min-h-0">
        <div className="flex flex-col items-center justify-center gap-6">
          <SkinStage
            skin={skin}
            track={track}
            playing={state.playback_status === "Playing"}
            reduceEffects={state.reduce_effects}
            positionMs={smoothPos}
          />

          <div className="w-full max-w-md flex items-center justify-between gap-3">
            <div className="min-w-0">
              <h2 className="font-display text-2xl font-bold text-[#F4F6FA] truncate">
                {track?.title ?? "Nothing playing"}
              </h2>
              <p className="text-sm text-[#9BA3B4] truncate">{trackArtist(track)}</p>
            </div>
            {track && (
              <button
                type="button"
                onClick={() => api.toggleFavorite(track)}
                className="p-2 rounded-full hover:bg-[#1B202E]"
              >
                <Heart
                  className={`w-5 h-5 ${
                    isFav ? "fill-[#F4F6FA] text-[#F4F6FA]" : "text-[#9BA3B4]"
                  }`}
                />
              </button>
            )}
          </div>

          <div className="w-full max-w-md flex flex-col gap-2">
            <input
              type="range"
              min={0}
              max={dur}
              value={Math.min(dur, Math.max(0, smoothPos))}
              onChange={(e) => api.seek(Number(e.target.value))}
              className="w-full accent-[#F4F6FA] cursor-pointer h-1.5 bg-[#262C3D] rounded-lg"
            />
            <div className="flex justify-between text-[11px] font-mono-tech text-[#9BA3B4] tabular-nums">
              <span>{formatMs(smoothPos)}</span>
              <span>{formatMs(state.duration_ms)}</span>
            </div>
          </div>

          <div className="w-full max-w-md flex items-center justify-evenly">
            <button
              type="button"
              onClick={() => api.toggleShuffle()}
              className={state.shuffle ? "text-[#F4F6FA]" : "text-[#6E7687] hover:text-[#9BA3B4]"}
            >
              <Shuffle className="w-5 h-5" />
            </button>
            <button
              type="button"
              onClick={() => api.prev()}
              className="text-[#F4F6FA] hover:opacity-80"
            >
              <SkipBack className="w-7 h-7 fill-current" />
            </button>
            <button
              type="button"
              onClick={() =>
                state.playback_status === "Playing" ? api.pause() : api.resume()
              }
              className="w-16 h-16 rounded-full bg-[#F4F6FA] text-[#0B0D12] flex items-center justify-center hover:scale-105 transition-transform"
            >
              {state.playback_status === "Playing" ? (
                <Pause className="w-7 h-7 fill-current" />
              ) : (
                <Play className="w-7 h-7 fill-current ml-0.5" />
              )}
            </button>
            <button
              type="button"
              onClick={() => api.next()}
              className="text-[#F4F6FA] hover:opacity-80"
            >
              <SkipForward className="w-7 h-7 fill-current" />
            </button>
            <button
              type="button"
              onClick={() => api.cycleRepeat()}
              className={
                state.repeat_mode !== "off"
                  ? "text-[#F4F6FA]"
                  : "text-[#6E7687] hover:text-[#9BA3B4]"
              }
            >
              {state.repeat_mode === "one" ? (
                <Repeat1 className="w-5 h-5" />
              ) : (
                <Repeat className="w-5 h-5" />
              )}
            </button>
          </div>
        </div>

        <div className="hidden lg:flex flex-col h-[74vh] rounded-2xl bg-[#131722]/75 border border-[#1D2230] p-6 min-h-0">
          <div className="flex items-center justify-between gap-3 mb-4">
            <span className="text-sm font-semibold text-[#F4F6FA]">Synced Lyrics</span>
            {upNext && (
              <span className="text-xs px-3 py-1 rounded-full bg-[#1B202E] border border-[#1D2230] text-[#9BA3B4] truncate max-w-[240px]">
                Up Next: {upNext.title}
              </span>
            )}
          </div>
          {!state.lyrics || !state.lyrics.lines.length ? (
            <div className="flex-1 flex items-center justify-center">
              <button
                type="button"
                disabled={!track}
                onClick={onOpenLyrics}
                className="px-4 py-2 rounded-full border border-[#262C3D] text-sm text-[#F4F6FA] hover:bg-[#1B202E]"
              >
                Open Lyrics View
              </button>
            </div>
          ) : (
            <div className="flex-1 overflow-y-auto pr-2 space-y-4 py-8">
              {state.lyrics.lines.map((line, i) => {
                const isActive = Boolean(state.lyrics?.synced_lrc) && i === activeIdx;
                return (
                  <button
                    key={`${i}-${line.start_ms}`}
                    ref={isActive ? activeRef : null}
                    type="button"
                    disabled={!state.lyrics?.synced_lrc}
                    onClick={() => api.seek(line.start_ms)}
                    className={`block w-full text-left transition-all duration-200 ${
                      isActive
                        ? "text-2xl font-bold text-[#F4F6FA]"
                        : "text-lg font-medium text-[#6E7687] hover:text-[#9BA3B4]"
                    }`}
                  >
                    {line.text || "..."}
                  </button>
                );
              })}
            </div>
          )}
        </div>
      </main>
    </div>
  );
}

function SkinStage({
  skin,
  track,
  playing,
  reduceEffects,
  positionMs,
}: {
  skin: PlayerSkin;
  track: TrackMeta | null;
  playing: boolean;
  reduceEffects: boolean;
  positionMs: number;
}) {
  if (skin === "Turntable") {
    return (
      <div
        className={`relative w-64 h-64 rounded-full bg-[#0E1118] border border-[#262C3D] flex items-center justify-center shadow-2xl ${
          playing && !reduceEffects ? "animate-vinyl" : ""
        }`}
      >
        <div className="absolute inset-4 rounded-full border border-[#F4F6FA]/10" />
        <div className="absolute inset-9 rounded-full border border-[#F4F6FA]/10" />
        <div className="absolute inset-14 rounded-full border border-[#F4F6FA]/10" />
        <Artwork url={track?.artwork_url} title={track?.title ?? "Softify"} className="w-28 h-28 rounded-full" />
      </div>
    );
  }
  if (skin === "Cassette") {
    return (
      <div className="w-76 h-48 rounded-2xl bg-[#1B202E] border border-[#262C3D] p-4 flex flex-col justify-between shadow-2xl">
        <div className="flex justify-between font-mono-tech text-[10px] text-[#9BA3B4]">
          <span>SIDE A · SOFTIFY C-90</span>
          <span className="text-[#F4F6FA]">TYPE IV METAL</span>
        </div>
        <div className="rounded-xl bg-[#0B0D12] border border-[#1D2230] px-6 py-4 flex items-center justify-between">
          <div className="w-8 h-8 rounded-full border-2 border-[#9BA3B4]" />
          <span className="font-mono-tech text-sm text-[#F4F6FA]">{formatMs(positionMs)}</span>
          <div className="w-8 h-8 rounded-full border-2 border-[#9BA3B4]" />
        </div>
        <p className="text-sm font-semibold text-[#F4F6FA] truncate">
          {track?.title ?? "No Tape Loaded"}
        </p>
      </div>
    );
  }
  if (skin === "Click-Wheel") {
    return (
      <div className="flex flex-col items-center gap-4">
        <div className="w-60 rounded-xl bg-[#131722] border border-[#262C3D] p-2.5 flex items-center gap-3">
          <Artwork url={track?.artwork_url} title={track?.title ?? "Softify"} className="w-14 h-14 rounded-lg" />
          <div className="min-w-0">
            <p className="font-mono-tech text-[9px] text-[#F4F6FA]">NOW PLAYING</p>
            <p className="text-xs font-semibold text-[#F4F6FA] truncate">{track?.title ?? "-"}</p>
            <p className="text-[11px] text-[#9BA3B4] truncate">{trackArtist(track)}</p>
          </div>
        </div>
        <div className="relative w-40 h-40 rounded-full bg-[#1B202E] border border-[#262C3D] flex items-center justify-center">
          <span className="absolute top-3 text-[10px] font-mono-tech text-[#9BA3B4]">MENU</span>
          <button type="button" onClick={() => api.prev()} className="absolute left-3 text-[#F4F6FA]">
            <SkipBack className="w-4 h-4" />
          </button>
          <button type="button" onClick={() => api.next()} className="absolute right-3 text-[#F4F6FA]">
            <SkipForward className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => (playing ? api.pause() : api.resume())}
            className="absolute bottom-3 text-[#F4F6FA]"
          >
            {playing ? <Pause className="w-4 h-4" /> : <Play className="w-4 h-4" />}
          </button>
          <div className="w-14 h-14 rounded-full bg-[#131722] border border-[#1D2230]" />
        </div>
      </div>
    );
  }
  if (skin === "Minimal") {
    return (
      <div className="py-6 flex flex-col items-center gap-3">
        <span className="font-mono-tech text-[11px] text-[#9BA3B4] uppercase">
          {track?.album ?? "SOFTIFY AUDIO"}
        </span>
        <Artwork url={track?.artwork_url} title={track?.title ?? "Softify"} className="w-40 h-40 rounded-2xl shadow-2xl" />
      </div>
    );
  }
  return (
    <Artwork
      url={track?.artwork_url}
      title={track?.title ?? "Softify"}
      className="w-64 h-64 rounded-2xl border border-[#1D2230] shadow-2xl"
    />
  );
}

export function LyricsOverlay({
  state,
  onDismiss,
}: {
  state: AppStateSnapshot;
  onDismiss: () => void;
}) {
  const track = state.current_track;
  const lyrics = state.lyrics;
  const smoothPos = useSmoothPositionMs(state.playback_status, state.position_ms);
  const activeIdx = useMemo(() => getActiveLineIndex(lyrics, smoothPos), [lyrics, smoothPos]);
  const activeRef = useRef<HTMLButtonElement | null>(null);
  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState("");

  useEffect(() => {
    activeRef.current?.scrollIntoView({ behavior: "smooth", block: "center" });
  }, [activeIdx]);

  const openEditor = () => {
    setDraft(
      lyrics?.synced_lrc ??
        lyrics?.plain_text ??
        lyrics?.lines.map((l) => l.text).join("\n") ??
        ""
    );
    setEditing(true);
  };

  const saveEdit = () => {
    const trimmed = draft.trim();
    const isLrc = /\[\d{1,2}:\d{2}/.test(trimmed);
    api.saveUserLyrics(isLrc ? trimmed : null, isLrc ? null : trimmed);
    setEditing(false);
  };

  return (
    <div className="fixed inset-0 z-50 bg-[#0B0D12] flex flex-col justify-between p-6 overflow-hidden">
      <ArtworkBackdrop
        url={track?.artwork_url}
        title={track?.title ?? "Softify"}
        reduceEffects={state.reduce_effects}
      />

      <header className="relative z-10 flex items-center justify-between">
        <div className="flex items-center gap-2">
          {[
            ["lrclib", "LRCLIB"],
            ["betterlyrics", "Better Lyrics"],
            ["user", "User"],
          ].map(([id, label]) => {
            const active = lyrics?.source.toLowerCase() === id;
            return (
              <span
                key={id}
                className={`px-3 py-1 rounded-full font-mono-tech text-[11px] border ${
                  active
                    ? "bg-[#F4F6FA] text-[#0B0D12] border-[#F4F6FA]"
                    : "bg-[#131722]/80 text-[#9BA3B4] border-[#1D2230]"
                }`}
              >
                {label}
              </span>
            );
          })}
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            disabled={!track}
            onClick={openEditor}
            className="w-10 h-10 rounded-full bg-[#131722]/80 border border-[#1D2230] flex items-center justify-center text-[#9BA3B4] hover:text-[#F4F6FA]"
          >
            <Edit3 className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={onDismiss}
            className="w-10 h-10 rounded-full bg-[#131722]/80 border border-[#1D2230] flex items-center justify-center text-[#F4F6FA] hover:bg-[#1B202E]"
          >
            <X className="w-5 h-5" />
          </button>
        </div>
      </header>

      <main className="relative z-10 flex-1 max-w-5xl w-full mx-auto grid grid-cols-1 lg:grid-cols-[280px_1fr] gap-12 items-center min-h-0 py-4">
        <div className="hidden lg:flex flex-col gap-4">
          <Artwork
            url={track?.artwork_url}
            title={track?.title ?? "Softify"}
            className="w-[280px] h-[280px] rounded-2xl border border-[#1D2230] shadow-2xl"
          />
          <div>
            <h2 className="font-display text-xl font-bold text-[#F4F6FA] truncate">
              {track?.title ?? "Lyrics"}
            </h2>
            <p className="text-sm text-[#9BA3B4] truncate">
              {[trackArtist(track), track?.album].filter(Boolean).join(" · ")}
            </p>
          </div>
          <div className="flex items-center gap-3">
            <button type="button" onClick={() => api.prev()} className="text-[#F4F6FA]">
              <SkipBack className="w-5 h-5 fill-current" />
            </button>
            <button
              type="button"
              onClick={() =>
                state.playback_status === "Playing" ? api.pause() : api.resume()
              }
              className="w-11 h-11 rounded-full bg-[#F4F6FA] text-[#0B0D12] flex items-center justify-center"
            >
              {state.playback_status === "Playing" ? (
                <Pause className="w-5 h-5 fill-current" />
              ) : (
                <Play className="w-5 h-5 fill-current ml-0.5" />
              )}
            </button>
            <button type="button" onClick={() => api.next()} className="text-[#F4F6FA]">
              <SkipForward className="w-5 h-5 fill-current" />
            </button>
          </div>
        </div>

        <div className="h-full overflow-y-auto pr-4 py-24 flex flex-col gap-6">
          {!lyrics || !lyrics.lines.length ? (
            <div className="my-auto flex flex-col items-center gap-3">
              <p className="text-base text-[#9BA3B4]">No lyrics found for this track</p>
              <button
                type="button"
                disabled={!track}
                onClick={openEditor}
                className="px-4 py-2 rounded-full border border-[#262C3D] text-sm text-[#F4F6FA] hover:bg-[#1B202E]"
              >
                Add or Paste Lyrics
              </button>
            </div>
          ) : (
            lyrics.lines.map((line, i) => {
              const isSynced = Boolean(lyrics.synced_lrc);
              const isActive = isSynced && i === activeIdx;
              return (
                <button
                  key={`${i}-${line.start_ms}`}
                  ref={isActive ? activeRef : null}
                  type="button"
                  disabled={!isSynced}
                  onClick={() => api.seek(line.start_ms)}
                  className={`w-full text-left bg-transparent border-0 p-0 transition-all duration-200 focus:outline-none ${
                    !isSynced
                      ? "text-2xl font-semibold text-[#F4F6FA]/90"
                      : isActive
                        ? "text-3xl font-bold text-[#F4F6FA] scale-[1.01] origin-left"
                        : "text-2xl font-semibold text-[#6E7687] hover:text-[#9BA3B4]"
                  }`}
                >
                  {line.text || "..."}
                </button>
              );
            })
          )}
        </div>
      </main>

      <footer className="relative z-10 flex items-center justify-between">
        <div className="inline-flex items-center rounded-full bg-[#1B202E] border border-[#262C3D] px-2 py-1 text-xs font-mono-tech">
          <button
            type="button"
            disabled={!lyrics}
            onClick={() => api.adjustLyricsOffset(-500)}
            className="px-2.5 py-1 text-[#F4F6FA] hover:opacity-80 disabled:opacity-40"
          >
            -0.5s
          </button>
          <span className="px-2 text-[#F4F6FA]">
            {((lyrics?.offset_ms ?? 0) / 1000).toFixed(1)}s
          </span>
          <button
            type="button"
            disabled={!lyrics}
            onClick={() => api.adjustLyricsOffset(500)}
            className="px-2.5 py-1 text-[#F4F6FA] hover:opacity-80 disabled:opacity-40"
          >
            +0.5s
          </button>
        </div>

        <span className="px-3 py-1 rounded-full bg-[#1F2536] border border-[#262C3D] text-xs font-mono-tech text-[#E2E8F5]">
          {lyrics?.synced_lrc ? "Line Sync" : "Plain Text"}
        </span>
      </footer>

      {editing && (
        <div className="fixed inset-0 z-60 bg-black/70 flex items-center justify-center p-4">
          <div className="w-full max-w-lg rounded-2xl bg-[#131722] border border-[#262C3D] p-5 flex flex-col gap-4">
            <h3 className="text-lg font-semibold text-[#F4F6FA]">Edit Lyrics</h3>
            <textarea
              value={draft}
              onChange={(e) => setDraft(e.target.value)}
              placeholder="Paste LRC ([00:12.00] Line) or plain lyrics"
              className="w-full h-56 rounded-xl bg-[#0B0D12] border border-[#262C3D] p-3 text-sm text-[#F4F6FA] font-mono-tech focus:outline-none focus:border-[#F4F6FA]"
            />
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setEditing(false)}
                className="px-4 py-2 rounded-full text-sm text-[#9BA3B4] hover:text-[#F4F6FA]"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={saveEdit}
                className="px-5 py-2 rounded-full bg-[#F4F6FA] text-[#0B0D12] text-sm font-semibold"
              >
                Save
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

export function QueueOverlay({
  state,
  onDismiss,
}: {
  state: AppStateSnapshot;
  onDismiss: () => void;
}) {
  return (
    <div className="fixed inset-0 z-45 bg-[#0B0D12] flex flex-col p-6">
      <header className="flex items-center justify-between mb-4">
        <div>
          <h2 className="font-display text-2xl font-bold text-[#F4F6FA]">Up Next</h2>
          <p className="font-mono-tech text-xs text-[#6E7687]">
            {state.queue.length} TRACKS IN QUEUE
          </p>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => api.clearQueue()}
            className="px-4 py-1.5 rounded-full border border-[#262C3D] text-xs font-medium text-[#F4F6FA] hover:bg-[#1B202E]"
          >
            Clear
          </button>
          <button
            type="button"
            onClick={onDismiss}
            className="px-4 py-1.5 rounded-full border border-[#262C3D] text-xs font-medium text-[#F4F6FA] hover:bg-[#1B202E]"
          >
            Close
          </button>
        </div>
      </header>

      <div className="flex-1 overflow-y-auto divide-y divide-[#1D2230]">
        {state.queue.map((track, idx) => {
          const isCurrent = state.queue_index === idx;
          return (
            <div
              key={`q-${idx}-${trackKey(track)}`}
              onClick={() => api.playTrack(track)}
              className={`flex items-center gap-3 p-3 rounded-xl cursor-pointer transition-colors ${
                isCurrent ? "bg-[#1B202E]" : "hover:bg-[#131722]"
              }`}
            >
              <Artwork url={track.artwork_url} title={track.title} className="w-11 h-11 rounded-lg" />
              <div className="min-w-0 flex-1">
                <p
                  className={`text-sm font-semibold truncate ${
                    isCurrent ? "text-[#F4F6FA]" : "text-[#E2E8F5]"
                  }`}
                >
                  {track.title}
                </p>
                <p className="text-xs text-[#9BA3B4] truncate">{trackArtist(track)}</p>
              </div>
              {isCurrent ? (
                <span className="px-2.5 py-1 rounded-full bg-[#1F2536] border border-[#262C3D] font-mono-tech text-[10px] text-[#E2E8F5]">
                  NOW PLAYING
                </span>
              ) : state.queue_index !== null && idx > state.queue_index ? (
                <span className="font-mono-tech text-xs text-[#6E7687]">
                  #{idx - state.queue_index}
                </span>
              ) : null}
            </div>
          );
        })}
      </div>
    </div>
  );
}
