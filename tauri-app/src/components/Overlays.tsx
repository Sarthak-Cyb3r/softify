import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  ChevronDown,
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
  type AudioFormatReport,
  type LyricsDocument,
  type TrackMeta,
} from "../api";
import { romanizeText } from "../romanize";
import { Artwork, ArtworkBackdrop } from "./Artwork";

export type PlayerSkin = "Flagship" | "Turntable" | "Cassette" | "Click-Wheel" | "Minimal";

export function formatFriendlyQuality(report: AudioFormatReport | null | undefined): string {
  if (!report) return "Audio Preferences";
  const kbps = report.source_bitrate_kbps;
  if (kbps && kbps >= 256) return `High Quality · ${kbps} kbps`;
  if (kbps && kbps > 0) return `Standard Quality · ${kbps} kbps`;
  return "High Quality";
}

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

function useActiveLyricIndex(
  lyrics: LyricsDocument | null,
  status: string,
  positionMs: number,
): number {
  const [activeIdx, setActiveIdx] = useState(() => getActiveLineIndex(lyrics, positionMs));
  useEffect(() => {
    setActiveIdx(getActiveLineIndex(lyrics, positionMs));
    if (status !== "Playing" || !lyrics?.synced_lrc || !lyrics.lines.length) return;
    const start = performance.now();
    const id = window.setInterval(() => {
      const next = getActiveLineIndex(lyrics, positionMs + (performance.now() - start));
      setActiveIdx((prev) => (prev === next ? prev : next));
    }, 120);
    return () => window.clearInterval(id);
  }, [lyrics, status, positionMs]);
  return activeIdx;
}

function NowPlayingProgress({
  status,
  positionMs,
  durationMs,
}: {
  status: string;
  positionMs: number;
  durationMs: number | null;
}) {
  const smoothPos = useSmoothPositionMs(status, positionMs);
  const [dragPos, setDragPos] = useState<number | null>(null);
  const dur = Math.max(1, durationMs ?? 1);
  const shown = Math.min(dur, Math.max(0, dragPos ?? smoothPos));
  const commitSeek = () => {
    if (dragPos !== null) {
      const target = dragPos;
      setDragPos(null);
      api.seek(target);
    }
  };
  return (
    <div className="w-full max-w-md flex flex-col gap-2">
      <input
        type="range"
        min={0}
        max={dur}
        value={shown}
        onChange={(e) => setDragPos(Number(e.target.value))}
        onMouseUp={commitSeek}
        onTouchEnd={commitSeek}
        onKeyUp={commitSeek}
        className="w-full accent-[var(--sf-accent)] cursor-pointer h-1.5 bg-[var(--sf-border-strong)] rounded-lg"
      />
      <div className="flex justify-between text-[11px] font-mono-tech text-[var(--sf-text-secondary)] tabular-nums">
        <span>{formatMs(shown)}</span>
        <span>{formatMs(durationMs)}</span>
      </div>
    </div>
  );
}

export function NowPlayingOverlay({
  state,
  initialSkin,
  romanizeLyrics,
  onDismiss,
  onOpenQueue,
  onOpenLyrics,
}: {
  state: AppStateSnapshot;
  initialSkin: PlayerSkin;
  romanizeLyrics: boolean;
  onDismiss: () => void;
  onOpenQueue: () => void;
  onOpenLyrics: () => void;
}) {
  const [skin, setSkin] = useState<PlayerSkin>(initialSkin);
  const track = state.current_track;
  const isFav = track ? state.favorites.some((f) => trackKey(f) === trackKey(track)) : false;
  const upNext =
    state.queue_index !== null ? state.queue[state.queue_index + 1] ?? null : null;
  const activeIdx = useActiveLyricIndex(state.lyrics, state.playback_status, state.position_ms);
  const displayLines = useMemo(
    () =>
      (state.lyrics?.lines ?? []).map((l) => {
        const raw = l.text || "...";
        return romanizeLyrics ? romanizeText(raw) : raw;
      }),
    [state.lyrics, romanizeLyrics],
  );
  const activeRef = useRef<HTMLButtonElement | null>(null);
  useEffect(() => {
    activeRef.current?.scrollIntoView({ behavior: "smooth", block: "center" });
  }, [activeIdx]);

  return (
    <div className="fixed inset-0 z-40 bg-[var(--sf-bg-base)] flex flex-col justify-between p-6 overflow-hidden sf-fade-in">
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
            className="w-10 h-10 rounded-full bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] flex items-center justify-center text-[var(--sf-text-primary)] hover:bg-[var(--sf-surface-card-hover)]"
          >
            <ChevronDown className="w-5 h-5" />
          </button>
          <div className="hidden md:flex items-center gap-1 p-1 rounded-full bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)]">
            {(["Flagship", "Turntable", "Cassette", "Click-Wheel", "Minimal"] as PlayerSkin[]).map(
              (m) => (
                <button
                  key={m}
                  type="button"
                  onClick={() => setSkin(m)}
                  className={`px-3 py-1 rounded-full text-xs font-medium transition-colors ${
                    skin === m
                      ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)]"
                      : "text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)]"
                  }`}
                >
                  {m}
                </button>
              ),
            )}
          </div>
        </div>

        <div className="flex items-center gap-2">
          {state.format_report && (
            <span className="text-xs px-3 py-1.5 rounded-full bg-[var(--sf-surface-pill)] text-[var(--sf-text-secondary)] border border-[var(--sf-border-subtle)]">
              {formatFriendlyQuality(state.format_report)}
            </span>
          )}
          <button
            type="button"
            disabled={!track}
            onClick={onOpenLyrics}
            className={`w-10 h-10 rounded-full bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] flex items-center justify-center ${
              state.lyrics ? "text-[var(--sf-accent)]" : "text-[var(--sf-text-secondary)]"
            } hover:bg-[var(--sf-surface-card-hover)]`}
          >
            <Mic2 className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={onOpenQueue}
            className="w-10 h-10 rounded-full bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] flex items-center justify-center text-[var(--sf-text-primary)] hover:bg-[var(--sf-surface-card-hover)]"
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
            positionMs={state.position_ms}
          />

          <div className="w-full max-w-md flex items-center justify-between gap-3">
            <div className="min-w-0">
              <h2 className="font-display text-2xl font-bold text-[var(--sf-text-primary)] truncate">
                {track?.title ?? "Nothing playing"}
              </h2>
              <p className="text-sm text-[var(--sf-text-secondary)] truncate">
                {trackArtist(track)}
              </p>
            </div>
            {track && (
              <button
                type="button"
                onClick={() => api.toggleFavorite(track)}
                className="p-2 rounded-full hover:bg-[var(--sf-surface-card-hover)]"
              >
                <Heart
                  className={`w-5 h-5 ${
                    isFav
                      ? "fill-[var(--sf-accent)] text-[var(--sf-accent)]"
                      : "text-[var(--sf-text-secondary)]"
                  }`}
                />
              </button>
            )}
          </div>

          <NowPlayingProgress
            status={state.playback_status}
            positionMs={state.position_ms}
            durationMs={state.duration_ms}
          />

          <div className="w-full max-w-md flex items-center justify-evenly">
            <button
              type="button"
              onClick={() => api.toggleShuffle()}
              className={
                state.shuffle
                  ? "text-[var(--sf-accent)]"
                  : "text-[var(--sf-text-muted)] hover:text-[var(--sf-text-secondary)]"
              }
            >
              <Shuffle className="w-5 h-5" />
            </button>
            <button
              type="button"
              onClick={() => api.prev()}
              className="text-[var(--sf-text-primary)] hover:opacity-80"
            >
              <SkipBack className="w-7 h-7 fill-current" />
            </button>
            <button
              type="button"
              onClick={() =>
                state.playback_status === "Playing" ? api.pause() : api.resume()
              }
              className="w-16 h-16 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] flex items-center justify-center hover:scale-105 transition-transform shadow-lg"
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
              className="text-[var(--sf-text-primary)] hover:opacity-80"
            >
              <SkipForward className="w-7 h-7 fill-current" />
            </button>
            <button
              type="button"
              onClick={() => api.cycleRepeat()}
              className={
                state.repeat_mode !== "off"
                  ? "text-[var(--sf-accent)]"
                  : "text-[var(--sf-text-muted)] hover:text-[var(--sf-text-secondary)]"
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

        <div className="hidden lg:flex flex-col h-[74vh] rounded-3xl bg-[var(--sf-surface-card)]/90 border border-[var(--sf-border-subtle)] p-6 min-h-0">
          <div className="flex items-center justify-between gap-3 mb-4">
            <span className="text-sm font-semibold text-[var(--sf-text-primary)]">
              Synced Lyrics
            </span>
            {upNext && (
              <span className="text-xs px-3 py-1 rounded-full bg-[var(--sf-surface-pill)] border border-[var(--sf-border-subtle)] text-[var(--sf-text-secondary)] truncate max-w-[240px]">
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
                className="px-4 py-2 rounded-full border border-[var(--sf-border-strong)] text-sm text-[var(--sf-text-primary)] hover:bg-[var(--sf-surface-card-hover)]"
              >
                Open Lyrics View
              </button>
            </div>
          ) : (
            <div className="flex-1 overflow-y-auto pr-2 space-y-5 py-10">
              {state.lyrics.lines.map((line, i) => {
                const isActive = Boolean(state.lyrics?.synced_lrc) && i === activeIdx;
                const isNear = activeIdx >= 0 && Math.abs(i - activeIdx) <= 2;
                return (
                  <button
                    key={`${i}-${line.start_ms}`}
                    ref={isActive ? activeRef : null}
                    type="button"
                    disabled={!state.lyrics?.synced_lrc}
                    onClick={() => api.seek(line.start_ms)}
                    className={`block w-full text-left origin-left transition-[transform,opacity,color] duration-300 ease-out ${
                      isActive
                        ? `text-2xl font-bold scale-[1.03] ${
                            state.reduce_effects
                              ? "text-[var(--sf-text-primary)]"
                              : "lyric-active-glow"
                          }`
                        : isNear
                          ? "text-lg font-medium text-[var(--sf-text-secondary)]/80 hover:text-[var(--sf-text-primary)]"
                          : "text-lg font-medium text-[var(--sf-text-muted)]/60 hover:text-[var(--sf-text-primary)]"
                    }`}
                  >
                    {displayLines[i]}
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
        className={`relative w-64 h-64 rounded-full bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-strong)] flex items-center justify-center shadow-2xl ${
          playing && !reduceEffects ? "animate-vinyl" : ""
        }`}
      >
        <div className="absolute inset-4 rounded-full border border-[var(--sf-text-primary)]/10" />
        <div className="absolute inset-9 rounded-full border border-[var(--sf-text-primary)]/10" />
        <div className="absolute inset-14 rounded-full border border-[var(--sf-text-primary)]/10" />
        <Artwork
          url={track?.artwork_url}
          title={track?.title ?? "Softify"}
          className="w-28 h-28 rounded-full"
        />
      </div>
    );
  }
  if (skin === "Cassette") {
    return (
      <div className="w-76 h-48 rounded-2xl bg-[var(--sf-bg-surface)] border border-[var(--sf-border-strong)] p-4 flex flex-col justify-between shadow-2xl">
        <div className="flex justify-between font-mono-tech text-[10px] text-[var(--sf-text-secondary)]">
          <span>SIDE A · SOFTIFY C-90</span>
          <span className="text-[var(--sf-accent)]">WARM TAPE</span>
        </div>
        <div className="rounded-xl bg-[var(--sf-bg-base)] border border-[var(--sf-border-subtle)] px-6 py-4 flex items-center justify-between">
          <div className="w-8 h-8 rounded-full border-2 border-[var(--sf-text-secondary)]" />
          <span className="font-mono-tech text-sm text-[var(--sf-text-primary)]">
            {formatMs(positionMs)}
          </span>
          <div className="w-8 h-8 rounded-full border-2 border-[var(--sf-text-secondary)]" />
        </div>
        <p className="text-sm font-semibold text-[var(--sf-text-primary)] truncate">
          {track?.title ?? "No Tape Loaded"}
        </p>
      </div>
    );
  }
  if (skin === "Click-Wheel") {
    return (
      <div className="flex flex-col items-center gap-4">
        <div className="w-60 rounded-xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-strong)] p-2.5 flex items-center gap-3">
          <Artwork
            url={track?.artwork_url}
            title={track?.title ?? "Softify"}
            className="w-14 h-14 rounded-lg"
          />
          <div className="min-w-0">
            <p className="font-mono-tech text-[9px] text-[var(--sf-accent)]">NOW PLAYING</p>
            <p className="text-xs font-semibold text-[var(--sf-text-primary)] truncate">
              {track?.title ?? "-"}
            </p>
            <p className="text-[11px] text-[var(--sf-text-secondary)] truncate">
              {trackArtist(track)}
            </p>
          </div>
        </div>
        <div className="relative w-40 h-40 rounded-full bg-[var(--sf-bg-surface)] border border-[var(--sf-border-strong)] flex items-center justify-center">
          <span className="absolute top-3 text-[10px] font-mono-tech text-[var(--sf-text-secondary)]">
            MENU
          </span>
          <button
            type="button"
            onClick={() => api.prev()}
            className="absolute left-3 text-[var(--sf-text-primary)]"
          >
            <SkipBack className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => api.next()}
            className="absolute right-3 text-[var(--sf-text-primary)]"
          >
            <SkipForward className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => (playing ? api.pause() : api.resume())}
            className="absolute bottom-3 text-[var(--sf-text-primary)]"
          >
            {playing ? <Pause className="w-4 h-4" /> : <Play className="w-4 h-4" />}
          </button>
          <div className="w-14 h-14 rounded-full bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)]" />
        </div>
      </div>
    );
  }
  if (skin === "Minimal") {
    return (
      <div className="py-6 flex flex-col items-center gap-3">
        <span className="text-xs text-[var(--sf-text-secondary)] tracking-wide">
          {track?.album ?? "Softify Listening"}
        </span>
        <Artwork
          url={track?.artwork_url}
          title={track?.title ?? "Softify"}
          className="w-44 h-44 rounded-3xl shadow-2xl"
        />
      </div>
    );
  }
  return (
    <Artwork
      url={track?.artwork_url}
      title={track?.title ?? "Softify"}
      className="w-64 h-64 rounded-3xl border border-[var(--sf-border-subtle)] shadow-2xl"
    />
  );
}

export function LyricsOverlay({
  state,
  romanizeLyrics,
  onDismiss,
}: {
  state: AppStateSnapshot;
  romanizeLyrics: boolean;
  onDismiss: () => void;
}) {
  const track = state.current_track;
  const lyrics = state.lyrics;
  const activeIdx = useActiveLyricIndex(lyrics, state.playback_status, state.position_ms);
  const activeRef = useRef<HTMLButtonElement | null>(null);
  const displayLines = useMemo(
    () =>
      (lyrics?.lines ?? []).map((l) => {
        const raw = l.text || "...";
        return romanizeLyrics ? romanizeText(raw) : raw;
      }),
    [lyrics, romanizeLyrics],
  );

  useEffect(() => {
    activeRef.current?.scrollIntoView({ behavior: "smooth", block: "center" });
  }, [activeIdx]);

  return (
    <div className="fixed inset-0 z-50 bg-[var(--sf-bg-base)] flex flex-col justify-between p-6 overflow-hidden sf-fade-in">
      <ArtworkBackdrop
        url={track?.artwork_url}
        title={track?.title ?? "Softify"}
        reduceEffects={state.reduce_effects}
      />

      <header className="relative z-10 flex items-center justify-between">
        <span className="px-3.5 py-1 rounded-full bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] text-xs font-medium text-[var(--sf-text-primary)]">
          Lyrics
        </span>

        <button
          type="button"
          onClick={onDismiss}
          className="w-10 h-10 rounded-full bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] flex items-center justify-center text-[var(--sf-text-primary)] hover:bg-[var(--sf-surface-card-hover)]"
        >
          <X className="w-5 h-5" />
        </button>
      </header>

      <main className="relative z-10 flex-1 max-w-5xl w-full mx-auto grid grid-cols-1 lg:grid-cols-[280px_1fr] gap-12 items-center min-h-0 py-4">
        <div className="hidden lg:flex flex-col gap-4">
          <Artwork
            url={track?.artwork_url}
            title={track?.title ?? "Softify"}
            className="w-[280px] h-[280px] rounded-3xl border border-[var(--sf-border-subtle)] shadow-2xl"
          />
          <div>
            <h2 className="font-display text-xl font-bold text-[var(--sf-text-primary)] truncate">
              {track?.title ?? "Lyrics"}
            </h2>
            <p className="text-sm text-[var(--sf-text-secondary)] truncate">
              {[trackArtist(track), track?.album].filter(Boolean).join(" · ")}
            </p>
          </div>
          <div className="flex items-center gap-3">
            <button
              type="button"
              onClick={() => api.prev()}
              className="text-[var(--sf-text-primary)]"
            >
              <SkipBack className="w-5 h-5 fill-current" />
            </button>
            <button
              type="button"
              onClick={() =>
                state.playback_status === "Playing" ? api.pause() : api.resume()
              }
              className="w-11 h-11 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] flex items-center justify-center"
            >
              {state.playback_status === "Playing" ? (
                <Pause className="w-5 h-5 fill-current" />
              ) : (
                <Play className="w-5 h-5 fill-current ml-0.5" />
              )}
            </button>
            <button
              type="button"
              onClick={() => api.next()}
              className="text-[var(--sf-text-primary)]"
            >
              <SkipForward className="w-5 h-5 fill-current" />
            </button>
          </div>
        </div>

        <div
          className="h-full overflow-y-auto pr-4 py-28 flex flex-col gap-7"
          style={{ contain: "layout style" }}
        >
          {!lyrics || !lyrics.lines.length ? (
            <div className="my-auto flex flex-col items-center gap-2">
              <p className="text-base text-[var(--sf-text-secondary)]">
                No lyrics available for this track
              </p>
            </div>
          ) : (
            lyrics.lines.map((line, i) => {
              const isSynced = Boolean(lyrics.synced_lrc);
              const isActive = isSynced && i === activeIdx;
              const isNear = isSynced && activeIdx >= 0 && Math.abs(i - activeIdx) <= 2;
              return (
                <button
                  key={`${i}-${line.start_ms}`}
                  ref={isActive ? activeRef : null}
                  type="button"
                  disabled={!isSynced}
                  onClick={() => api.seek(line.start_ms)}
                  className={`w-full text-left bg-transparent border-0 p-0 origin-left transition-[transform,opacity,color] duration-300 ease-out focus:outline-none ${
                    !isSynced
                      ? "text-2xl font-semibold text-[var(--sf-text-primary)]/90"
                      : isActive
                        ? `text-3xl font-bold scale-[1.04] ${
                            state.reduce_effects
                              ? "text-[var(--sf-text-primary)]"
                              : "lyric-active-glow"
                          }`
                        : isNear
                          ? "text-2xl font-semibold text-[var(--sf-text-secondary)]/80 hover:text-[var(--sf-text-primary)]"
                          : "text-2xl font-semibold text-[var(--sf-text-muted)]/60 hover:text-[var(--sf-text-primary)]"
                  }`}
                >
                  {displayLines[i]}
                </button>
              );
            })
          )}
        </div>
      </main>

      <footer className="relative z-10 flex items-center justify-between">
        <div className="inline-flex items-center rounded-full bg-[var(--sf-bg-surface)] border border-[var(--sf-border-subtle)] px-2 py-1 text-xs font-mono-tech">
          <button
            type="button"
            disabled={!lyrics}
            onClick={() => api.adjustLyricsOffset(-500)}
            className="px-2.5 py-1 text-[var(--sf-text-primary)] hover:opacity-80 disabled:opacity-40"
          >
            -0.5s
          </button>
          <span className="px-2 text-[var(--sf-text-primary)]">
            {((lyrics?.offset_ms ?? 0) / 1000).toFixed(1)}s
          </span>
          <button
            type="button"
            disabled={!lyrics}
            onClick={() => api.adjustLyricsOffset(500)}
            className="px-2.5 py-1 text-[var(--sf-text-primary)] hover:opacity-80 disabled:opacity-40"
          >
            +0.5s
          </button>
        </div>

        <span className="px-3 py-1 rounded-full bg-[var(--sf-surface-pill)] border border-[var(--sf-border-subtle)] text-xs text-[var(--sf-text-secondary)]">
          {lyrics?.synced_lrc ? "Synced" : "Plain Text"}
        </span>
      </footer>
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
    <div className="fixed inset-0 z-45 bg-[var(--sf-bg-base)] flex flex-col p-6 sf-fade-in">
      <header className="flex items-center justify-between mb-4">
        <div>
          <h2 className="font-display text-2xl font-bold text-[var(--sf-text-primary)]">Up Next</h2>
          <p className="text-xs text-[var(--sf-text-muted)]">
            {state.queue.length} {state.queue.length === 1 ? "track" : "tracks"} in queue
          </p>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => api.clearQueue()}
            className="px-4 py-1.5 rounded-full border border-[var(--sf-border-strong)] text-xs font-medium text-[var(--sf-text-primary)] hover:bg-[var(--sf-surface-card-hover)]"
          >
            Clear
          </button>
          <button
            type="button"
            onClick={onDismiss}
            className="px-4 py-1.5 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] text-xs font-semibold"
          >
            Close
          </button>
        </div>
      </header>

      <div className="flex-1 overflow-y-auto divide-y divide-[var(--sf-border-subtle)]">
        {state.queue.length === 0 ? (
          <div className="h-full flex items-center justify-center text-sm text-[var(--sf-text-muted)]">
            Your queue is empty. Pick a song to start listening.
          </div>
        ) : (
          state.queue.map((track, idx) => {
            const isCurrent = state.queue_index === idx;
            return (
              <div
                key={`q-${idx}-${trackKey(track)}`}
                onClick={() => api.playTrack(track)}
                className={`flex items-center gap-3 p-3 rounded-2xl cursor-pointer transition-colors ${
                  isCurrent ? "bg-[var(--sf-bg-surface)]" : "hover:bg-[var(--sf-surface-card)]"
                }`}
              >
                <Artwork
                  url={track.artwork_url}
                  title={track.title}
                  className="w-11 h-11 rounded-xl"
                />
                <div className="min-w-0 flex-1">
                  <p
                    className={`text-sm font-semibold truncate ${
                      isCurrent ? "text-[var(--sf-accent)]" : "text-[var(--sf-text-primary)]"
                    }`}
                  >
                    {track.title}
                  </p>
                  <p className="text-xs text-[var(--sf-text-secondary)] truncate">
                    {trackArtist(track)}
                  </p>
                </div>
                {isCurrent ? (
                  <span className="px-2.5 py-1 rounded-full bg-[var(--sf-bg-accent-soft)] border border-[var(--sf-border-subtle)] text-[10px] font-semibold text-[var(--sf-accent)]">
                    Now Playing
                  </span>
                ) : state.queue_index !== null && idx > state.queue_index ? (
                  <span className="font-mono-tech text-xs text-[var(--sf-text-muted)]">
                    #{idx - state.queue_index}
                  </span>
                ) : null}
              </div>
            );
          })
        )}
      </div>
    </div>
  );
}
