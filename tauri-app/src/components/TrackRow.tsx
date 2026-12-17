import React from "react";
import { Heart, ListEnd, ListPlus, Pause, Play, Plus } from "lucide-react";
import { formatMs, trackArtist, type TrackMeta } from "../api";
import { Artwork } from "./Artwork";

export interface TrackRowProps {
  track: TrackMeta;
  index?: number;
  isPlaying?: boolean;
  isCurrent?: boolean;
  isFavorite?: boolean;
  onPlay: (t: TrackMeta) => void;
  onPlayNext?: (t: TrackMeta) => void;
  onEnqueue?: (t: TrackMeta) => void;
  onToggleFavorite?: (t: TrackMeta) => void;
  onAddToPlaylist?: (t: TrackMeta) => void;
  onArtistClick?: (name: string) => void;
  extraAction?: React.ReactNode;
}

export const TrackRow: React.FC<TrackRowProps> = ({
  track,
  index,
  isPlaying = false,
  isCurrent = false,
  isFavorite = false,
  onPlay,
  onPlayNext,
  onEnqueue,
  onToggleFavorite,
  onAddToPlaylist,
  onArtistClick,
  extraAction,
}) => {
  const artistDisplay = trackArtist(track);
  const primaryArtist = track.artists[0]?.name;

  return (
    <div
      role="button"
      tabIndex={0}
      onClick={() => onPlay(track)}
      onKeyDown={(e) => {
        if (e.key === "Enter" || e.key === " ") {
          e.preventDefault();
          onPlay(track);
        }
      }}
      className={`sf-track-list-item group relative flex items-center gap-3 rounded-xl px-2.5 sm:px-3 py-2 transition-colors duration-150 ${
        isCurrent
          ? "bg-[var(--sf-bg-surface)] border border-[var(--sf-border-subtle)]"
          : "border border-transparent hover:bg-[var(--sf-surface-card-hover)]"
      }`}
    >
      {/* Index or Play/Pause Indicator */}
      <div className="flex w-6 shrink-0 items-center justify-center">
        {isCurrent ? (
          <span className="flex h-6 w-6 items-center justify-center rounded-full bg-[var(--sf-bg-accent-soft)] text-[var(--sf-text-primary)]">
            {isPlaying ? (
              <Pause className="h-3 w-3 fill-current" />
            ) : (
              <Play className="h-3 w-3 fill-current translate-x-[0.5px]" />
            )}
          </span>
        ) : (
          <>
            <span className="type-meta text-xs text-[var(--sf-text-muted)] group-hover:hidden">
              {index !== undefined ? index + 1 : "•"}
            </span>
            <span className="hidden h-6 w-6 items-center justify-center rounded-full text-[var(--sf-text-primary)] group-hover:flex">
              <Play className="h-3.5 w-3.5 fill-current translate-x-[0.5px]" />
            </span>
          </>
        )}
      </div>

      {/* Artwork Thumbnail */}
      <Artwork
        url={track.artwork_url}
        title={track.title}
        sizeClass="w-10 h-10"
        roundedClass="rounded-lg"
      />

      {/* Title & Artist */}
      <div className="min-w-0 flex-1">
        <div className="flex items-center gap-1.5 min-w-0">
          <p
            className={`truncate text-sm font-medium ${
              isCurrent
                ? "text-[var(--sf-text-primary)] font-semibold"
                : "text-[var(--sf-text-primary)]"
            }`}
          >
            {track.title}
          </p>
          {track.explicit && (
            <span className="shrink-0 rounded px-1 py-0.5 text-[9px] font-semibold uppercase tracking-wider bg-[var(--sf-bg-surface)] text-[var(--sf-text-muted)] border border-[var(--sf-border-subtle)]">
              E
            </span>
          )}
        </div>
        <div className="mt-0.5 flex items-center gap-1.5 text-xs text-[var(--sf-text-secondary)] min-w-0">
          {onArtistClick && primaryArtist ? (
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                onArtistClick(primaryArtist);
              }}
              className="truncate text-left hover:text-[var(--sf-text-primary)] hover:underline max-w-full"
            >
              {artistDisplay}
            </button>
          ) : (
            <span className="truncate">{artistDisplay}</span>
          )}
          {track.album && (
            <>
              <span className="hidden sm:inline shrink-0 text-[var(--sf-text-muted)]">·</span>
              <span className="hidden truncate text-[var(--sf-text-muted)] sm:inline">
                {track.album}
              </span>
            </>
          )}
        </div>
      </div>

      {/* Subtle Hover-revealed Icon Actions (never crushes title) */}
      {(onPlayNext || onEnqueue || onAddToPlaylist) && (
        <div
          className="hidden shrink-0 items-center gap-0.5 sm:group-hover:flex sm:group-focus-within:flex"
          onClick={(e) => e.stopPropagation()}
        >
          {onPlayNext && (
            <button
              type="button"
              title="Play next"
              aria-label="Play next"
              onClick={() => onPlayNext(track)}
              className="flex h-7 w-7 items-center justify-center rounded-lg text-[var(--sf-text-muted)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
            >
              <ListEnd className="h-3.5 w-3.5" />
            </button>
          )}
          {onEnqueue && (
            <button
              type="button"
              title="Add to queue"
              aria-label="Add to queue"
              onClick={() => onEnqueue(track)}
              className="flex h-7 w-7 items-center justify-center rounded-lg text-[var(--sf-text-muted)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
            >
              <ListPlus className="h-3.5 w-3.5" />
            </button>
          )}
          {onAddToPlaylist && (
            <button
              type="button"
              title="Add to playlist"
              aria-label="Add to playlist"
              onClick={() => onAddToPlaylist(track)}
              className="flex h-7 w-7 items-center justify-center rounded-lg text-[var(--sf-text-muted)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
            >
              <Plus className="h-3.5 w-3.5" />
            </button>
          )}
        </div>
      )}

      {/* Favorite Toggle */}
      {onToggleFavorite && (
        <button
          type="button"
          title={isFavorite ? "Remove from favorites" : "Save to favorites"}
          aria-label={isFavorite ? "Remove from favorites" : "Save to favorites"}
          onClick={(e) => {
            e.stopPropagation();
            onToggleFavorite(track);
          }}
          className={`flex h-7 w-7 shrink-0 items-center justify-center rounded-lg transition-opacity duration-150 ${
            isFavorite
              ? "text-[var(--sf-text-primary)] opacity-100"
              : "text-[var(--sf-text-muted)] opacity-0 hover:text-[var(--sf-text-primary)] group-hover:opacity-100 group-focus-within:opacity-100"
          }`}
        >
          <Heart className={`h-3.5 w-3.5 ${isFavorite ? "fill-current" : ""}`} />
        </button>
      )}

      {extraAction && (
        <div className="shrink-0" onClick={(e) => e.stopPropagation()}>
          {extraAction}
        </div>
      )}

      {/* Duration */}
      <span className="type-meta w-10 sm:w-11 shrink-0 text-right text-xs text-[var(--sf-text-muted)]">
        {track.duration_ms ? formatMs(track.duration_ms) : "—"}
      </span>
    </div>
  );
};
