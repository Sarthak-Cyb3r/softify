import React, { useEffect, useState } from "react";
import {
  ChevronUp,
  Disc3,
  Heart,
  ListMusic,
  Loader2,
  Mic2,
  Pause,
  Play,
  SkipBack,
  SkipForward,
  Sliders,
} from "lucide-react";
import {
  api,
  trackArtist,
  type AppStateSnapshot,
  type TrackMeta,
} from "../api";
import { Artwork } from "./Artwork";

export interface MiniPlayerDockProps {
  track: TrackMeta | null;
  playbackStatus: AppStateSnapshot["playback_status"];
  positionMs: number;
  durationMs: number | null;
  isFavorite: boolean;
  queueCount: number;
  onTogglePlayPause: () => void;
  onNext: () => void;
  onPrev: () => void;
  onToggleFavorite: () => void;
  onOpenNowPlaying: () => void;
  onOpenQueue: () => void;
  onOpenLyrics: () => void;
  onOpenAudioLab: () => void;
  onOpenArtist: (name: string) => void;
}

function useSmoothPositionMs(status: string, positionMs: number): number {
  const [smooth, setSmooth] = useState(positionMs);
  useEffect(() => {
    setSmooth(positionMs);
    if (status !== "Playing") return;
    const start = performance.now();
    const id = window.setInterval(() => {
      setSmooth(positionMs + (performance.now() - start));
    }, 80);
    return () => window.clearInterval(id);
  }, [status, positionMs]);
  return smooth;
}

export function MiniPlayerDock({
  track,
  playbackStatus,
  positionMs,
  durationMs,
  isFavorite,
  queueCount,
  onTogglePlayPause,
  onNext,
  onPrev,
  onToggleFavorite,
  onOpenNowPlaying,
  onOpenQueue,
  onOpenLyrics,
  onOpenAudioLab,
  onOpenArtist,
}: MiniPlayerDockProps) {
  const smoothPos = useSmoothPositionMs(playbackStatus, positionMs);
  const totalMs = durationMs ?? track?.duration_ms ?? 0;
  const progressPct =
    totalMs > 0 ? Math.min(100, Math.max(0, (smoothPos / totalMs) * 100)) : 0;

  if (!track) {
    return (
      <div className="sf-glass-chrome pointer-events-auto flex w-full items-center justify-between border-t border-[var(--sf-border-subtle)] bg-[var(--sf-surface-playerbar)] px-4 py-2.5 text-xs text-[var(--sf-text-muted)]">
        <div className="flex items-center gap-2.5">
          <Disc3 className="h-4 w-4 text-[var(--sf-text-muted)]" />
          <span className="type-meta">Nothing playing</span>
        </div>
        <button
          type="button"
          onClick={onOpenAudioLab}
          className="flex items-center gap-1.5 rounded-lg border border-[var(--sf-border-subtle)] bg-[var(--sf-bg-surface)] px-2.5 py-1 text-xs font-medium text-[var(--sf-text-secondary)] hover:border-[var(--sf-border-strong)] hover:text-[var(--sf-text-primary)]"
        >
          <Sliders className="h-3.5 w-3.5" />
          <span>Audio Lab</span>
        </button>
      </div>
    );
  }

  const isPlaying = playbackStatus === "Playing";
  const isBuffering = playbackStatus === "Buffering";
  const primaryArtist = track.artists[0]?.name;

  const handleRibbonClick = (e: React.MouseEvent<HTMLDivElement>) => {
    e.stopPropagation();
    if (totalMs <= 0) return;
    const rect = e.currentTarget.getBoundingClientRect();
    const ratio = Math.min(1, Math.max(0, (e.clientX - rect.left) / rect.width));
    api.seek(Math.round(ratio * totalMs)).catch(() => {});
  };

  return (
    <div className="sf-glass-chrome pointer-events-auto relative w-full border-t border-[var(--sf-border-subtle)] bg-[var(--sf-surface-playerbar)]">
      {/* Interactive progress ribbon along top edge */}
      <div
        role="slider"
        aria-label="Track progress"
        aria-valuemin={0}
        aria-valuemax={totalMs}
        aria-valuenow={Math.round(smoothPos)}
        tabIndex={0}
        onClick={handleRibbonClick}
        className="group/ribbon relative h-[2px] w-full cursor-pointer bg-white/10 transition-[height] duration-150 hover:h-[4px]"
      >
        <div
          className="h-full bg-[var(--sf-accent)] transition-[width] duration-75"
          style={{ width: `${progressPct}%` }}
        />
      </div>

      <div className="flex items-center justify-between gap-3 px-3 py-2 sm:px-5 sm:py-2.5">
        {/* Left: Artwork + Track Info */}
        <div className="flex min-w-0 flex-1 items-center gap-3">
          <button
            type="button"
            onClick={onOpenNowPlaying}
            title="Expand Now Playing"
            className="group relative shrink-0 rounded-lg focus-visible:ring-2 focus-visible:ring-[var(--sf-accent)]"
          >
            <Artwork
              url={track.artwork_url}
              title={track.title}
              sizeClass="h-10 w-10 sm:h-11 sm:w-11"
              roundedClass="rounded-lg"
              className="transition-transform duration-200 group-hover:scale-[1.03]"
            />
          </button>

          <div className="min-w-0 flex-1">
            <button
              type="button"
              onClick={onOpenNowPlaying}
              className="type-body block max-w-full truncate text-left text-xs font-medium text-[var(--sf-text-primary)] hover:underline sm:text-sm"
            >
              {track.title}
            </button>
            {primaryArtist ? (
              <button
                type="button"
                onClick={() => onOpenArtist(primaryArtist)}
                className="type-meta block max-w-full truncate text-left text-[11px] text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)] hover:underline sm:text-xs"
              >
                {trackArtist(track)}
              </button>
            ) : (
              <p className="type-meta truncate text-[11px] text-[var(--sf-text-secondary)] sm:text-xs">
                {trackArtist(track)}
              </p>
            )}
          </div>
        </div>

        {/* Center: Transport controls */}
        <div className="flex shrink-0 items-center gap-1 sm:gap-2">
          <button
            type="button"
            onClick={onPrev}
            title="Previous"
            aria-label="Previous track"
            className="hidden rounded-full p-2 text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)] sm:inline-flex"
          >
            <SkipBack className="h-4 w-4" />
          </button>

          <button
            type="button"
            onClick={onTogglePlayPause}
            title={isPlaying ? "Pause" : "Play"}
            aria-label={isPlaying ? "Pause" : "Play"}
            className="flex h-9 w-9 items-center justify-center rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] shadow-sm hover:bg-[var(--sf-accent-hover)]"
          >
            {isBuffering ? (
              <Loader2 className="h-4 w-4 animate-spin" />
            ) : isPlaying ? (
              <Pause className="h-4 w-4 fill-current" />
            ) : (
              <Play className="h-4 w-4 translate-x-[0.5px] fill-current" />
            )}
          </button>

          <button
            type="button"
            onClick={onNext}
            title="Next"
            aria-label="Next track"
            className="rounded-full p-2 text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
          >
            <SkipForward className="h-4 w-4" />
          </button>
        </div>

        {/* Right: Utility actions */}
        <div className="flex shrink-0 items-center justify-end gap-1 sm:flex-1 sm:gap-1.5">
          <button
            type="button"
            onClick={onToggleFavorite}
            title={isFavorite ? "Remove from Favorites" : "Add to Favorites"}
            aria-label={isFavorite ? "Remove from Favorites" : "Add to Favorites"}
            className="hidden rounded-full p-2 hover:bg-[var(--sf-bg-surface-hover)] sm:inline-flex"
          >
            <Heart
              className={`h-4 w-4 ${
                isFavorite
                  ? "fill-[var(--sf-accent)] text-[var(--sf-accent)]"
                  : "text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)]"
              }`}
            />
          </button>

          <button
            type="button"
            onClick={onOpenLyrics}
            title="Lyrics"
            aria-label="Open Lyrics"
            className="hidden rounded-full p-2 text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)] sm:inline-flex"
          >
            <Mic2 className="h-4 w-4" />
          </button>

          <button
            type="button"
            onClick={onOpenAudioLab}
            title="Audio Lab"
            aria-label="Open Audio Lab"
            className="rounded-full p-2 text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
          >
            <Sliders className="h-4 w-4" />
          </button>

          <button
            type="button"
            onClick={onOpenQueue}
            title="Queue"
            aria-label="Open Queue"
            className="flex items-center gap-1.5 rounded-lg border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-pill)] px-2.5 py-1 text-xs text-[var(--sf-text-secondary)] hover:border-[var(--sf-border-strong)] hover:text-[var(--sf-text-primary)]"
          >
            <ListMusic className="h-3.5 w-3.5" />
            <span className="type-meta font-mono-tech tabular-nums">
              {queueCount}
            </span>
          </button>

          <button
            type="button"
            onClick={onOpenNowPlaying}
            title="Expand Now Playing"
            aria-label="Expand Now Playing"
            className="rounded-full p-2 text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
          >
            <ChevronUp className="h-4 w-4" />
          </button>
        </div>
      </div>
    </div>
  );
}
