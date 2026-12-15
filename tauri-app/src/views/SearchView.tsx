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
  "Lo-Fi Warmth",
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
        <div className="space-y-1.5 text-center">
          <p className="type-meta text-[11px] uppercase tracking-[0.18em] text-[var(--sf-accent)]">
            Discover
          </p>
          <h1 className="type-editorial text-3xl font-semibold text-[var(--sf-text-primary)] sm:text-4xl">
            Find your next listen
          </h1>
        </div>

        <form onSubmit={handleSubmit} className="relative">
          <div className="flex items-center gap-3 rounded-full border border-[var(--sf-border-strong)] bg-[var(--sf-surface-input)] px-4 sm:px-5 py-3 sm:py-3.5 transition-colors focus-within:border-[var(--sf-accent)]">
            {loading ? (
              <Loader2 className="h-5 w-5 shrink-0 animate-spin text-[var(--sf-accent)]" />
            ) : (
              <Search className="h-5 w-5 shrink-0 text-[var(--sf-text-muted)]" />
            )}

            <input
              ref={inputRef}
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Search songs, artists, albums, or moods…"
              aria-label="Search music"
              className="w-full min-w-0 bg-transparent text-sm text-[var(--sf-text-primary)] placeholder:text-[var(--sf-text-muted)] focus:outline-none"
            />

            {query.length > 0 && (
              <button
                type="button"
                onClick={handleClear}
                aria-label="Clear search"
                className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-[var(--sf-surface-pill)] text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)]"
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
              className="inline-flex items-center gap-1.5 rounded-full border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-pill)] px-3.5 py-1.5 text-xs font-medium text-[var(--sf-text-secondary)] hover:border-[var(--sf-accent)] hover:text-[var(--sf-text-primary)]"
            >
              <Sparkles className="h-3 w-3 text-[var(--sf-accent)]" />
              <span>{chip}</span>
            </button>
          ))}
        </div>
      </section>

      {/* Initial Loading State (before first results arrive) */}
      {loading && results.length === 0 && (
        <section className="mx-auto max-w-2xl rounded-[24px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] px-6 py-12 text-center">
          <Loader2 className="mx-auto h-6 w-6 animate-spin text-[var(--sf-accent)]" />
          <p className="type-editorial mt-3 text-lg text-[var(--sf-text-primary)]">
            Searching the catalog…
          </p>
          <p className="type-body mt-1 text-xs text-[var(--sf-text-muted)]">
            Looking for “{query.trim()}”
          </p>
        </section>
      )}

      {/* Recent Searches (when idle) */}
      {!hasSearched && !loading && (
        <section className="mx-auto max-w-2xl space-y-3 pt-1">
          {recentSearches.length > 0 ? (
            <div className="rounded-[24px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] p-5">
              <div className="mb-3 flex items-center justify-between">
                <div className="flex items-center gap-2">
                  <Clock className="h-4 w-4 text-[var(--sf-text-muted)]" />
                  <h2 className="type-heading text-sm font-semibold text-[var(--sf-text-primary)]">
                    Recent Searches
                  </h2>
                </div>
                <button
                  type="button"
                  onClick={() => {
                    setRecentSearches([]);
                    saveRecentSearches([]);
                  }}
                  className="text-xs text-[var(--sf-text-muted)] hover:text-[var(--sf-text-secondary)]"
                >
                  Clear all
                </button>
              </div>
              <div className="flex flex-wrap gap-2">
                {recentSearches.map((term) => (
                  <div
                    key={term}
                    className="inline-flex items-center gap-1 rounded-full border border-[var(--sf-border-subtle)] bg-[var(--sf-bg-elevated)] pl-3.5 pr-1.5 py-1 text-xs text-[var(--sf-text-secondary)]"
                  >
                    <button
                      type="button"
                      onClick={() => handleChipClick(term)}
                      className="hover:text-[var(--sf-accent)]"
                    >
                      {term}
                    </button>
                    <button
                      type="button"
                      aria-label={`Remove ${term}`}
                      onClick={() => removeRecent(term)}
                      className="flex h-5 w-5 items-center justify-center rounded-full text-[var(--sf-text-muted)] hover:bg-[var(--sf-surface-pill)] hover:text-[var(--sf-text-primary)]"
                    >
                      <X className="h-3 w-3" />
                    </button>
                  </div>
                ))}
              </div>
            </div>
          ) : (
            <div className="rounded-[26px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] px-6 py-10 text-center">
              <p className="type-editorial text-xl text-[var(--sf-text-primary)]">
                Quietly waiting for a cue.
              </p>
              <p className="type-body mt-1.5 text-sm text-[var(--sf-text-muted)]">
                Type an artist or pick a mood above to fill the room.
              </p>
            </div>
          )}
        </section>
      )}

      {/* Error or Zero Results State */}
      {hasSearched && !loading && results.length === 0 && (
        <section className="mx-auto max-w-xl rounded-[26px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] px-6 py-12 text-center">
          <p className="type-editorial text-2xl text-[var(--sf-text-primary)]">
            {errorMsg ? "Search ran into a snag" : "Nothing matched that query"}
          </p>
          <p className="type-body mt-2 text-sm text-[var(--sf-text-secondary)]">
            {errorMsg
              ? errorMsg
              : `No tracks turned up for “${query.trim()}”. Try a broader title or artist name.`}
          </p>
          <button
            type="button"
            onClick={handleClear}
            className="mt-5 inline-flex items-center gap-2 rounded-full border border-[var(--sf-border-strong)] bg-[var(--sf-surface-pill)] px-4 py-2 text-xs font-medium text-[var(--sf-text-primary)] hover:bg-[var(--sf-bg-surface-hover)]"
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
            className="flex w-full items-center justify-between gap-4 rounded-[24px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] p-4 text-left hover:border-[var(--sf-border-strong)] hover:bg-[var(--sf-surface-card-hover)]"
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
                showVinylAccent
              />
              <div className="min-w-0">
                <span className="type-meta inline-flex items-center gap-1 text-[10px] font-semibold uppercase tracking-[0.16em] text-[var(--sf-accent)]">
                  <User className="h-3 w-3" />
                  Artist Profile
                </span>
                <p className="type-editorial truncate text-xl font-semibold text-[var(--sf-text-primary)]">
                  {matchedArtistProfile?.name ?? detectedArtistName}
                </p>
                <p className="type-meta mt-0.5 flex items-center gap-2 text-xs text-[var(--sf-text-secondary)]">
                  <Disc3 className="h-3.5 w-3.5 shrink-0 text-[var(--sf-text-muted)]" />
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
            <span className="inline-flex shrink-0 items-center gap-1 rounded-full bg-[var(--sf-surface-pill)] px-3 sm:px-3.5 py-1.5 text-xs font-medium text-[var(--sf-text-primary)] border border-[var(--sf-border-subtle)]">
              <span className="hidden sm:inline">Open Profile</span>
              <ChevronRight className="h-4 w-4" />
            </span>
          </button>
        </section>
      )}

      {/* 2-Tier Editorial Results */}
      {topMatch && (
        <section className="grid grid-cols-1 gap-6 lg:grid-cols-12">
          {/* Left Column: Top Match Hero Card */}
          <div className="space-y-3 lg:col-span-5">
            <h2 className="type-heading px-1 text-xs font-semibold uppercase tracking-[0.14em] text-[var(--sf-text-muted)]">
              Top Match
            </h2>

            <div
              className="flex flex-col justify-between rounded-[28px] border border-[var(--sf-border-subtle)] p-5 sm:p-6"
              style={{ background: "var(--sf-grad-hero)" }}
            >
              <div className="space-y-5">
                <Artwork
                  url={topMatch.artwork_url}
                  title={topMatch.title}
                  sizeClass="w-36 h-36 sm:w-44 sm:h-44"
                  roundedClass="rounded-[22px]"
                  showVinylAccent
                  className="shadow-xl"
                />

                <div className="space-y-1.5 min-w-0">
                  <h3 className="type-editorial text-2xl font-semibold text-[var(--sf-text-primary)] break-words">
                    {topMatch.title}
                  </h3>
                  <div className="flex flex-wrap items-center gap-x-2 gap-y-0.5 text-sm text-[var(--sf-text-secondary)] min-w-0">
                    {topMatch.artists[0]?.name ? (
                      <button
                        type="button"
                        onClick={() => onOpenArtist(topMatch.artists[0].name)}
                        className="truncate font-medium hover:text-[var(--sf-accent)] hover:underline max-w-full"
                      >
                        {trackArtist(topMatch)}
                      </button>
                    ) : (
                      <span className="truncate">{trackArtist(topMatch)}</span>
                    )}
                    {topMatch.album && (
                      <>
                        <span className="text-[var(--sf-text-muted)]">·</span>
                        <span className="truncate text-[var(--sf-text-muted)] max-w-full">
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
                  className="inline-flex items-center gap-2 rounded-full bg-[var(--sf-accent)] px-5 py-2.5 text-sm font-semibold text-[var(--sf-accent-contrast)] hover:bg-[var(--sf-accent-hover)]"
                >
                  <Play className="h-4 w-4 fill-current" />
                  <span>Play</span>
                </button>

                <button
                  type="button"
                  onClick={() => onEnqueue(topMatch)}
                  className="inline-flex items-center gap-2 rounded-full border border-[var(--sf-border-strong)] bg-[var(--sf-surface-pill)] px-4 py-2.5 text-sm font-medium text-[var(--sf-text-primary)] hover:bg-[var(--sf-bg-surface-hover)]"
                >
                  <ListPlus className="h-4 w-4 text-[var(--sf-text-secondary)]" />
                  <span>Queue</span>
                </button>

                <button
                  type="button"
                  aria-label={isTopMatchFavorite ? "Remove from favorites" : "Save to favorites"}
                  onClick={() => onToggleFavorite(topMatch)}
                  className={`flex h-10 w-10 items-center justify-center rounded-full border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-pill)] ${
                    isTopMatchFavorite
                      ? "text-[var(--sf-accent)]"
                      : "text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)]"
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
              <h2 className="type-heading text-xs font-semibold uppercase tracking-[0.14em] text-[var(--sf-text-muted)]">
                All Matches
              </h2>
              <span className="type-meta text-xs text-[var(--sf-text-muted)]">
                {results.length} {results.length === 1 ? "track" : "tracks"}
              </span>
            </div>

            <div className="rounded-[24px] border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-card)] p-2">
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
