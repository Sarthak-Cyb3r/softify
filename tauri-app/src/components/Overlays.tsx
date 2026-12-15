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
        <p className="type-meta truncate text-xs text-[var(--sf-text-secondary)]">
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
        className="type-meta block max-w-full truncate text-left text-xs text-[var(--sf-text-secondary)] hover:text-[var(--sf-accent)] hover:underline"
      >
        {trackArtist(track)}
      </button>
    );
  };

  return (
    <div
      className="fixed inset-0 z-50 flex justify-end bg-black/55"
      role="dialog"
      aria-modal="true"
      aria-label="Play Queue"
      onClick={onClose}
    >
      <aside
        onClick={(e) => e.stopPropagation()}
        className="sf-view-enter flex h-full w-full max-w-md flex-col bg-[var(--sf-bg-elevated)] shadow-[-18px_0_48px_rgba(0,0,0,0.55)]"
        style={{ borderLeft: "1px solid var(--sf-border-subtle)" }}
      >
        <header
          className="flex shrink-0 items-center justify-between px-5 py-4"
          style={{ borderBottom: "1px solid var(--sf-border-subtle)" }}
        >
          <div className="flex items-center gap-2.5">
            <ListMusic className="h-4 w-4 text-[var(--sf-accent)]" />
            <h2 className="type-heading font-display text-base font-semibold text-[var(--sf-text-primary)]">
              Up Next
            </h2>
            <span
              className="type-meta rounded-full bg-[var(--sf-surface-pill)] px-2.5 py-0.5 font-mono-tech text-[11px] tabular-nums text-[var(--sf-text-secondary)]"
              style={{ border: "1px solid var(--sf-border-subtle)" }}
            >
              {queue.length}
            </span>
          </div>

          <div className="flex items-center gap-1.5">
            {queue.length > 0 && (
              <button
                type="button"
                onClick={onClearQueue}
                className="flex items-center gap-1.5 rounded-full bg-[var(--sf-surface-pill)] px-3 py-1.5 text-xs font-medium text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-danger)]"
                style={{ border: "1px solid var(--sf-border-subtle)" }}
              >
                <Trash2 className="h-3.5 w-3.5" />
                <span>Clear</span>
              </button>
            )}
            <button
              type="button"
              onClick={onClose}
              aria-label="Close queue"
              className="rounded-full p-2 text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        </header>

        <div className="flex-1 overflow-y-auto px-4 py-4">
          {currentTrack && (
            <div className="mb-5">
              <p className="type-meta mb-2 px-2 text-[11px] font-medium uppercase tracking-wider text-[var(--sf-text-muted)]">
                Now Playing
              </p>
              <div
                className="flex items-center gap-3 rounded-2xl bg-[var(--sf-bg-accent-soft)] px-3 py-2.5"
                style={{ border: "1px solid rgba(232,168,124,0.22)" }}
              >
                <Artwork
                  url={currentTrack.artwork_url}
                  title={currentTrack.title}
                  className="h-11 w-11 rounded-xl"
                />
                <div className="min-w-0 flex-1">
                  <p className="type-body truncate text-sm font-medium text-[var(--sf-text-primary)]">
                    {currentTrack.title}
                  </p>
                  {renderArtist(currentTrack)}
                </div>
                <span className="type-meta font-mono-tech text-xs tabular-nums text-[var(--sf-accent)]">
                  {formatMs(currentTrack.duration_ms)}
                </span>
              </div>
            </div>
          )}

          <div>
            <p className="type-meta mb-2 px-2 text-[11px] font-medium uppercase tracking-wider text-[var(--sf-text-muted)]">
              Next in Queue
            </p>
            {upcoming.length === 0 ? (
              <div className="flex flex-col items-center justify-center py-14 text-center">
                <div
                  className="mb-3 flex h-11 w-11 items-center justify-center rounded-2xl bg-[var(--sf-surface-pill)] text-[var(--sf-text-muted)]"
                  style={{ border: "1px solid var(--sf-border-subtle)" }}
                >
                  <Disc3 className="h-5 w-5" />
                </div>
                <p className="type-body text-sm font-medium text-[var(--sf-text-secondary)]">
                  Nothing lined up next
                </p>
                <p className="type-meta mt-1 max-w-[240px] text-xs text-[var(--sf-text-muted)]">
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
                    className="group flex cursor-pointer items-center gap-3 rounded-2xl px-3 py-2.5 hover:bg-[var(--sf-surface-card-hover)]"
                  >
                    <span className="type-meta w-5 text-center font-mono-tech text-xs tabular-nums text-[var(--sf-text-muted)] group-hover:text-[var(--sf-accent)]">
                      {idx + 1}
                    </span>
                    <Artwork
                      url={item.artwork_url}
                      title={item.title}
                      className="h-10 w-10 rounded-xl"
                    />
                    <div className="min-w-0 flex-1">
                      <p className="type-body truncate text-sm font-medium text-[var(--sf-text-primary)]">
                        {item.title}
                      </p>
                      {renderArtist(item)}
                    </div>
                    <span className="type-meta font-mono-tech text-xs tabular-nums text-[var(--sf-text-muted)]">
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
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4"
      role="dialog"
      aria-modal="true"
      aria-label="Create Playlist"
      onClick={onClose}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="sf-fade-in w-full max-w-md rounded-3xl bg-[var(--sf-bg-elevated)] p-6 shadow-[0_24px_60px_rgba(0,0,0,0.6)]"
        style={{ border: "1px solid var(--sf-border-subtle)" }}
      >
        <div className="flex items-center justify-between">
          <h2 className="type-heading font-display text-lg font-semibold text-[var(--sf-text-primary)]">
            New Playlist
          </h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close dialog"
            className="rounded-full p-1.5 text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <p className="type-meta mt-1 text-xs text-[var(--sf-text-muted)]">
          Give your collection a warm name. You can always rename it later.
        </p>

        <form onSubmit={handleSubmit} className="mt-5 space-y-4">
          <input
            type="text"
            autoFocus
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="Late night vinyl, Sunday morning..."
            className="w-full rounded-2xl bg-[var(--sf-surface-input)] px-4 py-3 text-sm text-[var(--sf-text-primary)] placeholder:text-[var(--sf-text-muted)] focus:outline-none focus:ring-2 focus:ring-[var(--sf-accent)]/50"
            style={{ border: "1px solid var(--sf-border-subtle)" }}
          />

          <div className="flex justify-end gap-2.5">
            <button
              type="button"
              onClick={onClose}
              className="rounded-full px-4 py-2 text-xs font-medium text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={!name.trim() || submitting}
              className="flex items-center gap-1.5 rounded-full bg-[var(--sf-accent)] px-5 py-2 text-xs font-semibold text-[var(--sf-accent-contrast)] hover:bg-[var(--sf-accent-hover)] disabled:opacity-45"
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
  const [url, setUrl] = useState("");
  const [name, setName] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [summary, setSummary] = useState<ImportSummaryDto | null>(null);

  useEscapeClose(open, onClose);

  useEffect(() => {
    if (open) {
      setUrl("");
      setName("");
      setLoading(false);
      setError(null);
      setSummary(null);
    }
  }, [open]);

  if (!open) return null;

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
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4"
      role="dialog"
      aria-modal="true"
      aria-label="Import Spotify Playlist"
      onClick={onClose}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="sf-fade-in w-full max-w-md rounded-3xl bg-[var(--sf-bg-elevated)] p-6 shadow-[0_24px_60px_rgba(0,0,0,0.6)]"
        style={{ border: "1px solid var(--sf-border-subtle)" }}
      >
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Sparkles className="h-4 w-4 text-[var(--sf-accent)]" />
            <h2 className="type-heading font-display text-lg font-semibold text-[var(--sf-text-primary)]">
              Import Spotify Playlist
            </h2>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close dialog"
            className="rounded-full p-1.5 text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {summary ? (
          <div className="mt-5 space-y-4">
            <div
              className="rounded-2xl bg-[var(--sf-bg-surface)] p-4"
              style={{ border: "1px solid var(--sf-border-subtle)" }}
            >
              <div className="flex items-center gap-2 text-[var(--sf-success)]">
                <CheckCircle2 className="h-4 w-4" />
                <span className="type-body text-sm font-medium">
                  Imported &ldquo;{summary.playlist_name}&rdquo;
                </span>
              </div>
              <div className="mt-3 grid grid-cols-3 gap-2 text-center">
                <div className="rounded-xl bg-[var(--sf-bg-elevated)] p-2.5">
                  <p className="font-mono-tech text-base font-semibold text-[var(--sf-text-primary)]">
                    {summary.matched}
                  </p>
                  <p className="type-meta text-[11px] text-[var(--sf-text-muted)]">
                    Matched
                  </p>
                </div>
                <div className="rounded-xl bg-[var(--sf-bg-elevated)] p-2.5">
                  <p className="font-mono-tech text-base font-semibold text-[var(--sf-accent)]">
                    {summary.needs_review}
                  </p>
                  <p className="type-meta text-[11px] text-[var(--sf-text-muted)]">
                    Review
                  </p>
                </div>
                <div className="rounded-xl bg-[var(--sf-bg-elevated)] p-2.5">
                  <p className="font-mono-tech text-base font-semibold text-[var(--sf-text-secondary)]">
                    {summary.total}
                  </p>
                  <p className="type-meta text-[11px] text-[var(--sf-text-muted)]">
                    Total
                  </p>
                </div>
              </div>
            </div>

            <div className="flex justify-end">
              <button
                type="button"
                onClick={onClose}
                className="rounded-full bg-[var(--sf-accent)] px-5 py-2 text-xs font-semibold text-[var(--sf-accent-contrast)] hover:bg-[var(--sf-accent-hover)]"
              >
                Done
              </button>
            </div>
          </div>
        ) : (
          <form onSubmit={handleImport} className="mt-4 space-y-4">
            <p className="type-meta text-xs text-[var(--sf-text-muted)]">
              Paste a public Spotify playlist URL or URI. Softify will match
              tracks locally into a new playlist.
            </p>

            <div className="space-y-3">
              <div>
                <label className="type-meta mb-1.5 block text-xs text-[var(--sf-text-secondary)]">
                  Spotify Playlist URL
                </label>
                <input
                  type="text"
                  autoFocus
                  value={url}
                  onChange={(e) => setUrl(e.target.value)}
                  placeholder="https://open.spotify.com/playlist/..."
                  className="w-full rounded-2xl bg-[var(--sf-surface-input)] px-4 py-2.5 text-sm text-[var(--sf-text-primary)] placeholder:text-[var(--sf-text-muted)] focus:outline-none focus:ring-2 focus:ring-[var(--sf-accent)]/50"
                  style={{ border: "1px solid var(--sf-border-subtle)" }}
                />
              </div>

              <div>
                <label className="type-meta mb-1.5 block text-xs text-[var(--sf-text-secondary)]">
                  Custom Name (optional)
                </label>
                <input
                  type="text"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Keep original playlist name"
                  className="w-full rounded-2xl bg-[var(--sf-surface-input)] px-4 py-2.5 text-sm text-[var(--sf-text-primary)] placeholder:text-[var(--sf-text-muted)] focus:outline-none focus:ring-2 focus:ring-[var(--sf-accent)]/50"
                  style={{ border: "1px solid var(--sf-border-subtle)" }}
                />
              </div>
            </div>

            {error && (
              <p className="rounded-2xl bg-[var(--sf-danger)]/10 px-3.5 py-2 text-xs text-[var(--sf-danger)]">
                {error}
              </p>
            )}

            {loading && (
              <div className="flex items-center gap-2 text-xs text-[var(--sf-text-secondary)]">
                <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--sf-accent)]" />
                <span>Fetching and matching tracks...</span>
              </div>
            )}

            <div className="flex justify-end gap-2.5 pt-1">
              <button
                type="button"
                onClick={onClose}
                className="rounded-full px-4 py-2 text-xs font-medium text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={!url.trim() || loading}
                className="flex items-center gap-1.5 rounded-full bg-[var(--sf-accent)] px-5 py-2 text-xs font-semibold text-[var(--sf-accent-contrast)] hover:bg-[var(--sf-accent-hover)] disabled:opacity-45"
              >
                {loading && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
                <span>{loading ? "Importing..." : "Import"}</span>
              </button>
            </div>
          </form>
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
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4"
      role="dialog"
      aria-modal="true"
      aria-label="Add to Playlist"
      onClick={onClose}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="sf-fade-in flex max-h-[80vh] w-full max-w-md flex-col overflow-hidden rounded-3xl bg-[var(--sf-bg-elevated)] shadow-[0_24px_60px_rgba(0,0,0,0.6)]"
        style={{ border: "1px solid var(--sf-border-subtle)" }}
      >
        <div
          className="flex shrink-0 items-center justify-between px-6 py-4"
          style={{ borderBottom: "1px solid var(--sf-border-subtle)" }}
        >
          <div className="min-w-0 pr-3">
            <h2 className="type-heading font-display text-base font-semibold text-[var(--sf-text-primary)]">
              Add to Playlist
            </h2>
            <p className="type-meta truncate text-xs text-[var(--sf-text-muted)]">
              {track.title} · {trackArtist(track)}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close dialog"
            className="rounded-full p-1.5 text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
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
            className="mb-2 flex w-full items-center gap-3 rounded-2xl bg-[var(--sf-bg-accent-soft)] px-3.5 py-3 text-left text-sm font-medium text-[var(--sf-accent)] hover:bg-[var(--sf-bg-surface-hover)]"
          >
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-[var(--sf-accent)]/20">
              <Plus className="h-4 w-4" />
            </div>
            <span>Create New Playlist</span>
          </button>

          {playlists.length === 0 ? (
            <p className="type-meta py-8 text-center text-xs text-[var(--sf-text-muted)]">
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
                  className="flex w-full items-center gap-3 rounded-2xl px-3.5 py-2.5 text-left hover:bg-[var(--sf-surface-card-hover)]"
                >
                  <Artwork
                    url={pl.artwork_url}
                    title={pl.name}
                    className="h-10 w-10 rounded-xl"
                  />
                  <div className="min-w-0 flex-1">
                    <p className="type-body truncate text-sm font-medium text-[var(--sf-text-primary)]">
                      {pl.name}
                    </p>
                    <p className="type-meta text-xs text-[var(--sf-text-muted)]">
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
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4"
      role="dialog"
      aria-modal="true"
      aria-label="Terms and Privacy"
      onClick={onClose}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="sf-fade-in flex max-h-[82vh] w-full max-w-lg flex-col overflow-hidden rounded-3xl bg-[var(--sf-bg-elevated)] shadow-[0_24px_60px_rgba(0,0,0,0.6)]"
        style={{ border: "1px solid var(--sf-border-subtle)" }}
      >
        <div
          className="flex shrink-0 items-center justify-between px-6 py-4"
          style={{ borderBottom: "1px solid var(--sf-border-subtle)" }}
        >
          <div>
            <h2 className="type-heading font-display text-lg font-semibold text-[var(--sf-text-primary)]">
              Terms &amp; Privacy
            </h2>
            <p className="type-meta font-mono-tech text-[11px] text-[var(--sf-text-muted)]">
              Version {termsVersion}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close dialog"
            className="rounded-full p-1.5 text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface-hover)] hover:text-[var(--sf-text-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="type-body flex-1 space-y-4 overflow-y-auto px-6 py-5 text-sm leading-relaxed text-[var(--sf-text-secondary)]">
          <section className="space-y-1.5">
            <h3 className="type-heading font-display text-sm font-semibold text-[var(--sf-text-primary)]">
              1. Local-First Library &amp; Privacy
            </h3>
            <p>
              Softify stores your playlists, favorites, listening history, and
              preferences locally on your device. No account registration or
              telemetry tracking is required.
            </p>
          </section>

          <section className="space-y-1.5">
            <h3 className="type-heading font-display text-sm font-semibold text-[var(--sf-text-primary)]">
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
            <h3 className="type-heading font-display text-sm font-semibold text-[var(--sf-text-primary)]">
              3. Open-Source Software
            </h3>
            <p>
              Softify is provided &ldquo;as is&rdquo; without warranty of any
              kind. You are free to inspect, modify, and use it under the terms
              of its GPL-3.0 license.
            </p>
          </section>
        </div>

        <div
          className="flex shrink-0 justify-end px-6 py-4"
          style={{ borderTop: "1px solid var(--sf-border-subtle)" }}
        >
          <button
            type="button"
            onClick={onClose}
            className="rounded-full bg-[var(--sf-accent)] px-5 py-2 text-xs font-semibold text-[var(--sf-accent-contrast)] hover:bg-[var(--sf-accent-hover)]"
          >
            Close
          </button>
        </div>
      </div>
    </div>
  );
}
