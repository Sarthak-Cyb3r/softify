import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  ChevronDown,
  Clock,
  Heart,
  Languages,
  ListMusic,
  ListPlus,
  Loader2,
  Mic2,
  Pause,
  Play,
  Repeat,
  Repeat1,
  RotateCcw,
  Shuffle,
  SkipBack,
  SkipForward,
  Trash2,
} from "lucide-react";
import {
  formatMs,
  trackArtist,
  trackKey,
  type AppStateSnapshot,
  type AudioFormatReport,
  type LyricsDocument,
  type TrackMeta,
} from "../api";
import { hasNonLatinScript, romanizeText } from "../romanize";
import { Artwork } from "./Artwork";

export interface NowPlayingStageProps {
  open: boolean;
  initialTab?: "player" | "lyrics" | "queue";
  track: TrackMeta | null;
  playbackStatus: AppStateSnapshot["playback_status"];
  positionMs: number;
  durationMs: number | null;
  formatReport: AudioFormatReport | null;
  shuffle: boolean;
  repeatMode: string;
  isFavorite: boolean;
  queue: TrackMeta[];
  queueIndex: number | null;
  lyrics: LyricsDocument | null;
  autoRomanize: boolean;
  onToggleAutoRomanize: (v: boolean) => void;
  onClose: () => void;
  onTogglePlayPause: () => void;
  onNext: () => void;
  onPrev: () => void;
  onSeek: (ms: number) => void;
  onToggleShuffle: () => void;
  onCycleRepeat: () => void;
  onToggleFavorite: () => void;
  onAddToPlaylist: (t: TrackMeta) => void;
  onOpenArtist: (name: string) => void;
  onPlayQueueTrack: (t: TrackMeta) => void;
  onClearQueue: () => void;
  onAdjustLyricsOffset: (deltaMs: number) => void;
}

function formatListenerQuality(report: AudioFormatReport | null): string {
  if (!report) return "High Quality";
  const kbps = report.source_bitrate_kbps;
  const hz = report.output_sample_rate_hz;
  const khz =
    hz > 0 ? (hz % 1000 === 0 ? `${hz / 1000}` : (hz / 1000).toFixed(1)) : null;

  if (kbps && kbps > 0 && khz) return `${kbps} kbps · ${khz} kHz`;
  if (kbps && kbps > 0) return `${kbps} kbps`;
  if (khz) return `High Quality · ${khz} kHz`;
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

export function NowPlayingStage({
  open,
  initialTab = "player",
  track,
  playbackStatus,
  positionMs,
  durationMs,
  formatReport,
  shuffle,
  repeatMode,
  isFavorite,
  queue,
  queueIndex,
  lyrics,
  autoRomanize,
  onToggleAutoRomanize,
  onClose,
  onTogglePlayPause,
  onNext,
  onPrev,
  onSeek,
  onToggleShuffle,
  onCycleRepeat,
  onToggleFavorite,
  onAddToPlaylist,
  onOpenArtist,
  onPlayQueueTrack,
  onClearQueue,
  onAdjustLyricsOffset,
}: NowPlayingStageProps) {
  const [activeTab, setActiveTab] = useState<"player" | "lyrics" | "queue">(initialTab);
  const [isScrubbing, setIsScrubbing] = useState(false);
  const [scrubMs, setScrubMs] = useState(0);
  const [offsetOpen, setOffsetOpen] = useState(false);
  const activeLineRef = useRef<HTMLButtonElement | null>(null);
  const offsetPopoverRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (open) {
      setActiveTab(initialTab);
      setOffsetOpen(false);
    }
  }, [open, initialTab]);

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        if (offsetOpen) setOffsetOpen(false);
        else onClose();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, offsetOpen, onClose]);

  useEffect(() => {
    if (!offsetOpen) return;
    const handleOutside = (e: MouseEvent) => {
      if (
        offsetPopoverRef.current &&
        !offsetPopoverRef.current.contains(e.target as Node)
      ) {
        setOffsetOpen(false);
      }
    };
    document.addEventListener("mousedown", handleOutside);
    return () => document.removeEventListener("mousedown", handleOutside);
  }, [offsetOpen]);

  const smoothPos = useSmoothPositionMs(playbackStatus, positionMs);
  const totalMs = durationMs ?? track?.duration_ms ?? 0;
  const displayPos = isScrubbing ? scrubMs : smoothPos;
  const progressPct =
    totalMs > 0 ? Math.min(100, Math.max(0, (displayPos / totalMs) * 100)) : 0;

  const activeLineIdx = useMemo(
    () => getActiveLineIndex(lyrics, displayPos),
    [lyrics, displayPos]
  );

  useEffect(() => {
    if (!open || activeTab !== "lyrics" || activeLineIdx < 0) return;
    activeLineRef.current?.scrollIntoView({
      behavior: "smooth",
      block: "center",
    });
  }, [open, activeTab, activeLineIdx]);

  if (!open || !track) return null;

  const isPlaying = playbackStatus === "Playing";
  const isBuffering = playbackStatus === "Buffering";
  const primaryArtist = track.artists[0]?.name;
  const repeatLower = repeatMode.toLowerCase();
  const isRepeatOne = repeatLower === "one";
  const isRepeatActive = repeatLower === "one" || repeatLower === "all";
  const qualityLabel = formatListenerQuality(formatReport);

  const currentIdx = queueIndex ?? -1;
  const upcomingTracks =
    currentIdx >= 0 && currentIdx < queue.length
      ? queue.slice(currentIdx + 1)
      : queue;

  const handleScrubChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const val = Number(e.target.value);
    setScrubMs(val);
    if (!isScrubbing) setIsScrubbing(true);
  };

  const commitScrub = () => {
    if (isScrubbing) {
      onSeek(scrubMs);
      setIsScrubbing(false);
    }
  };

  const offsetSeconds = lyrics ? (lyrics.offset_ms / 1000).toFixed(1) : "0.0";
  const offsetDisplay =
    lyrics && lyrics.offset_ms !== 0
      ? `${lyrics.offset_ms > 0 ? "+" : ""}${offsetSeconds}s`
      : "Sync";

  const hasSyncedLines = Boolean(lyrics?.synced_lrc && lyrics.lines.length > 0);
  const hasPlainText = Boolean(lyrics?.plain_text?.trim());

  return (
    <div
      className="sf-sheet-up fixed inset-0 z-50 flex flex-col overflow-hidden bg-[var(--sf-bg-base)] text-[var(--sf-text-primary)]"
      role="dialog"
      aria-modal="true"
      aria-label="Now Playing"
    >
      {/* Top Bar */}
      <header className="relative z-10 flex shrink-0 items-center justify-between gap-2 px-4 py-3.5 sm:px-8 sm:py-4">
        <div className="flex min-w-0 items-center gap-2.5">
          <span className="type-meta truncate text-xs font-medium uppercase tracking-[0.18em] text-[var(--sf-text-muted)]">
            {activeTab === "lyrics"
              ? "Lyrics"
              : activeTab === "queue"
                ? "Up Next"
                : "Now Playing"}
          </span>
          <span
            className="type-meta hidden rounded-full bg-[var(--sf-surface-pill)] px-3 py-1 text-[11px] font-medium text-[var(--sf-text-secondary)] sm:inline-flex"
            style={{ border: "1px solid var(--sf-border-subtle)" }}
          >
            {qualityLabel}
          </span>
        </div>

        <div className="flex shrink-0 items-center gap-2">
          <button
            type="button"
            onClick={() =>
              setActiveTab((prev) => (prev === "lyrics" ? "player" : "lyrics"))
            }
            aria-pressed={activeTab === "lyrics"}
            className={`flex items-center gap-1.5 rounded-full px-3 py-1.5 text-xs font-medium transition-colors ${
              activeTab === "lyrics"
                ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)]"
                : "bg-[var(--sf-surface-pill)] text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
            }`}
            style={{ border: "1px solid var(--sf-border-subtle)" }}
          >
            <Mic2 className="h-3.5 w-3.5" />
            <span>{activeTab === "lyrics" ? "Player" : "Lyrics"}</span>
          </button>

          <button
            type="button"
            onClick={() =>
              setActiveTab((prev) => (prev === "queue" ? "player" : "queue"))
            }
            aria-pressed={activeTab === "queue"}
            title="Up Next"
            className={`flex items-center gap-1.5 rounded-full px-3 py-1.5 text-xs font-medium transition-colors ${
              activeTab === "queue"
                ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)]"
                : "bg-[var(--sf-surface-pill)] text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
            }`}
            style={{ border: "1px solid var(--sf-border-subtle)" }}
          >
            <ListMusic className="h-3.5 w-3.5" />
            <span className="hidden sm:inline">Queue</span>
          </button>

          <button
            type="button"
            onClick={onClose}
            title="Minimize Now Playing"
            aria-label="Minimize Now Playing"
            className="flex h-9 w-9 items-center justify-center rounded-full bg-[var(--sf-surface-pill)] text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
            style={{ border: "1px solid var(--sf-border-subtle)" }}
          >
            <ChevronDown className="h-5 w-5" />
          </button>
        </div>
      </header>

      {/* Main Content: Separate Player, Lyrics, and Queue Screens */}
      <div className="relative z-10 flex-1 overflow-y-auto px-5 pb-8 sm:px-8">
        {activeTab === "player" ? (
          <div className="mx-auto flex min-h-full max-w-xl flex-col items-center justify-center py-2">
            {/* Player Stage: Artwork + Metadata + Scrubber + Transport */}
            <section className="flex w-full flex-col items-center">
            {/* Pure-CSS subtle warm radial ambient glow behind artwork */}
            <div className="relative flex w-full max-w-[230px] items-center justify-center sm:max-w-[320px] lg:max-w-[400px]">
              <div
                aria-hidden="true"
                className="pointer-events-none absolute -inset-10 rounded-full"
                style={{
                  background:
                    "radial-gradient(circle at 50% 50%, rgba(232, 168, 124, 0.16) 0%, rgba(232, 168, 124, 0.04) 48%, transparent 72%)",
                }}
              />
              <div
                key={trackKey(track)}
                className="sf-fade-in relative aspect-square w-full overflow-hidden rounded-3xl shadow-[0_24px_60px_rgba(0,0,0,0.6)]"
                style={{ border: "1px solid var(--sf-border-subtle)" }}
              >
                <Artwork
                  url={track.artwork_url}
                  title={track.title}
                  className="h-full w-full rounded-3xl"
                />
              </div>
            </div>

            {/* Track Title & Artist */}
            <div className="mt-4 w-full max-w-[400px] text-center sm:mt-6 lg:text-left">
              <h1 className="type-editorial font-display truncate text-2xl font-semibold tracking-tight text-[var(--sf-text-primary)] sm:text-3xl">
                {track.title}
              </h1>
              <div className="mt-1.5 flex items-center justify-center gap-2 lg:justify-start">
                {primaryArtist ? (
                  <button
                    type="button"
                    onClick={() => {
                      onClose();
                      onOpenArtist(primaryArtist);
                    }}
                    className="type-body truncate text-sm font-medium text-[var(--sf-text-secondary)] hover:text-[var(--sf-accent)] hover:underline sm:text-base"
                  >
                    {trackArtist(track)}
                  </button>
                ) : (
                  <p className="type-body truncate text-sm text-[var(--sf-text-secondary)] sm:text-base">
                    {trackArtist(track)}
                  </p>
                )}
              </div>
              {track.album && (
                <p className="type-meta mt-0.5 truncate text-xs text-[var(--sf-text-muted)]">
                  {track.album}
                </p>
              )}
            </div>

            {/* Interactive Seek Scrubber */}
            <div className="mt-6 w-full max-w-[400px]">
              <div className="group relative flex h-5 items-center">
                <div className="h-1.5 w-full overflow-hidden rounded-full bg-[var(--sf-bg-surface)]">
                  <div
                    className="h-full rounded-full bg-[var(--sf-accent)] transition-[width] duration-75"
                    style={{ width: `${progressPct}%` }}
                  />
                </div>
                <input
                  type="range"
                  aria-label="Seek position"
                  min={0}
                  max={Math.max(1, totalMs)}
                  value={Math.min(totalMs || 1, Math.max(0, Math.round(displayPos)))}
                  onChange={handleScrubChange}
                  onMouseUp={commitScrub}
                  onTouchEnd={commitScrub}
                  onKeyUp={commitScrub}
                  className="absolute inset-0 h-full w-full cursor-pointer opacity-0"
                />
              </div>
              <div className="type-meta mt-1 flex justify-between font-mono-tech text-[11px] tabular-nums text-[var(--sf-text-muted)]">
                <span>{formatMs(displayPos)}</span>
                <span>{formatMs(totalMs)}</span>
              </div>
            </div>

            {/* Tactile Transport Controls */}
            <div className="mt-4 flex w-full max-w-[400px] items-center justify-between">
              <button
                type="button"
                onClick={onToggleShuffle}
                title={shuffle ? "Shuffle On" : "Shuffle Off"}
                aria-label="Toggle shuffle"
                className={`rounded-full p-2.5 hover:bg-[var(--sf-bg-surface-hover)] ${
                  shuffle
                    ? "text-[var(--sf-accent)]"
                    : "text-[var(--sf-text-muted)] hover:text-[var(--sf-text-primary)]"
                }`}
              >
                <Shuffle className="h-4 w-4" />
              </button>

              <div className="flex items-center gap-3 sm:gap-4">
                <button
                  type="button"
                  onClick={onPrev}
                  title="Previous"
                  aria-label="Previous track"
                  className="rounded-full p-2.5 text-[var(--sf-text-primary)] hover:bg-[var(--sf-bg-surface-hover)]"
                >
                  <SkipBack className="h-5 w-5" />
                </button>

                <button
                  type="button"
                  onClick={onTogglePlayPause}
                  title={isPlaying ? "Pause" : "Play"}
                  aria-label={isPlaying ? "Pause" : "Play"}
                  className="flex h-14 w-14 items-center justify-center rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] shadow-[0_8px_24px_rgba(232,168,124,0.28)] hover:bg-[var(--sf-accent-hover)]"
                >
                  {isBuffering ? (
                    <Loader2 className="h-6 w-6 animate-spin" />
                  ) : isPlaying ? (
                    <Pause className="h-6 w-6 fill-current" />
                  ) : (
                    <Play className="h-6 w-6 translate-x-[1px] fill-current" />
                  )}
                </button>

                <button
                  type="button"
                  onClick={onNext}
                  title="Next"
                  aria-label="Next track"
                  className="rounded-full p-2.5 text-[var(--sf-text-primary)] hover:bg-[var(--sf-bg-surface-hover)]"
                >
                  <SkipForward className="h-5 w-5" />
                </button>
              </div>

              <button
                type="button"
                onClick={onCycleRepeat}
                title={`Repeat: ${repeatMode}`}
                aria-label="Cycle repeat mode"
                className={`rounded-full p-2.5 hover:bg-[var(--sf-bg-surface-hover)] ${
                  isRepeatActive
                    ? "text-[var(--sf-accent)]"
                    : "text-[var(--sf-text-muted)] hover:text-[var(--sf-text-primary)]"
                }`}
              >
                {isRepeatOne ? (
                  <Repeat1 className="h-4 w-4" />
                ) : (
                  <Repeat className="h-4 w-4" />
                )}
              </button>
            </div>

            {/* Secondary Actions */}
            <div className="mt-5 flex w-full max-w-[400px] items-center justify-center gap-3 lg:justify-start">
              <button
                type="button"
                onClick={onToggleFavorite}
                className="flex items-center gap-2 rounded-full bg-[var(--sf-surface-pill)] px-4 py-2 text-xs font-medium text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
                style={{ border: "1px solid var(--sf-border-subtle)" }}
              >
                <Heart
                  className={`h-3.5 w-3.5 ${
                    isFavorite
                      ? "fill-[var(--sf-accent)] text-[var(--sf-accent)]"
                      : ""
                  }`}
                />
                <span>{isFavorite ? "Favorited" : "Favorite"}</span>
              </button>

              <button
                type="button"
                onClick={() => onAddToPlaylist(track)}
                className="flex items-center gap-2 rounded-full bg-[var(--sf-surface-pill)] px-4 py-2 text-xs font-medium text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
                style={{ border: "1px solid var(--sf-border-subtle)" }}
              >
                <ListPlus className="h-3.5 w-3.5" />
                <span>Add to Playlist</span>
              </button>

              <button
                type="button"
                onClick={() => setActiveTab("lyrics")}
                className="flex items-center gap-2 rounded-full bg-[var(--sf-bg-accent-soft)] px-4 py-2 text-xs font-medium text-[var(--sf-accent)] hover:opacity-90"
                style={{ border: "1px solid var(--sf-border-subtle)" }}
              >
                <Mic2 className="h-3.5 w-3.5" />
                <span>Show Lyrics</span>
              </button>
            </div>
          </section>
          </div>
        ) : (
          <div className="mx-auto flex h-full max-w-3xl flex-col">
            {/* Compact Track Strip inside Lyrics / Queue Screen */}
            <div
              className="mb-3 flex shrink-0 items-center justify-between gap-3 rounded-2xl bg-[var(--sf-bg-elevated)] px-3.5 py-2.5"
              style={{ border: "1px solid var(--sf-border-subtle)" }}
            >
              <div className="flex min-w-0 items-center gap-3">
                <Artwork
                  url={track.artwork_url}
                  title={track.title}
                  sizeClass="w-10 h-10"
                  roundedClass="rounded-xl"
                />
                <div className="min-w-0">
                  <p className="type-body truncate text-sm font-medium text-[var(--sf-text-primary)]">
                    {track.title}
                  </p>
                  <p className="type-meta truncate text-xs text-[var(--sf-text-secondary)]">
                    {trackArtist(track)}
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={onTogglePlayPause}
                aria-label={isPlaying ? "Pause" : "Play"}
                className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)]"
              >
                {isBuffering ? (
                  <Loader2 className="h-4 w-4 animate-spin" />
                ) : isPlaying ? (
                  <Pause className="h-4 w-4 fill-current" />
                ) : (
                  <Play className="h-4 w-4 translate-x-[0.5px] fill-current" />
                )}
              </button>
            </div>

          {/* Dedicated Lyrics / Up Next Card */}
          <section
            className="flex min-h-0 flex-1 flex-col overflow-hidden rounded-3xl bg-[var(--sf-bg-elevated)]"
            style={{ border: "1px solid var(--sf-border-subtle)" }}
          >
            {/* Switcher Header */}
            <div
              className="flex shrink-0 items-center justify-between px-4 py-3 sm:px-5"
              style={{ borderBottom: "1px solid var(--sf-border-subtle)" }}
            >
              {/* Animated Pill Switcher */}
              <div
                className="relative inline-grid grid-cols-2 rounded-full bg-[var(--sf-bg-base)] p-1"
                style={{ border: "1px solid var(--sf-border-subtle)" }}
              >
                <div
                  aria-hidden="true"
                  className="absolute inset-y-1 left-1 w-[calc(50%-4px)] rounded-full bg-[var(--sf-surface-pill)] shadow-sm transition-transform duration-200 ease-out"
                  style={{
                    transform:
                      activeTab === "queue"
                        ? "translateX(100%)"
                        : "translateX(0%)",
                  }}
                />
                <button
                  type="button"
                  onClick={() => setActiveTab("lyrics")}
                  className={`relative z-10 flex items-center justify-center gap-1.5 whitespace-nowrap rounded-full px-3.5 py-1.5 text-xs font-medium transition-colors ${
                    activeTab === "lyrics"
                      ? "text-[var(--sf-text-primary)]"
                      : "text-[var(--sf-text-muted)] hover:text-[var(--sf-text-secondary)]"
                  }`}
                >
                  <Mic2 className="h-3.5 w-3.5 shrink-0" />
                  <span>Lyrics</span>
                </button>
                <button
                  type="button"
                  onClick={() => setActiveTab("queue")}
                  className={`relative z-10 flex items-center justify-center gap-1.5 whitespace-nowrap rounded-full px-3.5 py-1.5 text-xs font-medium transition-colors ${
                    activeTab === "queue"
                      ? "text-[var(--sf-text-primary)]"
                      : "text-[var(--sf-text-muted)] hover:text-[var(--sf-text-secondary)]"
                  }`}
                >
                  <ListMusic className="h-3.5 w-3.5 shrink-0" />
                  <span>Up Next</span>
                </button>
              </div>

              {/* Contextual Right-Pane Controls */}
              {activeTab === "lyrics" ? (
                <div className="relative flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => onToggleAutoRomanize(!autoRomanize)}
                    title="Romanize non-Latin scripts"
                    className={`flex items-center gap-1.5 rounded-full px-3 py-1.5 text-xs font-medium transition-colors ${
                      autoRomanize
                        ? "bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)]"
                        : "bg-[var(--sf-surface-pill)] text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)]"
                    }`}
                    style={{ border: "1px solid var(--sf-border-subtle)" }}
                  >
                    <Languages className="h-3.5 w-3.5" />
                    <span className="hidden sm:inline">Romanize</span>
                  </button>

                  {hasSyncedLines && (
                    <div ref={offsetPopoverRef} className="relative">
                      <button
                        type="button"
                        onClick={() => setOffsetOpen((v) => !v)}
                        title="Adjust lyrics timing"
                        className={`flex items-center gap-1.5 rounded-full px-3 py-1.5 text-xs font-medium transition-colors ${
                          lyrics && lyrics.offset_ms !== 0
                            ? "bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)]"
                            : "bg-[var(--sf-surface-pill)] text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)]"
                        }`}
                        style={{ border: "1px solid var(--sf-border-subtle)" }}
                      >
                        <Clock className="h-3.5 w-3.5" />
                        <span className="font-mono-tech tabular-nums">
                          {offsetDisplay}
                        </span>
                      </button>

                      {offsetOpen && (
                        <div
                          className="sf-fade-in absolute right-0 top-full z-20 mt-2 flex items-center gap-1.5 rounded-2xl bg-[var(--sf-bg-surface)] p-2 shadow-[0_14px_36px_rgba(0,0,0,0.5)]"
                          style={{ border: "1px solid var(--sf-border-strong)" }}
                        >
                          <button
                            type="button"
                            onClick={() => onAdjustLyricsOffset(-500)}
                            className="rounded-xl bg-[var(--sf-surface-pill)] px-2.5 py-1.5 font-mono-tech text-xs text-[var(--sf-text-primary)] hover:bg-[var(--sf-bg-surface-hover)]"
                          >
                            -0.5s
                          </button>
                          <button
                            type="button"
                            onClick={() => onAdjustLyricsOffset(500)}
                            className="rounded-xl bg-[var(--sf-surface-pill)] px-2.5 py-1.5 font-mono-tech text-xs text-[var(--sf-text-primary)] hover:bg-[var(--sf-bg-surface-hover)]"
                          >
                            +0.5s
                          </button>
                          {lyrics && lyrics.offset_ms !== 0 && (
                            <button
                              type="button"
                              onClick={() =>
                                onAdjustLyricsOffset(-lyrics.offset_ms)
                              }
                              title="Reset timing offset"
                              aria-label="Reset timing offset"
                              className="rounded-xl p-1.5 text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
                            >
                              <RotateCcw className="h-3.5 w-3.5" />
                            </button>
                          )}
                        </div>
                      )}
                    </div>
                  )}
                </div>
              ) : (
                <div className="flex items-center gap-2">
                  <span className="type-meta text-xs text-[var(--sf-text-muted)]">
                    {upcomingTracks.length} upcoming
                  </span>
                  {queue.length > 0 && (
                    <button
                      type="button"
                      onClick={onClearQueue}
                      className="flex items-center gap-1.5 rounded-full bg-[var(--sf-surface-pill)] px-3 py-1.5 text-xs font-medium text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-danger)]"
                      style={{ border: "1px solid var(--sf-border-subtle)" }}
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                      <span>Clear</span>
                    </button>
                  )}
                </div>
              )}
            </div>

            {/* Tab Content */}
            {activeTab === "lyrics" ? (
              <div className="no-scrollbar flex-1 overflow-y-auto px-6 py-8 sm:px-8">
                {hasSyncedLines && lyrics ? (
                  <div className="flex flex-col gap-5 py-12">
                    {lyrics.lines.map((line, i) => {
                      const isActive = i === activeLineIdx;
                      const isPast = activeLineIdx >= 0 && i < activeLineIdx;
                      const showRomanized =
                        autoRomanize && hasNonLatinScript(line.text);
                      const romanized = showRomanized
                        ? romanizeText(line.text)
                        : null;

                      return (
                        <button
                          key={`${line.start_ms}-${i}`}
                          ref={isActive ? activeLineRef : undefined}
                          type="button"
                          onClick={() => onSeek(line.start_ms)}
                          className={`group text-left transition-all duration-300 ease-out ${
                            isActive
                              ? "origin-left scale-[1.03] text-[var(--sf-text-primary)]"
                              : isPast
                                ? "text-[var(--sf-text-muted)]/65 hover:text-[var(--sf-text-secondary)]"
                                : "text-[var(--sf-text-muted)] hover:text-[var(--sf-text-secondary)]"
                          }`}
                        >
                          <p
                            className={`type-heading font-display leading-snug transition-all duration-300 ${
                              isActive
                                ? "lyric-active-glow text-xl font-semibold sm:text-2xl"
                                : "text-lg font-medium sm:text-xl"
                            }`}
                          >
                            {romanized ?? (line.text || "♪")}
                          </p>
                        </button>
                      );
                    })}
                  </div>
                ) : hasPlainText && lyrics?.plain_text ? (
                  <div className="space-y-4 py-4">
                    {lyrics.plain_text.split("\n").map((line, i) => {
                      const trimmed = line.trim();
                      const showRomanized =
                        autoRomanize && trimmed && hasNonLatinScript(trimmed);
                      const displayLine = showRomanized
                        ? romanizeText(trimmed)
                        : trimmed;
                      return (
                        <div key={i}>
                          <p className="type-body text-base leading-relaxed text-[var(--sf-text-primary)]/90 sm:text-lg">
                            {displayLine || "\u00A0"}
                          </p>
                        </div>
                      );
                    })}
                  </div>
                ) : (
                  <div className="flex h-full flex-col items-center justify-center py-16 text-center">
                    <div
                      className="mb-4 flex h-12 w-12 items-center justify-center rounded-2xl bg-[var(--sf-surface-pill)] text-[var(--sf-text-muted)]"
                      style={{ border: "1px solid var(--sf-border-subtle)" }}
                    >
                      <Mic2 className="h-5 w-5" />
                    </div>
                    <p className="type-heading font-display text-base font-medium text-[var(--sf-text-primary)]">
                      No lyrics available yet
                    </p>
                    <p className="type-meta mt-1 max-w-xs text-xs text-[var(--sf-text-muted)]">
                      Sit back and enjoy the music — lyrics for this track
                      couldn&apos;t be found.
                    </p>
                  </div>
                )}
              </div>
            ) : (
              <div className="flex-1 overflow-y-auto px-4 py-4 sm:px-5">
                {/* Current Track */}
                <div className="mb-4">
                  <p className="type-meta mb-2 px-2 text-[11px] font-medium uppercase tracking-wider text-[var(--sf-text-muted)]">
                    Playing Now
                  </p>
                  <div
                    className="flex items-center gap-3 rounded-2xl bg-[var(--sf-bg-accent-soft)] px-3 py-2.5"
                    style={{ border: "1px solid rgba(232,168,124,0.22)" }}
                  >
                    <Artwork
                      url={track.artwork_url}
                      title={track.title}
                      className="h-10 w-10 rounded-xl"
                    />
                    <div className="min-w-0 flex-1">
                      <p className="type-body truncate text-sm font-medium text-[var(--sf-text-primary)]">
                        {track.title}
                      </p>
                      <p className="type-meta truncate text-xs text-[var(--sf-text-secondary)]">
                        {trackArtist(track)}
                      </p>
                    </div>
                    <span className="type-meta font-mono-tech text-xs tabular-nums text-[var(--sf-accent)]">
                      {formatMs(track.duration_ms)}
                    </span>
                  </div>
                </div>

                {/* Upcoming Tracks */}
                <div>
                  <p className="type-meta mb-2 px-2 text-[11px] font-medium uppercase tracking-wider text-[var(--sf-text-muted)]">
                    Next in Queue
                  </p>
                  {upcomingTracks.length === 0 ? (
                    <div className="flex flex-col items-center justify-center py-12 text-center">
                      <ListMusic className="mb-2.5 h-6 w-6 text-[var(--sf-text-muted)]" />
                      <p className="type-body text-sm text-[var(--sf-text-secondary)]">
                        Your queue is clear
                      </p>
                      <p className="type-meta mt-1 text-xs text-[var(--sf-text-muted)]">
                        Add tracks from search or playlists to line them up.
                      </p>
                    </div>
                  ) : (
                    <div className="space-y-1">
                      {upcomingTracks.map((item, idx) => (
                        <button
                          key={`${trackKey(item)}-${idx}`}
                          type="button"
                          onClick={() => onPlayQueueTrack(item)}
                          className="group flex w-full items-center gap-3 rounded-2xl px-3 py-2 text-left hover:bg-[var(--sf-surface-card-hover)]"
                        >
                          <span className="type-meta w-5 text-center font-mono-tech text-xs tabular-nums text-[var(--sf-text-muted)] group-hover:text-[var(--sf-accent)]">
                            {idx + 1}
                          </span>
                          <Artwork
                            url={item.artwork_url}
                            title={item.title}
                            className="h-10 w-10 rounded-xl"
                          />
                          <div className="min-w-0 flex-1">
                            <p className="type-body truncate text-sm font-medium text-[var(--sf-text-primary)]">
                              {item.title}
                            </p>
                            <p className="type-meta truncate text-xs text-[var(--sf-text-secondary)]">
                              {trackArtist(item)}
                            </p>
                          </div>
                          <span className="type-meta font-mono-tech text-xs tabular-nums text-[var(--sf-text-muted)]">
                            {formatMs(item.duration_ms)}
                          </span>
                        </button>
                      ))}
                    </div>
                  )}
                </div>
              </div>
            )}
          </section>
          </div>
        )}
      </div>
    </div>
  );
}
