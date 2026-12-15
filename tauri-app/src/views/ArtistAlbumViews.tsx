import React from "react";
import {
  ArrowLeft,
  Disc3,
  Loader2,
  Play,
  Shuffle,
} from "lucide-react";
import {
  formatMs,
  trackKey,
  type ArtistAlbumDto,
  type ArtistProfileDto,
  type TrackMeta,
} from "../api";
import { Artwork } from "../components/Artwork";
import { TrackRow } from "../components/TrackRow";

export interface ArtistViewProps {
  artistName: string;
  profile: ArtistProfileDto | null;
  loading: boolean;
  currentTrack: TrackMeta | null;
  favoriteKeys: Set<string>;
  onBack: () => void;
  onPlayTrack: (t: TrackMeta) => void;
  onPlayNext: (t: TrackMeta) => void;
  onEnqueue: (t: TrackMeta) => void;
  onToggleFavorite: (t: TrackMeta) => void;
  onAddToPlaylist: (t: TrackMeta) => void;
  onOpenAlbum: (album: ArtistAlbumDto) => void;
}

export const ArtistView: React.FC<ArtistViewProps> = ({
  artistName,
  profile,
  loading,
  currentTrack,
  favoriteKeys,
  onBack,
  onPlayTrack,
  onPlayNext,
  onEnqueue,
  onToggleFavorite,
  onAddToPlaylist,
  onOpenAlbum,
}) => {
  const displayTitle = profile?.name || artistName;
  const topTracks = profile?.top_tracks ?? [];
  const albums = profile?.albums ?? [];

  const handlePlayTopTracks = () => {
    if (topTracks.length === 0) return;
    onPlayTrack(topTracks[0]);
    for (let i = 1; i < topTracks.length; i += 1) {
      onEnqueue(topTracks[i]);
    }
  };

  return (
    <div className="sf-view-enter mx-auto max-w-6xl space-y-7 px-4 sm:px-6 py-6 sm:py-7 pb-16">
      {/* Back Pill */}
      <div>
        <button
          type="button"
          onClick={onBack}
          className="inline-flex items-center gap-2 rounded-full border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-pill)] px-4 py-1.5 text-xs font-medium text-[var(--sf-text-secondary)] hover:border-[var(--sf-border-strong)] hover:text-[var(--sf-text-primary)]"
        >
          <ArrowLeft className="h-3.5 w-3.5" />
          <span>Back</span>
        </button>
      </div>

      {/* Warm Editorial Artist Banner */}
      <section
        className="relative overflow-hidden rounded-[28px] border border-[var(--sf-border-subtle)] p-5 sm:p-9"
        style={{ background: "var(--sf-grad-artist)" }}
      >
        <div className="flex flex-col gap-5 sm:gap-6 sm:flex-row sm:items-center">
          <Artwork
            url={profile?.artwork_url}
            title={displayTitle}
            sizeClass="w-28 h-28 sm:w-40 sm:h-40"
            roundedClass="rounded-full"
            showVinylAccent
            className="shadow-2xl"
          />

          <div className="min-w-0 flex-1 space-y-3">
            <p className="type-meta text-[11px] uppercase tracking-[0.18em] text-[var(--sf-accent)]">
              Artist
            </p>
            <h1 className="type-editorial truncate text-3xl font-semibold text-[var(--sf-text-primary)] sm:text-5xl">
              {displayTitle}
            </h1>

            <div className="flex flex-wrap items-center gap-3 pt-1">
              {topTracks.length > 0 && (
                <button
                  type="button"
                  onClick={handlePlayTopTracks}
                  className="inline-flex items-center gap-2 rounded-full bg-[var(--sf-accent)] px-5 py-2.5 text-sm font-semibold text-[var(--sf-accent-contrast)] hover:bg-[var(--sf-accent-hover)]"
                >
                  <Play className="h-4 w-4 fill-current" />
                  <span>Play Top Tracks</span>
                </button>
              )}

              {!loading && profile && (
                <span className="type-meta text-xs text-[var(--sf-text-muted)]">
                  {topTracks.length} {topTracks.length === 1 ? "track" : "tracks"} · {albums.length}{" "}
                  {albums.length === 1 ? "release" : "releases"}
                </span>
              )}
            </div>
          </div>
        </div>
      </section>

      {loading ? (
        <div className="flex items-center justify-center gap-3 rounded-[24px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] py-16">
          <Loader2 className="h-5 w-5 animate-spin text-[var(--sf-accent)]" />
          <span className="type-body text-sm text-[var(--sf-text-secondary)]">
            Gathering artist catalog…
          </span>
        </div>
      ) : !profile ? (
        <div className="rounded-[24px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] px-6 py-12 text-center">
          <p className="type-editorial text-xl text-[var(--sf-text-primary)]">
            Artist details unavailable
          </p>
          <p className="type-body mt-1.5 text-sm text-[var(--sf-text-muted)]">
            We couldn’t load a profile for {artistName} right now.
          </p>
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
          {/* Left: Top Tracks */}
          <section className="space-y-3 lg:col-span-7">
            <h2 className="type-heading px-1 text-base font-semibold text-[var(--sf-text-primary)]">
              Top Tracks
            </h2>

            <div className="rounded-[24px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] p-2">
              {topTracks.length === 0 ? (
                <p className="px-4 py-10 text-center text-sm text-[var(--sf-text-muted)]">
                  No top tracks listed.
                </p>
              ) : (
                <div className="space-y-0.5">
                  {topTracks.map((track, idx) => {
                    const key = trackKey(track);
                    const isCurrent = Boolean(currentTrack && trackKey(currentTrack) === key);
                    return (
                      <TrackRow
                        key={`${key}-${idx}`}
                        track={track}
                        index={idx}
                        isCurrent={isCurrent}
                        isFavorite={favoriteKeys.has(key)}
                        onPlay={onPlayTrack}
                        onPlayNext={onPlayNext}
                        onEnqueue={onEnqueue}
                        onToggleFavorite={onToggleFavorite}
                        onAddToPlaylist={onAddToPlaylist}
                      />
                    );
                  })}
                </div>
              )}
            </div>
          </section>

          {/* Right: Albums & Releases */}
          <section className="space-y-3 lg:col-span-5">
            <h2 className="type-heading px-1 text-base font-semibold text-[var(--sf-text-primary)]">
              Albums &amp; Releases
            </h2>

            {albums.length === 0 ? (
              <div className="rounded-[24px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] px-5 py-10 text-center">
                <p className="text-sm text-[var(--sf-text-muted)]">No releases found.</p>
              </div>
            ) : (
              <div className="grid grid-cols-2 gap-3">
                {albums.map((album) => (
                  <button
                    key={album.title}
                    type="button"
                    onClick={() => onOpenAlbum(album)}
                    className="group flex flex-col items-start gap-2.5 rounded-[22px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] p-3 text-left hover:border-[var(--sf-border-strong)] hover:bg-[var(--sf-surface-card-hover)]"
                  >
                    <Artwork
                      url={album.artwork_url}
                      title={album.title}
                      sizeClass="w-full aspect-square"
                      roundedClass="rounded-[15px]"
                      showVinylAccent
                    />
                    <div className="w-full min-w-0">
                      <p className="truncate text-sm font-medium text-[var(--sf-text-primary)] group-hover:text-[var(--sf-accent)]">
                        {album.title}
                      </p>
                      <p className="type-meta text-[11px] text-[var(--sf-text-muted)]">
                        {album.track_count} {album.track_count === 1 ? "track" : "tracks"}
                      </p>
                    </div>
                  </button>
                ))}
              </div>
            )}
          </section>
        </div>
      )}
    </div>
  );
};

export interface AlbumViewProps {
  albumTitle: string;
  artistName: string;
  artworkUrl?: string | null;
  tracks: TrackMeta[];
  currentTrack: TrackMeta | null;
  favoriteKeys: Set<string>;
  onBack: () => void;
  onPlayTrack: (t: TrackMeta) => void;
  onPlayNext: (t: TrackMeta) => void;
  onEnqueue: (t: TrackMeta) => void;
  onToggleFavorite: (t: TrackMeta) => void;
  onAddToPlaylist: (t: TrackMeta) => void;
}

export const AlbumView: React.FC<AlbumViewProps> = ({
  albumTitle,
  artistName,
  artworkUrl,
  tracks,
  currentTrack,
  favoriteKeys,
  onBack,
  onPlayTrack,
  onPlayNext,
  onEnqueue,
  onToggleFavorite,
  onAddToPlaylist,
}) => {
  const totalDurationMs = tracks.reduce((acc, t) => acc + (t.duration_ms ?? 0), 0);

  const handlePlayAlbum = () => {
    if (tracks.length === 0) return;
    onPlayTrack(tracks[0]);
    for (let i = 1; i < tracks.length; i += 1) {
      onEnqueue(tracks[i]);
    }
  };

  const handleShuffleAlbum = () => {
    if (tracks.length === 0) return;
    const shuffled = [...tracks];
    for (let i = shuffled.length - 1; i > 0; i -= 1) {
      const j = Math.floor(Math.random() * (i + 1));
      [shuffled[i], shuffled[j]] = [shuffled[j], shuffled[i]];
    }
    onPlayTrack(shuffled[0]);
    for (let i = 1; i < shuffled.length; i += 1) {
      onEnqueue(shuffled[i]);
    }
  };

  return (
    <div className="sf-view-enter mx-auto max-w-5xl space-y-7 px-4 sm:px-6 py-6 sm:py-7 pb-16">
      {/* Back Pill */}
      <div>
        <button
          type="button"
          onClick={onBack}
          className="inline-flex items-center gap-2 rounded-full border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-pill)] px-4 py-1.5 text-xs font-medium text-[var(--sf-text-secondary)] hover:border-[var(--sf-border-strong)] hover:text-[var(--sf-text-primary)]"
        >
          <ArrowLeft className="h-3.5 w-3.5" />
          <span>Back</span>
        </button>
      </div>

      {/* Album Hero Header */}
      <section
        className="rounded-[28px] border border-[var(--sf-border-subtle)] p-5 sm:p-8"
        style={{ background: "var(--sf-grad-hero)" }}
      >
        <div className="flex flex-col gap-5 sm:gap-6 sm:flex-row sm:items-end">
          <Artwork
            url={artworkUrl}
            title={albumTitle}
            sizeClass="w-36 h-36 sm:w-48 sm:h-48"
            roundedClass="rounded-[22px]"
            showVinylAccent
            className="shadow-2xl"
          />

          <div className="min-w-0 flex-1 space-y-3">
            <div className="inline-flex items-center gap-1.5 rounded-full bg-[var(--sf-bg-accent-soft)] px-3 py-1 text-[11px] font-medium text-[var(--sf-accent)]">
              <Disc3 className="h-3.5 w-3.5" />
              <span>Album</span>
            </div>

            <h1 className="type-editorial text-2xl sm:text-4xl font-semibold text-[var(--sf-text-primary)] break-words">
              {albumTitle}
            </h1>

            <div className="flex flex-wrap items-center gap-2 text-sm text-[var(--sf-text-secondary)]">
              <span className="font-medium text-[var(--sf-text-primary)]">{artistName}</span>
              <span className="text-[var(--sf-text-muted)]">·</span>
              <span className="type-meta text-xs text-[var(--sf-text-muted)]">
                {tracks.length} {tracks.length === 1 ? "track" : "tracks"}
              </span>
              {totalDurationMs > 0 && (
                <>
                  <span className="text-[var(--sf-text-muted)]">·</span>
                  <span className="type-meta text-xs text-[var(--sf-text-muted)]">
                    {formatMs(totalDurationMs)}
                  </span>
                </>
              )}
            </div>

            <div className="flex flex-wrap items-center gap-3 pt-1">
              <button
                type="button"
                disabled={tracks.length === 0}
                onClick={handlePlayAlbum}
                className="inline-flex items-center gap-2 rounded-full bg-[var(--sf-accent)] px-5 py-2.5 text-sm font-semibold text-[var(--sf-accent-contrast)] hover:bg-[var(--sf-accent-hover)] disabled:opacity-50"
              >
                <Play className="h-4 w-4 fill-current" />
                <span>Play Album</span>
              </button>

              <button
                type="button"
                disabled={tracks.length === 0}
                onClick={handleShuffleAlbum}
                className="inline-flex items-center gap-2 rounded-full border border-[var(--sf-border-strong)] bg-[var(--sf-surface-pill)] px-4 py-2.5 text-sm font-medium text-[var(--sf-text-primary)] hover:bg-[var(--sf-bg-surface-hover)] disabled:opacity-50"
              >
                <Shuffle className="h-4 w-4 text-[var(--sf-text-secondary)]" />
                <span>Shuffle</span>
              </button>
            </div>
          </div>
        </div>
      </section>

      {/* Numbered Tracklist */}
      <section className="rounded-[24px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] p-2">
        {tracks.length === 0 ? (
          <div className="px-4 py-12 text-center">
            <p className="type-body text-sm text-[var(--sf-text-muted)]">
              No tracks available for this release.
            </p>
          </div>
        ) : (
          <div className="space-y-0.5">
            {tracks.map((track, idx) => {
              const key = trackKey(track);
              const isCurrent = Boolean(currentTrack && trackKey(currentTrack) === key);
              return (
                <TrackRow
                  key={`${key}-${idx}`}
                  track={track}
                  index={idx}
                  isCurrent={isCurrent}
                  isFavorite={favoriteKeys.has(key)}
                  onPlay={onPlayTrack}
                  onPlayNext={onPlayNext}
                  onEnqueue={onEnqueue}
                  onToggleFavorite={onToggleFavorite}
                  onAddToPlaylist={onAddToPlaylist}
                />
              );
            })}
          </div>
        )}
      </section>
    </div>
  );
};
