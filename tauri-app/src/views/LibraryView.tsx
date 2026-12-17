import React, { useEffect, useMemo, useState } from "react";
import {
  ArrowLeft,
  Check,
  Clock3,
  Disc3,
  Heart,
  Library,
  Link2,
  ListEnd,
  ListMusic,
  ListPlus,
  Pencil,
  Play,
  Plus,
  Search,
  Shuffle,
  Sparkles,
  Trash2,
  User,
  X,
} from "lucide-react";
import {
  api,
  formatMs,
  trackArtist,
  trackKey,
  type PlaylistSummaryDto,
  type TrackMeta,
} from "../api";
import { Artwork } from "../components/Artwork";
import { TrackRow } from "../components/TrackRow";

export interface LibraryViewProps {
  favorites: TrackMeta[];
  history: TrackMeta[];
  playlists: PlaylistSummaryDto[];
  currentTrack: TrackMeta | null;
  favoriteKeys: Set<string>;
  selectedPlaylistId: string | null;
  onSelectPlaylist: (id: string | null) => void;
  onPlayTrack: (t: TrackMeta) => void;
  onPlayNext: (t: TrackMeta) => void;
  onEnqueue: (t: TrackMeta) => void;
  onToggleFavorite: (t: TrackMeta) => void;
  onAddToPlaylist: (t: TrackMeta) => void;
  onOpenArtist: (name: string) => void;
  onOpenAlbum: (album: {
    title: string;
    artist: string;
    artworkUrl?: string | null;
    tracks: TrackMeta[];
  }) => void;
  onOpenCreatePlaylist: () => void;
  onOpenSpotifyImport: () => void;
  onRefreshState: () => void;
}

type LibraryTab = "overview" | "liked" | "recent" | "playlists" | "albums" | "artists";

interface AggregatedAlbum {
  key: string;
  title: string;
  artist: string;
  artworkUrl: string | null;
  tracks: TrackMeta[];
}

interface AggregatedArtist {
  key: string;
  name: string;
  artworkUrl: string | null;
  tracks: TrackMeta[];
}

const IMPORT_BANNER_DISMISSED_KEY = "softify_library_import_dismissed_v1";

const TABS: { id: LibraryTab; label: string }[] = [
  { id: "overview", label: "Overview" },
  { id: "liked", label: "Liked Songs" },
  { id: "recent", label: "Recently Played" },
  { id: "playlists", label: "Playlists" },
  { id: "albums", label: "Albums" },
  { id: "artists", label: "Artists" },
];

export function LibraryView({
  favorites,
  history,
  playlists,
  currentTrack,
  favoriteKeys,
  selectedPlaylistId,
  onSelectPlaylist,
  onPlayTrack,
  onPlayNext,
  onEnqueue,
  onToggleFavorite,
  onAddToPlaylist,
  onOpenArtist,
  onOpenAlbum,
  onOpenCreatePlaylist,
  onOpenSpotifyImport,
  onRefreshState,
}: LibraryViewProps) {
  const [activeTab, setActiveTab] = useState<LibraryTab>(
    selectedPlaylistId ? "playlists" : "overview",
  );
  const [libraryQuery, setLibraryQuery] = useState("");
  const [importBannerDismissed, setImportBannerDismissed] = useState<boolean>(() => {
    try {
      return localStorage.getItem(IMPORT_BANNER_DISMISSED_KEY) === "1";
    } catch {
      return false;
    }
  });

  // Playlist detail state
  const [playlistTracks, setPlaylistTracks] = useState<TrackMeta[]>([]);
  const [visiblePlaylistCount, setVisiblePlaylistCount] = useState(50);
  const [loadingPlaylist, setLoadingPlaylist] = useState(false);
  const [isRenaming, setIsRenaming] = useState(false);
  const [renameDraft, setRenameDraft] = useState("");
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [busyAction, setBusyAction] = useState(false);

  const selectedPlaylist = useMemo(
    () => playlists.find((p) => p.id === selectedPlaylistId) ?? null,
    [playlists, selectedPlaylistId],
  );

  useEffect(() => {
    if (selectedPlaylistId) {
      setActiveTab("playlists");
    }
  }, [selectedPlaylistId]);

  useEffect(() => {
    if (!selectedPlaylistId) {
      setPlaylistTracks([]);
      setVisiblePlaylistCount(50);
      setIsRenaming(false);
      setConfirmDelete(false);
      return;
    }
    setVisiblePlaylistCount(50);

    let cancelled = false;
    setLoadingPlaylist(true);
    setConfirmDelete(false);
    setIsRenaming(false);

    api
      .playlistTracks(selectedPlaylistId)
      .then((tracks) => {
        if (!cancelled) {
          setPlaylistTracks(tracks);
        }
      })
      .catch((err) => {
        if (!cancelled) {
          window.dispatchEvent(
            new CustomEvent("softify:toast", {
              detail: `Could not load playlist tracks: ${String(err)}`,
            }),
          );
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoadingPlaylist(false);
        }
      });

    return () => {
      cancelled = true;
    };
  }, [selectedPlaylistId]);

  useEffect(() => {
    if (selectedPlaylist) {
      setRenameDraft(selectedPlaylist.name);
    }
  }, [selectedPlaylist]);

  const normalizedQuery = libraryQuery.trim().toLowerCase();

  const filteredFavorites = useMemo(() => {
    if (!normalizedQuery) return favorites;
    return favorites.filter((t) => {
      const titleMatch = t.title.toLowerCase().includes(normalizedQuery);
      const artistMatch = trackArtist(t).toLowerCase().includes(normalizedQuery);
      const albumMatch = (t.album ?? "").toLowerCase().includes(normalizedQuery);
      return titleMatch || artistMatch || albumMatch;
    });
  }, [favorites, normalizedQuery]);

  const filteredHistory = useMemo(() => {
    if (!normalizedQuery) return history;
    return history.filter((t) => {
      const titleMatch = t.title.toLowerCase().includes(normalizedQuery);
      const artistMatch = trackArtist(t).toLowerCase().includes(normalizedQuery);
      const albumMatch = (t.album ?? "").toLowerCase().includes(normalizedQuery);
      return titleMatch || artistMatch || albumMatch;
    });
  }, [history, normalizedQuery]);

  const filteredPlaylists = useMemo(() => {
    if (!normalizedQuery) return playlists;
    return playlists.filter((p) => p.name.toLowerCase().includes(normalizedQuery));
  }, [playlists, normalizedQuery]);

  const aggregatedAlbums = useMemo<AggregatedAlbum[]>(() => {
    const map = new Map<string, AggregatedAlbum>();
    const seenTracksByAlbum = new Map<string, Set<string>>();

    const combined = [...favorites, ...history];
    for (const track of combined) {
      const albumTitle = track.album?.trim();
      if (!albumTitle) continue;

      const primaryArtist = track.artists[0]?.name?.trim() || trackArtist(track);
      const key = `${albumTitle.toLowerCase()}::${primaryArtist.toLowerCase()}`;
      const tKey = trackKey(track);

      let entry = map.get(key);
      if (!entry) {
        entry = {
          key,
          title: albumTitle,
          artist: primaryArtist,
          artworkUrl: track.artwork_url ?? null,
          tracks: [],
        };
        map.set(key, entry);
        seenTracksByAlbum.set(key, new Set<string>());
      }

      if (!entry.artworkUrl && track.artwork_url) {
        entry.artworkUrl = track.artwork_url;
      }

      const seen = seenTracksByAlbum.get(key)!;
      if (!seen.has(tKey)) {
        seen.add(tKey);
        entry.tracks.push(track);
      }
    }

    return Array.from(map.values());
  }, [favorites, history]);

  const filteredAlbums = useMemo(() => {
    if (!normalizedQuery) return aggregatedAlbums;
    return aggregatedAlbums.filter(
      (a) =>
        a.title.toLowerCase().includes(normalizedQuery) ||
        a.artist.toLowerCase().includes(normalizedQuery),
    );
  }, [aggregatedAlbums, normalizedQuery]);

  const aggregatedArtists = useMemo<AggregatedArtist[]>(() => {
    const map = new Map<string, AggregatedArtist>();
    const seenTracksByArtist = new Map<string, Set<string>>();

    const combined = [...favorites, ...history];
    for (const track of combined) {
      const primaryArtist = track.artists[0]?.name?.trim() || trackArtist(track);
      if (!primaryArtist || primaryArtist === "Unknown Artist") continue;

      const key = primaryArtist.toLowerCase();
      const tKey = trackKey(track);

      let entry = map.get(key);
      if (!entry) {
        entry = {
          key,
          name: primaryArtist,
          artworkUrl: track.artwork_url ?? null,
          tracks: [],
        };
        map.set(key, entry);
        seenTracksByArtist.set(key, new Set<string>());
      }

      if (!entry.artworkUrl && track.artwork_url) {
        entry.artworkUrl = track.artwork_url;
      }

      const seen = seenTracksByArtist.get(key)!;
      if (!seen.has(tKey)) {
        seen.add(tKey);
        entry.tracks.push(track);
      }
    }

    return Array.from(map.values());
  }, [favorites, history]);

  const filteredArtists = useMemo(() => {
    if (!normalizedQuery) return aggregatedArtists;
    return aggregatedArtists.filter((a) =>
      a.name.toLowerCase().includes(normalizedQuery),
    );
  }, [aggregatedArtists, normalizedQuery]);

  const dismissImportBanner = () => {
    setImportBannerDismissed(true);
    try {
      localStorage.setItem(IMPORT_BANNER_DISMISSED_KEY, "1");
    } catch {
      // Ignore storage quota / privacy mode errors
    }
  };

  const playTrackList = (tracks: TrackMeta[], shuffle = false) => {
    if (tracks.length === 0) return;
    api.playTracksBatch(tracks, shuffle).catch(() => {});
  };

  const handleRenameSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedPlaylist) return;
    const trimmed = renameDraft.trim();
    if (!trimmed || trimmed === selectedPlaylist.name) {
      setIsRenaming(false);
      setRenameDraft(selectedPlaylist.name);
      return;
    }
    setBusyAction(true);
    try {
      await api.renamePlaylist(selectedPlaylist.id, trimmed);
      setIsRenaming(false);
      onRefreshState();
      window.dispatchEvent(
        new CustomEvent("softify:toast", { detail: `Renamed playlist to "${trimmed}"` }),
      );
    } catch (err) {
      window.dispatchEvent(
        new CustomEvent("softify:toast", { detail: `Rename failed: ${String(err)}` }),
      );
    } finally {
      setBusyAction(false);
    }
  };

  const handleDeletePlaylist = async () => {
    if (!selectedPlaylist) return;
    setBusyAction(true);
    try {
      const deletedName = selectedPlaylist.name;
      await api.deletePlaylist(selectedPlaylist.id);
      onSelectPlaylist(null);
      onRefreshState();
      window.dispatchEvent(
        new CustomEvent("softify:toast", { detail: `Deleted "${deletedName}"` }),
      );
    } catch (err) {
      window.dispatchEvent(
        new CustomEvent("softify:toast", { detail: `Delete failed: ${String(err)}` }),
      );
    } finally {
      setBusyAction(false);
      setConfirmDelete(false);
    }
  };

  const handleRemoveFromPlaylist = async (track: TrackMeta) => {
    if (!selectedPlaylist) return;
    try {
      await api.removeFromPlaylist(selectedPlaylist.id, track);
      const tKey = trackKey(track);
      setPlaylistTracks((prev) => prev.filter((item) => trackKey(item) !== tKey));
      onRefreshState();
      window.dispatchEvent(
        new CustomEvent("softify:toast", {
          detail: `Removed "${track.title}" from ${selectedPlaylist.name}`,
        }),
      );
    } catch (err) {
      window.dispatchEvent(
        new CustomEvent("softify:toast", { detail: `Remove failed: ${String(err)}` }),
      );
    }
  };

  const handleTabChange = (tab: LibraryTab) => {
    setActiveTab(tab);
    if (tab !== "playlists" && selectedPlaylistId) {
      onSelectPlaylist(null);
    }
  };

  // Helper to render up to 2 subtle rounded artwork thumbnails on the right of bento stat cards
  const renderBentoThumbs = (
    items: Array<{ url?: string | null; title: string }>,
    fallbackIcon: React.ReactNode,
  ) => {
    const valid = items.slice(0, 2);
    if (valid.length === 0) {
      return (
        <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-xl border border-white/[0.08] bg-white/[0.04] text-[#71717A]">
          {fallbackIcon}
        </div>
      );
    }
    return (
      <div className="flex shrink-0 items-center -space-x-3">
        {valid.map((item, i) => (
          <div
            key={`${item.title}-${i}`}
            className={`relative overflow-hidden rounded-xl border border-white/[0.12] bg-[#09090B] shadow-md transition-transform duration-200 group-hover:scale-105 ${
              i === 0 ? "z-10" : "z-0 opacity-80"
            }`}
          >
            <Artwork
              url={item.url}
              title={item.title}
              sizeClass="w-11 h-11 sm:w-12 sm:h-12"
              roundedClass="rounded-xl"
            />
          </div>
        ))}
      </div>
    );
  };

  return (
    <div className="sf-view-enter mx-auto max-w-6xl space-y-6 px-4 sm:px-6 py-6 sm:py-7 pb-16">
      {/* Clean Library Display Header + Search Pill + Filter Chips */}
      <div className="space-y-4">
        <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <h1 className="type-heading text-3xl sm:text-4xl font-bold tracking-tight text-[#FAFAFA]">
            Library
          </h1>

          <div className="relative w-full sm:w-72 md:w-80">
            <Search className="w-4 h-4 text-[#71717A] absolute left-4 top-1/2 -translate-y-1/2 pointer-events-none" />
            <input
              type="text"
              value={libraryQuery}
              onChange={(e) => setLibraryQuery(e.target.value)}
              placeholder="Search your library"
              aria-label="Search your library"
              className="w-full pl-10 pr-9 py-2.5 rounded-full bg-[#161618] border border-white/[0.08] text-sm text-[#FAFAFA] placeholder:text-[#71717A] transition-all duration-200 focus:outline-none focus:border-white/[0.22] focus:bg-[#1C1C1F]"
            />
            {libraryQuery && (
              <button
                type="button"
                onClick={() => setLibraryQuery("")}
                className="absolute right-3 top-1/2 -translate-y-1/2 p-1 rounded-full text-[#71717A] hover:text-[#FAFAFA] transition-colors"
                aria-label="Clear library search"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            )}
          </div>
        </div>

        {/* Clean Filter Chips */}
        <div className="flex flex-wrap items-center gap-2">
          {TABS.map((tab) => {
            const active = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => handleTabChange(tab.id)}
                className={`px-3.5 py-1.5 rounded-full text-xs font-medium whitespace-nowrap transition-all duration-200 border ${
                  active
                    ? "bg-[#FAFAFA] text-[#09090B] border-[#FAFAFA] shadow-sm"
                    : "bg-[#161618] text-[#A1A1AA] border-white/[0.08] hover:border-white/[0.16] hover:bg-[#1C1C1F] hover:text-[#FAFAFA]"
                }`}
              >
                {tab.label}
              </button>
            );
          })}
        </div>
      </div>

      {/* TAB 1: OVERVIEW */}
      {activeTab === "overview" && (
        <div className="space-y-7">
          {/* Dismissible "Import your music here!" Bento Card */}
          {!importBannerDismissed && (
            <div className="relative rounded-2xl bg-[#161618] border border-white/[0.08] p-4 sm:p-5 transition-all duration-200 hover:border-white/[0.16]">
              <button
                type="button"
                onClick={dismissImportBanner}
                aria-label="Dismiss import card"
                className="absolute right-3.5 top-3.5 flex h-7 w-7 items-center justify-center rounded-full text-[#71717A] hover:bg-white/[0.06] hover:text-[#FAFAFA] transition-colors"
              >
                <X className="h-4 w-4" />
              </button>

              <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between pr-8">
                <div className="space-y-1">
                  <h2 className="type-heading text-base sm:text-lg font-semibold text-[#FAFAFA]">
                    Import your music here!
                  </h2>
                  <p className="type-body text-xs sm:text-sm text-[#A1A1AA]">
                    Bring your playlists and saved tracks from Spotify, YouTube Music, or any playlist link.
                  </p>
                </div>

                <button
                  type="button"
                  onClick={onOpenSpotifyImport}
                  className="inline-flex w-fit items-center gap-2.5 rounded-xl border border-white/[0.08] bg-[#09090B]/70 px-3.5 py-2 text-xs font-medium text-[#FAFAFA] hover:border-white/[0.18] hover:bg-[#1C1C1F] transition-all duration-200"
                >
                  <span className="flex items-center gap-1.5">
                    {/* Spotify Badge */}
                    <span
                      title="Spotify"
                      className="flex h-6 w-6 items-center justify-center rounded-full bg-[#1DB954]/15 text-[#1DB954]"
                    >
                      <svg viewBox="0 0 24 24" className="h-3.5 w-3.5 fill-current" aria-hidden="true">
                        <path d="M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm4.59 14.42a.62.62 0 0 1-.86.21c-2.36-1.44-5.33-1.77-8.83-.97a.62.62 0 1 1-.28-1.21c3.83-.88 7.11-.5 9.76 1.12.29.18.38.56.21.85zm1.22-2.72a.78.78 0 0 1-1.07.26c-2.7-1.66-6.82-2.14-10.01-1.17a.78.78 0 0 1-.46-1.49c3.65-1.11 8.18-.57 11.28 1.33.36.22.48.7.26 1.07zm.11-2.83c-3.24-1.92-8.58-2.1-11.67-1.16a.93.93 0 1 1-.54-1.78c3.55-1.08 9.45-.87 13.18 1.34a.93.93 0 0 1-.97 1.6z" />
                      </svg>
                    </span>
                    {/* YouTube Music Badge */}
                    <span
                      title="YouTube Music"
                      className="flex h-6 w-6 items-center justify-center rounded-full bg-[#FF0000]/15 text-[#FF4E45]"
                    >
                      <svg viewBox="0 0 24 24" className="h-3.5 w-3.5 fill-current" aria-hidden="true">
                        <path d="M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 14.5a4.5 4.5 0 1 1 0-9 4.5 4.5 0 0 1 0 9zm-1.5-6.6v4.2l3.6-2.1-3.6-2.1z" />
                      </svg>
                    </span>
                    {/* Playlist Link Badge */}
                    <span
                      title="Playlist Link"
                      className="flex h-6 w-6 items-center justify-center rounded-full bg-white/[0.08] text-[#FAFAFA]"
                    >
                      <Link2 className="h-3.5 w-3.5" />
                    </span>
                  </span>
                  <span>Import</span>
                </button>
              </div>
            </div>
          )}

          {/* 2-Column Bento Stats / Navigation Grid */}
          <div className="grid grid-cols-2 gap-3 sm:gap-4">
            {/* Songs / Liked */}
            <button
              type="button"
              onClick={() => handleTabChange("liked")}
              className="group flex items-center justify-between gap-3 rounded-2xl bg-[#161618] border border-white/[0.08] p-4 sm:p-5 text-left transition-all duration-200 hover:border-white/[0.16] hover:bg-[#1C1C1F]"
            >
              <div className="min-w-0">
                <p className="type-heading text-2xl sm:text-3xl font-bold tracking-tight text-[#FAFAFA]">
                  {favorites.length}
                </p>
                <p className="type-body text-xs sm:text-sm font-medium text-[#A1A1AA] mt-0.5 truncate">
                  Songs / Liked
                </p>
              </div>
              {renderBentoThumbs(
                favorites.slice(0, 2).map((t) => ({ url: t.artwork_url, title: t.title })),
                <Heart className="h-5 w-5" />,
              )}
            </button>

            {/* Playlists */}
            <button
              type="button"
              onClick={() => handleTabChange("playlists")}
              className="group flex items-center justify-between gap-3 rounded-2xl bg-[#161618] border border-white/[0.08] p-4 sm:p-5 text-left transition-all duration-200 hover:border-white/[0.16] hover:bg-[#1C1C1F]"
            >
              <div className="min-w-0">
                <p className="type-heading text-2xl sm:text-3xl font-bold tracking-tight text-[#FAFAFA]">
                  {playlists.length}
                </p>
                <p className="type-body text-xs sm:text-sm font-medium text-[#A1A1AA] mt-0.5 truncate">
                  Playlists
                </p>
              </div>
              {renderBentoThumbs(
                playlists.slice(0, 2).map((p) => ({ url: p.artwork_url, title: p.name })),
                <ListMusic className="h-5 w-5" />,
              )}
            </button>

            {/* Albums */}
            <button
              type="button"
              onClick={() => handleTabChange("albums")}
              className="group flex items-center justify-between gap-3 rounded-2xl bg-[#161618] border border-white/[0.08] p-4 sm:p-5 text-left transition-all duration-200 hover:border-white/[0.16] hover:bg-[#1C1C1F]"
            >
              <div className="min-w-0">
                <p className="type-heading text-2xl sm:text-3xl font-bold tracking-tight text-[#FAFAFA]">
                  {aggregatedAlbums.length}
                </p>
                <p className="type-body text-xs sm:text-sm font-medium text-[#A1A1AA] mt-0.5 truncate">
                  Albums
                </p>
              </div>
              {renderBentoThumbs(
                aggregatedAlbums.slice(0, 2).map((a) => ({ url: a.artworkUrl, title: a.title })),
                <Disc3 className="h-5 w-5" />,
              )}
            </button>

            {/* Artists */}
            <button
              type="button"
              onClick={() => handleTabChange("artists")}
              className="group flex items-center justify-between gap-3 rounded-2xl bg-[#161618] border border-white/[0.08] p-4 sm:p-5 text-left transition-all duration-200 hover:border-white/[0.16] hover:bg-[#1C1C1F]"
            >
              <div className="min-w-0">
                <p className="type-heading text-2xl sm:text-3xl font-bold tracking-tight text-[#FAFAFA]">
                  {aggregatedArtists.length}
                </p>
                <p className="type-body text-xs sm:text-sm font-medium text-[#A1A1AA] mt-0.5 truncate">
                  Artists
                </p>
              </div>
              {renderBentoThumbs(
                aggregatedArtists.slice(0, 2).map((a) => ({ url: a.artworkUrl, title: a.name })),
                <User className="h-5 w-5" />,
              )}
            </button>

            {/* Recently played */}
            <button
              type="button"
              onClick={() => handleTabChange("recent")}
              className="group col-span-2 flex items-center justify-between gap-3 rounded-2xl bg-[#161618] border border-white/[0.08] p-4 sm:p-5 text-left transition-all duration-200 hover:border-white/[0.16] hover:bg-[#1C1C1F]"
            >
              <div className="min-w-0">
                <p className="type-heading text-2xl sm:text-3xl font-bold tracking-tight text-[#FAFAFA]">
                  {history.length}
                </p>
                <p className="type-body text-xs sm:text-sm font-medium text-[#A1A1AA] mt-0.5 truncate">
                  Recently played
                </p>
              </div>
              {renderBentoThumbs(
                history.slice(0, 2).map((t) => ({ url: t.artwork_url, title: t.title })),
                <Clock3 className="h-5 w-5" />,
              )}
            </button>
          </div>

          {/* Quick Playlists Section */}
          <section className="space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h2 className="type-heading text-base sm:text-lg font-semibold text-[#FAFAFA]">
                Your Playlists
              </h2>
              <div className="flex flex-wrap items-center gap-2">
                <button
                  type="button"
                  onClick={onOpenSpotifyImport}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full text-xs font-medium bg-[#161618] text-[#A1A1AA] hover:text-[#FAFAFA] border border-white/[0.08] hover:border-white/[0.16] transition-all duration-200"
                >
                  <Sparkles className="w-3.5 h-3.5 text-[#FAFAFA]" />
                  Import from Spotify
                </button>
                <button
                  type="button"
                  onClick={onOpenCreatePlaylist}
                  className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white transition-colors"
                >
                  <Plus className="w-3.5 h-3.5" />
                  New Playlist
                </button>
              </div>
            </div>

            {filteredPlaylists.length === 0 ? (
              <div className="p-8 rounded-2xl bg-[#161618] border border-white/[0.08] text-center">
                <Library className="w-8 h-8 text-[#71717A] mx-auto mb-2" />
                <p className="type-body text-sm text-[#A1A1AA]">
                  {playlists.length === 0
                    ? "No playlists yet. Create your first mix or bring one over from Spotify."
                    : "No playlists match your search."}
                </p>
              </div>
            ) : (
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-3.5">
                {filteredPlaylists.slice(0, 4).map((playlist) => (
                  <button
                    key={playlist.id}
                    type="button"
                    onClick={() => {
                      onSelectPlaylist(playlist.id);
                      setActiveTab("playlists");
                    }}
                    className="group text-left p-3.5 rounded-2xl bg-[#161618] border border-white/[0.08] hover:bg-[#1C1C1F] hover:border-white/[0.16] transition-all duration-200"
                  >
                    <Artwork
                      url={playlist.artwork_url}
                      title={playlist.name}
                      sizeClass="w-full aspect-square"
                      roundedClass="rounded-xl mb-3"
                      showVinylAccent
                    />
                    <p className="text-sm font-medium text-[#FAFAFA] truncate">
                      {playlist.name}
                    </p>
                    <p className="type-meta text-xs text-[#71717A] mt-0.5">
                      {playlist.track_count}{" "}
                      {playlist.track_count === 1 ? "track" : "tracks"}
                    </p>
                  </button>
                ))}
              </div>
            )}
          </section>

          {/* Recent Tracks */}
          <section className="space-y-3">
            <div className="flex items-center justify-between">
              <h2 className="type-heading text-base sm:text-lg font-semibold text-[#FAFAFA]">
                Jump Back In
              </h2>
              {history.length > 5 && (
                <button
                  type="button"
                  onClick={() => handleTabChange("recent")}
                  className="text-xs font-medium text-[#A1A1AA] hover:text-[#FAFAFA] hover:underline"
                >
                  View all history
                </button>
              )}
            </div>

            {filteredHistory.length === 0 ? (
              <div className="p-6 rounded-2xl bg-[#161618] border border-white/[0.08] text-center">
                <p className="type-body text-sm text-[#A1A1AA]">
                  {history.length === 0
                    ? "Tracks you listen to will appear here."
                    : "No recent tracks match your search."}
                </p>
              </div>
            ) : (
              <div className="rounded-2xl bg-[#161618] border border-white/[0.08] p-2 space-y-0.5">
                {Array.from(
                  new Map(filteredHistory.map((t) => [trackKey(t), t])).values()
                )
                  .slice(0, 6)
                  .map((track, idx) => (
                    <TrackRow
                      key={`${trackKey(track)}-${idx}`}
                      track={track}
                      index={idx}
                      isFavorite={favoriteKeys.has(trackKey(track))}
                      isCurrent={
                        currentTrack ? trackKey(currentTrack) === trackKey(track) : false
                      }
                      onPlay={onPlayTrack}
                      onPlayNext={onPlayNext}
                      onEnqueue={onEnqueue}
                      onToggleFavorite={onToggleFavorite}
                      onAddToPlaylist={onAddToPlaylist}
                      onArtistClick={onOpenArtist}
                    />
                  ))}
              </div>
            )}
          </section>
        </div>
      )}

      {/* TAB 2: LIKED SONGS */}
      {activeTab === "liked" && (
        <div className="space-y-5">
          <div className="rounded-2xl p-5 sm:p-7 bg-[#161618] border border-white/[0.08] flex flex-col sm:flex-row sm:items-center justify-between gap-5">
            <div className="flex items-center gap-4 min-w-0">
              <div className="w-16 h-16 sm:w-20 sm:h-20 rounded-2xl bg-white/[0.06] border border-white/[0.12] flex items-center justify-center shrink-0">
                <Heart className="w-8 h-8 text-[#FAFAFA] fill-[#FAFAFA]" />
              </div>
              <div className="min-w-0">
                <p className="type-meta text-[11px] uppercase tracking-[0.14em] text-[#71717A]">
                  Personal Favorites
                </p>
                <h2 className="type-heading text-2xl font-semibold text-[#FAFAFA] mt-0.5">
                  Liked Songs
                </h2>
                <p className="type-meta text-xs text-[#A1A1AA] mt-1">
                  {favorites.length} {favorites.length === 1 ? "song" : "songs"}
                </p>
              </div>
            </div>

            <div className="flex flex-wrap items-center gap-2.5">
              <button
                type="button"
                disabled={filteredFavorites.length === 0}
                onClick={() => playTrackList(filteredFavorites, false)}
                className="inline-flex items-center gap-2 px-4 py-2.5 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white transition-colors disabled:opacity-40"
              >
                <Play className="w-3.5 h-3.5 fill-current" />
                Play All
              </button>
              <button
                type="button"
                disabled={filteredFavorites.length === 0}
                onClick={() => playTrackList(filteredFavorites, true)}
                className="inline-flex items-center gap-2 px-4 py-2.5 rounded-full text-xs font-medium bg-[#09090B] text-[#FAFAFA] border border-white/[0.12] hover:bg-[#1C1C1F] transition-colors disabled:opacity-40"
              >
                <Shuffle className="w-3.5 h-3.5" />
                Shuffle
              </button>
            </div>
          </div>

          {/* Track List */}
          {filteredFavorites.length === 0 ? (
            <div className="p-10 rounded-2xl bg-[#161618] border border-white/[0.08] text-center">
              <Heart className="w-8 h-8 text-[#71717A] mx-auto mb-2" />
              <p className="type-body text-sm text-[#A1A1AA]">
                {favorites.length === 0
                  ? "Tap the heart on any track to save it here."
                  : "No liked songs match your filter."}
              </p>
            </div>
          ) : (
            <div className="rounded-2xl bg-[#161618] border border-white/[0.08] p-2 space-y-0.5">
              {filteredFavorites.map((track, idx) => {
                const key = trackKey(track);
                const isCurrent = Boolean(currentTrack && trackKey(currentTrack) === key);
                return (
                  <TrackRow
                    key={key}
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
      )}

      {/* TAB 3: RECENTLY PLAYED */}
      {activeTab === "recent" && (
        <div className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 className="type-heading text-base sm:text-lg font-semibold text-[#FAFAFA]">
                Listening Timeline
              </h2>
              <p className="type-body text-xs text-[#A1A1AA]">
                Your recent sessions in chronological order
              </p>
            </div>
            {filteredHistory.length > 0 && (
              <button
                type="button"
                onClick={() => playTrackList(filteredHistory, false)}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full text-xs font-medium bg-[#161618] text-[#FAFAFA] border border-white/[0.08] hover:border-white/[0.16] hover:bg-[#1C1C1F] transition-all duration-200"
              >
                <Play className="w-3.5 h-3.5 fill-current text-[#FAFAFA]" />
                Replay Recent
              </button>
            )}
          </div>

          {filteredHistory.length === 0 ? (
            <div className="p-10 rounded-2xl bg-[#161618] border border-white/[0.08] text-center">
              <Clock3 className="w-8 h-8 text-[#71717A] mx-auto mb-2" />
              <p className="type-body text-sm text-[#A1A1AA]">
                {history.length === 0
                  ? "Your listening history is empty. Start playing a track to begin your timeline."
                  : "No recent tracks match your filter."}
              </p>
            </div>
          ) : (
            <div className="relative pl-5 space-y-2.5 before:content-[''] before:absolute before:left-[9px] before:top-4 before:bottom-4 before:w-px before:bg-white/[0.08]">
              {filteredHistory.map((track, idx) => {
                const key = trackKey(track);
                const isCurrent =
                  currentTrack !== null && trackKey(currentTrack) === key;
                const isFav = favoriteKeys.has(key);
                const artistName = track.artists[0]?.name;

                return (
                  <div key={`${key}-${idx}`} className="relative">
                    <span
                      className={`absolute -left-5 top-1/2 -translate-y-1/2 w-2.5 h-2.5 rounded-full border-2 ${
                        isCurrent
                          ? "bg-[#FAFAFA] border-[#FAFAFA]"
                          : "bg-[#09090B] border-white/[0.2]"
                      }`}
                    />
                    <div
                      onClick={() => onPlayTrack(track)}
                      className={`flex items-center gap-3 p-3 rounded-2xl border transition-all duration-200 cursor-pointer ${
                        isCurrent
                          ? "bg-[#1C1C1F] border-white/[0.24]"
                          : "bg-[#161618] border-white/[0.08] hover:border-white/[0.16] hover:bg-[#1C1C1F]"
                      }`}
                    >
                      <Artwork
                        url={track.artwork_url}
                        title={track.title}
                        sizeClass="w-11 h-11"
                        roundedClass="rounded-xl"
                      />
                      <div className="min-w-0 flex-1">
                        <p className="text-sm font-medium text-[#FAFAFA] truncate">
                          {track.title}
                        </p>
                        {artistName ? (
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              onOpenArtist(artistName);
                            }}
                            className="text-xs text-[#A1A1AA] hover:text-[#FAFAFA] hover:underline truncate text-left block max-w-full"
                          >
                            {trackArtist(track)}
                          </button>
                        ) : (
                          <p className="text-xs text-[#A1A1AA] truncate">
                            {trackArtist(track)}
                          </p>
                        )}
                      </div>

                      <span className="type-meta hidden sm:inline-block text-xs text-[#71717A]">
                        {formatMs(track.duration_ms)}
                      </span>

                      <div
                        className="flex items-center gap-0.5 sm:gap-1 shrink-0"
                        onClick={(e) => e.stopPropagation()}
                      >
                        <button
                          type="button"
                          title="Play Next"
                          onClick={() => onPlayNext(track)}
                          className="p-1.5 sm:p-2 rounded-full text-[#A1A1AA] hover:text-[#FAFAFA] hover:bg-white/[0.06]"
                        >
                          <ListPlus className="w-4 h-4" />
                        </button>
                        <button
                          type="button"
                          title="Add to Queue"
                          onClick={() => onEnqueue(track)}
                          className="hidden sm:inline-flex p-2 rounded-full text-[#A1A1AA] hover:text-[#FAFAFA] hover:bg-white/[0.06]"
                        >
                          <ListEnd className="w-4 h-4" />
                        </button>
                        <button
                          type="button"
                          title="Add to Playlist"
                          onClick={() => onAddToPlaylist(track)}
                          className="p-1.5 sm:p-2 rounded-full text-[#A1A1AA] hover:text-[#FAFAFA] hover:bg-white/[0.06]"
                        >
                          <Plus className="w-4 h-4" />
                        </button>
                        <button
                          type="button"
                          title="Toggle Favorite"
                          onClick={() => onToggleFavorite(track)}
                          className="p-1.5 sm:p-2 rounded-full hover:bg-white/[0.06]"
                        >
                          <Heart
                            className={`w-4 h-4 ${
                              isFav
                                ? "fill-[#FAFAFA] text-[#FAFAFA]"
                                : "text-[#A1A1AA]"
                            }`}
                          />
                        </button>
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}

      {/* TAB 4: PLAYLISTS (Grid or Inline Playlist Detail View) */}
      {activeTab === "playlists" && (
        <>
          {selectedPlaylist ? (
            <div className="space-y-5 sf-fade-in">
              <button
                type="button"
                onClick={() => onSelectPlaylist(null)}
                className="inline-flex items-center gap-1.5 rounded-full border border-white/[0.08] bg-[#161618] px-3.5 py-1.5 text-xs font-medium text-[#A1A1AA] hover:border-white/[0.16] hover:bg-[#1C1C1F] hover:text-[#FAFAFA] transition-all duration-200"
              >
                <ArrowLeft className="w-3.5 h-3.5" />
                All Playlists
              </button>

              {/* Playlist Detail Header */}
              <div className="rounded-2xl p-5 sm:p-7 bg-[#161618] border border-white/[0.08] flex flex-col sm:flex-row sm:items-center justify-between gap-5">
                <div className="flex items-center gap-4 sm:gap-5 min-w-0">
                  <Artwork
                    url={
                      selectedPlaylist.artwork_url ??
                      playlistTracks[0]?.artwork_url
                    }
                    title={selectedPlaylist.name}
                    sizeClass="w-20 h-20 sm:w-24 sm:h-24"
                    roundedClass="rounded-xl"
                    showVinylAccent
                  />
                  <div className="min-w-0 flex-1">
                    <p className="type-meta text-[11px] uppercase tracking-[0.14em] text-[#71717A]">
                      Playlist
                    </p>

                    {isRenaming ? (
                      <form
                        onSubmit={handleRenameSubmit}
                        className="flex items-center gap-2 mt-1"
                      >
                        <input
                          type="text"
                          value={renameDraft}
                          onChange={(e) => setRenameDraft(e.target.value)}
                          autoFocus
                          disabled={busyAction}
                          className="px-3 py-1.5 rounded-xl bg-[#09090B] border border-white/[0.24] text-base font-medium text-[#FAFAFA] focus:outline-none min-w-0 w-full max-w-xs"
                        />
                        <button
                          type="submit"
                          disabled={busyAction}
                          className="p-2 rounded-xl bg-[#FAFAFA] text-[#09090B]"
                          title="Save name"
                        >
                          <Check className="w-4 h-4" />
                        </button>
                        <button
                          type="button"
                          onClick={() => {
                            setIsRenaming(false);
                            setRenameDraft(selectedPlaylist.name);
                          }}
                          className="p-2 rounded-xl bg-[#09090B] text-[#A1A1AA] border border-white/[0.08]"
                          title="Cancel"
                        >
                          <X className="w-4 h-4" />
                        </button>
                      </form>
                    ) : (
                      <div className="flex items-center gap-2 mt-0.5 min-w-0">
                        <h2 className="type-heading text-2xl font-semibold text-[#FAFAFA] truncate">
                          {selectedPlaylist.name}
                        </h2>
                        <button
                          type="button"
                          onClick={() => setIsRenaming(true)}
                          className="p-1.5 shrink-0 rounded-full text-[#71717A] hover:text-[#FAFAFA] hover:bg-white/[0.06]"
                          title="Rename playlist"
                        >
                          <Pencil className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    )}

                    <p className="type-meta text-xs text-[#A1A1AA] mt-1">
                      {playlistTracks.length}{" "}
                      {playlistTracks.length === 1 ? "track" : "tracks"}
                    </p>
                  </div>
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  <button
                    type="button"
                    disabled={playlistTracks.length === 0}
                    onClick={() => playTrackList(playlistTracks, false)}
                    className="inline-flex items-center gap-2 px-4 py-2.5 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white transition-colors disabled:opacity-40"
                  >
                    <Play className="w-3.5 h-3.5 fill-current" />
                    Play All
                  </button>
                  <button
                    type="button"
                    disabled={playlistTracks.length === 0}
                    onClick={() => playTrackList(playlistTracks, true)}
                    className="inline-flex items-center gap-2 px-4 py-2.5 rounded-full text-xs font-medium bg-[#09090B] text-[#FAFAFA] border border-white/[0.12] hover:bg-[#1C1C1F] transition-colors disabled:opacity-40"
                  >
                    <Shuffle className="w-3.5 h-3.5" />
                    Shuffle
                  </button>

                  {confirmDelete ? (
                    <div className="inline-flex items-center gap-1.5 px-2 py-1 rounded-full bg-[#09090B] border border-red-500/40">
                      <button
                        type="button"
                        disabled={busyAction}
                        onClick={handleDeletePlaylist}
                        className="px-3 py-1 rounded-full text-xs font-medium bg-red-500 text-white"
                      >
                        Confirm Delete
                      </button>
                      <button
                        type="button"
                        disabled={busyAction}
                        onClick={() => setConfirmDelete(false)}
                        className="px-2.5 py-1 rounded-full text-xs text-[#A1A1AA] hover:text-[#FAFAFA]"
                      >
                        Cancel
                      </button>
                    </div>
                  ) : (
                    <button
                      type="button"
                      onClick={() => setConfirmDelete(true)}
                      className="inline-flex items-center gap-1.5 px-3.5 py-2.5 rounded-full text-xs font-medium bg-[#09090B] text-[#A1A1AA] hover:text-red-400 border border-white/[0.08] transition-colors"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                      Delete Playlist
                    </button>
                  )}
                </div>
              </div>

              {/* Playlist Tracks */}
              {loadingPlaylist ? (
                <div className="p-8 rounded-2xl bg-[#161618] border border-white/[0.08] text-center text-xs text-[#71717A]">
                  Loading tracks…
                </div>
              ) : playlistTracks.length === 0 ? (
                <div className="p-10 rounded-2xl bg-[#161618] border border-white/[0.08] text-center">
                  <ListMusic className="w-8 h-8 text-[#71717A] mx-auto mb-2" />
                  <p className="type-body text-sm text-[#A1A1AA]">
                    This playlist is empty. Add songs from Search or your Library.
                  </p>
                </div>
              ) : (
                <div className="rounded-2xl bg-[#161618] border border-white/[0.08] p-2 space-y-0.5">
                  {playlistTracks.slice(0, visiblePlaylistCount).map((track, idx) => {
                    const key = trackKey(track);
                    const isCurrent = Boolean(currentTrack && trackKey(currentTrack) === key);
                    return (
                      <TrackRow
                        key={key}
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
                        extraAction={
                          <button
                            type="button"
                            title="Remove from playlist"
                            aria-label="Remove from playlist"
                            onClick={() => handleRemoveFromPlaylist(track)}
                            className="flex h-7 w-7 items-center justify-center rounded-full text-[#71717A] hover:bg-white/[0.06] hover:text-red-400"
                          >
                            <Trash2 className="h-3.5 w-3.5" />
                          </button>
                        }
                      />
                    );
                  })}
                  {playlistTracks.length > visiblePlaylistCount && (
                    <div className="pt-2 pb-1 flex justify-center gap-2">
                      <button
                        type="button"
                        onClick={() => setVisiblePlaylistCount((c) => c + 80)}
                        className="rounded-full border border-white/[0.1] bg-white/[0.04] px-4 py-1.5 text-xs font-medium text-[#E4E4E7] hover:bg-white/[0.08]"
                      >
                        Show more ({playlistTracks.length - visiblePlaylistCount} remaining)
                      </button>
                      <button
                        type="button"
                        onClick={() => setVisiblePlaylistCount(playlistTracks.length)}
                        className="rounded-full border border-white/[0.08] px-4 py-1.5 text-xs text-[#A1A1AA] hover:text-[#FAFAFA]"
                      >
                        Show all
                      </button>
                    </div>
                  )}
                </div>
              )}
            </div>
          ) : (
            <div className="space-y-5">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="type-heading text-base sm:text-lg font-semibold text-[#FAFAFA]">
                    All Playlists
                  </h2>
                  <p className="type-body text-xs text-[#A1A1AA]">
                    {filteredPlaylists.length}{" "}
                    {filteredPlaylists.length === 1 ? "playlist" : "playlists"} in your
                    collection
                  </p>
                </div>
                <div className="flex flex-wrap items-center gap-2">
                  <button
                    type="button"
                    onClick={onOpenSpotifyImport}
                    className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full text-xs font-medium bg-[#161618] text-[#A1A1AA] hover:text-[#FAFAFA] border border-white/[0.08] hover:border-white/[0.16] transition-all duration-200"
                  >
                    <Sparkles className="w-3.5 h-3.5 text-[#FAFAFA]" />
                    Import from Spotify
                  </button>
                  <button
                    type="button"
                    onClick={onOpenCreatePlaylist}
                    className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white transition-colors"
                  >
                    <Plus className="w-3.5 h-3.5" />
                    New Playlist
                  </button>
                </div>
              </div>

              {filteredPlaylists.length === 0 ? (
                <div className="p-10 rounded-2xl bg-[#161618] border border-white/[0.08] text-center">
                  <ListMusic className="w-9 h-9 text-[#71717A] mx-auto mb-2" />
                  <p className="type-body text-sm text-[#A1A1AA]">
                    {playlists.length === 0
                      ? "Create a playlist or import your favorites from Spotify to get started."
                      : "No playlists match your search."}
                  </p>
                </div>
              ) : (
                <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-3.5 sm:gap-4">
                  {filteredPlaylists.map((playlist) => (
                    <button
                      key={playlist.id}
                      type="button"
                      onClick={() => onSelectPlaylist(playlist.id)}
                      className="group text-left p-3.5 sm:p-4 rounded-2xl bg-[#161618] border border-white/[0.08] hover:bg-[#1C1C1F] hover:border-white/[0.16] transition-all duration-200"
                    >
                      <Artwork
                        url={playlist.artwork_url}
                        title={playlist.name}
                        sizeClass="w-full aspect-square"
                        roundedClass="rounded-xl mb-3"
                        showVinylAccent
                      />
                      <p className="text-sm font-semibold text-[#FAFAFA] truncate">
                        {playlist.name}
                      </p>
                      <p className="type-meta text-xs text-[#71717A] mt-1">
                        {playlist.track_count}{" "}
                        {playlist.track_count === 1 ? "track" : "tracks"}
                      </p>
                    </button>
                  ))}
                </div>
              )}
            </div>
          )}
        </>
      )}

      {/* TAB 5: ALBUMS */}
      {activeTab === "albums" && (
        <div className="space-y-4">
          <div>
            <h2 className="type-heading text-base sm:text-lg font-semibold text-[#FAFAFA]">
              Saved &amp; Played Albums
            </h2>
            <p className="type-body text-xs text-[#A1A1AA]">
              Grouped from your liked songs and recent listening
            </p>
          </div>

          {filteredAlbums.length === 0 ? (
            <div className="p-10 rounded-2xl bg-[#161618] border border-white/[0.08] text-center">
              <Disc3 className="w-9 h-9 text-[#71717A] mx-auto mb-2" />
              <p className="type-body text-sm text-[#A1A1AA]">
                {aggregatedAlbums.length === 0
                  ? "Albums from your liked and played tracks will appear here."
                  : "No albums match your search."}
              </p>
            </div>
          ) : (
            <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-3.5 sm:gap-4">
              {filteredAlbums.map((album) => (
                <button
                  key={album.key}
                  type="button"
                  onClick={() =>
                    onOpenAlbum({
                      title: album.title,
                      artist: album.artist,
                      artworkUrl: album.artworkUrl,
                      tracks: album.tracks,
                    })
                  }
                  className="group text-left p-3.5 sm:p-4 rounded-2xl bg-[#161618] border border-white/[0.08] hover:bg-[#1C1C1F] hover:border-white/[0.16] transition-all duration-200"
                >
                  <Artwork
                    url={album.artworkUrl}
                    title={album.title}
                    sizeClass="w-full aspect-square"
                    roundedClass="rounded-xl mb-3"
                    showVinylAccent
                  />
                  <p className="text-sm font-semibold text-[#FAFAFA] truncate">
                    {album.title}
                  </p>
                  <p className="text-xs text-[#A1A1AA] truncate mt-0.5">
                    {album.artist}
                  </p>
                  <p className="type-meta text-[11px] text-[#71717A] mt-1">
                    {album.tracks.length}{" "}
                    {album.tracks.length === 1 ? "track" : "tracks"}
                  </p>
                </button>
              ))}
            </div>
          )}
        </div>
      )}

      {/* TAB 6: ARTISTS */}
      {activeTab === "artists" && (
        <div className="space-y-4">
          <div>
            <h2 className="type-heading text-base sm:text-lg font-semibold text-[#FAFAFA]">
              Artists
            </h2>
            <p className="type-body text-xs text-[#A1A1AA]">
              From your liked songs and recent listening
            </p>
          </div>

          {filteredArtists.length === 0 ? (
            <div className="p-10 rounded-2xl bg-[#161618] border border-white/[0.08] text-center">
              <User className="w-9 h-9 text-[#71717A] mx-auto mb-2" />
              <p className="type-body text-sm text-[#A1A1AA]">
                {aggregatedArtists.length === 0
                  ? "Artists from your liked and played tracks will appear here."
                  : "No artists match your search."}
              </p>
            </div>
          ) : (
            <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-3.5 sm:gap-4">
              {filteredArtists.map((artist) => (
                <button
                  key={artist.key}
                  type="button"
                  onClick={() => onOpenArtist(artist.name)}
                  className="group text-left p-3.5 sm:p-4 rounded-2xl bg-[#161618] border border-white/[0.08] hover:bg-[#1C1C1F] hover:border-white/[0.16] transition-all duration-200"
                >
                  <Artwork
                    url={artist.artworkUrl}
                    title={artist.name}
                    sizeClass="w-full aspect-square"
                    roundedClass="rounded-full mb-3"
                  />
                  <p className="text-sm font-semibold text-[#FAFAFA] truncate text-center">
                    {artist.name}
                  </p>
                  <p className="type-meta text-[11px] text-[#71717A] mt-1 text-center">
                    {artist.tracks.length}{" "}
                    {artist.tracks.length === 1 ? "track" : "tracks"}
                  </p>
                </button>
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
