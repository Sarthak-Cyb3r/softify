import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  ChevronDown,
  Clock,
  EyeOff,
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

// Quadratic Bezier curve coordinates inside viewBox "0 0 400 84"
const CURVE_P0 = { x: 0, y: 68 };
const CURVE_P1 = { x: 210, y: 56 };
const CURVE_P2 = { x: 400, y: 18 };
const CURVE_PATH = `M ${CURVE_P0.x} ${CURVE_P0.y} Q ${CURVE_P1.x} ${CURVE_P1.y} ${CURVE_P2.x} ${CURVE_P2.y}`;
const CUTOUT_PATH = `${CURVE_PATH} L 400 84 L 0 84 Z`;

function evalQuadBezier(t: number): { x: number; y: number } {
  const u = 1 - t;
  return {
    x: u * u * CURVE_P0.x + 2 * u * t * CURVE_P1.x + t * t * CURVE_P2.x,
    y: u * u * CURVE_P0.y + 2 * u * t * CURVE_P1.y + t * t * CURVE_P2.y,
  };
}

// Precompute arc-length table so thumb dot aligns with SVG pathLength="100"
const ARC_SAMPLES = 40;
const ARC_TABLE = (() => {
  const pts: { t: number; len: number }[] = [{ t: 0, len: 0 }];
  let total = 0;
  let prev = evalQuadBezier(0);
  for (let i = 1; i <= ARC_SAMPLES; i++) {
    const t = i / ARC_SAMPLES;
    const curr = evalQuadBezier(t);
    total += Math.hypot(curr.x - prev.x, curr.y - prev.y);
    pts.push({ t, len: total });
    prev = curr;
  }
  return { pts, total };
})();

function pointAtProgress(progressPct: number): { xPct: number; yPct: number } {
  const clamped = Math.min(100, Math.max(0, progressPct)) / 100;
  const targetLen = clamped * ARC_TABLE.total;
  const { pts } = ARC_TABLE;
  let t = clamped;
  for (let i = 1; i < pts.length; i++) {
    if (pts[i].len >= targetLen) {
      const prev = pts[i - 1];
      const curr = pts[i];
      const span = curr.len - prev.len || 1;
      const frac = (targetLen - prev.len) / span;
      t = prev.t + frac * (curr.t - prev.t);
      break;
    }
  }
  const pt = evalQuadBezier(t);
  return {
    xPct: (pt.x / 400) * 100,
    yPct: (pt.y / 84) * 100,
  };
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
  const [panelMode, setPanelMode] = useState<"lyrics" | "queue">("lyrics");
  const [showLyrics, setShowLyrics] = useState(true);
  const [isScrubbing, setIsScrubbing] = useState(false);
  const [scrubMs, setScrubMs] = useState(0);
  const [offsetOpen, setOffsetOpen] = useState(false);
  const [tintHex, setTintHex] = useState("#4E2A1B");

  const activeLineRef = useRef<HTMLButtonElement | null>(null);
  const offsetPopoverRef = useRef<HTMLDivElement | null>(null);
  const seekAreaRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    const artUrl = track?.artwork_url?.trim();
    if (!artUrl) {
      setTintHex("#4E2A1B");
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
        canvas.width = 12;
        canvas.height = 12;
        const ctx = canvas.getContext("2d");
        if (!ctx) return;
        ctx.drawImage(img, 0, 0, 12, 12);
        const data = ctx.getImageData(0, 0, 12, 12).data;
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
          const dr = Math.max(24, Math.min(115, Math.round((r / count) * 0.48)));
          const dg = Math.max(16, Math.min(82, Math.round((g / count) * 0.42)));
          const db = Math.max(14, Math.min(78, Math.round((b / count) * 0.42)));
          setTintHex(
            `#${dr.toString(16).padStart(2, "0")}${dg.toString(16).padStart(2, "0")}${db.toString(16).padStart(2, "0")}`
          );
        }
      } catch {
        setTintHex("#4E2A1B");
      }
    };
    img.onerror = () => {
      if (!cancelled) setTintHex("#4E2A1B");
    };
    img.src = artUrl;
    return () => {
      cancelled = true;
    };
  }, [track?.artwork_url]);

  const hasSyncedLines = Boolean(lyrics?.synced_lrc && lyrics.lines.length > 0);
  const hasPlainText = Boolean(lyrics?.plain_text?.trim());
  const hasAnyLyrics = hasSyncedLines || hasPlainText;

  useEffect(() => {
    if (!open) return;
    setOffsetOpen(false);
    if (initialTab === "queue") {
      setPanelMode("queue");
    } else if (initialTab === "lyrics") {
      setPanelMode("lyrics");
      setShowLyrics(true);
    } else {
      setPanelMode("lyrics");
      setShowLyrics(true);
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
    if (!open || panelMode !== "lyrics" || !showLyrics || activeLineIdx < 0) {
      return;
    }
    activeLineRef.current?.scrollIntoView({
      behavior: "smooth",
      block: "center",
    });
  }, [open, panelMode, showLyrics, activeLineIdx]);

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

  const thumb = pointAtProgress(progressPct);

  const computeSeekFromClientX = (clientX: number): number => {
    const el = seekAreaRef.current;
    if (!el || totalMs <= 0) return 0;
    const rect = el.getBoundingClientRect();
    const ratio = Math.min(1, Math.max(0, (clientX - rect.left) / rect.width));
    return Math.round(ratio * totalMs);
  };

  const handleSeekPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (totalMs <= 0) return;
    e.currentTarget.setPointerCapture(e.pointerId);
    const target = computeSeekFromClientX(e.clientX);
    setScrubMs(target);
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
      className="sf-sheet-up fixed inset-0 z-50 flex flex-col overflow-hidden bg-[var(--sf-bg-base)] text-[var(--sf-text-primary)]"
      role="dialog"
      aria-modal="true"
      aria-label="Now Playing"
    >
      <div className="mx-auto flex h-full w-full max-w-2xl flex-col overflow-hidden bg-[#120D0B] lg:border-x lg:border-white/5 lg:shadow-[0_0_80px_rgba(0,0,0,0.75)]">
        {/* 1. Top Hero Artwork (~50%–52% height) */}
        <div className="relative h-[51%] min-h-[240px] w-full shrink-0 overflow-hidden bg-[#1D120D]">
          <div
            key={trackKey(track)}
            className="sf-fade-in h-full w-full"
          >
            <Artwork
              url={track.artwork_url}
              title={track.title}
              sizeClass="w-full h-full"
              roundedClass="rounded-none"
              className="!border-0"
            />
          </div>

          {/* Top Scrim for Legibility */}
          <div
            aria-hidden="true"
            className="pointer-events-none absolute inset-x-0 top-0 h-24"
            style={{
              background:
                "linear-gradient(180deg, rgba(12,8,6,0.58) 0%, rgba(12,8,6,0.18) 55%, transparent 100%)",
            }}
          />

          {/* Top Drag Handle Pill + Quality Pill + Minimize Chevron */}
          <div className="absolute inset-x-0 top-0 z-20 flex items-center justify-between px-4 pt-3 sm:px-5">
            <span className="type-meta inline-flex items-center rounded-full border border-white/15 bg-black/45 px-2.5 py-1 text-[11px] font-medium text-white/85">
              {qualityLabel}
            </span>

            <div
              aria-hidden="true"
              className="pointer-events-none absolute left-1/2 top-2.5 h-1 w-10 -translate-x-1/2 rounded-full bg-white/45"
            />

            <button
              type="button"
              onClick={onClose}
              title="Minimize Now Playing"
              aria-label="Minimize Now Playing"
              className="flex h-9 w-9 items-center justify-center rounded-full border border-white/15 bg-black/45 text-white/90 transition-colors hover:bg-black/65 hover:text-white"
            >
              <ChevronDown className="h-5 w-5" />
            </button>
          </div>

          {/* 2. Curved Wave Boundary & Interactive Curved Seek Arc */}
          <div
            ref={seekAreaRef}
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
            className="group absolute inset-x-0 bottom-0 z-10 h-[84px] cursor-pointer touch-none select-none focus:outline-none"
          >
            {/* Subtle lower-artwork shadow above wave for timestamp contrast */}
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-0"
              style={{
                background:
                  "linear-gradient(180deg, transparent 0%, rgba(18,13,11,0.35) 65%, transparent 100%)",
              }}
            />

            <svg
              viewBox="0 0 400 84"
              preserveAspectRatio="none"
              className="pointer-events-none block h-full w-full"
              aria-hidden="true"
            >
              {/* Sweeping diagonal wave cutout transitioning into dynamic tint */}
              <path d={CUTOUT_PATH} fill={tintHex} />

              {/* Inactive seek arc track */}
              <path
                d={CURVE_PATH}
                fill="none"
                stroke="rgba(255, 255, 255, 0.22)"
                strokeWidth="3.5"
                strokeLinecap="round"
                vectorEffect="non-scaling-stroke"
              />

              {/* Active progress stroke */}
              {progressPct > 0 && (
                <path
                  d={CURVE_PATH}
                  pathLength={100}
                  strokeDasharray="100"
                  strokeDashoffset={100 - progressPct}
                  fill="none"
                  stroke="#F6F1EB"
                  strokeWidth="4"
                  strokeLinecap="round"
                  vectorEffect="non-scaling-stroke"
                />
              )}
            </svg>

            {/* Tactile Glowing Thumb Dot positioned on the Bezier curve */}
            <div
              aria-hidden="true"
              className="pointer-events-none absolute h-3.5 w-3.5 -translate-x-1/2 -translate-y-1/2 rounded-full bg-[#F6F1EB] transition-transform duration-100 group-hover:scale-125"
              style={{
                left: `${thumb.xPct}%`,
                top: `${thumb.yPct}%`,
                boxShadow:
                  "0 0 12px rgba(246, 241, 235, 0.85), 0 0 4px rgba(232, 168, 124, 0.7)",
              }}
            />

            {/* Anchored Timestamps */}
            <span className="type-meta pointer-events-none absolute bottom-1.5 left-4 font-mono-tech text-[11px] font-medium tabular-nums text-[#F6F1EB]/90">
              {formatMs(displayPos)}
            </span>
            <span className="type-meta pointer-events-none absolute right-4 top-0.5 font-mono-tech text-[11px] font-medium tabular-nums text-[#F6F1EB]/90 drop-shadow-[0_1px_2px_rgba(0,0,0,0.8)]">
              {formatMs(totalMs)}
            </span>
          </div>
        </div>

        {/* 3. Lower Immersive Canvas */}
        <div
          className="relative flex min-h-0 flex-1 px-4 pb-5 pt-1 transition-colors duration-500 sm:px-6"
          style={{
            background: `linear-gradient(180deg, ${tintHex} 0%, #1E130E 58%, #100B09 100%)`,
          }}
        >
          {/* Left / Center Main Stage */}
          <div className="flex min-h-0 min-w-0 flex-1 flex-col justify-between pr-3">
            {/* Compact Floating Micro-Pills */}
            <div className="relative z-20 flex shrink-0 flex-wrap items-center gap-1.5 pb-2">
              <button
                type="button"
                onClick={() => {
                  if (panelMode === "lyrics") {
                    setShowLyrics((v) => !v);
                  } else {
                    setPanelMode("lyrics");
                    setShowLyrics(true);
                  }
                }}
                aria-pressed={panelMode === "lyrics" && showLyrics}
                className={`flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-[11px] font-medium transition-colors ${
                  panelMode === "lyrics" && showLyrics
                    ? "border-white/25 bg-white/15 text-white"
                    : "border-white/10 bg-black/25 text-white/70 hover:bg-white/10 hover:text-white"
                }`}
              >
                {panelMode === "lyrics" && showLyrics ? (
                  <EyeOff className="h-3 w-3" />
                ) : (
                  <Mic2 className="h-3 w-3" />
                )}
                <span>
                  {panelMode === "lyrics" && showLyrics
                    ? "Hide Lyrics"
                    : "Lyrics"}
                </span>
              </button>

              <button
                type="button"
                onClick={() =>
                  setPanelMode((prev) =>
                    prev === "queue" ? "lyrics" : "queue"
                  )
                }
                aria-pressed={panelMode === "queue"}
                className={`flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-[11px] font-medium transition-colors ${
                  panelMode === "queue"
                    ? "border-[var(--sf-accent)]/50 bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)]"
                    : "border-white/10 bg-black/25 text-white/70 hover:bg-white/10 hover:text-white"
                }`}
              >
                <ListMusic className="h-3 w-3" />
                <span>Up Next</span>
              </button>

              {panelMode === "lyrics" && showLyrics && (
                <>
                  <button
                    type="button"
                    onClick={() => onToggleAutoRomanize(!autoRomanize)}
                    title="Toggle Original / Romanized"
                    aria-pressed={autoRomanize}
                    className={`flex items-center gap-1 rounded-full border px-2.5 py-1 text-[11px] font-medium transition-colors ${
                      autoRomanize
                        ? "border-[var(--sf-accent)]/45 bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)]"
                        : "border-white/10 bg-black/25 text-white/70 hover:bg-white/10 hover:text-white"
                    }`}
                  >
                    <Languages className="h-3 w-3" />
                    <span>{autoRomanize ? "Romanized" : "Original"}</span>
                  </button>

                  {hasSyncedLines && (
                    <div ref={offsetPopoverRef} className="relative">
                      <button
                        type="button"
                        onClick={() => setOffsetOpen((v) => !v)}
                        title="Adjust lyrics timing"
                        className={`flex items-center gap-1 rounded-full border px-2.5 py-1 text-[11px] font-medium transition-colors ${
                          lyrics && lyrics.offset_ms !== 0
                            ? "border-[var(--sf-accent)]/45 bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)]"
                            : "border-white/10 bg-black/25 text-white/70 hover:bg-white/10 hover:text-white"
                        }`}
                      >
                        <Clock className="h-3 w-3" />
                        <span className="font-mono-tech tabular-nums">
                          {offsetDisplay}
                        </span>
                      </button>

                      {offsetOpen && (
                        <div className="sf-fade-in absolute left-0 top-full z-30 mt-1.5 flex items-center gap-1 rounded-2xl border border-white/15 bg-[#1D110C] p-1.5 shadow-[0_14px_36px_rgba(0,0,0,0.65)]">
                          <button
                            type="button"
                            onClick={() => onAdjustLyricsOffset(-500)}
                            className="rounded-xl bg-white/10 px-2.5 py-1 font-mono-tech text-xs text-white hover:bg-white/20"
                          >
                            -0.5s
                          </button>
                          <button
                            type="button"
                            onClick={() => onAdjustLyricsOffset(500)}
                            className="rounded-xl bg-white/10 px-2.5 py-1 font-mono-tech text-xs text-white hover:bg-white/20"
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
                              className="rounded-xl p-1 text-white/70 hover:bg-white/15 hover:text-white"
                            >
                              <RotateCcw className="h-3.5 w-3.5" />
                            </button>
                          )}
                        </div>
                      )}
                    </div>
                  )}
                </>
              )}

              {panelMode === "queue" && queue.length > 0 && (
                <button
                  type="button"
                  onClick={onClearQueue}
                  className="flex items-center gap-1 rounded-full border border-white/10 bg-black/25 px-2.5 py-1 text-[11px] font-medium text-white/70 hover:bg-white/10 hover:text-[var(--sf-danger)]"
                >
                  <Trash2 className="h-3 w-3" />
                  <span>Clear</span>
                </button>
              )}
            </div>

            {/* Expressive Synced Lyrics / Queue / Minimal View */}
            <div
              className="no-scrollbar min-h-0 flex-1 overflow-y-auto pr-1"
              style={
                panelMode === "lyrics" && showLyrics
                  ? {
                      maskImage:
                        "linear-gradient(180deg, transparent 0%, black 12%, black 88%, transparent 100%)",
                      WebkitMaskImage:
                        "linear-gradient(180deg, transparent 0%, black 12%, black 88%, transparent 100%)",
                    }
                  : undefined
              }
            >
              {panelMode === "queue" ? (
                <div className="space-y-3 py-1">
                  <div>
                    <p className="type-meta mb-1.5 text-[10px] font-medium uppercase tracking-wider text-white/45">
                      Playing Now
                    </p>
                    <div className="flex items-center gap-2.5 rounded-2xl border border-[var(--sf-accent)]/25 bg-white/5 px-2.5 py-2">
                      <Artwork
                        url={track.artwork_url}
                        title={track.title}
                        className="h-9 w-9 rounded-xl"
                      />
                      <div className="min-w-0 flex-1">
                        <p className="type-body truncate text-xs font-semibold text-white">
                          {track.title}
                        </p>
                        <p className="type-meta truncate text-[11px] text-white/60">
                          {trackArtist(track)}
                        </p>
                      </div>
                    </div>
                  </div>

                  <div>
                    <p className="type-meta mb-1.5 text-[10px] font-medium uppercase tracking-wider text-white/45">
                      Up Next ({upcomingTracks.length})
                    </p>
                    {upcomingTracks.length === 0 ? (
                      <p className="py-6 text-xs text-white/45">
                        Queue is clear. Add tracks from search or playlists.
                      </p>
                    ) : (
                      <div className="space-y-1">
                        {upcomingTracks.map((item, idx) => (
                          <button
                            key={`${trackKey(item)}-${idx}`}
                            type="button"
                            onClick={() => onPlayQueueTrack(item)}
                            className="group flex w-full items-center gap-2.5 rounded-xl px-2 py-1.5 text-left transition-colors hover:bg-white/10"
                          >
                            <span className="w-4 text-center font-mono-tech text-[11px] tabular-nums text-white/40 group-hover:text-[var(--sf-accent)]">
                              {idx + 1}
                            </span>
                            <Artwork
                              url={item.artwork_url}
                              title={item.title}
                              className="h-8 w-8 rounded-lg"
                            />
                            <div className="min-w-0 flex-1">
                              <p className="truncate text-xs font-medium text-white/90">
                                {item.title}
                              </p>
                              <p className="truncate text-[11px] text-white/55">
                                {trackArtist(item)}
                              </p>
                            </div>
                            <span className="font-mono-tech text-[11px] tabular-nums text-white/40">
                              {formatMs(item.duration_ms)}
                            </span>
                          </button>
                        ))}
                      </div>
                    )}
                  </div>
                </div>
              ) : showLyrics ? (
                hasSyncedLines && lyrics ? (
                  <div className="flex flex-col gap-3.5 py-6">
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
                          className={`text-left transition-all duration-300 ease-out ${
                            isActive
                              ? "text-2xl font-bold leading-snug text-white sm:text-3xl"
                              : "text-base font-medium leading-snug text-white/45 hover:text-white/75 sm:text-lg"
                          }`}
                        >
                          {displayLine || "♪"}
                        </button>
                      );
                    })}
                  </div>
                ) : hasPlainText && lyrics?.plain_text ? (
                  <div className="space-y-3 py-3">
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
                          className="text-base font-medium leading-relaxed text-white/80 sm:text-lg"
                        >
                          {displayLine || "\u00A0"}
                        </p>
                      );
                    })}
                  </div>
                ) : (
                  <div className="flex h-full flex-col justify-center py-6">
                    <p className="text-sm font-medium text-white/65">
                      No lyrics available for this track
                    </p>
                    <p className="mt-1 text-xs text-white/40">
                      {hasAnyLyrics ? "" : "Sit back and enjoy the music."}
                    </p>
                  </div>
                )
              ) : (
                <div className="flex h-full flex-col justify-end pb-2">
                  {track.album && (
                    <p className="truncate text-xs font-medium uppercase tracking-[0.14em] text-white/45">
                      {track.album}
                    </p>
                  )}
                </div>
              )}
            </div>

            {/* Bottom-Left Anchored Artist & Track Title */}
            <div className="shrink-0 pt-2.5">
              {primaryArtist ? (
                <button
                  type="button"
                  onClick={() => {
                    onClose();
                    onOpenArtist(primaryArtist);
                  }}
                  className="block max-w-full truncate text-left text-xs font-medium text-white/70 transition-colors hover:text-[var(--sf-accent)] hover:underline sm:text-sm"
                >
                  {trackArtist(track)}
                </button>
              ) : (
                <p className="truncate text-xs font-medium text-white/70 sm:text-sm">
                  {trackArtist(track)}
                </p>
              )}
              <h1 className="font-display mt-0.5 truncate text-xl font-bold tracking-tight text-white sm:text-2xl">
                {track.title}
              </h1>
            </div>
          </div>

          {/* Right Vertical Control Rail */}
          <div className="flex shrink-0 flex-col items-center justify-end gap-2.5 pl-1">
            {/* Primary Vertical Stack: Favorite, Prev, Play/Pause, Next */}
            <button
              type="button"
              onClick={onToggleFavorite}
              title={isFavorite ? "Remove from Favorites" : "Favorite"}
              aria-label={isFavorite ? "Remove from Favorites" : "Favorite"}
              className={`flex h-10 w-10 items-center justify-center rounded-full border transition-colors ${
                isFavorite
                  ? "border-[var(--sf-accent)]/40 bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)]"
                  : "border-white/12 bg-white/10 text-white/85 hover:bg-white/18 hover:text-white"
              }`}
            >
              <Heart
                className={`h-4 w-4 ${isFavorite ? "fill-current" : ""}`}
              />
            </button>

            <button
              type="button"
              onClick={onPrev}
              title="Previous"
              aria-label="Previous track"
              className="flex h-10 w-10 items-center justify-center rounded-full border border-white/12 bg-white/10 text-white/90 transition-colors hover:bg-white/18 hover:text-white"
            >
              <SkipBack className="h-4 w-4" />
            </button>

            <button
              type="button"
              onClick={onTogglePlayPause}
              title={isPlaying ? "Pause" : "Play"}
              aria-label={isPlaying ? "Pause" : "Play"}
              className="flex h-12 w-12 items-center justify-center rounded-full bg-[#F6F1EB] text-[#1D110C] shadow-[0_8px_24px_rgba(0,0,0,0.45)] transition-transform duration-150 hover:scale-105 active:scale-95"
            >
              {isBuffering ? (
                <Loader2 className="h-5 w-5 animate-spin" />
              ) : isPlaying ? (
                <Pause className="h-5 w-5 fill-current" />
              ) : (
                <Play className="h-5 w-5 translate-x-[1px] fill-current" />
              )}
            </button>

            <button
              type="button"
              onClick={onNext}
              title="Next"
              aria-label="Next track"
              className="flex h-10 w-10 items-center justify-center rounded-full border border-white/12 bg-white/10 text-white/90 transition-colors hover:bg-white/18 hover:text-white"
            >
              <SkipForward className="h-4 w-4" />
            </button>

            {/* Compact Secondary Trigger Cluster */}
            <div className="mt-1 grid grid-cols-2 gap-1.5 pt-1">
              <button
                type="button"
                onClick={onToggleShuffle}
                title={shuffle ? "Shuffle On" : "Shuffle Off"}
                aria-label="Toggle shuffle"
                className={`flex h-8 w-8 items-center justify-center rounded-full border transition-colors ${
                  shuffle
                    ? "border-[var(--sf-accent)]/40 bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)]"
                    : "border-white/10 bg-black/25 text-white/60 hover:bg-white/10 hover:text-white"
                }`}
              >
                <Shuffle className="h-3.5 w-3.5" />
              </button>

              <button
                type="button"
                onClick={onCycleRepeat}
                title={`Repeat: ${repeatMode}`}
                aria-label="Cycle repeat mode"
                className={`flex h-8 w-8 items-center justify-center rounded-full border transition-colors ${
                  isRepeatActive
                    ? "border-[var(--sf-accent)]/40 bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)]"
                    : "border-white/10 bg-black/25 text-white/60 hover:bg-white/10 hover:text-white"
                }`}
              >
                {isRepeatOne ? (
                  <Repeat1 className="h-3.5 w-3.5" />
                ) : (
                  <Repeat className="h-3.5 w-3.5" />
                )}
              </button>

              <button
                type="button"
                onClick={() => onAddToPlaylist(track)}
                title="Add to Playlist"
                aria-label="Add to Playlist"
                className="flex h-8 w-8 items-center justify-center rounded-full border border-white/10 bg-black/25 text-white/60 transition-colors hover:bg-white/10 hover:text-white"
              >
                <ListPlus className="h-3.5 w-3.5" />
              </button>

              <button
                type="button"
                onClick={() =>
                  setPanelMode((prev) =>
                    prev === "queue" ? "lyrics" : "queue"
                  )
                }
                title="Queue"
                aria-label="Toggle Queue"
                className={`flex h-8 w-8 items-center justify-center rounded-full border transition-colors ${
                  panelMode === "queue"
                    ? "border-[var(--sf-accent)]/40 bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)]"
                    : "border-white/10 bg-black/25 text-white/60 hover:bg-white/10 hover:text-white"
                }`}
              >
                <ListMusic className="h-3.5 w-3.5" />
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
