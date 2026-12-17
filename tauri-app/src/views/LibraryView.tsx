import React, { useEffect, useMemo, useState } from "react";
import {
  ArrowLeft,
  Check,
  Clock3,
  Disc3,
  Heart,
  Library,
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

type LibraryTab = "overview" | "liked" | "recent" | "playlists" | "albums";

interface AggregatedAlbum {
  key: string;
  title: string;
  artist: string;
  artworkUrl: string | null;
  tracks: TrackMeta[];
}

const TABS: { id: LibraryTab; label: string }[] = [
  { id: "overview", label: "Overview" },
  { id: "liked", label: "Liked" },
  { id: "recent", label: "Recent" },
  { id: "playlists", label: "Playlists" },
  { id: "albums", label: "Albums" },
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
  const [likedQuery, setLikedQuery] = useState("");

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

  const filteredFavorites = useMemo(() => {
    const q = likedQuery.trim().toLowerCase();
    if (!q) return favorites;
    return favorites.filter((t) => {
      const titleMatch = t.title.toLowerCase().includes(q);
      const artistMatch = trackArtist(t).toLowerCase().includes(q);
      const albumMatch = (t.album ?? "").toLowerCase().includes(q);
      return titleMatch || artistMatch || albumMatch;
    });
  }, [favorites, likedQuery]);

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

  return (
    <div className="sf-view-enter mx-auto max-w-6xl space-y-6 px-4 sm:px-6 py-6 sm:py-7 pb-16">
      {/* Header + Segmented Pill Tabs */}
      <div className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p className="type-meta text-[11px] uppercase tracking-[0.18em] text-[#71717A]">
            Your Listening Space
          </p>
          <h1 className="type-heading text-3xl sm:text-4xl font-semibold tracking-tight text-[#FAFAFA] mt-1">
            Collection
          </h1>
        </div>

        <div className="flex flex-wrap items-center gap-1 p-1 rounded-2xl sm:rounded-full bg-[#111114] border border-white/[0.08] w-fit max-w-full">
          {TABS.map((tab) => {
            const active = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => handleTabChange(tab.id)}
                className={`px-3.5 py-1.5 rounded-full text-xs font-medium whitespace-nowrap transition-colors ${
                  active
                    ? "bg-[#FAFAFA] text-[#09090B] shadow-sm"
                    : "text-[#A1A1AA] hover:text-[#FAFAFA]"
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
        <div className="space-y-8">
          {/* 3-Card Summary Bento */}
          <div className="grid grid-cols-3 gap-2.5 sm:gap-4">
            <button
              type="button"
              onClick={() => handleTabChange("liked")}
              className="text-left p-3.5 sm:p-5 rounded-2xl bg-gradient-to-br from-[#18181C] to-[#111114] border border-white/[0.08] hover:border-white/[0.16] transition-all"
            >
              <div className="flex items-center justify-between">
                <span className="w-8 h-8 sm:w-10 sm:h-10 rounded-xl bg-white/[0.06] border border-white/[0.08] flex items-center justify-center text-[#FAFAFA]">
                  <Heart className="w-4 h-4 sm:w-5 sm:h-5 fill-[#FAFAFA]" />
                </span>
                <span className="type-meta hidden sm:inline text-xs text-[#71717A]">
                  Favorites
                </span>
              </div>
              <p className="type-heading text-xl sm:text-2xl font-semibold text-[#FAFAFA] mt-3 sm:mt-4">
                {favorites.length}
              </p>
              <p className="type-body text-[11px] sm:text-xs text-[#A1A1AA] mt-0.5 truncate">
                Liked {favorites.length === 1 ? "song" : "songs"}
              </p>
            </button>

            <button
              type="button"
              onClick={() => handleTabChange("playlists")}
              className="text-left p-3.5 sm:p-5 rounded-2xl bg-[#111114] border border-white/[0.08] hover:border-white/[0.16] hover:bg-[#18181C] transition-all"
            >
              <div className="flex items-center justify-between">
                <span className="w-8 h-8 sm:w-10 sm:h-10 rounded-xl bg-[#18181C] border border-white/[0.08] flex items-center justify-center text-[#FAFAFA]">
                  <ListMusic className="w-4 h-4 sm:w-5 sm:h-5" />
                </span>
                <span className="type-meta hidden sm:inline text-xs text-[#71717A]">
                  Curated
                </span>
              </div>
              <p className="type-heading text-xl sm:text-2xl font-semibold text-[#FAFAFA] mt-3 sm:mt-4">
                {playlists.length}
              </p>
              <p className="type-body text-[11px] sm:text-xs text-[#A1A1AA] mt-0.5 truncate">
                {playlists.length === 1 ? "Playlist" : "Playlists"}
              </p>
            </button>

            <button
              type="button"
              onClick={() => handleTabChange("recent")}
              className="text-left p-3.5 sm:p-5 rounded-2xl bg-[#111114] border border-white/[0.08] hover:border-white/[0.16] hover:bg-[#18181C] transition-all"
            >
              <div className="flex items-center justify-between">
                <span className="w-8 h-8 sm:w-10 sm:h-10 rounded-xl bg-[#18181C] border border-white/[0.08] flex items-center justify-center text-[#FAFAFA]">
                  <Clock3 className="w-4 h-4 sm:w-5 sm:h-5" />
                </span>
                <span className="type-meta hidden sm:inline text-xs text-[#71717A]">
                  History
                </span>
              </div>
              <p className="type-heading text-xl sm:text-2xl font-semibold text-[#FAFAFA] mt-3 sm:mt-4">
                {history.length}
              </p>
              <p className="type-body text-[11px] sm:text-xs text-[#A1A1AA] mt-0.5 truncate">
                Recent {history.length === 1 ? "track" : "tracks"}
              </p>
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
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full text-xs font-medium bg-[#18181C] text-[#A1A1AA] hover:text-[#FAFAFA] border border-white/[0.08]"
                >
                  <Sparkles className="w-3.5 h-3.5 text-[#FAFAFA]" />
                  Import from Spotify
                </button>
                <button
                  type="button"
                  onClick={onOpenCreatePlaylist}
                  className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white"
                >
                  <Plus className="w-3.5 h-3.5" />
                  New Playlist
                </button>
              </div>
            </div>

            {playlists.length === 0 ? (
              <div className="p-8 rounded-2xl bg-[#111114] border border-white/[0.08] text-center">
                <Library className="w-8 h-8 text-[#71717A] mx-auto mb-2" />
                <p className="type-body text-sm text-[#A1A1AA]">
                  No playlists yet. Create your first mix or bring one over from Spotify.
                </p>
              </div>
            ) : (
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-3.5">
                {playlists.slice(0, 4).map((playlist) => (
                  <button
                    key={playlist.id}
                    type="button"
                    onClick={() => {
                      onSelectPlaylist(playlist.id);
                      setActiveTab("playlists");
                    }}
                    className="group text-left p-3.5 rounded-2xl bg-[#111114] border border-white/[0.08] hover:bg-[#18181C] hover:border-white/[0.16] transition-all"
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

            {history.length === 0 ? (
              <div className="p-6 rounded-2xl bg-[#111114] border border-white/[0.08] text-center">
                <p className="type-body text-sm text-[#A1A1AA]">
                  Tracks you listen to will appear here.
                </p>
              </div>
            ) : (
              <div className="rounded-2xl bg-[#111114] border border-white/[0.08] p-2 space-y-0.5">
                {Array.from(
                  new Map(history.map((t) => [trackKey(t), t])).values()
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
          <div className="rounded-2xl p-5 sm:p-7 bg-gradient-to-br from-[#18181C] via-[#111114] to-[#09090B] border border-white/[0.08] flex flex-col sm:flex-row sm:items-center justify-between gap-5">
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
                className="inline-flex items-center gap-2 px-4 py-2.5 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white disabled:opacity-40"
              >
                <Play className="w-3.5 h-3.5 fill-current" />
                Play All
              </button>
              <button
                type="button"
                disabled={filteredFavorites.length === 0}
                onClick={() => playTrackList(filteredFavorites, true)}
                className="inline-flex items-center gap-2 px-4 py-2.5 rounded-full text-xs font-medium bg-[#18181C] text-[#FAFAFA] border border-white/[0.12] hover:bg-[#27272A] disabled:opacity-40"
              >
                <Shuffle className="w-3.5 h-3.5" />
                Shuffle
              </button>
            </div>
          </div>

          {/* Search Filter */}
          <div className="relative">
            <Search className="w-4 h-4 text-[#71717A] absolute left-4 top-1/2 -translate-y-1/2 pointer-events-none" />
            <input
              type="text"
              value={likedQuery}
              onChange={(e) => setLikedQuery(e.target.value)}
              placeholder="Filter liked songs by title, artist, or album…"
              className="w-full pl-11 pr-10 py-2.5 rounded-full bg-[#111114] border border-white/[0.08] text-sm text-[#FAFAFA] placeholder:text-[#71717A] focus:outline-none focus:border-white/[0.24]"
            />
            {likedQuery && (
              <button
                type="button"
                onClick={() => setLikedQuery("")}
                className="absolute right-3 top-1/2 -translate-y-1/2 p-1 rounded-full text-[#71717A] hover:text-[#FAFAFA]"
                aria-label="Clear filter"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            )}
          </div>

          {/* Track List */}
          {filteredFavorites.length === 0 ? (
            <div className="p-10 rounded-2xl bg-[#111114] border border-white/[0.08] text-center">
              <Heart className="w-8 h-8 text-[#71717A] mx-auto mb-2" />
              <p className="type-body text-sm text-[#A1A1AA]">
                {favorites.length === 0
                  ? "Tap the heart on any track to save it here."
                  : "No liked songs match your filter."}
              </p>
            </div>
          ) : (
            <div className="rounded-2xl bg-[#111114] border border-white/[0.08] p-2 space-y-0.5">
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
            {history.length > 0 && (
              <button
                type="button"
                onClick={() => playTrackList(history, false)}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full text-xs font-medium bg-[#18181C] text-[#FAFAFA] border border-white/[0.08] hover:bg-[#27272A]"
              >
                <Play className="w-3.5 h-3.5 fill-current text-[#FAFAFA]" />
                Replay Recent
              </button>
            )}
          </div>

          {history.length === 0 ? (
            <div className="p-10 rounded-2xl bg-[#111114] border border-white/[0.08] text-center">
              <Clock3 className="w-8 h-8 text-[#71717A] mx-auto mb-2" />
              <p className="type-body text-sm text-[#A1A1AA]">
                Your listening history is empty. Start playing a track to begin your timeline.
              </p>
            </div>
          ) : (
            <div className="relative pl-5 space-y-2.5 before:content-[''] before:absolute before:left-[9px] before:top-4 before:bottom-4 before:w-px before:bg-white/[0.08]">
              {history.map((track, idx) => {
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
                      className={`flex items-center gap-3 p-3 rounded-2xl border transition-colors cursor-pointer ${
                        isCurrent
                          ? "bg-[#18181C] border-[#FAFAFA]/30"
                          : "bg-[#111114] border-white/[0.08] hover:bg-[#18181C]"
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
                className="inline-flex items-center gap-1.5 rounded-full border border-white/[0.08] bg-[#111114] px-3.5 py-1.5 text-xs font-medium text-[#A1A1AA] hover:border-white/[0.16] hover:text-[#FAFAFA]"
              >
                <ArrowLeft className="w-3.5 h-3.5" />
                All Playlists
              </button>

              {/* Playlist Detail Header */}
              <div className="rounded-2xl p-5 sm:p-7 bg-gradient-to-br from-[#18181C] via-[#111114] to-[#09090B] border border-white/[0.08] flex flex-col sm:flex-row sm:items-center justify-between gap-5">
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
                          className="p-2 rounded-xl bg-[#18181C] text-[#A1A1AA] border border-white/[0.08]"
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
                    className="inline-flex items-center gap-2 px-4 py-2.5 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white disabled:opacity-40"
                  >
                    <Play className="w-3.5 h-3.5 fill-current" />
                    Play All
                  </button>

                  {confirmDelete ? (
                    <div className="inline-flex items-center gap-1.5 px-2 py-1 rounded-full bg-[#18181C] border border-red-500/40">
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
                      className="inline-flex items-center gap-1.5 px-3.5 py-2.5 rounded-full text-xs font-medium bg-[#18181C] text-[#A1A1AA] hover:text-red-400 border border-white/[0.08]"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                      Delete Playlist
                    </button>
                  )}
                </div>
              </div>

              {/* Playlist Tracks */}
              {loadingPlaylist ? (
                <div className="p-8 rounded-2xl bg-[#111114] border border-white/[0.08] text-center text-xs text-[#71717A]">
                  Loading tracks…
                </div>
              ) : playlistTracks.length === 0 ? (
                <div className="p-10 rounded-2xl bg-[#111114] border border-white/[0.08] text-center">
                  <ListMusic className="w-8 h-8 text-[#71717A] mx-auto mb-2" />
                  <p className="type-body text-sm text-[#A1A1AA]">
                    This playlist is empty. Add songs from Search or your Collection.
                  </p>
                </div>
              ) : (
                <div className="rounded-2xl bg-[#111114] border border-white/[0.08] p-2 space-y-0.5">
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
                    {playlists.length}{" "}
                    {playlists.length === 1 ? "playlist" : "playlists"} in your
                    collection
                  </p>
                </div>
                <div className="flex flex-wrap items-center gap-2">
                  <button
                    type="button"
                    onClick={onOpenSpotifyImport}
                    className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full text-xs font-medium bg-[#18181C] text-[#A1A1AA] hover:text-[#FAFAFA] border border-white/[0.08]"
                  >
                    <Sparkles className="w-3.5 h-3.5 text-[#FAFAFA]" />
                    Import from Spotify
                  </button>
                  <button
                    type="button"
                    onClick={onOpenCreatePlaylist}
                    className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white"
                  >
                    <Plus className="w-3.5 h-3.5" />
                    New Playlist
                  </button>
                </div>
              </div>

              {playlists.length === 0 ? (
                <div className="p-10 rounded-2xl bg-[#111114] border border-white/[0.08] text-center">
                  <ListMusic className="w-9 h-9 text-[#71717A] mx-auto mb-2" />
                  <p className="type-body text-sm text-[#A1A1AA]">
                    Create a playlist or import your favorites from Spotify to get started.
                  </p>
                </div>
              ) : (
                <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-3.5 sm:gap-4">
                  {playlists.map((playlist) => (
                    <button
                      key={playlist.id}
                      type="button"
                      onClick={() => onSelectPlaylist(playlist.id)}
                      className="group text-left p-3.5 sm:p-4 rounded-2xl bg-[#111114] border border-white/[0.08] hover:bg-[#18181C] hover:border-white/[0.16] transition-all"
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

          {aggregatedAlbums.length === 0 ? (
            <div className="p-10 rounded-2xl bg-[#111114] border border-white/[0.08] text-center">
              <Disc3 className="w-9 h-9 text-[#71717A] mx-auto mb-2" />
              <p className="type-body text-sm text-[#A1A1AA]">
                Albums from your liked and played tracks will appear here.
              </p>
            </div>
          ) : (
            <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-3.5 sm:gap-4">
              {aggregatedAlbums.map((album) => (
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
                  className="group text-left p-3.5 sm:p-4 rounded-2xl bg-[#111114] border border-white/[0.08] hover:bg-[#18181C] hover:border-white/[0.16] transition-all"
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
    </div>
  );
}
