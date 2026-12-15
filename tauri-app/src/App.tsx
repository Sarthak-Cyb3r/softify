import React, { useEffect, useMemo, useState } from "react";
import {
  ArrowLeft,
  AudioWaveform,
  Bell,
  Check,
  Disc3,
  Heart,
  Home,
  Library,
  ListMusic,
  Mic2,
  Pause,
  Pencil,
  Play,
  Plus,
  Repeat,
  Repeat1,
  RotateCcw,
  Search,
  Settings,
  Shuffle,
  SkipBack,
  SkipForward,
  Sliders,
  Trash2,
} from "lucide-react";
import {
  api,
  formatMs,
  trackArtist,
  trackKey,
  type AppStateSnapshot,
  type ArtistProfileDto,
  type OtaStatus,
  type PlaylistSummaryDto,
  type TrackMeta,
} from "./api";
import { Artwork } from "./components/Artwork";
import {
  getUserDisplayName,
  hasCompletedOnboarding,
  Onboarding,
  setUserDisplayName,
} from "./components/Onboarding";
import {
  formatFriendlyQuality,
  LyricsOverlay,
  NowPlayingOverlay,
  QueueOverlay,
  type PlayerSkin,
} from "./components/Overlays";
import { TrackRow } from "./components/TrackRow";
import {
  getNotificationDeviceState,
  parseDeepLink,
  saveNotificationPreferences,
  type NotificationPreferences,
} from "./notifications";
import { applyTheme, SOFTIFY_WARM_DARK } from "./theme";

export type AppRoute = "home" | "search" | "library" | "audiolab" | "settings";

const INITIAL_STATE: AppStateSnapshot = {
  playback_status: "Stopped",
  position_ms: 0,
  duration_ms: null,
  current_track: null,
  active_provider: null,
  queue: [],
  queue_index: null,
  format_report: null,
  last_error: null,
  provider_diagnostics: [],
  logs: [],
  restored_from_backup: false,
  repeat_mode: "off",
  shuffle: false,
  reduce_effects: false,
  favorites: [],
  history: [],
  playlists: [],
  lyrics: null,
};

function getTimeGreeting(): string {
  const hour = new Date().getHours();
  if (hour < 12) return "Good morning";
  if (hour < 17) return "Good afternoon";
  return "Good evening";
}

export default function App() {
  const [state, setState] = useState<AppStateSnapshot>(INITIAL_STATE);
  const [route, setRoute] = useState<AppRoute>("home");
  const [selectedPlaylist, setSelectedPlaylist] = useState<PlaylistSummaryDto | null>(null);
  const [selectedArtist, setSelectedArtist] = useState<string | null>(null);
  const [showNowPlaying, setShowNowPlaying] = useState(false);
  const [showQueue, setShowQueue] = useState(false);
  const [showLyrics, setShowLyrics] = useState(false);
  const [defaultSkin, setDefaultSkin] = useState<PlayerSkin>("Flagship");
  const [displayName, setDisplayName] = useState<string>(() => getUserDisplayName());
  const [showOnboarding, setShowOnboarding] = useState<boolean>(() => !hasCompletedOnboarding());
  const [romanizeLyrics, setRomanizeLyrics] = useState<boolean>(() => {
    try {
      return localStorage.getItem("softify.romanizeLyrics") === "true";
    } catch {
      return false;
    }
  });
  const [toast, setToast] = useState<string | null>(null);

  useEffect(() => {
    applyTheme(SOFTIFY_WARM_DARK);
  }, []);

  const toggleRomanizeLyrics = (next: boolean) => {
    setRomanizeLyrics(next);
    try {
      localStorage.setItem("softify.romanizeLyrics", String(next));
    } catch {
      // ignore storage errors
    }
  };

  useEffect(() => {
    let unlisten: (() => void) | undefined;
    api.getState().then(setState).catch(() => {});
    api.subscribe((snap) => setState(snap)).then((fn) => {
      unlisten = fn;
    });
    const savedLab = loadAudioLabSettings();
    api.setEqEnabled(savedLab.eqEnabled).catch(() => {});
    api.setEqBands(savedLab.gainsDb, savedLab.preampDb).catch(() => {});
    api
      .setSpatialConfig({
        wideningEnabled: savedLab.wideningEnabled,
        widening3dPct: savedLab.widening3d,
        eightDEnabled: savedLab.eightDEnabled,
        eightDSpeedHz: savedLab.eightDSpeed,
        eightDDepthPct: savedLab.eightDDepth,
        reverbEnabled: savedLab.reverbEnabled,
        reverbMixPct: savedLab.reverbMix,
        reverbRoomPct: savedLab.reverbRoom,
        reverbDampPct: savedLab.reverbDamp,
        monoEnabled: savedLab.monoEnabled,
      })
      .catch(() => {});
    api.setMixConfig(savedLab.gapless, savedLab.crossfadeSec * 1000).catch(() => {});
    api.setQualityMode(savedLab.quality).catch(() => {});
    return () => unlisten?.();
  }, []);

  useEffect(() => {
    let timer: ReturnType<typeof setTimeout> | undefined;
    const onToast = (e: Event) => {
      const msg = (e as CustomEvent<string>).detail;
      if (!msg) return;
      setToast(msg);
      if (timer) clearTimeout(timer);
      timer = setTimeout(() => setToast(null), 2400);
    };
    window.addEventListener("softify:toast", onToast);

    const onOpenArtist = (e: Event) => {
      const artistName = (e as CustomEvent<string>).detail;
      if (!artistName) return;
      setSelectedPlaylist(null);
      setShowNowPlaying(false);
      setShowLyrics(false);
      setShowQueue(false);
      setSelectedArtist(artistName);
    };
    window.addEventListener("softify:openArtist", onOpenArtist);

    const onDeepLink = (e: Event) => {
      const rawUrl = (e as CustomEvent<string>).detail;
      if (!rawUrl) return;
      const target = parseDeepLink(rawUrl);
      if (!target) return;
      setShowNowPlaying(false);
      setShowLyrics(false);
      setShowQueue(false);
      setSelectedPlaylist(null);
      if (target.route === "artist") {
        setSelectedArtist(target.artistName);
      } else {
        setSelectedArtist(null);
        setRoute(target.route);
      }
    };
    window.addEventListener("softify:deeplink", onDeepLink);

    return () => {
      window.removeEventListener("softify:toast", onToast);
      window.removeEventListener("softify:openArtist", onOpenArtist);
      window.removeEventListener("softify:deeplink", onDeepLink);
      if (timer) clearTimeout(timer);
    };
  }, []);

  const navItems: { id: AppRoute; label: string; icon: React.ReactNode; dividerBefore?: boolean }[] = [
    { id: "home", label: "Home", icon: <Home className="w-4 h-4" /> },
    { id: "search", label: "Search", icon: <Search className="w-4 h-4" /> },
    { id: "library", label: "Library", icon: <Library className="w-4 h-4" /> },
    { id: "audiolab", label: "Audio Lab", icon: <Sliders className="w-4 h-4" />, dividerBefore: true },
    { id: "settings", label: "Settings", icon: <Settings className="w-4 h-4" /> },
  ];

  const selectRoute = (id: AppRoute) => {
    setSelectedPlaylist(null);
    setSelectedArtist(null);
    setRoute(id);
  };

  return (
    <div className="h-screen w-screen bg-[var(--sf-bg-base)] text-[var(--sf-text-primary)] flex flex-col overflow-hidden">
      <div className="flex-1 flex min-h-0">
        {/* Desktop Sidebar */}
        <aside className="hidden md:flex w-[240px] shrink-0 bg-[var(--sf-surface-sidebar)] border-r border-[var(--sf-border-subtle)] p-4 flex-col justify-between">
          <div className="flex flex-col gap-6">
            <div className="flex items-center gap-2.5 px-2 pt-1">
              <span className="w-8 h-8 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] flex items-center justify-center">
                <AudioWaveform className="w-4 h-4" />
              </span>
              <span className="font-display text-lg font-bold tracking-tight text-[var(--sf-text-primary)]">
                Softify
              </span>
            </div>

            <nav className="flex flex-col gap-1">
              {navItems.map((item) => {
                const active = route === item.id && !selectedArtist && !selectedPlaylist;
                return (
                  <React.Fragment key={item.id}>
                    {item.dividerBefore && (
                      <div className="my-2 border-t border-[var(--sf-border-subtle)]" />
                    )}
                    <button
                      type="button"
                      onClick={() => selectRoute(item.id)}
                      className={`flex items-center gap-3 px-3 py-2.5 rounded-2xl text-sm transition-colors text-left ${
                        active
                          ? "bg-[var(--sf-bg-accent-soft)] text-[var(--sf-text-primary)] font-semibold border border-[var(--sf-border-subtle)]"
                          : "text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)] hover:bg-[var(--sf-surface-card-hover)]"
                      }`}
                    >
                      <span
                        className={
                          active ? "text-[var(--sf-accent)]" : "text-[var(--sf-text-secondary)]"
                        }
                      >
                        {item.icon}
                      </span>
                      {item.label}
                    </button>
                  </React.Fragment>
                );
              })}
            </nav>
          </div>

          <button
            type="button"
            onClick={() => selectRoute("audiolab")}
            className="rounded-2xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] hover:bg-[var(--sf-surface-card-hover)] p-3.5 text-left"
          >
            <p className="text-xs font-semibold text-[var(--sf-text-primary)] truncate">
              {state.format_report?.output_device ?? "Audio Preferences"}
            </p>
            <p className="text-[11px] text-[var(--sf-text-secondary)] truncate mt-0.5">
              {state.format_report
                ? formatFriendlyQuality(state.format_report)
                : "High Quality · Ready"}
            </p>
          </button>
        </aside>

        {/* Main Scrollable Content */}
        <main className="flex-1 min-w-0 overflow-y-auto p-5 md:p-8">
          {selectedArtist ? (
            <ArtistProfileView
              artistName={selectedArtist}
              favorites={state.favorites}
              onBack={() => setSelectedArtist(null)}
            />
          ) : selectedPlaylist ? (
            <PlaylistDetailView
              playlist={selectedPlaylist}
              favorites={state.favorites}
              onBack={() => setSelectedPlaylist(null)}
            />
          ) : route === "home" ? (
            <HomeView
              state={state}
              displayName={displayName}
              onOpenQueue={() => setShowQueue(true)}
              onOpenLyrics={() => setShowLyrics(true)}
            />
          ) : route === "search" ? (
            <SearchView state={state} />
          ) : route === "library" ? (
            <LibraryView state={state} onOpenPlaylist={setSelectedPlaylist} />
          ) : route === "audiolab" ? (
            <AudioLabView state={state} />
          ) : (
            <SettingsView
              state={state}
              displayName={displayName}
              onUpdateDisplayName={(next) => {
                setDisplayName(next);
                setUserDisplayName(next);
              }}
              defaultSkin={defaultSkin}
              onSelectDefaultSkin={setDefaultSkin}
              romanizeLyrics={romanizeLyrics}
              onToggleRomanizeLyrics={toggleRomanizeLyrics}
              onReplayOnboarding={() => setShowOnboarding(true)}
            />
          )}
        </main>
      </div>

      {/* Desktop Player Bar */}
      <DesktopPlayerBar
        state={state}
        onOpenNowPlaying={() => setShowNowPlaying(true)}
        onOpenQueue={() => setShowQueue(true)}
        onOpenLyrics={() => setShowLyrics(true)}
      />

      {/* Mobile Floating Mini-Player + Bottom Bar */}
      <div className="md:hidden bg-[var(--sf-surface-playerbar)] border-t border-[var(--sf-border-subtle)]">
        {state.current_track && (
          <div
            onClick={() => setShowNowPlaying(true)}
            className="mx-3 my-2 px-3 py-2 rounded-2xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-strong)] flex items-center gap-3"
          >
            <Artwork
              url={state.current_track.artwork_url}
              title={state.current_track.title}
              className="w-10 h-10 rounded-xl"
            />
            <div className="min-w-0 flex-1">
              <p className="text-sm font-semibold text-[var(--sf-text-primary)] truncate">
                {state.current_track.title}
              </p>
              <p className="text-xs text-[var(--sf-text-secondary)] truncate">
                {trackArtist(state.current_track)}
              </p>
            </div>
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                state.playback_status === "Playing" ? api.pause() : api.resume();
              }}
              className="p-2 text-[var(--sf-text-primary)]"
            >
              {state.playback_status === "Playing" ? (
                <Pause className="w-5 h-5" />
              ) : (
                <Play className="w-5 h-5" />
              )}
            </button>
          </div>
        )}
        <div className="flex items-center justify-around py-2">
          {navItems.map((item) => {
            const active = route === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => selectRoute(item.id)}
                className={`flex flex-col items-center gap-1 text-[11px] ${
                  active ? "text-[var(--sf-accent)]" : "text-[var(--sf-text-muted)]"
                }`}
              >
                {item.icon}
                <span>{item.label}</span>
              </button>
            );
          })}
        </div>
      </div>

      {showNowPlaying && (
        <NowPlayingOverlay
          state={state}
          initialSkin={defaultSkin}
          romanizeLyrics={romanizeLyrics}
          onDismiss={() => setShowNowPlaying(false)}
          onOpenQueue={() => setShowQueue(true)}
          onOpenLyrics={() => setShowLyrics(true)}
        />
      )}
      {showLyrics && (
        <LyricsOverlay
          state={state}
          romanizeLyrics={romanizeLyrics}
          onDismiss={() => setShowLyrics(false)}
        />
      )}
      {showQueue && (
        <QueueOverlay state={state} onDismiss={() => setShowQueue(false)} />
      )}
      {showOnboarding && (
        <Onboarding
          initialName={displayName}
          onComplete={(nextName) => {
            setDisplayName(nextName);
            setShowOnboarding(false);
          }}
        />
      )}
      {toast && (
        <div className="fixed bottom-24 left-1/2 -translate-x-1/2 z-50 px-4 py-2 rounded-full bg-[var(--sf-bg-surface)] border border-[var(--sf-border-strong)] text-xs font-medium text-[var(--sf-text-primary)] shadow-lg pointer-events-none">
          {toast}
        </div>
      )}
    </div>
  );
}

function HomeView({
  state,
  displayName,
  onOpenQueue,
  onOpenLyrics,
}: {
  state: AppStateSnapshot;
  displayName: string;
  onOpenQueue: () => void;
  onOpenLyrics: () => void;
}) {
  const [filter, setFilter] = useState("All");
  const hero = state.current_track ?? state.history[0] ?? state.favorites[0] ?? null;
  const greeting = `${getTimeGreeting()}${displayName ? `, ${displayName}` : ""}`;

  const recentDistinct = useMemo(() => {
    const seen = new Set<string>();
    return state.history.filter((t) => {
      const k = trackKey(t);
      if (seen.has(k)) return false;
      seen.add(k);
      return true;
    });
  }, [state.history]);

  const upcoming =
    state.queue_index !== null ? state.queue.slice(state.queue_index + 1) : state.queue;

  const recommended = useMemo(() => {
    const seen = new Set<string>();
    return [...upcoming, ...state.favorites, ...recentDistinct]
      .filter((t) => {
        const k = trackKey(t);
        if (seen.has(k)) return false;
        seen.add(k);
        return true;
      })
      .slice(0, 12);
  }, [upcoming, state.favorites, recentDistinct]);

  const jumpBackIn = useMemo(() => {
    const seen = new Set<string>();
    return [...recentDistinct, ...state.favorites]
      .filter((t) => {
        const k = trackKey(t);
        if (seen.has(k)) return false;
        seen.add(k);
        return true;
      })
      .slice(0, 4);
  }, [recentDistinct, state.favorites]);

  const progress =
    state.duration_ms && state.duration_ms > 0
      ? Math.min(1, Math.max(0, state.position_ms / state.duration_ms))
      : 0.34;

  const waveHeights = [
    25, 55, 85, 45, 95, 65, 40, 75, 30, 88, 50, 35, 70, 92, 48, 62, 80, 38, 66, 90, 52, 30,
    74, 58, 84, 42, 68, 96, 54, 36, 72, 46, 60, 32, 50, 24,
  ];

  return (
    <div className="flex flex-col gap-8 pb-6 sf-fade-in">
      <header className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="font-display text-3xl font-bold text-[var(--sf-text-primary)]">
            {greeting}
          </h1>
          <p className="text-xs text-[var(--sf-text-secondary)] mt-1">
            Settle in and pick up right where you left off
          </p>
        </div>
        <div className="flex items-center gap-2">
          {["All", "Relax", "Mixes", "Focus"].map((chip) => (
            <button
              key={chip}
              type="button"
              onClick={() => setFilter(chip)}
              className={`px-3.5 py-1.5 rounded-full text-xs font-medium transition-colors ${
                filter === chip
                  ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] font-semibold"
                  : "bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)]"
              }`}
            >
              {chip}
            </button>
          ))}
        </div>
      </header>

      {/* Cozy Bento Hero Row */}
      <section className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-stretch">
        <div
          className="lg:col-span-7 rounded-3xl border border-[var(--sf-border-subtle)] p-6 flex flex-col sm:flex-row items-center gap-6"
          style={{ background: "var(--sf-grad-hero)" }}
        >
          <Artwork
            url={hero?.artwork_url}
            title={hero?.title ?? "Softify"}
            className="w-40 h-40 sm:w-[176px] sm:h-[176px] rounded-2xl border border-[var(--sf-border-subtle)] shadow-xl"
          />
          <div className="min-w-0 flex-1 w-full flex flex-col gap-3">
            <div className="flex items-center justify-between text-xs text-[var(--sf-text-secondary)]">
              <span className="px-2.5 py-0.5 rounded-full bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)] font-medium">
                {state.current_track ? "Now Playing" : "Quick Pick"}
              </span>
              <span className="font-mono-tech text-[var(--sf-text-muted)]">
                {formatMs(hero?.duration_ms)}
              </span>
            </div>
            <div>
              <h2 className="font-display text-2xl font-bold text-[var(--sf-text-primary)] truncate">
                {hero?.title ?? "Ready to listen"}
              </h2>
              <p className="text-sm text-[var(--sf-text-secondary)] truncate mt-0.5">
                {hero
                  ? [trackArtist(hero), hero.album].filter(Boolean).join(" · ")
                  : "Search for your favorite songs or artists to begin"}
              </p>
            </div>
            <div className="flex items-center gap-[3px] h-5">
              {waveHeights.map((h, i) => (
                <div
                  key={i}
                  className="flex-1 rounded-full"
                  style={{
                    height: `${h}%`,
                    backgroundColor:
                      i / waveHeights.length <= progress
                        ? "var(--sf-accent)"
                        : "var(--sf-border-strong)",
                  }}
                />
              ))}
            </div>
            {hero && (
              <div className="flex items-center gap-2.5 pt-1">
                <button
                  type="button"
                  onClick={() => api.playTrack(hero)}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] text-xs font-semibold hover:brightness-105"
                >
                  <Play className="w-3.5 h-3.5 fill-current" />
                  Play Now
                </button>
                <button
                  type="button"
                  onClick={onOpenQueue}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full border border-[var(--sf-border-strong)] text-xs font-medium text-[var(--sf-text-primary)] hover:bg-[var(--sf-surface-card-hover)]"
                >
                  <ListMusic className="w-3.5 h-3.5" />
                  Queue
                </button>
                <button
                  type="button"
                  disabled={!state.current_track}
                  onClick={onOpenLyrics}
                  className="p-2 rounded-full border border-[var(--sf-border-strong)] text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)] hover:bg-[var(--sf-surface-card-hover)] disabled:opacity-40"
                >
                  <Mic2 className="w-4 h-4" />
                </button>
              </div>
            )}
          </div>
        </div>

        {jumpBackIn.length > 0 && (
          <div className="lg:col-span-5 flex flex-col gap-3">
            <h3 className="text-base font-semibold text-[var(--sf-text-primary)]">Jump Back In</h3>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 flex-1">
              {jumpBackIn.map((t) => (
                <button
                  key={`jbi-${trackKey(t)}`}
                  type="button"
                  onClick={() => api.playTrack(t)}
                  className="flex items-center gap-3 p-3 rounded-2xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] hover:bg-[var(--sf-surface-card-hover)] transition-colors text-left"
                >
                  <Artwork url={t.artwork_url} title={t.title} className="w-12 h-12 rounded-xl" />
                  <div className="min-w-0 flex-1">
                    <p className="text-xs font-semibold text-[var(--sf-text-primary)] truncate">
                      {t.title}
                    </p>
                    <p className="text-[11px] text-[var(--sf-text-secondary)] truncate">
                      {trackArtist(t)}
                    </p>
                  </div>
                </button>
              ))}
            </div>
          </div>
        )}
      </section>

      {recentDistinct.length > 0 && (
        <section className="flex flex-col gap-3">
          <h3 className="text-lg font-semibold text-[var(--sf-text-primary)]">Recently Played</h3>
          <div className="flex gap-4 overflow-x-auto pb-2">
            {recentDistinct.slice(0, 12).map((t) => (
              <SquareCard key={`rp-${trackKey(t)}`} track={t} />
            ))}
          </div>
        </section>
      )}

      {recommended.length > 0 && (
        <section className="flex flex-col gap-3">
          <h3 className="text-lg font-semibold text-[var(--sf-text-primary)]">
            Recommended For You
          </h3>
          <div className="flex gap-4 overflow-x-auto pb-2">
            {recommended.map((t) => (
              <SquareCard key={`rec-${trackKey(t)}`} track={t} />
            ))}
          </div>
        </section>
      )}

      {state.favorites.length > 0 && (
        <section className="flex flex-col gap-2">
          <h3 className="text-lg font-semibold text-[var(--sf-text-primary)]">Favorites</h3>
          <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] px-2 py-1">
            {state.favorites.slice(0, 10).map((t) => (
              <TrackRow key={`fav-${trackKey(t)}`} track={t} isFavorite />
            ))}
          </div>
        </section>
      )}
    </div>
  );
}

function SquareCard({ track }: { track: TrackMeta }) {
  return (
    <button
      type="button"
      onClick={() => api.playTrack(track)}
      className="group w-[164px] shrink-0 rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] hover:bg-[var(--sf-surface-card-hover)] transition-colors p-3 flex flex-col gap-2.5 text-left"
    >
      <div className="relative w-[140px] h-[140px]">
        <Artwork
          url={track.artwork_url}
          title={track.title}
          className="w-[140px] h-[140px] rounded-2xl"
        />
        <span className="absolute bottom-2 right-2 w-8 h-8 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] flex items-center justify-center shadow-lg opacity-95 group-hover:scale-105 transition-transform">
          <Play className="w-4 h-4 fill-current ml-0.5" />
        </span>
      </div>
      <div className="min-w-0 w-full">
        <p className="text-sm font-semibold text-[var(--sf-text-primary)] truncate">
          {track.title}
        </p>
        <p className="text-xs text-[var(--sf-text-secondary)] truncate">{trackArtist(track)}</p>
      </div>
    </button>
  );
}

function SearchView({ state }: { state: AppStateSnapshot }) {
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<TrackMeta[]>([]);
  const [searching, setSearching] = useState(false);
  const favSet = useMemo(() => new Set(state.favorites.map(trackKey)), [state.favorites]);

  const runSearch = async (q: string) => {
    if (!q.trim() || searching) return;
    setSearching(true);
    try {
      setResults(await api.search(q.trim(), 25));
    } finally {
      setSearching(false);
    }
  };

  const genres = [
    ["Bollywood Hits", "Hindi · Soundtracks", "#332520"],
    ["Lo-Fi & Chill", "Focus · Late Night", "#24302A"],
    ["Romantic", "Love & Soul", "#392329"],
    ["Pop", "Charts & Hits", "#2B2639"],
    ["Hip-Hop", "Beats & Bars", "#362C1E"],
    ["Indie", "Alternative & Acoustic", "#202D36"],
  ];

  return (
    <div className="flex flex-col gap-5 pb-6 sf-fade-in">
      <h1 className="font-display text-3xl font-bold text-[var(--sf-text-primary)]">Search</h1>

      <form
        onSubmit={(e) => {
          e.preventDefault();
          runSearch(query);
        }}
        className="flex items-center gap-3"
      >
        <div className="relative flex-1">
          <Search className="w-4 h-4 text-[var(--sf-text-secondary)] absolute left-4 top-1/2 -translate-y-1/2" />
          <input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Artists, songs, albums, or moods"
            className="w-full pl-11 pr-4 py-2.5 rounded-full bg-[var(--sf-surface-card)] border border-[var(--sf-border-strong)] text-sm text-[var(--sf-text-primary)] placeholder-[var(--sf-text-muted)] focus:outline-none focus:border-[var(--sf-accent)]"
          />
        </div>
        <button
          type="submit"
          disabled={searching || !query.trim()}
          className="px-5 py-2.5 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] text-sm font-semibold disabled:opacity-50"
        >
          {searching ? "Searching..." : "Search"}
        </button>
      </form>

      {results.length === 0 ? (
        <div className="flex flex-col gap-3">
          <h2 className="text-lg font-semibold text-[var(--sf-text-primary)]">Browse Moods</h2>
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
            {genres.map(([title, sub, bg]) => (
              <button
                key={title}
                type="button"
                onClick={() => {
                  setQuery(title);
                  runSearch(title);
                }}
                style={{ backgroundColor: bg }}
                className="h-24 rounded-3xl border border-[var(--sf-border-subtle)] p-4 flex flex-col justify-between text-left hover:brightness-110 transition-all"
              >
                <span className="text-base font-bold text-[var(--sf-text-primary)]">{title}</span>
                <span className="text-xs text-[var(--sf-text-secondary)]">{sub}</span>
              </button>
            ))}
          </div>
        </div>
      ) : (
        <div className="flex flex-col gap-5">
          <div>
            <p className="text-sm font-medium text-[var(--sf-text-secondary)] mb-2">Top Result</p>
            <div
              onClick={() =>
                api.playTrack(results[0]).catch((err) =>
                  window.dispatchEvent(
                    new CustomEvent("softify:toast", {
                      detail: `Playback failed: ${String(err)}`,
                    }),
                  ),
                )
              }
              className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-4 flex items-center gap-4 cursor-pointer hover:bg-[var(--sf-surface-card-hover)]"
            >
              <Artwork
                url={results[0].artwork_url}
                title={results[0].title}
                className="w-20 h-20 rounded-2xl"
              />
              <div className="min-w-0 flex-1">
                <h3 className="font-display text-xl font-bold text-[var(--sf-text-primary)] truncate">
                  {results[0].title}
                </h3>
                <p className="text-sm text-[var(--sf-text-secondary)] truncate">
                  {trackArtist(results[0])}
                  {results[0].album ? ` · ${results[0].album}` : ""}
                </p>
              </div>
              <button
                type="button"
                className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] text-xs font-semibold"
              >
                <Play className="w-3.5 h-3.5 fill-current" />
                Play
              </button>
            </div>
          </div>

          <div>
            <p className="text-sm font-medium text-[var(--sf-text-secondary)] mb-2">Tracks</p>
            <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] px-2 py-1">
              {results.map((t, i) => (
                <TrackRow
                  key={`sr-${i}-${trackKey(t)}`}
                  track={t}
                  isFavorite={favSet.has(trackKey(t))}
                />
              ))}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

function LibraryView({
  state,
  onOpenPlaylist,
}: {
  state: AppStateSnapshot;
  onOpenPlaylist: (p: PlaylistSummaryDto) => void;
}) {
  const [tab, setTab] = useState<"playlists" | "likes" | "history">("playlists");
  const [name, setName] = useState("");
  const [importInput, setImportInput] = useState("");
  const [importName, setImportName] = useState("");
  const [importing, setImporting] = useState(false);
  const [importStatus, setImportStatus] = useState<string | null>(null);
  const favSet = useMemo(() => new Set(state.favorites.map(trackKey)), [state.favorites]);

  const create = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim()) return;
    await api.createPlaylist(name.trim());
    setName("");
  };

  const runImport = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!importInput.trim() || importing) return;
    setImporting(true);
    setImportStatus("Fetching & matching tracks...");
    try {
      const res = await api.importSpotifyPlaylist(
        importInput.trim(),
        importName.trim() || undefined,
      );
      setImportStatus(
        `Imported "${res.playlist_name}": ${res.matched} matched, ${res.needs_review} review, ${res.failed} failed (of ${res.total})`,
      );
      setImportInput("");
      setImportName("");
    } catch (err) {
      setImportStatus(`Import failed: ${String(err)}`);
    } finally {
      setImporting(false);
    }
  };

  return (
    <div className="flex flex-col gap-5 pb-6 sf-fade-in">
      <h1 className="font-display text-3xl font-bold text-[var(--sf-text-primary)]">Library</h1>
      <div className="flex items-center gap-2">
        {(
          [
            ["playlists", "Playlists"],
            ["likes", "Likes"],
            ["history", "History"],
          ] as const
        ).map(([id, label]) => (
          <button
            key={id}
            type="button"
            onClick={() => setTab(id)}
            className={`px-4 py-1.5 rounded-full text-xs font-medium ${
              tab === id
                ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] font-semibold"
                : "bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] text-[var(--sf-text-secondary)]"
            }`}
          >
            {label}
          </button>
        ))}
      </div>

      {tab === "playlists" && (
        <>
          <form onSubmit={create} className="flex items-center gap-2 max-w-md">
            <input
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="New playlist name"
              className="flex-1 px-4 py-2 rounded-full bg-[var(--sf-surface-card)] border border-[var(--sf-border-strong)] text-sm text-[var(--sf-text-primary)] placeholder-[var(--sf-text-muted)] focus:outline-none focus:border-[var(--sf-accent)]"
            />
            <button
              type="submit"
              disabled={!name.trim()}
              className="inline-flex items-center gap-1 px-4 py-2 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] text-xs font-semibold disabled:opacity-50"
            >
              <Plus className="w-3.5 h-3.5" />
              Create
            </button>
          </form>

          <form
            onSubmit={runImport}
            className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-4 flex flex-col gap-3 max-w-2xl"
          >
            <div className="flex items-center justify-between gap-2">
              <span className="text-sm font-semibold text-[var(--sf-text-primary)]">
                Import Playlist (Link or CSV)
              </span>
              <span className="text-[11px] text-[var(--sf-text-muted)]">
                Instant local matching
              </span>
            </div>
            <div className="flex flex-col sm:flex-row gap-2">
              <input
                value={importInput}
                onChange={(e) => setImportInput(e.target.value)}
                placeholder="Paste Spotify playlist URL/ID or Exportify CSV..."
                className="flex-1 px-3.5 py-2 rounded-xl bg-[var(--sf-surface-input)] border border-[var(--sf-border-strong)] text-xs text-[var(--sf-text-primary)] placeholder-[var(--sf-text-muted)] focus:outline-none focus:border-[var(--sf-accent)]"
              />
              <input
                value={importName}
                onChange={(e) => setImportName(e.target.value)}
                placeholder="Custom name (optional)"
                className="sm:w-44 px-3.5 py-2 rounded-xl bg-[var(--sf-surface-input)] border border-[var(--sf-border-strong)] text-xs text-[var(--sf-text-primary)] placeholder-[var(--sf-text-muted)] focus:outline-none focus:border-[var(--sf-accent)]"
              />
              <button
                type="submit"
                disabled={importing || !importInput.trim()}
                className="px-4 py-2 rounded-xl bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] text-xs font-semibold disabled:opacity-50"
              >
                {importing ? "Importing..." : "Import"}
              </button>
            </div>
            {importStatus && (
              <p className="text-xs text-[var(--sf-text-secondary)]">{importStatus}</p>
            )}
          </form>

          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
            {state.playlists.map((pl) => (
              <div
                key={pl.id}
                onClick={() => onOpenPlaylist(pl)}
                className="group flex items-center gap-3 p-3.5 rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] hover:bg-[var(--sf-surface-card-hover)] cursor-pointer text-left"
              >
                {pl.artwork_url ? (
                  <Artwork
                    url={pl.artwork_url}
                    title={pl.name}
                    className="w-14 h-14 rounded-2xl"
                  />
                ) : (
                  <div className="w-14 h-14 rounded-2xl shrink-0 bg-[var(--sf-bg-surface)] border border-[var(--sf-border-strong)] flex items-center justify-center text-[var(--sf-text-secondary)]">
                    <ListMusic className="w-6 h-6" />
                  </div>
                )}
                <div className="min-w-0 flex-1">
                  <p className="text-sm font-semibold text-[var(--sf-text-primary)] truncate">
                    {pl.name}
                  </p>
                  <p className="text-xs text-[var(--sf-text-secondary)]">
                    {pl.track_count} tracks
                  </p>
                </div>
                <button
                  type="button"
                  title="Delete playlist"
                  onClick={(e) => {
                    e.stopPropagation();
                    api.deletePlaylist(pl.id).then(() =>
                      window.dispatchEvent(
                        new CustomEvent("softify:toast", { detail: `Deleted '${pl.name}'` }),
                      ),
                    );
                  }}
                  className="p-2 rounded-full text-[var(--sf-text-muted)] hover:text-[var(--sf-danger)] hover:bg-[var(--sf-bg-surface-hover)] opacity-0 group-hover:opacity-100 transition-opacity"
                >
                  <Trash2 className="w-4 h-4" />
                </button>
              </div>
            ))}
          </div>
        </>
      )}

      {tab === "likes" && (
        <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] px-2 py-1">
          {state.favorites.map((t, i) => (
            <TrackRow key={`lk-${i}-${trackKey(t)}`} track={t} isFavorite />
          ))}
        </div>
      )}

      {tab === "history" && (
        <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] px-2 py-1">
          {state.history.map((t, i) => (
            <TrackRow
              key={`hs-${i}-${trackKey(t)}`}
              track={t}
              isFavorite={favSet.has(trackKey(t))}
            />
          ))}
        </div>
      )}
    </div>
  );
}

function PlaylistDetailView({
  playlist,
  favorites,
  onBack,
}: {
  playlist: PlaylistSummaryDto;
  favorites: TrackMeta[];
  onBack: () => void;
}) {
  const [tracks, setTracks] = useState<TrackMeta[]>([]);
  const [plName, setPlName] = useState(playlist.name);
  const [renaming, setRenaming] = useState(false);
  const [draftName, setDraftName] = useState(playlist.name);
  const favSet = useMemo(() => new Set(favorites.map(trackKey)), [favorites]);

  const reloadTracks = () => {
    api.playlistTracks(playlist.id).then(setTracks).catch(() => {});
  };

  useEffect(() => {
    setPlName(playlist.name);
    setDraftName(playlist.name);
    reloadTracks();
  }, [playlist.id]);

  const submitRename = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = draftName.trim();
    if (!trimmed) return;
    api
      .renamePlaylist(playlist.id, trimmed)
      .then(() => {
        setPlName(trimmed);
        setRenaming(false);
        window.dispatchEvent(
          new CustomEvent("softify:toast", { detail: `Renamed playlist to '${trimmed}'` }),
        );
      })
      .catch(() => {});
  };

  return (
    <div className="flex flex-col gap-5 pb-6 sf-fade-in">
      <div className="flex items-center gap-3 flex-wrap">
        <button
          type="button"
          onClick={onBack}
          className="p-2 rounded-full bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] text-[var(--sf-text-primary)]"
        >
          <ArrowLeft className="w-4 h-4" />
        </button>
        {playlist.artwork_url ? (
          <Artwork url={playlist.artwork_url} title={plName} className="w-12 h-12 rounded-2xl" />
        ) : (
          <div className="w-12 h-12 rounded-2xl shrink-0 bg-[var(--sf-bg-surface)] border border-[var(--sf-border-strong)] flex items-center justify-center text-[var(--sf-text-secondary)]">
            <ListMusic className="w-5 h-5" />
          </div>
        )}
        <div className="flex-1 min-w-0">
          {renaming ? (
            <form onSubmit={submitRename} className="flex items-center gap-2">
              <input
                value={draftName}
                onChange={(e) => setDraftName(e.target.value)}
                autoFocus
                className="px-3 py-1 rounded-xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-strong)] text-sm text-[var(--sf-text-primary)] focus:outline-none focus:border-[var(--sf-accent)]"
              />
              <button
                type="submit"
                className="p-1.5 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)]"
                title="Save name"
              >
                <Check className="w-3.5 h-3.5" />
              </button>
            </form>
          ) : (
            <div className="flex items-center gap-2">
              <h1 className="font-display text-2xl font-bold text-[var(--sf-text-primary)] truncate">
                {plName}
              </h1>
              <button
                type="button"
                title="Rename playlist"
                onClick={() => setRenaming(true)}
                className="p-1.5 rounded-full text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)] hover:bg-[var(--sf-surface-card-hover)]"
              >
                <Pencil className="w-3.5 h-3.5" />
              </button>
            </div>
          )}
          <p className="text-xs text-[var(--sf-text-secondary)]">{tracks.length} tracks</p>
        </div>
        <div className="flex items-center gap-2">
          {tracks.length > 0 && (
            <>
              <button
                type="button"
                onClick={() => api.playTrack(tracks[0])}
                className="px-4 py-2 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] text-xs font-semibold"
              >
                Play All
              </button>
              <button
                type="button"
                onClick={async () => {
                  for (const t of tracks) {
                    await api.enqueue(t);
                  }
                  window.dispatchEvent(
                    new CustomEvent("softify:toast", {
                      detail: `Queued ${tracks.length} tracks`,
                    }),
                  );
                }}
                className="px-3.5 py-2 rounded-full bg-[var(--sf-surface-card)] text-[var(--sf-text-primary)] text-xs font-medium border border-[var(--sf-border-strong)]"
              >
                Queue All
              </button>
            </>
          )}
          <button
            type="button"
            title="Delete playlist"
            onClick={() => {
              api.deletePlaylist(playlist.id).then(() => {
                window.dispatchEvent(
                  new CustomEvent("softify:toast", { detail: `Deleted '${plName}'` }),
                );
                onBack();
              });
            }}
            className="p-2 rounded-full bg-[var(--sf-surface-card)] text-[var(--sf-text-secondary)] hover:text-[var(--sf-danger)] border border-[var(--sf-border-strong)]"
          >
            <Trash2 className="w-4 h-4" />
          </button>
        </div>
      </div>

      <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] px-2 py-1">
        {tracks.map((t, i) => (
          <TrackRow
            key={`pl-${i}-${trackKey(t)}`}
            track={t}
            isFavorite={favSet.has(trackKey(t))}
            onRemove={() => {
              api.removeFromPlaylist(playlist.id, t).then(() => {
                setTracks((prev) =>
                  prev.filter(
                    (item) =>
                      !(
                        item.provider === t.provider &&
                        item.provider_track_id === t.provider_track_id
                      ),
                  ),
                );
              });
            }}
          />
        ))}
      </div>
    </div>
  );
}

function ArtistProfileView({
  artistName,
  favorites,
  onBack,
}: {
  artistName: string;
  favorites: TrackMeta[];
  onBack: () => void;
}) {
  const [profile, setProfile] = useState<ArtistProfileDto | null>(null);
  const [loading, setLoading] = useState(true);
  const favSet = useMemo(() => new Set(favorites.map(trackKey)), [favorites]);

  useEffect(() => {
    setLoading(true);
    api
      .getArtistProfile(artistName)
      .then(setProfile)
      .catch(() => {})
      .finally(() => setLoading(false));
  }, [artistName]);

  return (
    <div className="flex flex-col gap-6 pb-6 sf-fade-in">
      <div
        className="relative overflow-hidden rounded-3xl border border-[var(--sf-border-strong)] p-6"
        style={{ background: "var(--sf-grad-artist)" }}
      >
        <div className="relative flex flex-col sm:flex-row sm:items-end gap-5">
          <button
            type="button"
            onClick={onBack}
            className="self-start p-2 rounded-full bg-[var(--sf-bg-base)]/70 border border-[var(--sf-border-strong)] text-[var(--sf-text-primary)]"
          >
            <ArrowLeft className="w-4 h-4" />
          </button>
          <Artwork
            url={profile?.artwork_url ?? null}
            title={artistName}
            className="w-24 h-24 rounded-full border-2 border-[var(--sf-accent)]/40 shadow-2xl"
          />
          <div className="flex-1 min-w-0">
            <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full bg-[var(--sf-bg-accent-soft)] text-[11px] font-medium text-[var(--sf-accent)]">
              Artist
            </span>
            <h1 className="font-display text-3xl md:text-4xl font-extrabold text-[var(--sf-text-primary)] truncate mt-1.5">
              {profile?.name ?? artistName}
            </h1>
            <p className="text-xs text-[var(--sf-text-secondary)] mt-1">
              {loading
                ? "Loading discography..."
                : `${profile?.top_tracks.length ?? 0} top tracks · ${
                    profile?.albums.length ?? 0
                  } releases`}
            </p>
          </div>
          {profile && profile.top_tracks.length > 0 && (
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => api.playTrack(profile.top_tracks[0])}
                className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] text-xs font-semibold"
              >
                <Play className="w-3.5 h-3.5 fill-current" />
                Play Top
              </button>
              <button
                type="button"
                onClick={async () => {
                  for (const t of profile.top_tracks.slice(0, 10)) {
                    await api.enqueue(t);
                  }
                  window.dispatchEvent(
                    new CustomEvent("softify:toast", {
                      detail: `Queued ${Math.min(10, profile.top_tracks.length)} tracks by ${artistName}`,
                    }),
                  );
                }}
                className="px-3.5 py-2 rounded-full bg-[var(--sf-surface-card)] text-[var(--sf-text-primary)] text-xs font-medium border border-[var(--sf-border-strong)]"
              >
                Queue Top
              </button>
            </div>
          )}
        </div>
      </div>

      <section className="flex flex-col gap-3">
        <h2 className="font-display text-lg font-bold text-[var(--sf-text-primary)]">
          Popular Tracks
        </h2>
        <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] px-2 py-1">
          {loading ? (
            <p className="text-xs text-[var(--sf-text-secondary)] p-4">
              Fetching tracks for {artistName}...
            </p>
          ) : profile && profile.top_tracks.length > 0 ? (
            profile.top_tracks.map((t, i) => (
              <TrackRow
                key={`art-${i}-${trackKey(t)}`}
                track={t}
                isFavorite={favSet.has(trackKey(t))}
              />
            ))
          ) : (
            <p className="text-xs text-[var(--sf-text-secondary)] p-4">
              No tracks found for this artist.
            </p>
          )}
        </div>
      </section>

      {profile && profile.albums.length > 0 && (
        <section className="flex flex-col gap-3">
          <h2 className="font-display text-lg font-bold text-[var(--sf-text-primary)]">
            Albums & Singles
          </h2>
          <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 gap-3">
            {profile.albums.map((alb) => (
              <div
                key={alb.title}
                className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-3 flex flex-col gap-2"
              >
                {alb.artwork_url ? (
                  <Artwork
                    url={alb.artwork_url}
                    title={alb.title}
                    className="w-full aspect-square rounded-2xl"
                  />
                ) : (
                  <div className="w-full aspect-square rounded-2xl bg-[var(--sf-bg-surface)] flex items-center justify-center text-[var(--sf-text-muted)]">
                    <Disc3 className="w-8 h-8" />
                  </div>
                )}
                <p className="text-xs font-semibold text-[var(--sf-text-primary)] truncate">
                  {alb.title}
                </p>
                <p className="text-[11px] text-[var(--sf-text-secondary)]">
                  {alb.track_count} tracks
                </p>
              </div>
            ))}
          </div>
        </section>
      )}
    </div>
  );
}

function SwitchToggle({
  enabled,
  onToggle,
}: {
  enabled: boolean;
  onToggle: () => void;
}) {
  return (
    <button
      type="button"
      onClick={onToggle}
      className={`w-11 h-6 rounded-full transition-colors p-0.5 shrink-0 ${
        enabled ? "bg-[var(--sf-accent)]" : "bg-[var(--sf-border-strong)]"
      }`}
    >
      <div
        className={`w-5 h-5 rounded-full transition-transform ${
          enabled
            ? "translate-x-5 bg-[var(--sf-accent-contrast)]"
            : "translate-x-0 bg-[var(--sf-text-secondary)]"
        }`}
      />
    </button>
  );
}

type AudioLabSettings = {
  eqEnabled: boolean;
  preset: string;
  gainsDb: number[];
  preampDb: number;
  quality: string;
  gapless: boolean;
  crossfadeSec: number;
  wideningEnabled: boolean;
  widening3d: number;
  eightDEnabled: boolean;
  eightDPreset: "Chill" | "Balanced" | "Extreme";
  eightDSpeed: number;
  eightDDepth: number;
  reverbEnabled: boolean;
  reverbPreset: "Room" | "Studio" | "Hall" | "Cathedral" | "Dreamy";
  reverbMix: number;
  reverbRoom: number;
  reverbDamp: number;
  monoEnabled: boolean;
};

const DEFAULT_AUDIO_LAB_SETTINGS: AudioLabSettings = {
  eqEnabled: true,
  preset: "Flat",
  gainsDb: Array(14).fill(0),
  preampDb: 0,
  quality: "320",
  gapless: true,
  crossfadeSec: 0,
  wideningEnabled: false,
  widening3d: 65,
  eightDEnabled: false,
  eightDPreset: "Balanced",
  eightDSpeed: 0.16,
  eightDDepth: 85,
  reverbEnabled: false,
  reverbPreset: "Room",
  reverbMix: 35,
  reverbRoom: 55,
  reverbDamp: 45,
  monoEnabled: false,
};

function loadAudioLabSettings(): AudioLabSettings {
  try {
    const raw = localStorage.getItem("softify.audiolab.v1");
    if (!raw) return DEFAULT_AUDIO_LAB_SETTINGS;
    const parsed = JSON.parse(raw) as Partial<AudioLabSettings>;
    return {
      ...DEFAULT_AUDIO_LAB_SETTINGS,
      ...parsed,
      gainsDb:
        Array.isArray(parsed.gainsDb) && parsed.gainsDb.length === 14
          ? parsed.gainsDb
          : DEFAULT_AUDIO_LAB_SETTINGS.gainsDb,
    };
  } catch {
    return DEFAULT_AUDIO_LAB_SETTINGS;
  }
}

function AudioLabView({ state }: { state: AppStateSnapshot }) {
  const [init] = useState<AudioLabSettings>(() => loadAudioLabSettings());
  const [eqEnabled, setEqEnabled] = useState(init.eqEnabled);
  const [preset, setPreset] = useState(init.preset);
  const [gainsDb, setGainsDb] = useState<number[]>(init.gainsDb);
  const [preampDb, setPreampDb] = useState(init.preampDb);
  const [quality, setQuality] = useState(init.quality);
  const [gapless, setGapless] = useState(init.gapless);
  const [crossfadeSec, setCrossfadeSec] = useState(init.crossfadeSec);

  const [wideningEnabled, setWideningEnabled] = useState(init.wideningEnabled);
  const [widening3d, setWidening3d] = useState(init.widening3d);
  const [eightDEnabled, setEightDEnabled] = useState(init.eightDEnabled);
  const [eightDPreset, setEightDPreset] = useState<"Chill" | "Balanced" | "Extreme">(
    init.eightDPreset,
  );
  const [eightDSpeed, setEightDSpeed] = useState(init.eightDSpeed);
  const [eightDDepth, setEightDDepth] = useState(init.eightDDepth);
  const [reverbEnabled, setReverbEnabled] = useState(init.reverbEnabled);
  const [reverbPreset, setReverbPreset] = useState<
    "Room" | "Studio" | "Hall" | "Cathedral" | "Dreamy"
  >(init.reverbPreset);
  const [reverbMix, setReverbMix] = useState(init.reverbMix);
  const [reverbRoom, setReverbRoom] = useState(init.reverbRoom);
  const [reverbDamp, setReverbDamp] = useState(init.reverbDamp);
  const [monoEnabled, setMonoEnabled] = useState(init.monoEnabled);

  useEffect(() => {
    try {
      const payload: AudioLabSettings = {
        eqEnabled,
        preset,
        gainsDb,
        preampDb,
        quality,
        gapless,
        crossfadeSec,
        wideningEnabled,
        widening3d,
        eightDEnabled,
        eightDPreset,
        eightDSpeed,
        eightDDepth,
        reverbEnabled,
        reverbPreset,
        reverbMix,
        reverbRoom,
        reverbDamp,
        monoEnabled,
      };
      localStorage.setItem("softify.audiolab.v1", JSON.stringify(payload));
    } catch {
      // ignore storage errors
    }
  }, [
    eqEnabled,
    preset,
    gainsDb,
    preampDb,
    quality,
    gapless,
    crossfadeSec,
    wideningEnabled,
    widening3d,
    eightDEnabled,
    eightDPreset,
    eightDSpeed,
    eightDDepth,
    reverbEnabled,
    reverbPreset,
    reverbMix,
    reverbRoom,
    reverbDamp,
    monoEnabled,
  ]);

  const reportErr = (err: unknown) => {
    window.dispatchEvent(
      new CustomEvent("softify:toast", { detail: `Audio update failed: ${String(err)}` }),
    );
  };

  const pushSpatial = (overrides?: {
    wideningEnabled?: boolean;
    widening3dPct?: number;
    eightDEnabled?: boolean;
    eightDSpeedHz?: number;
    eightDDepthPct?: number;
    reverbEnabled?: boolean;
    reverbMixPct?: number;
    reverbRoomPct?: number;
    reverbDampPct?: number;
    monoEnabled?: boolean;
  }) => {
    api
      .setSpatialConfig({
        wideningEnabled: overrides?.wideningEnabled ?? wideningEnabled,
        widening3dPct: overrides?.widening3dPct ?? widening3d,
        eightDEnabled: overrides?.eightDEnabled ?? eightDEnabled,
        eightDSpeedHz: overrides?.eightDSpeedHz ?? eightDSpeed,
        eightDDepthPct: overrides?.eightDDepthPct ?? eightDDepth,
        reverbEnabled: overrides?.reverbEnabled ?? reverbEnabled,
        reverbMixPct: overrides?.reverbMixPct ?? reverbMix,
        reverbRoomPct: overrides?.reverbRoomPct ?? reverbRoom,
        reverbDampPct: overrides?.reverbDampPct ?? reverbDamp,
        monoEnabled: overrides?.monoEnabled ?? monoEnabled,
      })
      .catch(reportErr);
  };

  const bands = [
    "32",
    "64",
    "125",
    "250",
    "500",
    "1k",
    "2k",
    "3k",
    "4k",
    "6k",
    "8k",
    "10k",
    "12k",
    "16k",
  ];
  const presetGains: Record<string, number[]> = {
    Flat: Array(14).fill(0),
    "AutoEQ · Harman": [4.5, 3.5, 1.5, -0.5, -1.0, 0.5, 2.0, 3.0, 3.5, 2.5, 1.5, 2.0, 1.0, 0.0],
    "Bass Boost": [8.0, 7.0, 5.0, 2.5, 0.5, 0.0, 0.0, 0.0, 0.5, 0.5, 0.0, 0.0, 0.0, 0.0],
    "Sub-Bass Heavy": [9.5, 8.5, 6.0, 2.5, 0.0, -1.0, 0.0, 0.5, 1.0, 1.0, 0.5, 0.0, 0.0, 0.0],
    Vocal: [-2.0, -1.5, -0.5, 1.0, 3.0, 5.5, 6.5, 6.0, 4.5, 2.0, 0.5, 0.0, -0.5, -1.0],
    Pop: [2.5, 2.0, 1.0, 0.0, -0.5, 0.5, 2.0, 3.0, 3.5, 3.0, 2.0, 1.5, 1.0, 0.5],
    "Electronic / EDM": [6.5, 5.5, 3.5, 1.0, -1.0, 0.0, 2.0, 3.0, 4.0, 4.5, 4.0, 3.0, 2.5, 2.0],
    Rock: [5.0, 4.0, 2.5, 0.5, -1.5, -1.0, 1.5, 3.5, 4.5, 4.0, 3.0, 2.5, 2.0, 1.5],
    "Hip-Hop": [7.5, 6.5, 4.0, 1.5, -0.5, 0.5, 1.5, 2.0, 1.5, 2.0, 2.5, 2.0, 1.0, 0.5],
    Acoustic: [2.5, 2.0, 1.0, 0.5, 1.5, 2.5, 2.0, 2.5, 3.0, 3.5, 3.0, 2.0, 1.5, 1.0],
    Jazz: [3.0, 2.5, 1.5, 1.0, -0.5, 1.0, 2.5, 2.0, 1.5, 2.0, 2.5, 3.0, 2.5, 2.0],
    Classical: [3.5, 2.5, 1.0, 0.0, -0.5, 0.0, 1.0, 2.0, 2.5, 3.0, 3.5, 3.5, 3.0, 2.5],
    "Late Night": [4.0, 3.0, 1.5, 0.5, 0.0, 1.0, 2.0, 2.0, 1.0, 0.0, -1.5, -2.5, -3.0, -3.5],
    "Treble Sparkle": [0.0, 0.0, 0.0, 0.0, 0.0, 0.5, 1.5, 2.5, 4.0, 5.5, 6.5, 7.0, 6.5, 5.5],
  };

  const applyEq = (nextGains: number[], nextPreamp: number, nextPreset: string) => {
    setGainsDb(nextGains);
    setPreampDb(nextPreamp);
    setPreset(nextPreset);
    api.setEqBands(nextGains, nextPreamp).catch(reportErr);
  };

  return (
    <div className="flex flex-col gap-6 pb-6 sf-fade-in">
      <div className="flex items-center justify-between gap-4">
        <h1 className="font-display text-3xl font-bold text-[var(--sf-text-primary)]">
          Audio Lab
        </h1>
        <span className="px-3.5 py-1 rounded-full bg-[var(--sf-surface-pill)] border border-[var(--sf-border-subtle)] text-xs font-medium text-[var(--sf-text-secondary)]">
          Audio Preferences
        </span>
      </div>

      {/* Equalizer Card with ON/OFF Toggle */}
      <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 flex flex-col gap-4">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold text-[var(--sf-text-primary)]">
              14-Band Equalizer
            </h2>
            <p className="text-xs text-[var(--sf-text-secondary)]">
              {eqEnabled ? preset : "Bypassed"}
            </p>
          </div>
          <SwitchToggle
            enabled={eqEnabled}
            onToggle={() => {
              const next = !eqEnabled;
              setEqEnabled(next);
              api.setEqEnabled(next).catch(reportErr);
            }}
          />
        </div>

        <div className="flex items-center gap-1.5 overflow-x-auto no-scrollbar pb-1">
          {[...Object.keys(presetGains), ...(preset === "Custom" ? ["Custom"] : [])].map((p) => (
            <button
              key={p}
              type="button"
              disabled={!eqEnabled}
              onClick={() => {
                const target = presetGains[p];
                if (target) applyEq([...target], preampDb, p);
              }}
              className={`shrink-0 px-3 py-1.5 rounded-full text-xs font-medium whitespace-nowrap disabled:opacity-40 ${
                preset === p
                  ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] font-semibold"
                  : "bg-[var(--sf-bg-surface)] text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)]"
              }`}
            >
              {p}
            </button>
          ))}
        </div>

        <div
          className={`flex flex-col gap-4 ${eqEnabled ? "" : "opacity-40 pointer-events-none"}`}
        >
          <div className="flex items-center justify-between">
            <label className="flex items-center gap-2 font-mono-tech text-[11px] text-[var(--sf-text-secondary)]">
              <span>
                Preamp {preampDb > 0 ? `+${preampDb.toFixed(1)}` : preampDb.toFixed(1)} dB
              </span>
              <input
                type="range"
                min={-12}
                max={12}
                step={0.5}
                value={preampDb}
                onChange={(e) => applyEq(gainsDb, Number(e.target.value), preset)}
                className="w-28 accent-[var(--sf-accent)] cursor-pointer"
              />
            </label>
            <span className="font-mono-tech text-[11px] text-[var(--sf-text-muted)]">
              ±12.0 dB Range
            </span>
          </div>
          <div className="grid grid-cols-[repeat(14,minmax(0,1fr))] gap-1.5 items-end pt-1">
            {bands.map((freq, idx) => {
              const val = gainsDb[idx] ?? 0;
              return (
                <div key={freq} className="flex flex-col items-center gap-2">
                  <span className="font-mono-tech text-[9px] text-[var(--sf-text-secondary)] tabular-nums">
                    {val > 0 ? `+${val.toFixed(1)}` : val.toFixed(1)}
                  </span>
                  <input
                    type="range"
                    min={-12}
                    max={12}
                    step={0.5}
                    value={val}
                    aria-label={`${freq} Hz band`}
                    onChange={(e) => {
                      const next = [...gainsDb];
                      next[idx] = Number(e.target.value);
                      applyEq(next, preampDb, "Custom");
                    }}
                    style={{ writingMode: "vertical-lr", direction: "rtl" }}
                    className="h-28 w-3 accent-[var(--sf-accent)] cursor-pointer"
                  />
                  <span className="font-mono-tech text-[9px] text-[var(--sf-text-muted)]">
                    {freq}
                  </span>
                </div>
              );
            })}
          </div>
        </div>
      </div>

      {/* Spatial Width Card */}
      <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 flex flex-col gap-4">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold text-[var(--sf-text-primary)]">
              Spatial Width
            </h2>
            <p className="text-xs text-[var(--sf-text-secondary)]">
              Natural stereo expansion and gentle room depth
            </p>
          </div>
          <SwitchToggle
            enabled={wideningEnabled}
            onToggle={() => {
              const next = !wideningEnabled;
              setWideningEnabled(next);
              pushSpatial({ wideningEnabled: next });
            }}
          />
        </div>
        {wideningEnabled && (
          <label className="flex items-center justify-between gap-4 text-xs text-[var(--sf-text-secondary)]">
            <span className="font-mono-tech">Room Sound: {widening3d}%</span>
            <input
              type="range"
              min={10}
              max={100}
              step={5}
              value={widening3d}
              onChange={(e) => {
                const v = Number(e.target.value);
                setWidening3d(v);
                pushSpatial({ widening3dPct: v });
              }}
              className="w-56 accent-[var(--sf-accent)] cursor-pointer"
            />
          </label>
        )}
      </div>

      {/* Reverb Card */}
      <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 flex flex-col gap-4">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold text-[var(--sf-text-primary)]">Reverb</h2>
            <p className="text-xs text-[var(--sf-text-secondary)]">
              {reverbEnabled ? `${reverbPreset} · ${reverbMix}% mix` : "Off"}
            </p>
          </div>
          <SwitchToggle
            enabled={reverbEnabled}
            onToggle={() => {
              const next = !reverbEnabled;
              setReverbEnabled(next);
              pushSpatial({ reverbEnabled: next });
            }}
          />
        </div>
        {reverbEnabled && (
          <>
            <div className="flex flex-wrap gap-2">
              {(
                [
                  ["Room", 30, 45, 50],
                  ["Studio", 25, 35, 65],
                  ["Hall", 45, 75, 40],
                  ["Cathedral", 55, 92, 30],
                  ["Dreamy", 65, 88, 20],
                ] as const
              ).map(([name, m, r, d]) => (
                <button
                  key={name}
                  type="button"
                  onClick={() => {
                    setReverbPreset(name);
                    setReverbMix(m);
                    setReverbRoom(r);
                    setReverbDamp(d);
                    pushSpatial({ reverbMixPct: m, reverbRoomPct: r, reverbDampPct: d });
                  }}
                  className={`px-3 py-1 rounded-full text-xs font-medium ${
                    reverbPreset === name
                      ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] font-semibold"
                      : "bg-[var(--sf-bg-surface)] text-[var(--sf-text-secondary)]"
                  }`}
                >
                  {name}
                </button>
              ))}
            </div>
            <label className="flex items-center justify-between gap-4 text-xs text-[var(--sf-text-secondary)]">
              <span className="font-mono-tech">Mix: {reverbMix}%</span>
              <input
                type="range"
                min={5}
                max={80}
                step={5}
                value={reverbMix}
                onChange={(e) => {
                  const v = Number(e.target.value);
                  setReverbMix(v);
                  pushSpatial({ reverbMixPct: v });
                }}
                className="w-56 accent-[var(--sf-accent)] cursor-pointer"
              />
            </label>
            <label className="flex items-center justify-between gap-4 text-xs text-[var(--sf-text-secondary)]">
              <span className="font-mono-tech">Room size: {reverbRoom}%</span>
              <input
                type="range"
                min={10}
                max={100}
                step={5}
                value={reverbRoom}
                onChange={(e) => {
                  const v = Number(e.target.value);
                  setReverbRoom(v);
                  pushSpatial({ reverbRoomPct: v });
                }}
                className="w-56 accent-[var(--sf-accent)] cursor-pointer"
              />
            </label>
            <label className="flex items-center justify-between gap-4 text-xs text-[var(--sf-text-secondary)]">
              <span className="font-mono-tech">Damping: {reverbDamp}%</span>
              <input
                type="range"
                min={0}
                max={100}
                step={5}
                value={reverbDamp}
                onChange={(e) => {
                  const v = Number(e.target.value);
                  setReverbDamp(v);
                  pushSpatial({ reverbDampPct: v });
                }}
                className="w-56 accent-[var(--sf-accent)] cursor-pointer"
              />
            </label>
          </>
        )}
      </div>

      {/* 8D Audio Card */}
      <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 flex flex-col gap-4">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold text-[var(--sf-text-primary)]">8D Audio</h2>
            <p className="text-xs text-[var(--sf-text-secondary)]">
              Rotating spatial sound that moves around you
            </p>
          </div>
          <SwitchToggle
            enabled={eightDEnabled}
            onToggle={() => {
              const next = !eightDEnabled;
              setEightDEnabled(next);
              pushSpatial({ eightDEnabled: next });
            }}
          />
        </div>
        {eightDEnabled && (
          <>
            <div className="flex flex-wrap gap-2">
              {(
                [
                  ["Chill", 0.1, 70],
                  ["Balanced", 0.25, 90],
                  ["Extreme", 0.6, 100],
                ] as const
              ).map(([name, sp, dp]) => (
                <button
                  key={name}
                  type="button"
                  onClick={() => {
                    setEightDPreset(name);
                    setEightDSpeed(sp);
                    setEightDDepth(dp);
                    pushSpatial({ eightDSpeedHz: sp, eightDDepthPct: dp });
                  }}
                  className={`px-3 py-1 rounded-full text-xs font-medium ${
                    eightDPreset === name
                      ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] font-semibold"
                      : "bg-[var(--sf-bg-surface)] text-[var(--sf-text-secondary)]"
                  }`}
                >
                  {name}
                </button>
              ))}
            </div>
            <label className="flex items-center justify-between gap-4 text-xs text-[var(--sf-text-secondary)]">
              <span className="font-mono-tech">
                Rotation speed: {eightDSpeed.toFixed(2)} Hz (~{(1 / eightDSpeed).toFixed(1)}s/round)
              </span>
              <input
                type="range"
                min={0.05}
                max={1.0}
                step={0.05}
                value={eightDSpeed}
                onChange={(e) => {
                  const v = Number(e.target.value);
                  setEightDSpeed(v);
                  pushSpatial({ eightDSpeedHz: v });
                }}
                className="w-56 accent-[var(--sf-accent)] cursor-pointer"
              />
            </label>
            <label className="flex items-center justify-between gap-4 text-xs text-[var(--sf-text-secondary)]">
              <span className="font-mono-tech">Spatial depth: {eightDDepth}%</span>
              <input
                type="range"
                min={10}
                max={100}
                step={5}
                value={eightDDepth}
                onChange={(e) => {
                  const v = Number(e.target.value);
                  setEightDDepth(v);
                  pushSpatial({ eightDDepthPct: v });
                }}
                className="w-56 accent-[var(--sf-accent)] cursor-pointer"
              />
            </label>
          </>
        )}
      </div>

      {/* Mono Audio Toggle */}
      <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 flex items-center justify-between gap-3">
        <div>
          <h2 className="text-base font-semibold text-[var(--sf-text-primary)]">Mono Audio</h2>
          <p className="text-xs text-[var(--sf-text-secondary)]">
            Combine left and right channels into one mono mix
          </p>
        </div>
        <SwitchToggle
          enabled={monoEnabled}
          onToggle={() => {
            const next = !monoEnabled;
            setMonoEnabled(next);
            pushSpatial({ monoEnabled: next });
          }}
        />
      </div>

      {/* Transition Card */}
      <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 flex flex-col gap-4">
        <div className="flex items-center justify-between">
          <div>
            <h2 className="text-base font-semibold text-[var(--sf-text-primary)]">Transition</h2>
            <p className="text-xs text-[var(--sf-text-secondary)]">
              Seamless album continuity and smooth track crossfade
            </p>
          </div>
          <SwitchToggle
            enabled={gapless}
            onToggle={() => {
              const next = !gapless;
              setGapless(next);
              api.setMixConfig(next, Math.round(crossfadeSec * 1000)).catch(reportErr);
            }}
          />
        </div>
        <label className="flex items-center justify-between gap-4 text-xs text-[var(--sf-text-secondary)]">
          <span className="font-mono-tech">Manual Crossfade: {crossfadeSec.toFixed(1)}s</span>
          <input
            type="range"
            min={0}
            max={12}
            step={0.5}
            value={crossfadeSec}
            onChange={(e) => {
              const sec = Number(e.target.value);
              setCrossfadeSec(sec);
              api.setMixConfig(gapless, Math.round(sec * 1000)).catch(reportErr);
            }}
            className="w-56 accent-[var(--sf-accent)] cursor-pointer"
          />
        </label>
      </div>

      {/* Audio Quality */}
      <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 flex flex-col gap-3">
        <div>
          <h2 className="text-base font-semibold text-[var(--sf-text-primary)]">Audio Quality</h2>
          <p className="text-xs text-[var(--sf-text-secondary)] mt-0.5">
            Choose your preferred streaming clarity
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          {[
            ["max", "Best Available"],
            ["320", "High Quality · 320 kbps"],
            ["saver", "Standard Quality"],
          ].map(([id, label]) => (
            <button
              key={id}
              type="button"
              onClick={() => {
                setQuality(id);
                api.setQualityMode(id);
              }}
              className={`px-3.5 py-1.5 rounded-full text-xs font-medium ${
                quality === id
                  ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] font-semibold"
                  : "bg-[var(--sf-bg-surface)] text-[var(--sf-text-secondary)]"
              }`}
            >
              {label}
            </button>
          ))}
        </div>
        {state.format_report && (
          <p className="text-xs text-[var(--sf-text-secondary)]">
            Output: {state.format_report.output_device} ·{" "}
            {formatFriendlyQuality(state.format_report)}
          </p>
        )}
      </div>
    </div>
  );
}

function SettingsView({
  state,
  displayName,
  onUpdateDisplayName,
  defaultSkin,
  onSelectDefaultSkin,
  romanizeLyrics,
  onToggleRomanizeLyrics,
  onReplayOnboarding,
}: {
  state: AppStateSnapshot;
  displayName: string;
  onUpdateDisplayName: (next: string) => void;
  defaultSkin: PlayerSkin;
  onSelectDefaultSkin: (s: PlayerSkin) => void;
  romanizeLyrics: boolean;
  onToggleRomanizeLyrics: (next: boolean) => void;
  onReplayOnboarding: () => void;
}) {
  const [otaStatus, setOtaStatus] = useState<OtaStatus | null>(null);
  const [otaBusy, setOtaBusy] = useState(false);
  const [otaMsg, setOtaMsg] = useState<string | null>(null);
  const [deviceState, setDeviceState] = useState(() => getNotificationDeviceState());

  useEffect(() => {
    api.getOtaStatus().then(setOtaStatus).catch(() => {});
  }, []);

  const toggleNotifPref = (key: keyof NotificationPreferences) => {
    const nextPrefs = saveNotificationPreferences({
      ...deviceState.preferences,
      [key]: !deviceState.preferences[key],
    });
    setDeviceState({ ...deviceState, preferences: nextPrefs });
  };

  return (
    <div className="flex flex-col gap-5 pb-6 max-w-3xl sf-fade-in">
      <div className="flex items-center justify-between">
        <h1 className="font-display text-3xl font-bold text-[var(--sf-text-primary)]">Settings</h1>
        <span className="font-mono-tech text-xs text-[var(--sf-text-muted)]">
          Softify v5.0.0
        </span>
      </div>

      {/* Personalization & Appearance */}
      <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 flex flex-col gap-4">
        <div>
          <h2 className="text-lg font-semibold text-[var(--sf-text-primary)]">
            Personalization & Player
          </h2>
          <p className="text-xs text-[var(--sf-text-secondary)]">
            Your greeting, player skins, and interface comfort
          </p>
        </div>

        <label className="flex flex-col gap-1.5">
          <span className="text-xs font-medium text-[var(--sf-text-secondary)]">
            Display Name
          </span>
          <input
            type="text"
            maxLength={40}
            value={displayName}
            onChange={(e) => onUpdateDisplayName(e.target.value)}
            placeholder="Your name for Home greeting"
            className="max-w-xs px-3.5 py-2 rounded-xl bg-[var(--sf-surface-input)] border border-[var(--sf-border-strong)] text-sm text-[var(--sf-text-primary)] placeholder-[var(--sf-text-muted)] focus:outline-none focus:border-[var(--sf-accent)]"
          />
        </label>

        <div className="border-t border-[var(--sf-border-subtle)] pt-4 flex flex-col gap-2">
          <span className="text-xs font-medium text-[var(--sf-text-secondary)]">
            Default Player Skin: {defaultSkin}
          </span>
          <div className="flex flex-wrap gap-2">
            {(["Flagship", "Turntable", "Cassette", "Click-Wheel", "Minimal"] as PlayerSkin[]).map(
              (skin) => (
                <button
                  key={skin}
                  type="button"
                  onClick={() => onSelectDefaultSkin(skin)}
                  className={`px-3.5 py-1.5 rounded-full text-xs font-medium ${
                    defaultSkin === skin
                      ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] font-semibold"
                      : "bg-[var(--sf-bg-surface)] text-[var(--sf-text-secondary)]"
                  }`}
                >
                  {skin}
                </button>
              ),
            )}
          </div>
        </div>

        <div className="border-t border-[var(--sf-border-subtle)] pt-4 flex items-center justify-between">
          <div>
            <p className="text-sm font-medium text-[var(--sf-text-primary)]">Reduce Effects</p>
            <p className="text-xs text-[var(--sf-text-secondary)]">
              Disables ambient backdrop motion in Now Playing & Lyrics
            </p>
          </div>
          <SwitchToggle
            enabled={state.reduce_effects}
            onToggle={() => api.setReduceEffects(!state.reduce_effects)}
          />
        </div>

        <div className="border-t border-[var(--sf-border-subtle)] pt-4 flex items-center justify-between">
          <div>
            <p className="text-sm font-medium text-[var(--sf-text-primary)]">Romanize Lyrics</p>
            <p className="text-xs text-[var(--sf-text-secondary)]">
              Transliterate non-Latin lyrics to Latin script for all songs
            </p>
          </div>
          <SwitchToggle
            enabled={romanizeLyrics}
            onToggle={() => onToggleRomanizeLyrics(!romanizeLyrics)}
          />
        </div>
      </div>

      {/* Notifications & Device Status */}
      <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 flex flex-col gap-4">
        <div className="flex items-start justify-between gap-3">
          <div className="flex items-start gap-3">
            <span className="w-9 h-9 rounded-2xl bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)] flex items-center justify-center shrink-0">
              <Bell className="w-4 h-4" />
            </span>
            <div>
              <h2 className="text-base font-semibold text-[var(--sf-text-primary)]">
                Notifications & Device Status
              </h2>
              <p className="text-xs text-[var(--sf-text-secondary)] mt-0.5">
                {deviceState.remoteDeliveryNote}
              </p>
            </div>
          </div>
          <span className="shrink-0 px-2.5 py-1 rounded-full bg-[var(--sf-bg-surface)] border border-[var(--sf-border-subtle)] text-[11px] font-medium text-[var(--sf-success)]">
            Local Ready
          </span>
        </div>

        <div className="rounded-2xl bg-[var(--sf-surface-input)] border border-[var(--sf-border-subtle)] p-3.5 grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
          <div>
            <p className="text-[var(--sf-text-muted)]">Device Registration ID</p>
            <p className="font-mono-tech text-[11px] text-[var(--sf-text-primary)] truncate mt-0.5">
              {deviceState.deviceId}
            </p>
          </div>
          <div>
            <p className="text-[var(--sf-text-muted)]">Remote Push Delivery</p>
            <p className="text-[var(--sf-text-secondary)] mt-0.5">
              {deviceState.pushToken ? "Registered" : "Pending future admin dashboard"}
            </p>
          </div>
        </div>

        <div className="flex flex-col gap-3 pt-1">
          {(
            [
              ["newReleases", "New Releases", "Alerts when favorite artists release new music"],
              ["appUpdates", "App Updates", "Notices when a Softify UI or app update is ready"],
              ["announcements", "Announcements", "Seasonal highlights and community updates"],
            ] as const
          ).map(([key, label, desc]) => (
            <div
              key={key}
              className="flex items-center justify-between gap-3 border-t border-[var(--sf-border-subtle)] pt-3 first:border-t-0 first:pt-0"
            >
              <div>
                <p className="text-sm font-medium text-[var(--sf-text-primary)]">{label}</p>
                <p className="text-xs text-[var(--sf-text-secondary)]">{desc}</p>
              </div>
              <SwitchToggle
                enabled={deviceState.preferences[key]}
                onToggle={() => toggleNotifPref(key)}
              />
            </div>
          ))}
        </div>
      </div>

      {/* OTA UI Updates */}
      <div className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 flex flex-col gap-3">
        <div className="flex items-center justify-between gap-3 flex-wrap">
          <div>
            <p className="text-sm font-semibold text-[var(--sf-text-primary)]">
              Over-The-Air UI Updates
            </p>
            <p className="text-xs text-[var(--sf-text-secondary)]">
              {otaStatus?.ota_active
                ? `Active: OTA v${otaStatus.ota_version} (Built-in v${otaStatus.builtin_version})`
                : `Active: Built-in v${otaStatus?.builtin_version ?? "5.0.0"}`}
            </p>
            {otaMsg && (
              <p className="font-mono-tech text-[11px] text-[var(--sf-accent)] mt-1">{otaMsg}</p>
            )}
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={otaBusy}
              onClick={() => {
                setOtaBusy(true);
                setOtaMsg("Checking for UI updates...");
                api
                  .checkOtaUpdate()
                  .then((res) => {
                    setOtaStatus(res);
                    const msg = res.update_available
                      ? `UI v${res.ota_version} installed — click Reload UI`
                      : `UI is up to date (v${res.builtin_version})`;
                    setOtaMsg(msg);
                    window.dispatchEvent(new CustomEvent("softify:toast", { detail: msg }));
                  })
                  .catch((err) => {
                    const msg = `Update check failed: ${String(err)}`;
                    setOtaMsg(msg);
                    window.dispatchEvent(new CustomEvent("softify:toast", { detail: msg }));
                  })
                  .finally(() => setOtaBusy(false));
              }}
              className="px-3.5 py-1.5 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] text-xs font-semibold disabled:opacity-50"
            >
              {otaBusy ? "Checking..." : "Check UI Update"}
            </button>
            {otaStatus?.ota_active && (
              <>
                <button
                  type="button"
                  onClick={() => window.location.reload()}
                  className="px-3 py-1.5 rounded-full bg-[var(--sf-bg-surface)] text-[var(--sf-text-primary)] text-xs font-medium border border-[var(--sf-border-strong)]"
                >
                  Reload UI
                </button>
                <button
                  type="button"
                  onClick={() => {
                    api.rollbackOta().then((res) => {
                      setOtaStatus(res);
                      window.location.reload();
                    });
                  }}
                  className="px-3 py-1.5 rounded-full bg-[var(--sf-bg-surface)] text-[var(--sf-text-secondary)] text-xs font-medium"
                >
                  Revert
                </button>
              </>
            )}
          </div>
        </div>
      </div>

      {/* Replay Welcome Tour */}
      <button
        type="button"
        onClick={onReplayOnboarding}
        className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 flex items-center justify-between hover:bg-[var(--sf-surface-card-hover)] text-left"
      >
        <div>
          <p className="text-sm font-semibold text-[var(--sf-text-primary)]">
            Replay Welcome Tour
          </p>
          <p className="text-xs text-[var(--sf-text-secondary)]">
            Revisit the Softify introduction, identity, and preferences walkthrough
          </p>
        </div>
        <RotateCcw className="w-5 h-5 text-[var(--sf-accent)]" />
      </button>
    </div>
  );
}

function DesktopPlayerBar({
  state,
  onOpenNowPlaying,
  onOpenQueue,
  onOpenLyrics,
}: {
  state: AppStateSnapshot;
  onOpenNowPlaying: () => void;
  onOpenQueue: () => void;
  onOpenLyrics: () => void;
}) {
  const track = state.current_track;
  const isFav = track ? state.favorites.some((f) => trackKey(f) === trackKey(track)) : false;
  const dur = Math.max(1, state.duration_ms ?? 1);

  return (
    <footer className="hidden md:flex h-[84px] shrink-0 bg-[var(--sf-surface-playerbar)] border-t border-[var(--sf-border-subtle)] px-5 items-center gap-4">
      <div
        onClick={() => track && onOpenNowPlaying()}
        className="w-[280px] flex items-center gap-3 cursor-pointer min-w-0"
      >
        <Artwork
          url={track?.artwork_url}
          title={track?.title ?? "Softify"}
          className="w-12 h-12 rounded-xl"
        />
        <div className="min-w-0 flex-1">
          <p className="text-sm font-semibold text-[var(--sf-text-primary)] truncate">
            {track?.title ?? "Nothing playing"}
          </p>
          <p className="text-xs text-[var(--sf-text-secondary)] truncate">
            {track ? trackArtist(track) : state.playback_status}
          </p>
        </div>
        {track && (
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              api.toggleFavorite(track);
            }}
            className="p-1.5 text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)]"
          >
            <Heart
              className={`w-4 h-4 ${
                isFav ? "fill-[var(--sf-accent)] text-[var(--sf-accent)]" : ""
              }`}
            />
          </button>
        )}
      </div>

      <div className="flex-1 flex flex-col items-center gap-1.5">
        <div className="flex items-center gap-4">
          <button
            type="button"
            onClick={() => api.toggleShuffle()}
            className={
              state.shuffle
                ? "text-[var(--sf-accent)]"
                : "text-[var(--sf-text-muted)] hover:text-[var(--sf-text-secondary)]"
            }
          >
            <Shuffle className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => api.prev()}
            className="text-[var(--sf-text-primary)]"
          >
            <SkipBack className="w-5 h-5 fill-current" />
          </button>
          <button
            type="button"
            onClick={() =>
              state.playback_status === "Playing" || state.playback_status === "Buffering"
                ? api.pause()
                : api.resume()
            }
            className="w-9 h-9 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] flex items-center justify-center hover:scale-105 transition-transform"
          >
            {state.playback_status === "Playing" || state.playback_status === "Buffering" ? (
              <Pause className="w-4 h-4 fill-current" />
            ) : (
              <Play className="w-4 h-4 fill-current ml-0.5" />
            )}
          </button>
          <button
            type="button"
            onClick={() => api.next()}
            className="text-[var(--sf-text-primary)]"
          >
            <SkipForward className="w-5 h-5 fill-current" />
          </button>
          <button
            type="button"
            onClick={() => api.cycleRepeat()}
            className={
              state.repeat_mode !== "off"
                ? "text-[var(--sf-accent)]"
                : "text-[var(--sf-text-muted)] hover:text-[var(--sf-text-secondary)]"
            }
          >
            {state.repeat_mode === "one" ? (
              <Repeat1 className="w-4 h-4" />
            ) : (
              <Repeat className="w-4 h-4" />
            )}
          </button>
        </div>

        <div className="w-full max-w-xl flex items-center gap-2">
          <span className="font-mono-tech text-[10px] text-[var(--sf-text-muted)] tabular-nums">
            {formatMs(state.position_ms)}
          </span>
          <input
            type="range"
            min={0}
            max={dur}
            value={Math.min(dur, state.position_ms)}
            onChange={(e) => api.seek(Number(e.target.value))}
            className="flex-1 accent-[var(--sf-accent)] cursor-pointer h-1 bg-[var(--sf-border-strong)] rounded-lg"
          />
          <span className="font-mono-tech text-[10px] text-[var(--sf-text-muted)] tabular-nums">
            {formatMs(state.duration_ms)}
          </span>
        </div>
      </div>

      <div className="w-[240px] flex items-center justify-end gap-2">
        {state.format_report && (
          <span className="px-2.5 py-1 rounded-full bg-[var(--sf-surface-pill)] border border-[var(--sf-border-subtle)] text-[11px] text-[var(--sf-text-secondary)] truncate">
            {formatFriendlyQuality(state.format_report)}
          </span>
        )}
        <button
          type="button"
          disabled={!track}
          onClick={onOpenLyrics}
          className={`p-2 rounded-full hover:bg-[var(--sf-surface-card-hover)] ${
            state.lyrics ? "text-[var(--sf-accent)]" : "text-[var(--sf-text-secondary)]"
          }`}
        >
          <Mic2 className="w-4 h-4" />
        </button>
        <button
          type="button"
          onClick={onOpenQueue}
          className="p-2 rounded-full text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)] hover:bg-[var(--sf-surface-card-hover)]"
        >
          <ListMusic className="w-4 h-4" />
        </button>
      </div>
    </footer>
  );
}
