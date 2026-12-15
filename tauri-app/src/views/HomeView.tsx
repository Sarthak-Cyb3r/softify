import React from "react";
import {
  ArrowRight,
  Disc3,
  Heart,
  ListMusic,
  Play,
  Radio,
  Search,
  Sparkles,
} from "lucide-react";
import {
  trackArtist,
  trackKey,
  type AppStateSnapshot,
  type PlaylistSummaryDto,
  type TrackMeta,
} from "../api";
import { Artwork } from "../components/Artwork";
import { TrackRow } from "../components/TrackRow";

export interface HomeViewProps {
  displayName: string;
  currentTrack: TrackMeta | null;
  playbackStatus: AppStateSnapshot["playback_status"];
  activeProvider: string | null;
  formatReport: AppStateSnapshot["format_report"];
  history: TrackMeta[];
  favorites: TrackMeta[];
  playlists: PlaylistSummaryDto[];
  favoriteKeys: Set<string>;
  onPlayTrack: (t: TrackMeta) => void;
  onPlayNext: (t: TrackMeta) => void;
  onEnqueue: (t: TrackMeta) => void;
  onToggleFavorite: (t: TrackMeta) => void;
  onAddToPlaylist: (t: TrackMeta) => void;
  onOpenArtist: (name: string) => void;
  onOpenNowPlaying: () => void;
  onNavigate: (tab: "search" | "library") => void;
  onOpenPlaylist: (id: string) => void;
}

function getTimeGreeting(): { greeting: string; subtitle: string } {
  const hour = new Date().getHours();
  if (hour >= 5 && hour < 12) {
    return {
      greeting: "Good morning",
      subtitle: "Ease into the day with warm, unhurried sound.",
    };
  }
  if (hour >= 12 && hour < 17) {
    return {
      greeting: "Good afternoon",
      subtitle: "A quiet corner for focus and favorite records.",
    };
  }
  if (hour >= 17 && hour < 22) {
    return {
      greeting: "Good evening",
      subtitle: "Settle in. Your listening room is warmed up.",
    };
  }
  return {
    greeting: "Late night",
    subtitle: "Low lights, soft edges, and uninterrupted listening.",
  };
}

function formatQualityBadge(report: AppStateSnapshot["format_report"]): string | null {
  if (!report) return null;
  const parts: string[] = [];
  if (report.source_bitrate_kbps && report.source_bitrate_kbps > 0) {
    parts.push(`${report.source_bitrate_kbps} kbps`);
  }
  if (report.output_sample_rate_hz > 0) {
    const khz = report.output_sample_rate_hz / 1000;
    const khzLabel = Number.isInteger(khz) ? `${khz} kHz` : `${khz.toFixed(1)} kHz`;
    parts.push(khzLabel);
  }
  return parts.length > 0 ? parts.join(" · ") : null;
}

export const HomeView: React.FC<HomeViewProps> = ({
  displayName,
  currentTrack,
  playbackStatus,
  formatReport,
  history,
  favorites,
  playlists,
  favoriteKeys,
  onPlayTrack,
  onPlayNext,
  onEnqueue,
  onToggleFavorite,
  onAddToPlaylist,
  onOpenArtist,
  onOpenNowPlaying,
  onNavigate,
  onOpenPlaylist,
}) => {
  const { greeting, subtitle } = getTimeGreeting();
  const heroTrack = currentTrack ?? history[0] ?? null;
  const isHeroPlaying =
    Boolean(currentTrack) &&
    Boolean(heroTrack) &&
    trackKey(currentTrack as TrackMeta) === trackKey(heroTrack as TrackMeta) &&
    playbackStatus === "Playing";
  const isHeroCurrent =
    Boolean(currentTrack) &&
    Boolean(heroTrack) &&
    trackKey(currentTrack as TrackMeta) === trackKey(heroTrack as TrackMeta);

  const qualityBadge = isHeroCurrent ? formatQualityBadge(formatReport) : null;
  const hasAnyContent =
    Boolean(heroTrack) ||
    history.length > 0 ||
    favorites.length > 0 ||
    playlists.length > 0;

  // Quick Picks shelf: prioritize Saved Favorites, topped up with unique recent tracks
  const quickPicks: TrackMeta[] = (() => {
    const seen = new Set<string>();
    const list: TrackMeta[] = [];
    for (const track of [...favorites, ...history]) {
      const key = trackKey(track);
      if (seen.has(key)) continue;
      seen.add(key);
      list.push(track);
      if (list.length >= 10) break;
    }
    return list;
  })();

  const recentTracks = history.slice(0, 6);
  const featuredPlaylists = playlists.slice(0, 4);

  return (
    <div className="sf-view-enter mx-auto max-w-6xl space-y-8 px-4 sm:px-6 py-6 sm:py-7 pb-16">
      {/* Editorial Greeting Header */}
      <header className="flex flex-wrap items-end justify-between gap-4">
        <div className="min-w-0 space-y-1.5">
          <p className="type-meta text-[11px] uppercase tracking-[0.18em] text-[var(--sf-accent)]">
            Listening Room
          </p>
          <h1 className="type-editorial text-3xl font-semibold text-[var(--sf-text-primary)] sm:text-4xl truncate">
            {greeting}, {displayName || "Listener"}
          </h1>
          <p className="type-body text-sm text-[var(--sf-text-secondary)]">
            {subtitle}
          </p>
        </div>

        <button
          type="button"
          onClick={() => onNavigate("search")}
          className="inline-flex items-center gap-2 rounded-full border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-pill)] px-4 py-2 text-xs font-medium text-[var(--sf-text-secondary)] hover:border-[var(--sf-border-strong)] hover:text-[var(--sf-text-primary)]"
        >
          <Search className="h-3.5 w-3.5 text-[var(--sf-accent)]" />
          <span>Find a record</span>
        </button>
      </header>

      {!hasAnyContent ? (
        /* Brand New Empty State */
        <section
          className="relative overflow-hidden rounded-[28px] border border-[var(--sf-border-subtle)] p-7 sm:p-12"
          style={{ background: "var(--sf-grad-hero)" }}
        >
          <div className="max-w-lg space-y-5">
            <div className="inline-flex items-center gap-2 rounded-full border border-[var(--sf-border-subtle)] bg-[var(--sf-bg-surface)] px-3.5 py-1.5 text-xs text-[var(--sf-accent)]">
              <Sparkles className="h-3.5 w-3.5" />
              <span>Warm, distraction-free audio</span>
            </div>

            <h2 className="type-editorial text-3xl font-semibold text-[var(--sf-text-primary)] sm:text-4xl">
              Your listening room is ready.
            </h2>

            <p className="type-body text-sm leading-relaxed text-[var(--sf-text-secondary)]">
              Search for an artist, spin an album, or build a late-night playlist. Everything you play settles here for quick return.
            </p>

            <div className="flex flex-wrap items-center gap-3 pt-2">
              <button
                type="button"
                onClick={() => onNavigate("search")}
                className="inline-flex items-center gap-2 rounded-full bg-[var(--sf-accent)] px-5 py-2.5 text-sm font-semibold text-[var(--sf-accent-contrast)] hover:bg-[var(--sf-accent-hover)]"
              >
                <Search className="h-4 w-4" />
                <span>Explore music</span>
              </button>
              <button
                type="button"
                onClick={() => onNavigate("library")}
                className="inline-flex items-center gap-2 rounded-full border border-[var(--sf-border-strong)] bg-[var(--sf-surface-pill)] px-5 py-2.5 text-sm font-medium text-[var(--sf-text-primary)] hover:bg-[var(--sf-bg-surface-hover)]"
              >
                <ListMusic className="h-4 w-4 text-[var(--sf-text-secondary)]" />
                <span>Open library</span>
              </button>
            </div>
          </div>
        </section>
      ) : (
        <>
          {/* Continue Listening Asymmetric Hero Card */}
          {heroTrack && (
            <section
              className="relative overflow-hidden rounded-[28px] border border-[var(--sf-border-subtle)] p-5 sm:p-8"
              style={{ background: "var(--sf-grad-hero)" }}
            >
              <div className="flex flex-col gap-5 md:flex-row md:items-center md:justify-between">
                <div className="flex min-w-0 flex-1 items-center gap-4 sm:gap-7">
                  <Artwork
                    url={heroTrack.artwork_url}
                    title={heroTrack.title}
                    sizeClass="w-20 h-20 sm:w-32 sm:h-32"
                    roundedClass="rounded-[20px] sm:rounded-[22px]"
                    showVinylAccent
                    className="shadow-xl"
                  />

                  <div className="min-w-0 flex-1 space-y-1.5 sm:space-y-2">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="inline-flex items-center gap-1.5 rounded-full bg-[var(--sf-bg-accent-soft)] px-3 py-1 text-[11px] font-medium text-[var(--sf-accent)]">
                        <Radio className="h-3 w-3" />
                        <span>
                          {isHeroCurrent
                            ? isHeroPlaying
                              ? "Now Playing"
                              : "Paused on Stage"
                            : "Continue Listening"}
                        </span>
                      </span>

                      {qualityBadge && (
                        <span className="type-meta inline-flex items-center rounded-full border border-[var(--sf-border-subtle)] bg-[var(--sf-bg-elevated)] px-2.5 py-1 text-[11px] text-[var(--sf-success)]">
                          {qualityBadge}
                        </span>
                      )}
                    </div>

                    <h2 className="type-editorial truncate text-xl font-semibold text-[var(--sf-text-primary)] sm:text-3xl">
                      {heroTrack.title}
                    </h2>

                    <div className="flex flex-wrap items-center gap-x-2 gap-y-0.5 text-sm text-[var(--sf-text-secondary)] min-w-0">
                      {heroTrack.artists[0]?.name ? (
                        <button
                          type="button"
                          onClick={() => onOpenArtist(heroTrack.artists[0].name)}
                          className="truncate font-medium text-[var(--sf-text-secondary)] hover:text-[var(--sf-accent)] hover:underline max-w-full"
                        >
                          {trackArtist(heroTrack)}
                        </button>
                      ) : (
                        <span className="truncate">{trackArtist(heroTrack)}</span>
                      )}
                      {heroTrack.album && (
                        <>
                          <span className="text-[var(--sf-text-muted)]">·</span>
                          <span className="truncate text-[var(--sf-text-muted)] max-w-full">
                            {heroTrack.album}
                          </span>
                        </>
                      )}
                    </div>
                  </div>
                </div>

                <div className="flex shrink-0 flex-wrap items-center gap-3">
                  {isHeroCurrent ? (
                    <button
                      type="button"
                      onClick={onOpenNowPlaying}
                      className="inline-flex items-center gap-2 rounded-full bg-[var(--sf-accent)] px-5 py-2.5 text-sm font-semibold text-[var(--sf-accent-contrast)] hover:bg-[var(--sf-accent-hover)]"
                    >
                      <Disc3 className={`h-4 w-4 ${isHeroPlaying ? "animate-vinyl" : ""}`} />
                      <span>Open Stage</span>
                    </button>
                  ) : (
                    <button
                      type="button"
                      onClick={() => onPlayTrack(heroTrack)}
                      className="inline-flex items-center gap-2 rounded-full bg-[var(--sf-accent)] px-5 py-2.5 text-sm font-semibold text-[var(--sf-accent-contrast)] hover:bg-[var(--sf-accent-hover)]"
                    >
                      <Play className="h-4 w-4 fill-current" />
                      <span>Resume</span>
                    </button>
                  )}
                </div>
              </div>
            </section>
          )}

          {/* Horizontal Quick Picks / Saved Favorites Shelf */}
          {quickPicks.length > 0 && (
            <section className="space-y-3">
              <div className="flex items-center justify-between px-1">
                <div className="flex items-center gap-2">
                  <Heart className="h-4 w-4 text-[var(--sf-accent)]" />
                  <h3 className="type-heading text-base font-semibold text-[var(--sf-text-primary)]">
                    {favorites.length > 0 ? "Quick Picks & Favorites" : "Quick Picks"}
                  </h3>
                </div>
                <button
                  type="button"
                  onClick={() => onNavigate("library")}
                  className="inline-flex items-center gap-1 text-xs font-medium text-[var(--sf-text-muted)] hover:text-[var(--sf-accent)]"
                >
                  <span>{favorites.length > 0 ? `${favorites.length} saved` : "Library"}</span>
                  <ArrowRight className="h-3.5 w-3.5" />
                </button>
              </div>

              <div className="flex gap-3.5 overflow-x-auto scroll-smooth snap-x snap-mandatory pb-2 -mx-1 px-1">
                {quickPicks.map((track) => {
                  const key = trackKey(track);
                  const isCurrent = Boolean(currentTrack && trackKey(currentTrack) === key);
                  return (
                    <button
                      key={key}
                      type="button"
                      onClick={() => onPlayTrack(track)}
                      className={`group snap-start shrink-0 w-36 sm:w-44 flex flex-col items-start gap-2.5 rounded-[22px] border p-3 text-left transition-all ${
                        isCurrent
                          ? "border-[var(--sf-accent)]/60 bg-[var(--sf-bg-accent-soft)]"
                          : "border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] hover:border-[var(--sf-border-strong)] hover:bg-[var(--sf-surface-card-hover)]"
                      }`}
                    >
                      <div className="relative w-full">
                        <Artwork
                          url={track.artwork_url}
                          title={track.title}
                          sizeClass="w-full aspect-square"
                          roundedClass="rounded-[15px]"
                          showVinylAccent
                        />
                        <span className="absolute bottom-2 right-2 flex h-8 w-8 items-center justify-center rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] opacity-0 shadow-md transition-opacity duration-150 group-hover:opacity-100">
                          <Play className="h-3.5 w-3.5 fill-current translate-x-[0.5px]" />
                        </span>
                      </div>
                      <div className="w-full min-w-0">
                        <p className="truncate text-sm font-medium text-[var(--sf-text-primary)]">
                          {track.title}
                        </p>
                        <p className="truncate text-xs text-[var(--sf-text-secondary)]">
                          {trackArtist(track)}
                        </p>
                      </div>
                    </button>
                  );
                })}
              </div>
            </section>
          )}

          {/* 2-Column Editorial Split: Recent Sessions + Playlists */}
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
            {/* Left Column: Recent Sessions */}
            <section className="space-y-3 lg:col-span-7">
              <div className="flex items-center justify-between px-1">
                <h3 className="type-heading text-base font-semibold text-[var(--sf-text-primary)]">
                  Recent Sessions
                </h3>
                {history.length > 0 && (
                  <button
                    type="button"
                    onClick={() => onNavigate("library")}
                    className="inline-flex items-center gap-1 text-xs font-medium text-[var(--sf-text-muted)] hover:text-[var(--sf-accent)]"
                  >
                    <span>View all</span>
                    <ArrowRight className="h-3.5 w-3.5" />
                  </button>
                )}
              </div>

              <div className="rounded-[24px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] p-2">
                {recentTracks.length === 0 ? (
                  <div className="px-4 py-10 text-center">
                    <p className="type-body text-sm text-[var(--sf-text-muted)]">
                      No recent tracks yet. Your listening history will appear here.
                    </p>
                  </div>
                ) : (
                  <div className="space-y-0.5">
                    {recentTracks.map((track, idx) => {
                      const key = trackKey(track);
                      const isCurrent = Boolean(currentTrack && trackKey(currentTrack) === key);
                      return (
                        <TrackRow
                          key={`${key}-${idx}`}
                          track={track}
                          index={idx}
                          isCurrent={isCurrent}
                          isPlaying={isCurrent && playbackStatus === "Playing"}
                          isFavorite={favoriteKeys.has(key)}
                          onPlay={onPlayTrack}
                          onPlayNext={onPlayNext}
                          onEnqueue={onEnqueue}
                          onToggleFavorite={onToggleFavorite}
                          onAddToPlaylist={onAddToPlaylist}
                          onArtistClick={onOpenArtist}
                        />
                      );
                    })}
                  </div>
                )}
              </div>
            </section>

            {/* Right Column: Playlists Jump */}
            <section className="space-y-3 lg:col-span-5">
              <div className="flex items-center justify-between px-1">
                <div className="flex items-center gap-2">
                  <ListMusic className="h-4 w-4 text-[var(--sf-text-secondary)]" />
                  <h3 className="type-heading text-base font-semibold text-[var(--sf-text-primary)]">
                    Playlists
                  </h3>
                </div>
                <button
                  type="button"
                  onClick={() => onNavigate("library")}
                  className="inline-flex items-center gap-1 text-xs font-medium text-[var(--sf-text-muted)] hover:text-[var(--sf-accent)]"
                >
                  <span>Manage</span>
                  <ArrowRight className="h-3.5 w-3.5" />
                </button>
              </div>

              {featuredPlaylists.length === 0 ? (
                <button
                  type="button"
                  onClick={() => onNavigate("library")}
                  className="flex w-full items-center justify-between rounded-[22px] border border-dashed border-[var(--sf-border-strong)] bg-[var(--sf-surface-card)] px-5 py-6 text-left hover:bg-[var(--sf-surface-card-hover)]"
                >
                  <span className="text-sm text-[var(--sf-text-secondary)]">
                    Create your first playlist
                  </span>
                  <ArrowRight className="h-4 w-4 text-[var(--sf-accent)]" />
                </button>
              ) : (
                <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2 lg:grid-cols-1">
                  {featuredPlaylists.map((pl) => (
                    <button
                      key={pl.id}
                      type="button"
                      onClick={() => onOpenPlaylist(pl.id)}
                      className="flex items-center gap-3.5 rounded-[20px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] p-3 text-left hover:border-[var(--sf-border-strong)] hover:bg-[var(--sf-surface-card-hover)]"
                    >
                      <Artwork
                        url={pl.artwork_url}
                        title={pl.name}
                        sizeClass="w-12 h-12"
                        roundedClass="rounded-[14px]"
                      />
                      <div className="min-w-0 flex-1">
                        <p className="truncate text-sm font-medium text-[var(--sf-text-primary)]">
                          {pl.name}
                        </p>
                        <p className="type-meta text-[11px] text-[var(--sf-text-muted)]">
                          {pl.track_count} {pl.track_count === 1 ? "track" : "tracks"}
                        </p>
                      </div>
                      <ArrowRight className="h-4 w-4 shrink-0 text-[var(--sf-text-muted)]" />
                    </button>
                  ))}
                </div>
              )}
            </section>
          </div>
        </>
      )}
    </div>
  );
};
