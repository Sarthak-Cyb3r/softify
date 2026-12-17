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
      subtitle: "Clean, distraction-free listening to start the day.",
    };
  }
  if (hour >= 12 && hour < 17) {
    return {
      greeting: "Good afternoon",
      subtitle: "A focused space for your favorite tracks and sessions.",
    };
  }
  if (hour >= 17 && hour < 22) {
    return {
      greeting: "Good evening",
      subtitle: "Settle in with studio-grade playback and zero clutter.",
    };
  }
  return {
    greeting: "Late night",
    subtitle: "Minimal interface, pure sound, uninterrupted listening.",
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
      {/* Studio Greeting Header */}
      <header className="flex flex-wrap items-end justify-between gap-4">
        <div className="min-w-0 space-y-1">
          <p className="type-meta text-[11px] uppercase tracking-[0.16em] text-[#71717A]">
            Studio Home
          </p>
          <h1 className="type-heading text-2xl font-bold tracking-tight text-[#FAFAFA] sm:text-3xl truncate">
            {greeting}, {displayName || "Listener"}
          </h1>
          <p className="type-body text-sm text-[#A1A1AA]">
            {subtitle}
          </p>
        </div>

        <button
          type="button"
          onClick={() => onNavigate("search")}
          className="inline-flex items-center gap-2 rounded-full border border-white/[0.08] bg-[#161618] px-4 py-2 text-xs font-medium text-[#A1A1AA] transition-all duration-200 hover:border-white/[0.16] hover:bg-[#1C1C1F] hover:text-[#FAFAFA]"
        >
          <Search className="h-3.5 w-3.5 text-[#FAFAFA]" />
          <span>Search catalog</span>
        </button>
      </header>

      {!hasAnyContent ? (
        /* Brand New Empty State */
        <section className="relative overflow-hidden rounded-2xl border border-white/[0.08] bg-[#161618] p-7 sm:p-10">
          <div className="max-w-lg space-y-4">
            <div className="inline-flex items-center gap-2 rounded-full border border-white/[0.08] bg-[#09090B] px-3 py-1 text-xs text-[#A1A1AA]">
              <Sparkles className="h-3.5 w-3.5 text-[#FAFAFA]" />
              <span>Pure dark studio audio</span>
            </div>

            <h2 className="type-heading text-2xl font-bold text-[#FAFAFA] sm:text-3xl">
              Ready when you are.
            </h2>

            <p className="type-body text-sm leading-relaxed text-[#A1A1AA]">
              Search for an artist, queue an album, or organize a playlist. Your recent sessions and saved tracks appear here.
            </p>

            <div className="flex flex-wrap items-center gap-3 pt-2">
              <button
                type="button"
                onClick={() => onNavigate("search")}
                className="inline-flex items-center gap-2 rounded-full bg-[#FAFAFA] px-5 py-2.5 text-sm font-semibold text-[#09090B] transition-colors hover:bg-white"
              >
                <Search className="h-4 w-4" />
                <span>Explore music</span>
              </button>
              <button
                type="button"
                onClick={() => onNavigate("library")}
                className="inline-flex items-center gap-2 rounded-full border border-white/[0.12] bg-[#09090B] px-5 py-2.5 text-sm font-medium text-[#FAFAFA] transition-all duration-200 hover:border-white/[0.2] hover:bg-[#1C1C1F]"
              >
                <ListMusic className="h-4 w-4 text-[#A1A1AA]" />
                <span>Open library</span>
              </button>
            </div>
          </div>
        </section>
      ) : (
        <>
          {/* Continue Listening Card */}
          {heroTrack && (
            <section className="relative overflow-hidden rounded-2xl border border-white/[0.08] bg-[#161618] p-5 sm:p-7 transition-all duration-200 hover:border-white/[0.14]">
              <div className="flex flex-col gap-5 md:flex-row md:items-center md:justify-between">
                <div className="flex min-w-0 flex-1 items-center gap-4 sm:gap-6">
                  <Artwork
                    url={heroTrack.artwork_url}
                    title={heroTrack.title}
                    sizeClass="w-20 h-20 sm:w-28 sm:h-28"
                    roundedClass="rounded-xl"
                    className="shadow-xl"
                  />

                  <div className="min-w-0 flex-1 space-y-1.5">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="inline-flex items-center gap-1.5 rounded-full border border-white/[0.08] bg-white/[0.06] px-2.5 py-0.5 text-[11px] font-medium text-[#FAFAFA]">
                        <Radio className="h-3 w-3" />
                        <span>
                          {isHeroCurrent
                            ? isHeroPlaying
                              ? "Now Playing"
                              : "Paused"
                            : "Continue Listening"}
                        </span>
                      </span>

                      {qualityBadge && (
                        <span className="type-meta inline-flex items-center rounded-full border border-white/[0.08] bg-[#09090B] px-2.5 py-0.5 text-[11px] text-emerald-400">
                          {qualityBadge}
                        </span>
                      )}
                    </div>

                    <h2 className="type-heading truncate text-xl font-bold text-[#FAFAFA] sm:text-2xl">
                      {heroTrack.title}
                    </h2>

                    <div className="flex flex-wrap items-center gap-x-2 gap-y-0.5 text-sm text-[#A1A1AA] min-w-0">
                      {heroTrack.artists[0]?.name ? (
                        <button
                          type="button"
                          onClick={() => onOpenArtist(heroTrack.artists[0].name)}
                          className="truncate font-medium text-[#A1A1AA] hover:text-[#FAFAFA] hover:underline max-w-full"
                        >
                          {trackArtist(heroTrack)}
                        </button>
                      ) : (
                        <span className="truncate">{trackArtist(heroTrack)}</span>
                      )}
                      {heroTrack.album && (
                        <>
                          <span className="text-[#71717A]">·</span>
                          <span className="truncate text-[#71717A] max-w-full">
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
                      className="inline-flex items-center gap-2 rounded-full bg-[#FAFAFA] px-5 py-2.5 text-sm font-semibold text-[#09090B] transition-colors hover:bg-white"
                    >
                      <Disc3 className={`h-4 w-4 ${isHeroPlaying ? "animate-vinyl" : ""}`} />
                      <span>Open Player</span>
                    </button>
                  ) : (
                    <button
                      type="button"
                      onClick={() => onPlayTrack(heroTrack)}
                      className="inline-flex items-center gap-2 rounded-full bg-[#FAFAFA] px-5 py-2.5 text-sm font-semibold text-[#09090B] transition-colors hover:bg-white"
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
                  <Heart className="h-4 w-4 text-[#A1A1AA]" />
                  <h3 className="type-heading text-sm font-semibold uppercase tracking-wider text-[#A1A1AA]">
                    {favorites.length > 0 ? "Quick Picks & Favorites" : "Quick Picks"}
                  </h3>
                </div>
                <button
                  type="button"
                  onClick={() => onNavigate("library")}
                  className="inline-flex items-center gap-1 text-xs font-medium text-[#71717A] transition-colors hover:text-[#FAFAFA]"
                >
                  <span>{favorites.length > 0 ? `${favorites.length} saved` : "Library"}</span>
                  <ArrowRight className="h-3.5 w-3.5" />
                </button>
              </div>

              <div className="flex gap-3 overflow-x-auto scroll-smooth snap-x snap-mandatory pb-2 -mx-1 px-1">
                {quickPicks.map((track) => {
                  const key = trackKey(track);
                  const isCurrent = Boolean(currentTrack && trackKey(currentTrack) === key);
                  return (
                    <button
                      key={key}
                      type="button"
                      onClick={() => onPlayTrack(track)}
                      className={`group snap-start shrink-0 w-36 sm:w-42 flex flex-col items-start gap-2.5 rounded-2xl border p-2.5 text-left transition-all duration-200 ${
                        isCurrent
                          ? "border-white/[0.22] bg-[#1C1C1F]"
                          : "border-white/[0.08] bg-[#161618] hover:border-white/[0.16] hover:bg-[#1C1C1F]"
                      }`}
                    >
                      <div className="relative w-full">
                        <Artwork
                          url={track.artwork_url}
                          title={track.title}
                          sizeClass="w-full aspect-square"
                          roundedClass="rounded-xl"
                        />
                        <span className="absolute bottom-2 right-2 flex h-8 w-8 items-center justify-center rounded-full bg-[#FAFAFA] text-[#09090B] opacity-0 shadow-md transition-opacity duration-200 group-hover:opacity-100">
                          <Play className="h-3.5 w-3.5 fill-current translate-x-[0.5px]" />
                        </span>
                      </div>
                      <div className="w-full min-w-0">
                        <p className="truncate text-sm font-medium text-[#FAFAFA]">
                          {track.title}
                        </p>
                        <p className="truncate text-xs text-[#A1A1AA]">
                          {trackArtist(track)}
                        </p>
                      </div>
                    </button>
                  );
                })}
              </div>
            </section>
          )}

          {/* 2-Column Split: Recent Sessions + Playlists */}
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
            {/* Left Column: Recent Sessions */}
            <section className="space-y-3 lg:col-span-7">
              <div className="flex items-center justify-between px-1">
                <h3 className="type-heading text-sm font-semibold uppercase tracking-wider text-[#A1A1AA]">
                  Recent Sessions
                </h3>
                {history.length > 0 && (
                  <button
                    type="button"
                    onClick={() => onNavigate("library")}
                    className="inline-flex items-center gap-1 text-xs font-medium text-[#71717A] transition-colors hover:text-[#FAFAFA]"
                  >
                    <span>View all</span>
                    <ArrowRight className="h-3.5 w-3.5" />
                  </button>
                )}
              </div>

              <div className="rounded-2xl border border-white/[0.08] bg-[#161618] p-1.5">
                {recentTracks.length === 0 ? (
                  <div className="px-4 py-10 text-center">
                    <p className="type-body text-sm text-[#71717A]">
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
                  <ListMusic className="h-4 w-4 text-[#A1A1AA]" />
                  <h3 className="type-heading text-sm font-semibold uppercase tracking-wider text-[#A1A1AA]">
                    Playlists
                  </h3>
                </div>
                <button
                  type="button"
                  onClick={() => onNavigate("library")}
                  className="inline-flex items-center gap-1 text-xs font-medium text-[#71717A] transition-colors hover:text-[#FAFAFA]"
                >
                  <span>Manage</span>
                  <ArrowRight className="h-3.5 w-3.5" />
                </button>
              </div>

              {featuredPlaylists.length === 0 ? (
                <button
                  type="button"
                  onClick={() => onNavigate("library")}
                  className="flex w-full items-center justify-between rounded-2xl border border-dashed border-white/[0.14] bg-[#161618] px-5 py-6 text-left transition-all duration-200 hover:border-white/[0.24] hover:bg-[#1C1C1F]"
                >
                  <span className="text-sm text-[#A1A1AA]">
                    Create your first playlist
                  </span>
                  <ArrowRight className="h-4 w-4 text-[#FAFAFA]" />
                </button>
              ) : (
                <div className="grid grid-cols-1 gap-2 sm:grid-cols-2 lg:grid-cols-1">
                  {featuredPlaylists.map((pl) => (
                    <button
                      key={pl.id}
                      type="button"
                      onClick={() => onOpenPlaylist(pl.id)}
                      className="flex items-center gap-3.5 rounded-2xl border border-white/[0.08] bg-[#161618] p-2.5 text-left transition-all duration-200 hover:border-white/[0.16] hover:bg-[#1C1C1F]"
                    >
                      <Artwork
                        url={pl.artwork_url}
                        title={pl.name}
                        sizeClass="w-11 h-11"
                        roundedClass="rounded-xl"
                      />
                      <div className="min-w-0 flex-1">
                        <p className="truncate text-sm font-medium text-[#FAFAFA]">
                          {pl.name}
                        </p>
                        <p className="type-meta text-[11px] text-[#71717A]">
                          {pl.track_count} {pl.track_count === 1 ? "track" : "tracks"}
                        </p>
                      </div>
                      <ArrowRight className="h-4 w-4 shrink-0 text-[#71717A]" />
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
