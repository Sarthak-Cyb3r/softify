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

type StageTab = "player" | "lyrics" | "queue";

function formatListenerQuality(report: AudioFormatReport | null): string {
  if (!report) return "Lossless";
  const kbps = report.source_bitrate_kbps;
  const hz = report.output_sample_rate_hz;
  const khz =
    hz > 0 ? (hz % 1000 === 0 ? `${hz / 1000}` : (hz / 1000).toFixed(1)) : null;

  if (kbps && kbps > 0 && khz) return `${kbps} kbps · ${khz} kHz`;
  if (kbps && kbps > 0) return `${kbps} kbps`;
  if (khz) return `${khz} kHz`;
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
  const [activeTab, setActiveTab] = useState<StageTab>(initialTab);
  const [isScrubbing, setIsScrubbing] = useState(false);
  const [scrubMs, setScrubMs] = useState(0);
  const [offsetOpen, setOffsetOpen] = useState(false);
  const [ambientRgb, setAmbientRgb] = useState<string>("255, 255, 255");

  const activeLineRef = useRef<HTMLButtonElement | null>(null);
  const offsetPopoverRef = useRef<HTMLDivElement | null>(null);
  const seekBarRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    const artUrl = track?.artwork_url?.trim();
    if (!artUrl) {
      setAmbientRgb("255, 255, 255");
      return;
    }
    let cancelled = false;
    const img = new Image();
    img.crossOrigin = "anonymous";
    img.referrerPolicy = "no-referrer";
    img.onload = () => {
      if (cancelled) return;
      try {
        const canvas = document.createElement("canvas");
        canvas.width = 8;
        canvas.height = 8;
        const ctx = canvas.getContext("2d");
        if (!ctx) return;
        ctx.drawImage(img, 0, 0, 8, 8);
        const data = ctx.getImageData(0, 0, 8, 8).data;
        let r = 0;
        let g = 0;
        let b = 0;
        let count = 0;
        for (let i = 0; i < data.length; i += 4) {
          r += data[i];
          g += data[i + 1];
          b += data[i + 2];
          count += 1;
        }
        if (count > 0) {
          setAmbientRgb(
            `${Math.round(r / count)}, ${Math.round(g / count)}, ${Math.round(b / count)}`
          );
        }
      } catch {
        setAmbientRgb("255, 255, 255");
      }
    };
    img.onerror = () => {
      if (!cancelled) setAmbientRgb("255, 255, 255");
    };
    img.src = artUrl;
    return () => {
      cancelled = true;
    };
  }, [track?.artwork_url]);

  const hasSyncedLines = Boolean(lyrics?.synced_lrc && lyrics.lines.length > 0);
  const hasPlainText = Boolean(lyrics?.plain_text?.trim());

  useEffect(() => {
    if (!open) return;
    setOffsetOpen(false);
    setActiveTab(initialTab);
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

  const computeSeekFromClientX = (clientX: number): number => {
    const el = seekBarRef.current;
    if (!el || totalMs <= 0) return 0;
    const rect = el.getBoundingClientRect();
    const ratio = Math.min(1, Math.max(0, (clientX - rect.left) / rect.width));
    return Math.round(ratio * totalMs);
  };

  const handleSeekPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (totalMs <= 0) return;
    e.currentTarget.setPointerCapture(e.pointerId);
    setScrubMs(computeSeekFromClientX(e.clientX));
    setIsScrubbing(true);
  };

  const handleSeekPointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!isScrubbing) return;
    setScrubMs(computeSeekFromClientX(e.clientX));
  };

  const handleSeekPointerUp = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!isScrubbing) return;
    const target = computeSeekFromClientX(e.clientX);
    setIsScrubbing(false);
    onSeek(target);
  };

  const handleSeekKeyDown = (e: React.KeyboardEvent<HTMLDivElement>) => {
    if (totalMs <= 0) return;
    const step = 5000;
    if (e.key === "ArrowRight") {
      e.preventDefault();
      onSeek(Math.min(totalMs, Math.round(displayPos + step)));
    } else if (e.key === "ArrowLeft") {
      e.preventDefault();
      onSeek(Math.max(0, Math.round(displayPos - step)));
    }
  };

  const offsetSeconds = lyrics ? (lyrics.offset_ms / 1000).toFixed(1) : "0.0";
  const offsetDisplay =
    lyrics && lyrics.offset_ms !== 0
      ? `${lyrics.offset_ms > 0 ? "+" : ""}${offsetSeconds}s`
      : "Sync";

  return (
    <div
      className="sf-sheet-up fixed inset-0 z-50 flex flex-col overflow-hidden bg-[#09090B] text-[#FAFAFA]"
      role="dialog"
      aria-modal="true"
      aria-label="Now Playing"
    >
      {/* Subtle radial ambient tint behind the stage */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 transition-opacity duration-500"
        style={{
          background: `radial-gradient(circle at 50% 34%, rgba(${ambientRgb}, 0.14) 0%, rgba(9, 9, 11, 0) 64%)`,
        }}
      />

      {/* Top Bar */}
      <header className="relative z-10 mx-auto flex w-full max-w-4xl shrink-0 items-center justify-between px-4 py-4 sm:px-6">
        <button
          type="button"
          onClick={onClose}
          title="Minimize Now Playing"
          aria-label="Minimize Now Playing"
          className="flex h-9 w-9 items-center justify-center rounded-full border border-[var(--sf-border-subtle)] bg-[#111114] text-[#A1A1AA] hover:border-[var(--sf-border-strong)] hover:text-[#FAFAFA]"
        >
          <ChevronDown className="h-5 w-5" />
        </button>

        {/* Segmented Control: Player | Lyrics | Up Next */}
        <nav
          aria-label="Now Playing Views"
          className="inline-flex items-center rounded-full border border-[var(--sf-border-subtle)] bg-[#111114] p-1"
        >
          {(
            [
              { id: "player", label: "Player" },
              { id: "lyrics", label: "Lyrics" },
              { id: "queue", label: "Up Next" },
            ] as const
          ).map((tab) => {
            const active = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => setActiveTab(tab.id)}
                className={`rounded-full px-3.5 py-1 text-xs font-medium transition-colors ${
                  active
                    ? "bg-[#FAFAFA] text-[#09090B]"
                    : "text-[#A1A1AA] hover:text-[#FAFAFA]"
                }`}
              >
                {tab.label}
              </button>
            );
          })}
        </nav>

        <span className="type-meta hidden sm:inline-flex items-center rounded-full border border-[var(--sf-border-subtle)] bg-[#111114] px-3 py-1 text-[11px] text-[#A1A1AA]">
          {qualityLabel}
        </span>
      </header>

      {/* Main Content Area */}
      <main className="relative z-10 mx-auto flex min-h-0 w-full max-w-4xl flex-1 flex-col px-4 pb-6 sm:px-6">
        {activeTab === "player" && (
          <div className="mx-auto flex h-full w-full max-w-md flex-col items-center justify-center gap-6 py-2">
            {/* Artwork */}
            <div key={trackKey(track)} className="sf-artwork-fade w-full max-w-[300px] sm:max-w-[340px]">
              <Artwork
                url={track.artwork_url}
                title={track.title}
                sizeClass="w-full aspect-square"
                roundedClass="rounded-2xl"
                className="shadow-2xl border border-[var(--sf-border-subtle)]"
              />
            </div>

            {/* Track Title & Artist */}
            <div className="w-full text-center space-y-1 min-w-0">
              <h1 className="font-display truncate text-xl font-bold tracking-tight text-[#FAFAFA] sm:text-2xl">
                {track.title}
              </h1>
              <div className="flex items-center justify-center gap-1.5 text-sm text-[#A1A1AA] min-w-0">
                {primaryArtist ? (
                  <button
                    type="button"
                    onClick={() => {
                      onClose();
                      onOpenArtist(primaryArtist);
                    }}
                    className="truncate font-medium hover:text-[#FAFAFA] hover:underline max-w-full"
                  >
                    {trackArtist(track)}
                  </button>
                ) : (
                  <span className="truncate">{trackArtist(track)}</span>
                )}
              </div>
            </div>

            {/* Sleek Horizontal Scrubber */}
            <div className="w-full space-y-2">
              <div
                ref={seekBarRef}
                role="slider"
                tabIndex={0}
                aria-label="Seek position"
                aria-valuemin={0}
                aria-valuemax={Math.max(1, totalMs)}
                aria-valuenow={Math.round(displayPos)}
                onPointerDown={handleSeekPointerDown}
                onPointerMove={handleSeekPointerMove}
                onPointerUp={handleSeekPointerUp}
                onPointerCancel={handleSeekPointerUp}
                onKeyDown={handleSeekKeyDown}
                className="group relative flex h-5 w-full cursor-pointer touch-none items-center select-none focus:outline-none"
              >
                <div className="h-1 w-full overflow-hidden rounded-full bg-white/12 transition-[height] duration-150 group-hover:h-1.5">
                  <div
                    className="h-full rounded-full bg-[#FAFAFA]"
                    style={{ width: `${progressPct}%` }}
                  />
                </div>
                <div
                  aria-hidden="true"
                  className="pointer-events-none absolute h-3 w-3 -translate-x-1/2 rounded-full bg-[#FAFAFA] opacity-0 shadow-md transition-opacity duration-150 group-hover:opacity-100"
                  style={{ left: `${progressPct}%` }}
                />
              </div>
              <div className="flex items-center justify-between">
                <span className="type-meta text-[11px] tabular-nums text-[#71717A]">
                  {formatMs(displayPos)}
                </span>
                <span className="type-meta text-[11px] tabular-nums text-[#71717A]">
                  {formatMs(totalMs)}
                </span>
              </div>
            </div>

            {/* Balanced Transport Row */}
            <div className="flex w-full items-center justify-center gap-5 sm:gap-7">
              <button
                type="button"
                onClick={onToggleShuffle}
                title={shuffle ? "Shuffle On" : "Shuffle Off"}
                aria-label="Toggle shuffle"
                className={`flex h-9 w-9 items-center justify-center rounded-full transition-colors ${
                  shuffle
                    ? "text-[#FAFAFA] bg-white/10"
                    : "text-[#71717A] hover:text-[#FAFAFA]"
                }`}
              >
                <Shuffle className="h-4 w-4" />
              </button>

              <button
                type="button"
                onClick={onPrev}
                title="Previous"
                aria-label="Previous track"
                className="flex h-10 w-10 items-center justify-center rounded-full text-[#FAFAFA] hover:bg-white/10"
              >
                <SkipBack className="h-5 w-5 fill-current" />
              </button>

              <button
                type="button"
                onClick={onTogglePlayPause}
                title={isPlaying ? "Pause" : "Play"}
                aria-label={isPlaying ? "Pause" : "Play"}
                className="flex h-14 w-14 items-center justify-center rounded-full bg-[#FAFAFA] text-[#09090B] shadow-lg hover:bg-[#E4E4E7]"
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
                className="flex h-10 w-10 items-center justify-center rounded-full text-[#FAFAFA] hover:bg-white/10"
              >
                <SkipForward className="h-5 w-5 fill-current" />
              </button>

              <button
                type="button"
                onClick={onCycleRepeat}
                title={`Repeat: ${repeatMode}`}
                aria-label="Cycle repeat mode"
                className={`flex h-9 w-9 items-center justify-center rounded-full transition-colors ${
                  isRepeatActive
                    ? "text-[#FAFAFA] bg-white/10"
                    : "text-[#71717A] hover:text-[#FAFAFA]"
                }`}
              >
                {isRepeatOne ? (
                  <Repeat1 className="h-4 w-4" />
                ) : (
                  <Repeat className="h-4 w-4" />
                )}
              </button>
            </div>

            {/* Clean Action Pills */}
            <div className="flex flex-wrap items-center justify-center gap-2 pt-1">
              <button
                type="button"
                onClick={onToggleFavorite}
                className={`inline-flex items-center gap-1.5 rounded-full border px-3.5 py-1.5 text-xs font-medium transition-colors ${
                  isFavorite
                    ? "border-white/20 bg-white/10 text-[#FAFAFA]"
                    : "border-[var(--sf-border-subtle)] bg-[#111114] text-[#A1A1AA] hover:border-[var(--sf-border-strong)] hover:text-[#FAFAFA]"
                }`}
              >
                <Heart className={`h-3.5 w-3.5 ${isFavorite ? "fill-current" : ""}`} />
                <span>{isFavorite ? "Favorited" : "Favorite"}</span>
              </button>

              <button
                type="button"
                onClick={() => onAddToPlaylist(track)}
                className="inline-flex items-center gap-1.5 rounded-full border border-[var(--sf-border-subtle)] bg-[#111114] px-3.5 py-1.5 text-xs font-medium text-[#A1A1AA] hover:border-[var(--sf-border-strong)] hover:text-[#FAFAFA]"
              >
                <ListPlus className="h-3.5 w-3.5" />
                <span>Add to Playlist</span>
              </button>

              <button
                type="button"
                onClick={() => setActiveTab("lyrics")}
                className="inline-flex items-center gap-1.5 rounded-full border border-[var(--sf-border-subtle)] bg-[#111114] px-3.5 py-1.5 text-xs font-medium text-[#A1A1AA] hover:border-[var(--sf-border-strong)] hover:text-[#FAFAFA]"
              >
                <Mic2 className="h-3.5 w-3.5" />
                <span>Lyrics</span>
              </button>
            </div>
          </div>
        )}

        {activeTab === "lyrics" && (
          <div className="mx-auto flex min-h-0 w-full max-w-2xl flex-1 flex-col">
            {/* Compact Track Context + Lyrics Toolbar */}
            <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[var(--sf-border-subtle)] pb-3">
              <div className="flex min-w-0 items-center gap-3">
                <Artwork
                  url={track.artwork_url}
                  title={track.title}
                  sizeClass="w-10 h-10"
                  roundedClass="rounded-lg"
                />
                <div className="min-w-0">
                  <p className="truncate text-sm font-semibold text-[#FAFAFA]">
                    {track.title}
                  </p>
                  <p className="truncate text-xs text-[#A1A1AA]">
                    {trackArtist(track)}
                  </p>
                </div>
              </div>

              <div className="flex items-center gap-2">
                {/* Exclusive Original | Romanized Toggle */}
                <div className="inline-flex items-center rounded-full border border-[var(--sf-border-subtle)] bg-[#111114] p-0.5">
                  <button
                    type="button"
                    onClick={() => onToggleAutoRomanize(false)}
                    className={`rounded-full px-2.5 py-1 text-[11px] font-medium transition-colors ${
                      !autoRomanize
                        ? "bg-[#FAFAFA] text-[#09090B]"
                        : "text-[#A1A1AA] hover:text-[#FAFAFA]"
                    }`}
                  >
                    Original
                  </button>
                  <button
                    type="button"
                    onClick={() => onToggleAutoRomanize(true)}
                    className={`inline-flex items-center gap-1 rounded-full px-2.5 py-1 text-[11px] font-medium transition-colors ${
                      autoRomanize
                        ? "bg-[#FAFAFA] text-[#09090B]"
                        : "text-[#A1A1AA] hover:text-[#FAFAFA]"
                    }`}
                  >
                    <Languages className="h-3 w-3" />
                    <span>Romanized</span>
                  </button>
                </div>

                {/* Sync Offset Popover */}
                {hasSyncedLines && (
                  <div ref={offsetPopoverRef} className="relative">
                    <button
                      type="button"
                      onClick={() => setOffsetOpen((v) => !v)}
                      title="Adjust lyrics timing"
                      className={`inline-flex items-center gap-1 rounded-full border px-2.5 py-1 text-[11px] font-medium transition-colors ${
                        lyrics && lyrics.offset_ms !== 0
                          ? "border-white/25 bg-white/10 text-[#FAFAFA]"
                          : "border-[var(--sf-border-subtle)] bg-[#111114] text-[#A1A1AA] hover:text-[#FAFAFA]"
                      }`}
                    >
                      <Clock className="h-3 w-3" />
                      <span className="font-mono-tech tabular-nums">
                        {offsetDisplay}
                      </span>
                    </button>

                    {offsetOpen && (
                      <div className="sf-fade-in absolute right-0 top-full z-30 mt-1.5 flex items-center gap-1 rounded-xl border border-[var(--sf-border-strong)] bg-[#18181C] p-1.5 shadow-2xl">
                        <button
                          type="button"
                          onClick={() => onAdjustLyricsOffset(-500)}
                          className="rounded-lg bg-white/10 px-2.5 py-1 font-mono-tech text-xs text-[#FAFAFA] hover:bg-white/20"
                        >
                          -0.5s
                        </button>
                        <button
                          type="button"
                          onClick={() => onAdjustLyricsOffset(500)}
                          className="rounded-lg bg-white/10 px-2.5 py-1 font-mono-tech text-xs text-[#FAFAFA] hover:bg-white/20"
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
                            className="rounded-lg p-1 text-[#A1A1AA] hover:bg-white/15 hover:text-[#FAFAFA]"
                          >
                            <RotateCcw className="h-3.5 w-3.5" />
                          </button>
                        )}
                      </div>
                    )}
                  </div>
                )}
              </div>
            </div>

            {/* Full-Height Synced Lyrics */}
            <div
              className="no-scrollbar min-h-0 flex-1 overflow-y-auto px-1 py-6"
              style={{
                maskImage:
                  "linear-gradient(180deg, transparent 0%, black 10%, black 90%, transparent 100%)",
                WebkitMaskImage:
                  "linear-gradient(180deg, transparent 0%, black 10%, black 90%, transparent 100%)",
              }}
            >
              {hasSyncedLines && lyrics ? (
                <div className="flex flex-col gap-4 py-12">
                  {lyrics.lines.map((line, i) => {
                    const isActive = i === activeLineIdx;
                    const showRomanized =
                      autoRomanize && hasNonLatinScript(line.text);
                    const displayLine = showRomanized
                      ? romanizeText(line.text)
                      : line.text;

                    return (
                      <button
                        key={`${line.start_ms}-${i}`}
                        ref={isActive ? activeLineRef : undefined}
                        type="button"
                        onClick={() => onSeek(line.start_ms)}
                        className={`text-left transition-all duration-200 ${
                          isActive
                            ? "text-2xl font-bold leading-snug text-[#FAFAFA] sm:text-3xl"
                            : "text-base font-medium leading-snug text-[#71717A] hover:text-[#A1A1AA] sm:text-lg"
                        }`}
                      >
                        {displayLine || "♪"}
                      </button>
                    );
                  })}
                </div>
              ) : hasPlainText && lyrics?.plain_text ? (
                <div className="space-y-3 py-6">
                  {lyrics.plain_text.split("\n").map((line, i) => {
                    const trimmed = line.trim();
                    const showRomanized =
                      autoRomanize && trimmed && hasNonLatinScript(trimmed);
                    const displayLine = showRomanized
                      ? romanizeText(trimmed)
                      : trimmed;
                    return (
                      <p
                        key={i}
                        className="text-base font-medium leading-relaxed text-[#A1A1AA] sm:text-lg"
                      >
                        {displayLine || "\u00A0"}
                      </p>
                    );
                  })}
                </div>
              ) : (
                <div className="flex h-full flex-col items-center justify-center py-12 text-center">
                  <Mic2 className="mb-3 h-7 w-7 text-[#71717A]" />
                  <p className="text-sm font-medium text-[#A1A1AA]">
                    No lyrics available for this track
                  </p>
                </div>
              )}
            </div>
          </div>
        )}

        {activeTab === "queue" && (
          <div className="mx-auto flex min-h-0 w-full max-w-2xl flex-1 flex-col space-y-5 pt-2">
            {/* Playing Now */}
            <div>
              <p className="type-meta mb-2 text-[11px] font-semibold uppercase tracking-wider text-[#71717A]">
                Playing Now
              </p>
              <div className="flex items-center gap-3 rounded-2xl border border-[var(--sf-border-subtle)] bg-[#111114] px-3 py-2.5">
                <Artwork
                  url={track.artwork_url}
                  title={track.title}
                  sizeClass="w-10 h-10"
                  roundedClass="rounded-lg"
                />
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-semibold text-[#FAFAFA]">
                    {track.title}
                  </p>
                  <p className="truncate text-xs text-[#A1A1AA]">
                    {trackArtist(track)}
                  </p>
                </div>
                <span className="type-meta text-xs text-[#71717A]">
                  {formatMs(track.duration_ms)}
                </span>
              </div>
            </div>

            {/* Up Next */}
            <div className="flex min-h-0 flex-1 flex-col">
              <div className="mb-2 flex items-center justify-between">
                <p className="type-meta text-[11px] font-semibold uppercase tracking-wider text-[#71717A]">
                  Up Next ({upcomingTracks.length})
                </p>
                {queue.length > 0 && (
                  <button
                    type="button"
                    onClick={onClearQueue}
                    className="inline-flex items-center gap-1 rounded-full border border-[var(--sf-border-subtle)] bg-[#111114] px-2.5 py-1 text-[11px] font-medium text-[#A1A1AA] hover:border-[var(--sf-border-strong)] hover:text-[#F87171]"
                  >
                    <Trash2 className="h-3 w-3" />
                    <span>Clear</span>
                  </button>
                )}
              </div>

              <div className="no-scrollbar min-h-0 flex-1 overflow-y-auto rounded-2xl border border-[var(--sf-border-subtle)] bg-[#111114] p-1.5">
                {upcomingTracks.length === 0 ? (
                  <div className="flex flex-col items-center justify-center py-12 text-center">
                    <ListMusic className="mb-2 h-6 w-6 text-[#71717A]" />
                    <p className="text-xs text-[#71717A]">
                      Queue is clear. Add tracks from search or playlists.
                    </p>
                  </div>
                ) : (
                  <div className="space-y-0.5">
                    {upcomingTracks.map((item, idx) => (
                      <button
                        key={`${trackKey(item)}-${idx}`}
                        type="button"
                        onClick={() => onPlayQueueTrack(item)}
                        className="group flex w-full items-center gap-3 rounded-xl px-2.5 py-2 text-left transition-colors hover:bg-[#18181C]"
                      >
                        <span className="w-5 text-center font-mono-tech text-xs tabular-nums text-[#71717A] group-hover:text-[#FAFAFA]">
                          {idx + 1}
                        </span>
                        <Artwork
                          url={item.artwork_url}
                          title={item.title}
                          sizeClass="w-9 h-9"
                          roundedClass="rounded-lg"
                        />
                        <div className="min-w-0 flex-1">
                          <p className="truncate text-sm font-medium text-[#FAFAFA]">
                            {item.title}
                          </p>
                          <p className="truncate text-xs text-[#A1A1AA]">
                            {trackArtist(item)}
                          </p>
                        </div>
                        <span className="type-meta text-xs tabular-nums text-[#71717A]">
                          {formatMs(item.duration_ms)}
                        </span>
                      </button>
                    ))}
                  </div>
                )}
              </div>
            </div>
          </div>
        )}
      </main>
    </div>
  );
}
