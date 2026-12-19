import React, { useEffect, useState } from "react";
import {
  CheckCircle2,
  Disc3,
  ListMusic,
  Loader2,
  Plus,
  Sparkles,
  Trash2,
  X,
} from "lucide-react";
import {
  api,
  formatMs,
  trackArtist,
  trackKey,
  type ImportSummaryDto,
  type PlaylistSummaryDto,
  type SpotifyWebSessionDto,
  type TrackMeta,
} from "../api";
import { Artwork } from "./Artwork";

function useEscapeClose(open: boolean, onClose: () => void) {
  useEffect(() => {
    if (!open) return;
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", handleKey);
    return () => window.removeEventListener("keydown", handleKey);
  }, [open, onClose]);
}

/* -------------------------------------------------------------------------- */
/* QueueSheet                                                                 */
/* -------------------------------------------------------------------------- */

export interface QueueSheetProps {
  open: boolean;
  queue: TrackMeta[];
  queueIndex: number | null;
  currentTrack: TrackMeta | null;
  onClose: () => void;
  onPlayTrack: (track: TrackMeta) => void;
  onClearQueue: () => void;
  onOpenArtist: (name: string) => void;
}

export function QueueSheet({
  open,
  queue,
  queueIndex,
  currentTrack,
  onClose,
  onPlayTrack,
  onClearQueue,
  onOpenArtist,
}: QueueSheetProps) {
  useEscapeClose(open, onClose);

  if (!open) return null;

  const currentIdx = queueIndex ?? -1;
  const upcoming =
    currentIdx >= 0 && currentIdx < queue.length
      ? queue.slice(currentIdx + 1)
      : queue;

  const renderArtist = (track: TrackMeta) => {
    const primary = track.artists[0]?.name;
    if (!primary) {
      return (
        <p className="type-meta truncate text-xs text-[#A1A1AA]">
          {trackArtist(track)}
        </p>
      );
    }
    return (
      <button
        type="button"
        onClick={(e) => {
          e.stopPropagation();
          onClose();
          onOpenArtist(primary);
        }}
        className="type-meta block max-w-full truncate text-left text-xs text-[#A1A1AA] hover:text-[#FAFAFA] hover:underline"
      >
        {trackArtist(track)}
      </button>
    );
  };

  return (
    <div
      className="fixed inset-0 z-50 flex justify-end bg-black/65 backdrop-blur-sm"
      role="dialog"
      aria-modal="true"
      aria-label="Play Queue"
      onClick={onClose}
    >
      <aside
        onClick={(e) => e.stopPropagation()}
        className="sf-view-enter flex h-full w-full max-w-md flex-col bg-[#111114] border-l border-white/[0.08] shadow-[-18px_0_48px_rgba(0,0,0,0.65)]"
      >
        <header className="flex shrink-0 items-center justify-between px-5 py-4 border-b border-white/[0.08]">
          <div className="flex items-center gap-2.5">
            <ListMusic className="h-4 w-4 text-[#FAFAFA]" />
            <h2 className="type-heading text-base font-semibold text-[#FAFAFA]">
              Up Next
            </h2>
            <span className="type-meta rounded-full bg-[#18181C] border border-white/[0.08] px-2.5 py-0.5 font-mono-tech text-[11px] tabular-nums text-[#A1A1AA]">
              {queue.length}
            </span>
          </div>

          <div className="flex items-center gap-1.5">
            {queue.length > 0 && (
              <button
                type="button"
                onClick={onClearQueue}
                className="flex items-center gap-1.5 rounded-full bg-[#18181C] border border-white/[0.08] px-3 py-1.5 text-xs font-medium text-[#A1A1AA] hover:bg-[#27272A] hover:text-red-400"
              >
                <Trash2 className="h-3.5 w-3.5" />
                <span>Clear</span>
              </button>
            )}
            <button
              type="button"
              onClick={onClose}
              aria-label="Close queue"
              className="rounded-full p-2 text-[#A1A1AA] hover:bg-white/[0.06] hover:text-[#FAFAFA]"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        </header>

        <div className="flex-1 overflow-y-auto px-4 py-4">
          {currentTrack && (
            <div className="mb-5">
              <p className="type-meta mb-2 px-2 text-[11px] font-medium uppercase tracking-wider text-[#71717A]">
                Now Playing
              </p>
              <div className="flex items-center gap-3 rounded-2xl bg-[#18181C] border border-white/[0.12] px-3 py-2.5">
                <Artwork
                  url={currentTrack.artwork_url}
                  title={currentTrack.title}
                  className="h-11 w-11 rounded-xl"
                />
                <div className="min-w-0 flex-1">
                  <p className="type-body truncate text-sm font-medium text-[#FAFAFA]">
                    {currentTrack.title}
                  </p>
                  {renderArtist(currentTrack)}
                </div>
                <span className="type-meta font-mono-tech text-xs tabular-nums text-[#FAFAFA]">
                  {formatMs(currentTrack.duration_ms)}
                </span>
              </div>
            </div>
          )}

          <div>
            <p className="type-meta mb-2 px-2 text-[11px] font-medium uppercase tracking-wider text-[#71717A]">
              Next in Queue
            </p>
            {upcoming.length === 0 ? (
              <div className="flex flex-col items-center justify-center py-14 text-center">
                <div className="mb-3 flex h-11 w-11 items-center justify-center rounded-2xl bg-[#18181C] border border-white/[0.08] text-[#71717A]">
                  <Disc3 className="h-5 w-5" />
                </div>
                <p className="type-body text-sm font-medium text-[#A1A1AA]">
                  Nothing lined up next
                </p>
                <p className="type-meta mt-1 max-w-[240px] text-xs text-[#71717A]">
                  Add tracks to your queue from anywhere in Softify.
                </p>
              </div>
            ) : (
              <div className="space-y-1">
                {upcoming.map((item, idx) => (
                  <div
                    key={`${trackKey(item)}-${idx}`}
                    onClick={() => onPlayTrack(item)}
                    role="button"
                    tabIndex={0}
                    onKeyDown={(e) => {
                      if (e.key === "Enter" || e.key === " ") {
                        e.preventDefault();
                        onPlayTrack(item);
                      }
                    }}
                    className="group flex cursor-pointer items-center gap-3 rounded-2xl px-3 py-2.5 hover:bg-[#18181C]"
                  >
                    <span className="type-meta w-5 text-center font-mono-tech text-xs tabular-nums text-[#71717A] group-hover:text-[#FAFAFA]">
                      {idx + 1}
                    </span>
                    <Artwork
                      url={item.artwork_url}
                      title={item.title}
                      className="h-10 w-10 rounded-xl"
                    />
                    <div className="min-w-0 flex-1">
                      <p className="type-body truncate text-sm font-medium text-[#FAFAFA]">
                        {item.title}
                      </p>
                      {renderArtist(item)}
                    </div>
                    <span className="type-meta font-mono-tech text-xs tabular-nums text-[#71717A]">
                      {formatMs(item.duration_ms)}
                    </span>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      </aside>
    </div>
  );
}

/* -------------------------------------------------------------------------- */
/* CreatePlaylistDialog                                                       */
/* -------------------------------------------------------------------------- */

export interface CreatePlaylistDialogProps {
  open: boolean;
  onClose: () => void;
  onCreate: (name: string) => void | Promise<void>;
}

export function CreatePlaylistDialog({
  open,
  onClose,
  onCreate,
}: CreatePlaylistDialogProps) {
  const [name, setName] = useState("");
  const [submitting, setSubmitting] = useState(false);
  useEscapeClose(open, onClose);

  useEffect(() => {
    if (open) {
      setName("");
      setSubmitting(false);
    }
  }, [open]);

  if (!open) return null;

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = name.trim();
    if (!trimmed || submitting) return;
    setSubmitting(true);
    try {
      await onCreate(trimmed);
      onClose();
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4"
      role="dialog"
      aria-modal="true"
      aria-label="Create Playlist"
      onClick={onClose}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="sf-fade-in w-full max-w-md rounded-2xl bg-[#111114] border border-white/[0.12] p-6 shadow-[0_24px_60px_rgba(0,0,0,0.7)]"
      >
        <div className="flex items-center justify-between">
          <h2 className="type-heading text-lg font-semibold text-[#FAFAFA]">
            New Playlist
          </h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close dialog"
            className="rounded-full p-1.5 text-[#A1A1AA] hover:bg-white/[0.06] hover:text-[#FAFAFA]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <p className="type-meta mt-1 text-xs text-[#71717A]">
          Give your playlist a name. You can always rename it later.
        </p>

        <form onSubmit={handleSubmit} className="mt-5 space-y-4">
          <input
            type="text"
            autoFocus
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="Late night session, Sunday morning..."
            className="w-full rounded-xl bg-[#09090B] border border-white/[0.08] px-4 py-3 text-sm text-[#FAFAFA] placeholder:text-[#71717A] focus:outline-none focus:border-white/[0.28]"
          />

          <div className="flex justify-end gap-2.5">
            <button
              type="button"
              onClick={onClose}
              className="rounded-full px-4 py-2 text-xs font-medium text-[#A1A1AA] hover:bg-white/[0.06] hover:text-[#FAFAFA]"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={!name.trim() || submitting}
              className="flex items-center gap-1.5 rounded-full bg-[#FAFAFA] px-5 py-2 text-xs font-semibold text-[#09090B] hover:bg-white disabled:opacity-45"
            >
              {submitting && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
              <span>Create</span>
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}

/* -------------------------------------------------------------------------- */
/* SpotifyImportDialog                                                        */
/* -------------------------------------------------------------------------- */

export interface SpotifyImportDialogProps {
  open: boolean;
  onClose: () => void;
  onImported: (summary: ImportSummaryDto) => void;
}

export function SpotifyImportDialog({
  open,
  onClose,
  onImported,
}: SpotifyImportDialogProps) {
  const [mode, setMode] = useState<"web" | "link">("web");
  const [url, setUrl] = useState("");
  const [name, setName] = useState("");
  const [tokenInput, setTokenInput] = useState("");
  const [webSession, setWebSession] = useState<SpotifyWebSessionDto | null>(null);
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [fetchingWeb, setFetchingWeb] = useState(false);
  const [loading, setLoading] = useState(false);
  const [progress, setProgress] = useState<{ done: number; total: number } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [summary, setSummary] = useState<ImportSummaryDto | null>(null);

  useEscapeClose(open, onClose);

  useEffect(() => {
    if (open) {
      setMode("web");
      setUrl("");
      setName("");
      setTokenInput("");
      setWebSession(null);
      setSelectedIds([]);
      setFetchingWeb(false);
      setLoading(false);
      setProgress(null);
      setError(null);
      setSummary(null);
    }
  }, [open]);

  useEffect(() => {
    if (!open) return;
    let active = true;
    let unlisten: (() => void) | null = null;
    api
      .onSpotifySession((session) => {
        if (!active) return;
        setWebSession(session);
        setSelectedIds(session.playlists.map((p) => p.id));
        setError(null);
        setFetchingWeb(false);
      })
      .then((fn) => {
        if (active) unlisten = fn;
        else fn();
      })
      .catch(() => {});
    return () => {
      active = false;
      unlisten?.();
    };
  }, [open]);

  useEffect(() => {
    if (!loading) return;
    let active = true;
    let unlisten: (() => void) | null = null;
    api.onImportProgress((p) => {
      if (active) setProgress(p);
    }).then((fn) => {
      if (active) unlisten = fn;
      else fn();
    }).catch(() => {});
    return () => {
      active = false;
      unlisten?.();
    };
  }, [loading]);

  if (!open) return null;

  const handleOpenWebClient = async () => {
    setError(null);
    try {
      await api.openSpotifyLogin();
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    }
  };

  const handleLoadWebPlaylists = async () => {
    if (!tokenInput.trim() || fetchingWeb) return;
    setFetchingWeb(true);
    setError(null);
    try {
      const session = await api.fetchSpotifyWebPlaylists(tokenInput.trim());
      setWebSession(session);
      setSelectedIds(session.playlists.map((p) => p.id));
      api.closeSpotifyLogin().catch(() => {});
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    } finally {
      setFetchingWeb(false);
    }
  };

  const handleTogglePlaylistId = (id: string) => {
    setSelectedIds((prev) =>
      prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]
    );
  };

  const handleImportSelected = async () => {
    if (!webSession || selectedIds.length === 0 || loading) return;
    setLoading(true);
    setError(null);
    let totalMatched = 0;
    let totalReview = 0;
    let totalTracks = 0;
    let lastRes: ImportSummaryDto | null = null;
    try {
      const picked = webSession.playlists.filter((p) => selectedIds.includes(p.id));
      for (const pl of picked) {
        setProgress({ done: 0, total: pl.track_count });
        const res = await api.importSpotifyPlaylist(pl.url, pl.name);
        totalMatched += res.matched;
        totalReview += res.needs_review;
        totalTracks += res.total;
        lastRes = res;
      }
      const combined: ImportSummaryDto = {
        playlist_id: lastRes?.playlist_id ?? "",
        playlist_name:
          picked.length === 1
            ? picked[0].name
            : `${picked.length} Spotify playlists`,
        matched: totalMatched,
        needs_review: totalReview,
        failed: Math.max(0, totalTracks - totalMatched - totalReview),
        total: totalTracks,
      };
      setSummary(combined);
      onImported(combined);
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    } finally {
      setLoading(false);
    }
  };

  const handleImport = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmedUrl = url.trim();
    if (!trimmedUrl || loading) return;
    setLoading(true);
    setError(null);
    try {
      const res = await api.importSpotifyPlaylist(
        trimmedUrl,
        name.trim() || undefined
      );
      setSummary(res);
      onImported(res);
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    } finally {
      setLoading(false);
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4"
      role="dialog"
      aria-modal="true"
      aria-label="Import Spotify Playlist"
      onClick={onClose}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="sf-fade-in w-full max-w-md rounded-2xl bg-[#111114] border border-white/[0.12] p-6 shadow-[0_24px_60px_rgba(0,0,0,0.7)]"
      >
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Sparkles className="h-4 w-4 text-[#FAFAFA]" />
            <h2 className="type-heading text-lg font-semibold text-[#FAFAFA]">
              Import Spotify Playlist
            </h2>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close dialog"
            className="rounded-full p-1.5 text-[#A1A1AA] hover:bg-white/[0.06] hover:text-[#FAFAFA]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {summary ? (
          <div className="mt-5 space-y-4">
            <div className="rounded-2xl bg-[#18181C] border border-white/[0.08] p-4">
              <div className="flex items-center gap-2 text-emerald-400">
                <CheckCircle2 className="h-4 w-4" />
                <span className="type-body text-sm font-medium">
                  Imported &ldquo;{summary.playlist_name}&rdquo;
                </span>
              </div>
              <div className="mt-3 grid grid-cols-3 gap-2 text-center">
                <div className="rounded-xl bg-[#111114] border border-white/[0.06] p-2.5">
                  <p className="font-mono-tech text-base font-semibold text-[#FAFAFA]">
                    {summary.matched}
                  </p>
                  <p className="type-meta text-[11px] text-[#71717A]">
                    Matched
                  </p>
                </div>
                <div className="rounded-xl bg-[#111114] border border-white/[0.06] p-2.5">
                  <p className="font-mono-tech text-base font-semibold text-[#FAFAFA]">
                    {summary.needs_review}
                  </p>
                  <p className="type-meta text-[11px] text-[#71717A]">
                    Review
                  </p>
                </div>
                <div className="rounded-xl bg-[#111114] border border-white/[0.06] p-2.5">
                  <p className="font-mono-tech text-base font-semibold text-[#A1A1AA]">
                    {summary.total}
                  </p>
                  <p className="type-meta text-[11px] text-[#71717A]">
                    Total
                  </p>
                </div>
              </div>
            </div>

            <div className="flex justify-end">
              <button
                type="button"
                onClick={onClose}
                className="rounded-full bg-[#FAFAFA] px-5 py-2 text-xs font-semibold text-[#09090B] hover:bg-white"
              >
                Done
              </button>
            </div>
          </div>
        ) : (
          <div className="mt-4 space-y-4">
            <div className="grid grid-cols-2 gap-1 rounded-full bg-[#09090B] p-1 border border-white/[0.08]">
              <button
                type="button"
                onClick={() => { setMode("web"); setError(null); }}
                className={`rounded-full py-1.5 text-xs font-medium transition-colors ${
                  mode === "web"
                    ? "bg-[#222226] text-[#FAFAFA]"
                    : "text-[#8E8E93] hover:text-[#FAFAFA]"
                }`}
              >
                Web Client Login
              </button>
              <button
                type="button"
                onClick={() => { setMode("link"); setError(null); }}
                className={`rounded-full py-1.5 text-xs font-medium transition-colors ${
                  mode === "link"
                    ? "bg-[#222226] text-[#FAFAFA]"
                    : "text-[#8E8E93] hover:text-[#FAFAFA]"
                }`}
              >
                Playlist Link
              </button>
            </div>

            {mode === "web" ? (
              webSession ? (
                <div className="space-y-3">
                  <div className="flex items-center justify-between">
                    <div>
                      <p className="text-sm font-semibold text-[#FAFAFA]">What to import</p>
                      <p className="text-[11px] text-[#8E8E93]">
                        Signed in as {webSession.display_name}
                      </p>
                    </div>
                    <button
                      type="button"
                      onClick={() =>
                        setSelectedIds((prev) =>
                          prev.length === webSession.playlists.length
                            ? []
                            : webSession.playlists.map((p) => p.id)
                        )
                      }
                      className="text-xs font-medium text-[#FAFAFA] hover:underline"
                    >
                      {selectedIds.length === webSession.playlists.length
                        ? "Deselect all"
                        : "Select all"}
                    </button>
                  </div>

                  <div className="max-h-60 overflow-y-auto space-y-1.5 pr-1">
                    {webSession.playlists.map((pl) => {
                      const checked = selectedIds.includes(pl.id);
                      return (
                        <button
                          key={pl.id}
                          type="button"
                          onClick={() => handleTogglePlaylistId(pl.id)}
                          className={`flex w-full items-center gap-3 rounded-xl border p-2 text-left transition-colors ${
                            checked
                              ? "border-emerald-500/50 bg-emerald-500/10"
                              : "border-white/[0.08] bg-[#09090B] hover:border-white/[0.16]"
                          }`}
                        >
                          <Artwork
                            url={pl.image_url}
                            title={pl.name}
                            sizeClass="h-10 w-10"
                            roundedClass="rounded-lg"
                          />
                          <div className="min-w-0 flex-1">
                            <p className="truncate text-xs font-semibold text-[#FAFAFA]">
                              {pl.name}
                            </p>
                            <p className="text-[11px] text-[#8E8E93]">
                              {pl.track_count} tracks{pl.owner ? ` · ${pl.owner}` : ""}
                            </p>
                          </div>
                          <span
                            className={`h-4 w-4 shrink-0 rounded-full border flex items-center justify-center ${
                              checked
                                ? "border-emerald-400 bg-emerald-400 text-[#09090B]"
                                : "border-white/[0.25]"
                            }`}
                          >
                            {checked && <CheckCircle2 className="h-3 w-3" />}
                          </span>
                        </button>
                      );
                    })}
                  </div>

                  {error && (
                    <p className="rounded-xl bg-red-500/10 border border-red-500/20 px-3.5 py-2 text-xs text-red-400">
                      {error}
                    </p>
                  )}

                  {loading && (
                    <div className="space-y-1.5">
                      <div className="flex items-center justify-between text-xs text-[#A1A1AA]">
                        <span className="flex items-center gap-2">
                          <Loader2 className="h-3.5 w-3.5 animate-spin text-[#FAFAFA]" />
                          <span>
                            {progress && progress.total > 0
                              ? `Matching tracks (${progress.done}/${progress.total})...`
                              : "Importing selected playlists..."}
                          </span>
                        </span>
                      </div>
                      <div className="h-1.5 w-full overflow-hidden rounded-full bg-white/[0.08]">
                        <div
                          className="h-full rounded-full bg-emerald-400 transition-all duration-150"
                          style={{
                            width:
                              progress && progress.total > 0
                                ? `${Math.min(100, Math.round((progress.done / progress.total) * 100))}%`
                                : "20%",
                          }}
                        />
                      </div>
                    </div>
                  )}

                  <div className="flex justify-end gap-2.5 pt-1">
                    <button
                      type="button"
                      onClick={() => setWebSession(null)}
                      disabled={loading}
                      className="rounded-full px-4 py-2 text-xs font-medium text-[#A1A1AA] hover:bg-white/[0.06] hover:text-[#FAFAFA]"
                    >
                      Back
                    </button>
                    <button
                      type="button"
                      disabled={selectedIds.length === 0 || loading}
                      onClick={handleImportSelected}
                      className="flex items-center gap-1.5 rounded-full bg-[#1DB954] px-5 py-2 text-xs font-semibold text-[#09090B] hover:bg-[#1ed760] disabled:opacity-45"
                    >
                      {loading && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
                      <span>
                        {loading
                          ? "Importing..."
                          : `Import ${selectedIds.length} playlist${selectedIds.length === 1 ? "" : "s"}`}
                      </span>
                    </button>
                  </div>
                </div>
              ) : (
                <div className="space-y-3.5">
                  <p className="text-xs text-[#A1A1AA] leading-relaxed">
                    Sign in on Spotify&apos;s own web player. Softify detects your session automatically, closes the window, and loads all your playlists.
                  </p>
                  <button
                    type="button"
                    onClick={handleOpenWebClient}
                    className="flex w-full items-center justify-center gap-2 rounded-full bg-[#1DB954] px-4 py-2.5 text-xs font-semibold text-[#09090B] hover:bg-[#1ed760]"
                  >
                    Open Spotify Web Client
                  </button>
                  <div>
                    <label className="type-meta mb-1.5 block text-xs text-[#A1A1AA]">
                      Session Cookie (<code className="text-[#FAFAFA]">sp_dc</code>) or Access Token
                    </label>
                    <input
                      type="password"
                      value={tokenInput}
                      onChange={(e) => setTokenInput(e.target.value)}
                      placeholder="Paste sp_dc value or access token..."
                      className="w-full rounded-xl bg-[#09090B] border border-white/[0.08] px-4 py-2.5 text-sm text-[#FAFAFA] placeholder:text-[#71717A] focus:outline-none focus:border-white/[0.28]"
                    />
                  </div>
                  {error && (
                    <p className="rounded-xl bg-red-500/10 border border-red-500/20 px-3.5 py-2 text-xs text-red-400">
                      {error}
                    </p>
                  )}
                  <div className="flex justify-end gap-2.5 pt-1">
                    <button
                      type="button"
                      onClick={onClose}
                      className="rounded-full px-4 py-2 text-xs font-medium text-[#A1A1AA] hover:bg-white/[0.06] hover:text-[#FAFAFA]"
                    >
                      Cancel
                    </button>
                    <button
                      type="button"
                      disabled={!tokenInput.trim() || fetchingWeb}
                      onClick={handleLoadWebPlaylists}
                      className="flex items-center gap-1.5 rounded-full bg-[#FAFAFA] px-5 py-2 text-xs font-semibold text-[#09090B] hover:bg-white disabled:opacity-45"
                    >
                      {fetchingWeb && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
                      <span>{fetchingWeb ? "Loading..." : "Load Playlists"}</span>
                    </button>
                  </div>
                </div>
              )
            ) : (
              <form onSubmit={handleImport} className="space-y-4">
                <p className="type-meta text-xs text-[#71717A]">
                  Paste a public Spotify playlist URL or URI. Softify will match
                  tracks locally into a new playlist.
                </p>

            <div className="space-y-3">
              <div>
                <label className="type-meta mb-1.5 block text-xs text-[#A1A1AA]">
                  Spotify Playlist URL
                </label>
                <input
                  type="text"
                  autoFocus
                  value={url}
                  onChange={(e) => setUrl(e.target.value)}
                  placeholder="https://open.spotify.com/playlist/..."
                  className="w-full rounded-xl bg-[#09090B] border border-white/[0.08] px-4 py-2.5 text-sm text-[#FAFAFA] placeholder:text-[#71717A] focus:outline-none focus:border-white/[0.28]"
                />
              </div>

              <div>
                <label className="type-meta mb-1.5 block text-xs text-[#A1A1AA]">
                  Custom Name (optional)
                </label>
                <input
                  type="text"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Keep original playlist name"
                  className="w-full rounded-xl bg-[#09090B] border border-white/[0.08] px-4 py-2.5 text-sm text-[#FAFAFA] placeholder:text-[#71717A] focus:outline-none focus:border-white/[0.28]"
                />
              </div>
            </div>

            {error && (
              <p className="rounded-xl bg-red-500/10 border border-red-500/20 px-3.5 py-2 text-xs text-red-400">
                {error}
              </p>
            )}

            {loading && (
              <div className="space-y-2">
                <div className="flex items-center justify-between gap-2 text-xs text-[#A1A1AA]">
                  <span className="flex items-center gap-2">
                    <Loader2 className="h-3.5 w-3.5 animate-spin text-[#FAFAFA]" />
                    <span>
                      {progress && progress.total > 0
                        ? `Matching tracks (${progress.done}/${progress.total})...`
                        : "Fetching playlist from Spotify..."}
                    </span>
                  </span>
                  {progress && progress.total > 0 && (
                    <span className="font-mono-tech text-[11px] text-[#FAFAFA]">
                      {Math.round((progress.done / progress.total) * 100)}%
                    </span>
                  )}
                </div>
                <div className="h-1.5 w-full overflow-hidden rounded-full bg-white/[0.08]">
                  <div
                    className="h-full rounded-full bg-[#FAFAFA] transition-all duration-150"
                    style={{
                      width:
                        progress && progress.total > 0
                          ? `${Math.min(100, Math.round((progress.done / progress.total) * 100))}%`
                          : "15%",
                    }}
                  />
                </div>
              </div>
            )}

            <div className="flex justify-end gap-2.5 pt-1">
              <button
                type="button"
                onClick={onClose}
                className="rounded-full px-4 py-2 text-xs font-medium text-[#A1A1AA] hover:bg-white/[0.06] hover:text-[#FAFAFA]"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={!url.trim() || loading}
                className="flex items-center gap-1.5 rounded-full bg-[#FAFAFA] px-5 py-2 text-xs font-semibold text-[#09090B] hover:bg-white disabled:opacity-45"
              >
                {loading && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
                <span>{loading ? "Importing..." : "Import"}</span>
              </button>
            </div>
              </form>
            )}
          </div>
        )}
      </div>
    </div>
  );
}

/* -------------------------------------------------------------------------- */
/* AddToPlaylistDialog                                                        */
/* -------------------------------------------------------------------------- */

export interface AddToPlaylistDialogProps {
  open: boolean;
  track: TrackMeta | null;
  playlists: PlaylistSummaryDto[];
  onClose: () => void;
  onSelectPlaylist: (playlistId: string) => void;
  onCreateNew: () => void;
}

export function AddToPlaylistDialog({
  open,
  track,
  playlists,
  onClose,
  onSelectPlaylist,
  onCreateNew,
}: AddToPlaylistDialogProps) {
  useEscapeClose(open, onClose);

  if (!open || !track) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4"
      role="dialog"
      aria-modal="true"
      aria-label="Add to Playlist"
      onClick={onClose}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="sf-fade-in flex max-h-[80vh] w-full max-w-md flex-col overflow-hidden rounded-2xl bg-[#111114] border border-white/[0.12] shadow-[0_24px_60px_rgba(0,0,0,0.7)]"
      >
        <div className="flex shrink-0 items-center justify-between px-6 py-4 border-b border-white/[0.08]">
          <div className="min-w-0 pr-3">
            <h2 className="type-heading text-base font-semibold text-[#FAFAFA]">
              Add to Playlist
            </h2>
            <p className="type-meta truncate text-xs text-[#71717A]">
              {track.title} · {trackArtist(track)}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close dialog"
            className="rounded-full p-1.5 text-[#A1A1AA] hover:bg-white/[0.06] hover:text-[#FAFAFA]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="flex-1 overflow-y-auto p-3">
          <button
            type="button"
            onClick={() => {
              onClose();
              onCreateNew();
            }}
            className="mb-2 flex w-full items-center gap-3 rounded-2xl bg-[#18181C] border border-white/[0.08] px-3.5 py-3 text-left text-sm font-medium text-[#FAFAFA] hover:bg-[#27272A]"
          >
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-white/[0.08]">
              <Plus className="h-4 w-4" />
            </div>
            <span>Create New Playlist</span>
          </button>

          {playlists.length === 0 ? (
            <p className="type-meta py-8 text-center text-xs text-[#71717A]">
              No playlists yet. Create one above to get started.
            </p>
          ) : (
            <div className="space-y-1">
              {playlists.map((pl) => (
                <button
                  key={pl.id}
                  type="button"
                  onClick={() => {
                    onSelectPlaylist(pl.id);
                    onClose();
                  }}
                  className="flex w-full items-center gap-3 rounded-2xl px-3.5 py-2.5 text-left hover:bg-[#18181C]"
                >
                  <Artwork
                    url={pl.artwork_url}
                    title={pl.name}
                    className="h-10 w-10 rounded-xl"
                  />
                  <div className="min-w-0 flex-1">
                    <p className="type-body truncate text-sm font-medium text-[#FAFAFA]">
                      {pl.name}
                    </p>
                    <p className="type-meta text-xs text-[#71717A]">
                      {pl.track_count} {pl.track_count === 1 ? "track" : "tracks"}
                    </p>
                  </div>
                </button>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

/* -------------------------------------------------------------------------- */
/* TermsDialog                                                                */
/* -------------------------------------------------------------------------- */

export interface TermsDialogProps {
  open: boolean;
  onClose: () => void;
  termsVersion: string;
}

export function TermsDialog({ open, onClose, termsVersion }: TermsDialogProps) {
  useEscapeClose(open, onClose);

  if (!open) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4"
      role="dialog"
      aria-modal="true"
      aria-label="Terms and Privacy"
      onClick={onClose}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="sf-fade-in flex max-h-[82vh] w-full max-w-lg flex-col overflow-hidden rounded-2xl bg-[#111114] border border-white/[0.12] shadow-[0_24px_60px_rgba(0,0,0,0.7)]"
      >
        <div className="flex shrink-0 items-center justify-between px-6 py-4 border-b border-white/[0.08]">
          <div>
            <h2 className="type-heading text-lg font-semibold text-[#FAFAFA]">
              Terms &amp; Privacy
            </h2>
            <p className="type-meta font-mono-tech text-[11px] text-[#71717A]">
              Version {termsVersion}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close dialog"
            className="rounded-full p-1.5 text-[#A1A1AA] hover:bg-white/[0.06] hover:text-[#FAFAFA]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="type-body flex-1 space-y-4 overflow-y-auto px-6 py-5 text-sm leading-relaxed text-[#A1A1AA]">
          <section className="space-y-1.5">
            <h3 className="type-heading text-sm font-semibold text-[#FAFAFA]">
              1. Local-First Library &amp; Privacy
            </h3>
            <p>
              Softify stores your playlists, favorites, listening history, and
              preferences locally on your device. No account registration or
              telemetry tracking is required.
            </p>
          </section>

          <section className="space-y-1.5">
            <h3 className="type-heading text-sm font-semibold text-[#FAFAFA]">
              2. Streaming &amp; Third-Party Sources
            </h3>
            <p>
              When you search, play tracks, or fetch lyrics, Softify communicates
              directly with the configured media providers to resolve streams and
              metadata. Use Softify in accordance with applicable copyright laws
              and provider terms in your region.
            </p>
          </section>

          <section className="space-y-1.5">
            <h3 className="type-heading text-sm font-semibold text-[#FAFAFA]">
              3. Open-Source Software
            </h3>
            <p>
              Softify is provided &ldquo;as is&rdquo; without warranty of any
              kind. You are free to inspect, modify, and use it under the terms
              of its GPL-3.0 license.
            </p>
          </section>
        </div>

        <div className="flex shrink-0 justify-end px-6 py-4 border-t border-white/[0.08]">
          <button
            type="button"
            onClick={onClose}
            className="rounded-full bg-[#FAFAFA] px-5 py-2 text-xs font-semibold text-[#09090B] hover:bg-white"
          >
            Close
          </button>
        </div>
      </div>
    </div>
  );
}
