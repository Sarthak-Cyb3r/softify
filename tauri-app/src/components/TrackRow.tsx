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
      className="group flex items-center gap-3 px-3 py-2.5 rounded-xl hover:bg-[#1B202E]/70 transition-colors cursor-pointer border-b border-[#1D2230]/60 last:border-b-0"
    >
      <Artwork url={track.artwork_url} title={track.title} className="w-11 h-11 rounded-lg" />
      <div className="min-w-0 flex-1">
        <p className="text-sm font-medium text-[#F4F6FA] truncate">{track.title}</p>
        {primaryArtist ? (
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              window.dispatchEvent(
                new CustomEvent("softify:openArtist", { detail: primaryArtist }),
              );
            }}
            className="text-xs text-[#9BA3B4] hover:text-[#F4F6FA] hover:underline truncate text-left max-w-full block"
          >
            {trackArtist(track)}
          </button>
        ) : (
          <p className="text-xs text-[#9BA3B4] truncate">{trackArtist(track)}</p>
        )}
      </div>
      <span className="hidden sm:inline-flex items-center gap-1.5 px-2 py-0.5 rounded-md text-[10px] font-medium tracking-wide bg-white/[0.03] text-[#9BA3B4]/85 border border-white/[0.06]">
        <span
          className={`w-1.5 h-1.5 rounded-full ${
            track.provider === "jiosaavn" ? "bg-emerald-400/80" : "bg-rose-400/80"
          }`}
        />
        {track.provider === "jiosaavn" ? "JioSaavn" : track.provider === "ytmusic" ? "YT Music" : track.provider}
      </span>
      <span className="hidden md:inline-block w-11 text-right text-xs font-mono-tech text-[#6E7687] tabular-nums">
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
          className="p-2 rounded-full text-[#9BA3B4] hover:text-[#F4F6FA] hover:bg-[#262C3D]/60 transition-colors"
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
          className="p-2 rounded-full text-[#9BA3B4] hover:text-[#F4F6FA] hover:bg-[#262C3D]/60 transition-colors"
        >
          <ListEnd className="w-4 h-4" />
        </button>
        <button
          type="button"
          title="Favorite"
          onClick={() => api.toggleFavorite(track)}
          className="p-2 rounded-full hover:bg-[#262C3D]/60 transition-colors"
        >
          <Heart
            className={`w-4 h-4 ${
              isFavorite ? "fill-[#F4F6FA] text-[#F4F6FA]" : "text-[#9BA3B4] hover:text-[#F4F6FA]"
            }`}
          />
        </button>
        {onRemove && (
          <button
            type="button"
            title="Remove from playlist"
            onClick={onRemove}
            className="p-2 rounded-full text-[#9BA3B4] hover:text-[#FF5449] hover:bg-[#262C3D]/60 transition-colors"
          >
            <Trash2 className="w-4 h-4" />
          </button>
        )}
      </div>
    </div>
  );
}
