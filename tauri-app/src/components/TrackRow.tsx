import React from "react";
import { Heart, ListEnd, ListPlus, Trash2 } from "lucide-react";
import { api, formatMs, trackArtist, type TrackMeta } from "../api";
import { Artwork } from "./Artwork";

export function TrackRow({
  track,
  isFavorite,
  onRemove,
}: {
  track: TrackMeta;
  isFavorite: boolean;
  onRemove?: () => void;
}) {
  const primaryArtist = track.artists[0]?.name;
  return (
    <div
      onClick={() =>
        api.playTrack(track).catch((err) =>
          window.dispatchEvent(
            new CustomEvent("softify:toast", { detail: `Playback failed: ${String(err)}` }),
          ),
        )
      }
      className="group flex items-center gap-3.5 px-3 py-2.5 rounded-2xl hover:bg-[var(--sf-surface-card-hover)] transition-colors cursor-pointer border-b border-[var(--sf-border-subtle)]/60 last:border-b-0"
    >
      <Artwork url={track.artwork_url} title={track.title} className="w-11 h-11 rounded-xl" />
      <div className="min-w-0 flex-1">
        <p className="text-sm font-medium text-[var(--sf-text-primary)] truncate">
          {track.title}
        </p>
        {primaryArtist ? (
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              window.dispatchEvent(
                new CustomEvent("softify:openArtist", { detail: primaryArtist }),
              );
            }}
            className="text-xs text-[var(--sf-text-secondary)] hover:text-[var(--sf-accent)] hover:underline truncate text-left max-w-full block"
          >
            {trackArtist(track)}
          </button>
        ) : (
          <p className="text-xs text-[var(--sf-text-secondary)] truncate">
            {trackArtist(track)}
          </p>
        )}
      </div>

      <span className="hidden md:inline-block w-11 text-right text-xs font-mono-tech text-[var(--sf-text-muted)] tabular-nums">
        {formatMs(track.duration_ms)}
      </span>

      <div className="flex items-center gap-1" onClick={(e) => e.stopPropagation()}>
        <button
          type="button"
          title="Play Next"
          onClick={() => {
            api.playNext(track);
            window.dispatchEvent(
              new CustomEvent("softify:toast", { detail: `Playing next: ${track.title}` }),
            );
          }}
          className="p-2 rounded-full text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)] hover:bg-[var(--sf-bg-surface-hover)] transition-colors"
        >
          <ListPlus className="w-4 h-4" />
        </button>
        <button
          type="button"
          title="Add to Queue"
          onClick={() => {
            api.enqueue(track);
            window.dispatchEvent(
              new CustomEvent("softify:toast", { detail: `Added to queue: ${track.title}` }),
            );
          }}
          className="p-2 rounded-full text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)] hover:bg-[var(--sf-bg-surface-hover)] transition-colors"
        >
          <ListEnd className="w-4 h-4" />
        </button>
        <button
          type="button"
          title="Favorite"
          onClick={() => api.toggleFavorite(track)}
          className="p-2 rounded-full hover:bg-[var(--sf-bg-surface-hover)] transition-colors"
        >
          <Heart
            className={`w-4 h-4 ${
              isFavorite
                ? "fill-[var(--sf-accent)] text-[var(--sf-accent)]"
                : "text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)]"
            }`}
          />
        </button>
        {onRemove && (
          <button
            type="button"
            title="Remove from playlist"
            onClick={onRemove}
            className="p-2 rounded-full text-[var(--sf-text-secondary)] hover:text-[var(--sf-danger)] hover:bg-[var(--sf-bg-surface-hover)] transition-colors"
          >
            <Trash2 className="w-4 h-4" />
          </button>
        )}
      </div>
    </div>
  );
}
