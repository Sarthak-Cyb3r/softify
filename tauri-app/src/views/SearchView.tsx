import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  ChevronRight,
  Clock,
  Disc3,
  Heart,
  ListPlus,
  Loader2,
  Play,
  Search,
  Sparkles,
  User,
  X,
} from "lucide-react";
import {
  api,
  trackArtist,
  trackKey,
  type ArtistProfileDto,
  type TrackMeta,
} from "../api";
import { Artwork } from "../components/Artwork";
import { TrackRow } from "../components/TrackRow";

export interface SearchViewProps {
  currentTrack: TrackMeta | null;
  favoriteKeys: Set<string>;
  onPlayTrack: (t: TrackMeta) => void;
  onPlayNext: (t: TrackMeta) => void;
  onEnqueue: (t: TrackMeta) => void;
  onToggleFavorite: (t: TrackMeta) => void;
  onAddToPlaylist: (t: TrackMeta) => void;
  onOpenArtist: (name: string) => void;
}

const MOOD_CHIPS = [
  "Acoustic Evenings",
  "Ambient Focus",
  "Arijit Singh",
  "Indie Folk",
  "Late Night",
];

const RECENT_SEARCHES_KEY = "softify_recent_searches_v1";
const MAX_RECENT_SEARCHES = 6;

function loadRecentSearches(): string[] {
  try {
    const raw = localStorage.getItem(RECENT_SEARCHES_KEY);
    if (!raw) return [];
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed.filter((item): item is string => typeof item === "string" && item.trim().length > 0);
  } catch {
    return [];
  }
}

function saveRecentSearches(items: string[]): void {
  try {
    localStorage.setItem(RECENT_SEARCHES_KEY, JSON.stringify(items.slice(0, MAX_RECENT_SEARCHES)));
  } catch {
    // Ignore storage quota / privacy mode errors
  }
}

export const SearchView: React.FC<SearchViewProps> = ({
  currentTrack,
  favoriteKeys,
  onPlayTrack,
  onPlayNext,
  onEnqueue,
  onToggleFavorite,
  onAddToPlaylist,
  onOpenArtist,
}) => {
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<TrackMeta[]>([]);
  const [loading, setLoading] = useState(false);
  const [hasSearched, setHasSearched] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [recentSearches, setRecentSearches] = useState<string[]>(() => loadRecentSearches());
  const [matchedArtistProfile, setMatchedArtistProfile] =
    useState<ArtistProfileDto | null>(null);

  const inputRef = useRef<HTMLInputElement | null>(null);
  const requestSeqRef = useRef(0);

  const detectedArtistName = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (q.length < 2 || results.length === 0) return null;
    for (const t of results) {
      for (const a of t.artists) {
        const name = a.name.trim();
        if (name.toLowerCase().includes(q) || q.includes(name.toLowerCase())) {
          return name;
        }
      }
    }
    return null;
  }, [query, results]);

  useEffect(() => {
    if (!detectedArtistName) {
      setMatchedArtistProfile(null);
      return;
    }
    let cancelled = false;
    api
      .getArtistProfile(detectedArtistName)
      .then((prof) => {
        if (!cancelled) setMatchedArtistProfile(prof);
      })
      .catch(() => {
        if (!cancelled) setMatchedArtistProfile(null);
      });
    return () => {
      cancelled = true;
    };
  }, [detectedArtistName]);

  const pushRecentSearch = useCallback((term: string) => {
    const trimmed = term.trim();
    if (!trimmed) return;
    setRecentSearches((prev) => {
      const next = [
        trimmed,
        ...prev.filter((item) => item.toLowerCase() !== trimmed.toLowerCase()),
      ].slice(0, MAX_RECENT_SEARCHES);
      saveRecentSearches(next);
      return next;
    });
  }, []);

  const executeSearch = useCallback(
    async (rawTerm: string, recordRecent = true) => {
      const trimmed = rawTerm.trim();
      if (!trimmed) {
        setResults([]);
        setHasSearched(false);
        setErrorMsg(null);
        setLoading(false);
        return;
      }

      const seq = ++requestSeqRef.current;
      setLoading(true);
      setErrorMsg(null);

      try {
        const tracks = await api.search(trimmed, 25);
        if (seq !== requestSeqRef.current) return;
        setResults(tracks);
        setHasSearched(true);
        if (recordRecent && tracks.length > 0) {
          pushRecentSearch(trimmed);
        }
      } catch (err) {
        if (seq !== requestSeqRef.current) return;
        setResults([]);
        setHasSearched(true);
        setErrorMsg(err instanceof Error ? err.message : "Could not complete search right now.");
      } finally {
        if (seq === requestSeqRef.current) {
          setLoading(false);
        }
      }
    },
    [pushRecentSearch]
  );

  // Debounced live search on typing
  useEffect(() => {
    const trimmed = query.trim();
    if (!trimmed) {
      requestSeqRef.current += 1;
      setResults([]);
      setHasSearched(false);
      setErrorMsg(null);
      setLoading(false);
      return;
    }

    const timer = window.setTimeout(() => {
      void executeSearch(trimmed, false);
    }, 340);

    return () => window.clearTimeout(timer);
  }, [query, executeSearch]);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = query.trim();
    if (!trimmed) return;
    void executeSearch(trimmed, true);
  };

  const handleChipClick = (term: string) => {
    setQuery(term);
    void executeSearch(term, true);
  };

  const handleClear = () => {
    requestSeqRef.current += 1;
    setQuery("");
    setResults([]);
    setHasSearched(false);
    setErrorMsg(null);
    setLoading(false);
    inputRef.current?.focus();
  };

  const removeRecent = (term: string) => {
    setRecentSearches((prev) => {
      const next = prev.filter((item) => item !== term);
      saveRecentSearches(next);
      return next;
    });
  };

  const topMatch = results[0] ?? null;
  const remainingMatches = results.slice(1);
  const topMatchKey = topMatch ? trackKey(topMatch) : null;
  const isTopMatchFavorite = Boolean(topMatchKey && favoriteKeys.has(topMatchKey));

  return (
    <div className="sf-view-enter mx-auto max-w-6xl space-y-7 px-4 sm:px-6 py-6 sm:py-7 pb-16">
      {/* Centered Spotlight Search Header */}
      <section className="mx-auto max-w-2xl space-y-5 pt-1">
        <div className="space-y-1 text-center">
          <p className="type-meta text-[11px] uppercase tracking-[0.16em] text-[#71717A]">
            Discover
          </p>
          <h1 className="type-heading text-2xl font-bold tracking-tight text-[#FAFAFA] sm:text-3xl">
            Search the catalog
          </h1>
        </div>

        <form onSubmit={handleSubmit} className="relative">
          <div className="flex items-center gap-3 rounded-full border border-white/[0.1] bg-[#161618] px-4 sm:px-5 py-3 transition-all duration-200 focus-within:border-white/[0.26] focus-within:bg-[#1C1C1F]">
            {loading ? (
              <Loader2 className="h-4 w-4 shrink-0 animate-spin text-[#FAFAFA]" />
            ) : (
              <Search className="h-4 w-4 shrink-0 text-[#71717A]" />
            )}

            <input
              ref={inputRef}
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Search songs, artists, albums, or moods…"
              aria-label="Search music"
              className="w-full min-w-0 bg-transparent text-sm text-[#FAFAFA] placeholder:text-[#71717A] focus:outline-none"
            />

            {query.length > 0 && (
              <button
                type="button"
                onClick={handleClear}
                aria-label="Clear search"
                className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-white/[0.06] text-[#A1A1AA] transition-colors hover:bg-white/[0.12] hover:text-[#FAFAFA]"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            )}
          </div>
        </form>

        {/* Mood / Quick-Search Chips */}
        <div className="flex flex-wrap items-center justify-center gap-2">
          {MOOD_CHIPS.map((chip) => (
            <button
              key={chip}
              type="button"
              onClick={() => handleChipClick(chip)}
              className="inline-flex items-center gap-1.5 rounded-full border border-white/[0.08] bg-[#161618] px-3.5 py-1.5 text-xs font-medium text-[#A1A1AA] transition-all duration-200 hover:border-white/[0.16] hover:bg-[#1C1C1F] hover:text-[#FAFAFA]"
            >
              <Sparkles className="h-3 w-3 text-[#71717A]" />
              <span>{chip}</span>
            </button>
          ))}
        </div>
      </section>

      {/* Initial Loading State (before first results arrive) */}
      {loading && results.length === 0 && (
        <section className="mx-auto max-w-2xl rounded-2xl border border-white/[0.08] bg-[#161618] px-6 py-12 text-center">
          <Loader2 className="mx-auto h-5 w-5 animate-spin text-[#FAFAFA]" />
          <p className="type-heading mt-3 text-base font-medium text-[#FAFAFA]">
            Searching…
          </p>
          <p className="type-body mt-1 text-xs text-[#71717A]">
            Looking for “{query.trim()}”
          </p>
        </section>
      )}

      {/* Recent Searches (when idle) */}
      {!hasSearched && !loading && (
        <section className="mx-auto max-w-2xl space-y-3 pt-1">
          {recentSearches.length > 0 ? (
            <div className="rounded-2xl border border-white/[0.08] bg-[#161618] p-5">
              <div className="mb-3 flex items-center justify-between">
                <div className="flex items-center gap-2">
                  <Clock className="h-4 w-4 text-[#71717A]" />
                  <h2 className="type-heading text-xs font-semibold uppercase tracking-wider text-[#A1A1AA]">
                    Recent Searches
                  </h2>
                </div>
                <button
                  type="button"
                  onClick={() => {
                    setRecentSearches([]);
                    saveRecentSearches([]);
                  }}
                  className="text-xs text-[#71717A] transition-colors hover:text-[#FAFAFA]"
                >
                  Clear all
                </button>
              </div>
              <div className="flex flex-wrap gap-2">
                {recentSearches.map((term) => (
                  <div
                    key={term}
                    className="inline-flex items-center gap-1 rounded-full border border-white/[0.08] bg-[#09090B] pl-3.5 pr-1.5 py-1 text-xs text-[#A1A1AA] transition-colors hover:border-white/[0.16]"
                  >
                    <button
                      type="button"
                      onClick={() => handleChipClick(term)}
                      className="hover:text-[#FAFAFA]"
                    >
                      {term}
                    </button>
                    <button
                      type="button"
                      aria-label={`Remove ${term}`}
                      onClick={() => removeRecent(term)}
                      className="flex h-5 w-5 items-center justify-center rounded-full text-[#71717A] transition-colors hover:bg-white/[0.08] hover:text-[#FAFAFA]"
                    >
                      <X className="h-3 w-3" />
                    </button>
                  </div>
                ))}
              </div>
            </div>
          ) : (
            <div className="rounded-2xl border border-white/[0.08] bg-[#161618] px-6 py-10 text-center">
              <p className="type-heading text-lg font-medium text-[#FAFAFA]">
                Ready for a query.
              </p>
              <p className="type-body mt-1 text-sm text-[#71717A]">
                Type an artist, track, or pick a mood above.
              </p>
            </div>
          )}
        </section>
      )}

      {/* Error or Zero Results State */}
      {hasSearched && !loading && results.length === 0 && (
        <section className="mx-auto max-w-xl rounded-2xl border border-white/[0.08] bg-[#161618] px-6 py-12 text-center">
          <p className="type-heading text-lg font-semibold text-[#FAFAFA]">
            {errorMsg ? "Search unavailable" : "No results found"}
          </p>
          <p className="type-body mt-2 text-sm text-[#A1A1AA]">
            {errorMsg
              ? errorMsg
              : `No tracks matched “${query.trim()}”. Try a broader title or artist name.`}
          </p>
          <button
            type="button"
            onClick={handleClear}
            className="mt-5 inline-flex items-center gap-2 rounded-full border border-white/[0.12] bg-[#09090B] px-4 py-2 text-xs font-medium text-[#FAFAFA] transition-all duration-200 hover:border-white/[0.2] hover:bg-[#1C1C1F]"
          >
            Reset search
          </button>
        </section>
      )}

      {/* Matched Artist Profile Card when searching an artist */}
      {detectedArtistName && results.length > 0 && (
        <section className="sf-fade-in">
          <button
            type="button"
            onClick={() => onOpenArtist(matchedArtistProfile?.name ?? detectedArtistName)}
            className="flex w-full items-center justify-between gap-4 rounded-2xl border border-white/[0.08] bg-[#161618] p-4 text-left transition-all duration-200 hover:border-white/[0.16] hover:bg-[#1C1C1F]"
          >
            <div className="flex min-w-0 items-center gap-3.5 sm:gap-4">
              <Artwork
                url={
                  matchedArtistProfile?.artwork_url ??
                  results.find((r) =>
                    r.artists.some((a) => a.name.toLowerCase() === detectedArtistName.toLowerCase())
                  )?.artwork_url
                }
                title={detectedArtistName}
                sizeClass="w-14 h-14 sm:w-16 sm:h-16"
                roundedClass="rounded-full"
              />
              <div className="min-w-0">
                <span className="type-meta inline-flex items-center gap-1 text-[10px] font-semibold uppercase tracking-[0.14em] text-[#71717A]">
                  <User className="h-3 w-3" />
                  Artist Profile
                </span>
                <p className="type-heading truncate text-lg font-bold text-[#FAFAFA] sm:text-xl">
                  {matchedArtistProfile?.name ?? detectedArtistName}
                </p>
                <p className="type-meta mt-0.5 flex items-center gap-2 text-xs text-[#A1A1AA]">
                  <Disc3 className="h-3.5 w-3.5 shrink-0 text-[#71717A]" />
                  <span className="truncate">
                    {matchedArtistProfile
                      ? `${matchedArtistProfile.albums.length} ${
                          matchedArtistProfile.albums.length === 1 ? "album" : "albums"
                        } · ${matchedArtistProfile.top_tracks.length} tracks`
                      : "View albums & top tracks"}
                  </span>
                </p>
              </div>
            </div>
            <span className="inline-flex shrink-0 items-center gap-1 rounded-full border border-white/[0.08] bg-[#09090B] px-3 sm:px-3.5 py-1.5 text-xs font-medium text-[#FAFAFA]">
              <span className="hidden sm:inline">Open Profile</span>
              <ChevronRight className="h-4 w-4" />
            </span>
          </button>
        </section>
      )}

      {/* 2-Tier Results */}
      {topMatch && (
        <section className="grid grid-cols-1 gap-6 lg:grid-cols-12">
          {/* Left Column: Top Match Hero Card */}
          <div className="space-y-3 lg:col-span-5">
            <h2 className="type-heading px-1 text-xs font-semibold uppercase tracking-[0.14em] text-[#71717A]">
              Top Match
            </h2>

            <div className="flex flex-col justify-between rounded-2xl border border-white/[0.08] bg-[#161618] p-5 sm:p-6 transition-all duration-200 hover:border-white/[0.14]">
              <div className="space-y-5">
                <Artwork
                  url={topMatch.artwork_url}
                  title={topMatch.title}
                  sizeClass="w-36 h-36 sm:w-44 sm:h-44"
                  roundedClass="rounded-2xl"
                  className="shadow-2xl"
                />

                <div className="space-y-1.5 min-w-0">
                  <h3 className="type-heading text-xl font-bold text-[#FAFAFA] break-words sm:text-2xl">
                    {topMatch.title}
                  </h3>
                  <div className="flex flex-wrap items-center gap-x-2 gap-y-0.5 text-sm text-[#A1A1AA] min-w-0">
                    {topMatch.artists[0]?.name ? (
                      <button
                        type="button"
                        onClick={() => onOpenArtist(topMatch.artists[0].name)}
                        className="truncate font-medium hover:text-[#FAFAFA] hover:underline max-w-full"
                      >
                        {trackArtist(topMatch)}
                      </button>
                    ) : (
                      <span className="truncate">{trackArtist(topMatch)}</span>
                    )}
                    {topMatch.album && (
                      <>
                        <span className="text-[#71717A]">·</span>
                        <span className="truncate text-[#71717A] max-w-full">
                          {topMatch.album}
                        </span>
                      </>
                    )}
                  </div>
                </div>
              </div>

              <div className="mt-6 flex flex-wrap items-center gap-2.5">
                <button
                  type="button"
                  onClick={() => onPlayTrack(topMatch)}
                  className="inline-flex items-center gap-2 rounded-full bg-[#FAFAFA] px-5 py-2.5 text-sm font-semibold text-[#09090B] transition-colors hover:bg-white"
                >
                  <Play className="h-4 w-4 fill-current" />
                  <span>Play</span>
                </button>

                <button
                  type="button"
                  onClick={() => onEnqueue(topMatch)}
                  className="inline-flex items-center gap-2 rounded-full border border-white/[0.12] bg-[#09090B] px-4 py-2.5 text-sm font-medium text-[#FAFAFA] transition-all duration-200 hover:border-white/[0.2] hover:bg-[#1C1C1F]"
                >
                  <ListPlus className="h-4 w-4 text-[#A1A1AA]" />
                  <span>Queue</span>
                </button>

                <button
                  type="button"
                  aria-label={isTopMatchFavorite ? "Remove from favorites" : "Save to favorites"}
                  onClick={() => onToggleFavorite(topMatch)}
                  className={`flex h-10 w-10 items-center justify-center rounded-full border border-white/[0.08] bg-[#09090B] transition-colors hover:border-white/[0.18] ${
                    isTopMatchFavorite
                      ? "text-[#FAFAFA]"
                      : "text-[#A1A1AA] hover:text-[#FAFAFA]"
                  }`}
                >
                  <Heart className={`h-4 w-4 ${isTopMatchFavorite ? "fill-current" : ""}`} />
                </button>
              </div>
            </div>
          </div>

          {/* Right Column: Ranked Track List */}
          <div className="space-y-3 lg:col-span-7">
            <div className="flex items-center justify-between px-1">
              <h2 className="type-heading text-xs font-semibold uppercase tracking-[0.14em] text-[#71717A]">
                All Matches
              </h2>
              <span className="type-meta text-xs text-[#71717A]">
                {results.length} {results.length === 1 ? "track" : "tracks"}
              </span>
            </div>

            <div className="rounded-2xl border border-white/[0.08] bg-[#161618] p-1.5">
              {remainingMatches.length === 0 ? (
                <TrackRow
                  track={topMatch}
                  index={0}
                  isCurrent={Boolean(currentTrack && trackKey(currentTrack) === trackKey(topMatch))}
                  isFavorite={favoriteKeys.has(trackKey(topMatch))}
                  onPlay={onPlayTrack}
                  onPlayNext={onPlayNext}
                  onEnqueue={onEnqueue}
                  onToggleFavorite={onToggleFavorite}
                  onAddToPlaylist={onAddToPlaylist}
                  onArtistClick={onOpenArtist}
                />
              ) : (
                <div className="space-y-0.5">
                  {results.map((track, idx) => {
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
                        onArtistClick={onOpenArtist}
                      />
                    );
                  })}
                </div>
              )}
            </div>
          </div>
        </section>
      )}
    </div>
  );
};
