import React, { useEffect, useMemo, useState } from "react";
import {
  Activity,
  ArrowLeft,
  AudioWaveform,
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
  type PlaylistSummaryDto,
  type TrackMeta,
} from "./api";
import { Artwork } from "./components/Artwork";
import {
  LyricsOverlay,
  NowPlayingOverlay,
  QueueOverlay,
  type PlayerSkin,
} from "./components/Overlays";
import { TrackRow } from "./components/TrackRow";

type NavRoute = "home" | "search" | "library" | "audiolab" | "diagnostics" | "settings";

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

export default function App() {
  const [state, setState] = useState<AppStateSnapshot>(INITIAL_STATE);
  const [route, setRoute] = useState<NavRoute>("home");
  const [selectedPlaylist, setSelectedPlaylist] = useState<PlaylistSummaryDto | null>(null);
  const [selectedArtist, setSelectedArtist] = useState<string | null>(null);
  const [showNowPlaying, setShowNowPlaying] = useState(false);
  const [showQueue, setShowQueue] = useState(false);
  const [showLyrics, setShowLyrics] = useState(false);
  const [defaultSkin, setDefaultSkin] = useState<PlayerSkin>("Flagship");
  const [romanizeLyrics, setRomanizeLyrics] = useState<boolean>(() => {
    try {
      return localStorage.getItem("softify.romanizeLyrics") === "true";
    } catch {
      return false;
    }
  });
  const [toast, setToast] = useState<string | null>(null);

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
    return () => {
      window.removeEventListener("softify:toast", onToast);
      window.removeEventListener("softify:openArtist", onOpenArtist);
      if (timer) clearTimeout(timer);
    };
  }, []);

  const navItems: { id: NavRoute; label: string; icon: React.ReactNode; dividerBefore?: boolean }[] = [
    { id: "home", label: "Home", icon: <Home className="w-4 h-4" /> },
    { id: "search", label: "Search", icon: <Search className="w-4 h-4" /> },
    { id: "library", label: "Library", icon: <Library className="w-4 h-4" /> },
    { id: "audiolab", label: "Audio Lab", icon: <Sliders className="w-4 h-4" />, dividerBefore: true },
    { id: "diagnostics", label: "Diagnostics", icon: <Activity className="w-4 h-4" /> },
    { id: "settings", label: "Settings", icon: <Settings className="w-4 h-4" /> },
  ];

  const selectRoute = (id: NavRoute) => {
    setSelectedPlaylist(null);
    setSelectedArtist(null);
    setRoute(id);
  };

  return (
    <div className="h-screen w-screen bg-[#0B0D12] text-[#F4F6FA] flex flex-col overflow-hidden">
      <div className="flex-1 flex min-h-0">
        {/* Desktop Sidebar */}
        <aside className="hidden md:flex w-[240px] shrink-0 bg-[#131722] border-r border-[#1D2230] p-4 flex-col justify-between">
          <div className="flex flex-col gap-6">
            <div className="flex items-center gap-2.5 px-2 pt-1">
              <span className="w-8 h-8 rounded-full bg-[#F4F6FA] text-[#0B0D12] flex items-center justify-center">
                <AudioWaveform className="w-4 h-4" />
              </span>
              <span className="font-display text-lg font-bold tracking-tight text-[#F4F6FA]">
                Softify
              </span>
            </div>

            <nav className="flex flex-col gap-1">
              {navItems.map((item) => {
                const active = route === item.id;
                return (
                  <React.Fragment key={item.id}>
                    {item.dividerBefore && <div className="my-2 border-t border-[#1D2230]" />}
                    <button
                      type="button"
                      onClick={() => selectRoute(item.id)}
                      className={`flex items-center gap-3 px-3 py-2.5 rounded-xl text-sm transition-colors text-left ${
                        active
                          ? "bg-[#1B202E] text-[#F4F6FA] font-semibold"
                          : "text-[#9BA3B4] hover:text-[#F4F6FA] hover:bg-[#1B202E]/60"
                      }`}
                    >
                      <span className={active ? "text-[#F4F6FA]" : "text-[#9BA3B4]"}>
                        {item.icon}
                      </span>
                      {item.label}
                    </button>
                  </React.Fragment>
                );
              })}
            </nav>
          </div>

          <div className="rounded-xl bg-[#1B202E] border border-[#1D2230] p-3">
            <p className="font-mono-tech text-[11px] text-[#F4F6FA] truncate">
              {state.format_report
                ? `${state.format_report.output_device.toUpperCase()} · ${(
                    state.format_report.output_sample_rate_hz / 1000
                  ).toFixed(1)} kHz`
                : "AUDIO ENGINE · READY"}
            </p>
            <p className="font-mono-tech text-[10px] text-[#9BA3B4] truncate mt-0.5">
              {state.format_report
                ? `f32 PCM · ${state.format_report.source_codec.toUpperCase()} ${
                    state.format_report.source_bitrate_kbps ?? 0
                  } kbps`
                : "f32 PCM · Low Latency"}
            </p>
          </div>
        </aside>

        {/* Main Scrollable Content */}
        <main className="flex-1 min-w-0 overflow-y-auto p-5 md:p-7">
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
              onOpenQueue={() => setShowQueue(true)}
              onOpenLyrics={() => setShowLyrics(true)}
            />
          ) : route === "search" ? (
            <SearchView state={state} />
          ) : route === "library" ? (
            <LibraryView state={state} onOpenPlaylist={setSelectedPlaylist} />
          ) : route === "audiolab" ? (
            <AudioLabView state={state} />
          ) : route === "settings" ? (
            <SettingsView
              state={state}
              defaultSkin={defaultSkin}
              onSelectDefaultSkin={setDefaultSkin}
              romanizeLyrics={romanizeLyrics}
              onToggleRomanizeLyrics={toggleRomanizeLyrics}
              onOpenDiagnostics={() => setRoute("diagnostics")}
            />
          ) : (
            <DiagnosticsView state={state} />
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
      <div className="md:hidden bg-[#131722] border-t border-[#1D2230]">
        {state.current_track && (
          <div
            onClick={() => setShowNowPlaying(true)}
            className="mx-3 my-2 px-3 py-2 rounded-xl bg-[#1B202E] border border-[#262C3D] flex items-center gap-3"
          >
            <Artwork
              url={state.current_track.artwork_url}
              title={state.current_track.title}
              className="w-10 h-10 rounded-lg"
            />
            <div className="min-w-0 flex-1">
              <p className="text-sm font-semibold text-[#F4F6FA] truncate">
                {state.current_track.title}
              </p>
              <p className="text-xs text-[#9BA3B4] truncate">
                {trackArtist(state.current_track)}
              </p>
            </div>
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                state.playback_status === "Playing" ? api.pause() : api.resume();
              }}
              className="p-2 text-[#F4F6FA]"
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
          {navItems.slice(0, 4).concat(navItems[5]).map((item) => {
            const active = route === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => selectRoute(item.id)}
                className={`flex flex-col items-center gap-1 text-[11px] ${
                  active ? "text-[#F4F6FA]" : "text-[#6E7687]"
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
      {toast && (
        <div className="fixed bottom-24 left-1/2 -translate-x-1/2 z-50 px-4 py-2 rounded-full bg-[#1F2536] border border-[#2E364D] text-xs font-medium text-[#F4F6FA] shadow-lg pointer-events-none">
          {toast}
        </div>
      )}
    </div>
  );
}

function HomeView({
  state,
  onOpenQueue,
  onOpenLyrics,
}: {
  state: AppStateSnapshot;
  onOpenQueue: () => void;
  onOpenLyrics: () => void;
}) {
  const [filter, setFilter] = useState("All");
  const hero = state.current_track ?? state.history[0] ?? state.favorites[0] ?? null;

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
    <div className="flex flex-col gap-8 pb-6">
      <header className="flex flex-wrap items-center gap-5">
        <h1 className="font-display text-3xl font-bold text-[#F4F6FA]">Listen Now</h1>
        <div className="flex items-center gap-2">
          {["All", "Relax", "Mixes", "Focus"].map((chip) => (
            <button
              key={chip}
              type="button"
              onClick={() => setFilter(chip)}
              className={`px-3.5 py-1 rounded-full text-xs font-medium transition-colors ${
                filter === chip
                  ? "bg-[#F4F6FA] text-[#0B0D12]"
                  : "bg-[#131722] border border-[#1D2230] text-[#9BA3B4] hover:text-[#F4F6FA]"
              }`}
            >
              {chip}
            </button>
          ))}
        </div>
      </header>

      {/* Bento Hero Row */}
      <section className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-stretch">
        <div className="lg:col-span-7 rounded-2xl bg-[#131722] border border-[#1D2230] p-6 flex flex-col sm:flex-row items-center gap-6">
          <Artwork
            url={hero?.artwork_url}
            title={hero?.title ?? "Softify"}
            className="w-40 h-40 sm:w-[176px] sm:h-[176px] rounded-2xl border border-[#1D2230]"
          />
          <div className="min-w-0 flex-1 w-full flex flex-col gap-3">
            <div className="flex items-center justify-between text-xs text-[#9BA3B4]">
              <span>Quick Pick</span>
              <span className="font-mono-tech">{formatMs(hero?.duration_ms)}</span>
            </div>
            <div>
              <h2 className="font-display text-2xl font-bold text-[#F4F6FA] truncate">
                {hero?.title ?? "Ready to stream"}
              </h2>
              <p className="text-sm text-[#9BA3B4] truncate">
                {hero
                  ? [trackArtist(hero), hero.album].filter(Boolean).join(" · ")
                  : "Search JioSaavn or YouTube Music to start playback"}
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
                      i / waveHeights.length <= progress ? "#F4F6FA" : "#262C3D",
                  }}
                />
              ))}
            </div>
            {hero && (
              <div className="flex items-center gap-2.5 pt-1">
                <button
                  type="button"
                  onClick={() => api.playTrack(hero)}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full bg-[#F4F6FA] text-[#0B0D12] text-xs font-semibold hover:opacity-90"
                >
                  <Play className="w-3.5 h-3.5 fill-current" />
                  Play Now
                </button>
                <button
                  type="button"
                  onClick={onOpenQueue}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full border border-[#262C3D] text-xs font-medium text-[#F4F6FA] hover:bg-[#1B202E]"
                >
                  <ListMusic className="w-3.5 h-3.5" />
                  Queue
                </button>
                <button
                  type="button"
                  disabled={!state.current_track}
                  onClick={onOpenLyrics}
                  className="p-2 rounded-full border border-[#262C3D] text-[#9BA3B4] hover:text-[#F4F6FA] hover:bg-[#1B202E]"
                >
                  <Mic2 className="w-4 h-4" />
                </button>
              </div>
            )}
          </div>
        </div>

        {jumpBackIn.length > 0 && (
          <div className="lg:col-span-5 flex flex-col gap-3">
            <h3 className="text-base font-semibold text-[#F4F6FA]">Jump Back In</h3>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 flex-1">
              {jumpBackIn.map((t) => (
                <button
                  key={`jbi-${trackKey(t)}`}
                  type="button"
                  onClick={() => api.playTrack(t)}
                  className="flex items-center gap-3 p-3 rounded-xl bg-[#131722] border border-[#1D2230] hover:bg-[#1B202E] transition-colors text-left"
                >
                  <Artwork url={t.artwork_url} title={t.title} className="w-12 h-12 rounded-lg" />
                  <div className="min-w-0 flex-1">
                    <p className="text-xs font-semibold text-[#F4F6FA] truncate">{t.title}</p>
                    <p className="text-[11px] text-[#9BA3B4] truncate">{trackArtist(t)}</p>
                  </div>
                </button>
              ))}
            </div>
          </div>
        )}
      </section>

      {recentDistinct.length > 0 && (
        <section className="flex flex-col gap-3">
          <h3 className="text-lg font-semibold text-[#F4F6FA]">Recently Played</h3>
          <div className="flex gap-4 overflow-x-auto pb-2">
            {recentDistinct.slice(0, 12).map((t) => (
              <SquareCard key={`rp-${trackKey(t)}`} track={t} />
            ))}
          </div>
        </section>
      )}

      {recommended.length > 0 && (
        <section className="flex flex-col gap-3">
          <h3 className="text-lg font-semibold text-[#F4F6FA]">Recommended For You</h3>
          <div className="flex gap-4 overflow-x-auto pb-2">
            {recommended.map((t) => (
              <SquareCard key={`rec-${trackKey(t)}`} track={t} />
            ))}
          </div>
        </section>
      )}

      {state.favorites.length > 0 && (
        <section className="flex flex-col gap-2">
          <h3 className="text-lg font-semibold text-[#F4F6FA]">Favorites</h3>
          <div className="rounded-2xl bg-[#131722] border border-[#1D2230] px-2">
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
      className="group w-[164px] shrink-0 rounded-2xl bg-[#131722] border border-[#1D2230] hover:bg-[#1B202E] transition-colors p-3 flex flex-col gap-2.5 text-left"
    >
      <div className="relative w-[140px] h-[140px]">
        <Artwork url={track.artwork_url} title={track.title} className="w-[140px] h-[140px] rounded-xl" />
        <span className="absolute bottom-2 right-2 w-8 h-8 rounded-full bg-[#F4F6FA] text-[#0B0D12] flex items-center justify-center shadow-lg opacity-90 group-hover:scale-105 transition-transform">
          <Play className="w-4 h-4 fill-current ml-0.5" />
        </span>
      </div>
      <div className="min-w-0 w-full">
        <p className="text-sm font-semibold text-[#F4F6FA] truncate">{track.title}</p>
        <p className="text-xs text-[#9BA3B4] truncate">{trackArtist(track)}</p>
      </div>
    </button>
  );
}

function SearchView({ state }: { state: AppStateSnapshot }) {
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<TrackMeta[]>([]);
  const [searching, setSearching] = useState(false);
  const [filter, setFilter] = useState("All");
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

  const filtered = useMemo(() => {
    if (filter === "JioSaavn") return results.filter((r) => r.provider === "jiosaavn");
    if (filter === "YT Music") return results.filter((r) => r.provider === "ytmusic");
    return results;
  }, [results, filter]);

  const genres = [
    ["Bollywood Hits", "Hindi · Soundtracks", "#28354E"],
    ["Lo-Fi & Chill", "Focus · Late Night", "#243A36"],
    ["Romantic", "Love & Soul", "#3E2634"],
    ["Pop", "Charts & Hits", "#2E2A4A"],
    ["Hip-Hop", "Beats & Bars", "#3A3022"],
    ["Indie", "Alternative", "#1F3242"],
  ];

  return (
    <div className="flex flex-col gap-5 pb-6">
      <h1 className="font-display text-3xl font-bold text-[#F4F6FA]">Search</h1>

      <form
        onSubmit={(e) => {
          e.preventDefault();
          runSearch(query);
        }}
        className="flex items-center gap-3"
      >
        <div className="relative flex-1">
          <Search className="w-4 h-4 text-[#9BA3B4] absolute left-4 top-1/2 -translate-y-1/2" />
          <input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Artists, songs, albums, or moods"
            className="w-full pl-11 pr-4 py-2.5 rounded-full bg-[#131722] border border-[#262C3D] text-sm text-[#F4F6FA] placeholder-[#6E7687] focus:outline-none focus:border-[#F4F6FA]"
          />
        </div>
        <button
          type="submit"
          disabled={searching || !query.trim()}
          className="px-5 py-2.5 rounded-full bg-[#F4F6FA] text-[#0B0D12] text-sm font-semibold disabled:opacity-50"
        >
          {searching ? "Searching..." : "Search"}
        </button>
      </form>

      <div className="flex items-center gap-2">
        {["All", "JioSaavn", "YT Music"].map((chip) => (
          <button
            key={chip}
            type="button"
            onClick={() => setFilter(chip)}
            className={`px-3.5 py-1 rounded-full text-xs font-medium ${
              filter === chip
                ? "bg-[#F4F6FA] text-[#0B0D12]"
                : "bg-[#131722] border border-[#1D2230] text-[#9BA3B4]"
            }`}
          >
            {chip}
          </button>
        ))}
      </div>

      {filtered.length === 0 ? (
        <div className="flex flex-col gap-3">
          <h2 className="text-lg font-semibold text-[#F4F6FA]">Browse Genres</h2>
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
                className="h-24 rounded-2xl border border-[#1D2230] p-4 flex flex-col justify-between text-left hover:opacity-90 transition-opacity"
              >
                <span className="text-base font-bold text-[#F4F6FA]">{title}</span>
                <span className="text-xs text-[#9BA3B4]">{sub}</span>
              </button>
            ))}
          </div>
        </div>
      ) : (
        <div className="flex flex-col gap-5">
          <div>
            <p className="text-sm font-medium text-[#9BA3B4] mb-2">Top Result</p>
            <div
              onClick={() =>
                api.playTrack(filtered[0]).catch((err) =>
                  window.dispatchEvent(
                    new CustomEvent("softify:toast", {
                      detail: `Playback failed: ${String(err)}`,
                    }),
                  ),
                )
              }
              className="rounded-2xl bg-[#131722] border border-[#1D2230] p-4 flex items-center gap-4 cursor-pointer hover:bg-[#1B202E]"
            >
              <Artwork
                url={filtered[0].artwork_url}
                title={filtered[0].title}
                className="w-20 h-20 rounded-xl"
              />
              <div className="min-w-0 flex-1">
                <h3 className="font-display text-xl font-bold text-[#F4F6FA] truncate">
                  {filtered[0].title}
                </h3>
                <p className="text-sm text-[#9BA3B4] truncate">
                  {trackArtist(filtered[0])} · {filtered[0].provider.toUpperCase()}
                </p>
              </div>
              <button
                type="button"
                className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full bg-[#F4F6FA] text-[#0B0D12] text-xs font-semibold"
              >
                <Play className="w-3.5 h-3.5 fill-current" />
                Play
              </button>
            </div>
          </div>

          <div>
            <p className="text-sm font-medium text-[#9BA3B4] mb-2">Tracks</p>
            <div className="rounded-2xl bg-[#131722] border border-[#1D2230] px-2">
              {filtered.map((t, i) => (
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
      const res = await api.importSpotifyPlaylist(importInput.trim(), importName.trim() || undefined);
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
    <div className="flex flex-col gap-5 pb-6">
      <h1 className="font-display text-3xl font-bold text-[#F4F6FA]">Library</h1>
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
                ? "bg-[#F4F6FA] text-[#0B0D12]"
                : "bg-[#131722] border border-[#1D2230] text-[#9BA3B4]"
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
              className="flex-1 px-4 py-2 rounded-full bg-[#131722] border border-[#262C3D] text-sm text-[#F4F6FA] placeholder-[#6E7687] focus:outline-none focus:border-[#F4F6FA]"
            />
            <button
              type="submit"
              disabled={!name.trim()}
              className="inline-flex items-center gap-1 px-4 py-2 rounded-full bg-[#F4F6FA] text-[#0B0D12] text-xs font-semibold disabled:opacity-50"
            >
              <Plus className="w-3.5 h-3.5" />
              Create
            </button>
          </form>

          <form
            onSubmit={runImport}
            className="rounded-2xl bg-[#131722] border border-[#1D2230] p-4 flex flex-col gap-3 max-w-2xl"
          >
            <div className="flex items-center justify-between gap-2">
              <span className="text-sm font-semibold text-[#F4F6FA]">
                Import Spotify Playlist (Link or CSV)
              </span>
              <span className="font-mono-tech text-[10px] text-[#9BA3B4]">
                NO API KEY · NO RATE LIMIT
              </span>
            </div>
            <div className="flex flex-col sm:flex-row gap-2">
              <input
                value={importInput}
                onChange={(e) => setImportInput(e.target.value)}
                placeholder="Paste Spotify playlist URL/ID or Exportify CSV..."
                className="flex-1 px-3.5 py-2 rounded-xl bg-[#0B0D12] border border-[#262C3D] text-xs text-[#F4F6FA] placeholder-[#6E7687] focus:outline-none focus:border-[#F4F6FA]"
              />
              <input
                value={importName}
                onChange={(e) => setImportName(e.target.value)}
                placeholder="Custom name (optional)"
                className="sm:w-44 px-3.5 py-2 rounded-xl bg-[#0B0D12] border border-[#262C3D] text-xs text-[#F4F6FA] placeholder-[#6E7687] focus:outline-none focus:border-[#F4F6FA]"
              />
              <button
                type="submit"
                disabled={importing || !importInput.trim()}
                className="px-4 py-2 rounded-xl bg-[#F4F6FA] text-[#0B0D12] text-xs font-semibold disabled:opacity-50"
              >
                {importing ? "Importing..." : "Import"}
              </button>
            </div>
            {importStatus && (
              <p className="font-mono-tech text-[11px] text-[#9BA3B4]">{importStatus}</p>
            )}
          </form>

          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
            {state.playlists.map((pl) => (
              <div
                key={pl.id}
                onClick={() => onOpenPlaylist(pl)}
                className="group flex items-center gap-3 p-3.5 rounded-2xl bg-[#131722] border border-[#1D2230] hover:bg-[#1B202E] cursor-pointer text-left"
              >
                {pl.artwork_url ? (
                  <Artwork url={pl.artwork_url} title={pl.name} className="w-14 h-14 rounded-xl" />
                ) : (
                  <div className="w-14 h-14 rounded-xl shrink-0 bg-gradient-to-br from-[#232A3E] to-[#161B29] border border-[#2A3248] flex items-center justify-center text-[#9BA3B4]">
                    <ListMusic className="w-6 h-6" />
                  </div>
                )}
                <div className="min-w-0 flex-1">
                  <p className="text-sm font-semibold text-[#F4F6FA] truncate">{pl.name}</p>
                  <p className="text-xs text-[#9BA3B4]">{pl.track_count} tracks</p>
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
                  className="p-2 rounded-full text-[#6E7687] hover:text-[#FF5449] hover:bg-[#262C3D]/70 opacity-0 group-hover:opacity-100 transition-opacity"
                >
                  <Trash2 className="w-4 h-4" />
                </button>
              </div>
            ))}
          </div>
        </>
      )}

      {tab === "likes" && (
        <div className="rounded-2xl bg-[#131722] border border-[#1D2230] px-2">
          {state.favorites.map((t, i) => (
            <TrackRow key={`lk-${i}-${trackKey(t)}`} track={t} isFavorite />
          ))}
        </div>
      )}

      {tab === "history" && (
        <div className="rounded-2xl bg-[#131722] border border-[#1D2230] px-2">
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
    <div className="flex flex-col gap-5 pb-6">
      <div className="flex items-center gap-3 flex-wrap">
        <button
          type="button"
          onClick={onBack}
          className="p-2 rounded-full bg-[#131722] border border-[#1D2230] text-[#F4F6FA]"
        >
          <ArrowLeft className="w-4 h-4" />
        </button>
        {playlist.artwork_url ? (
          <Artwork url={playlist.artwork_url} title={plName} className="w-12 h-12 rounded-xl" />
        ) : (
          <div className="w-12 h-12 rounded-xl shrink-0 bg-gradient-to-br from-[#232A3E] to-[#161B29] border border-[#2A3248] flex items-center justify-center text-[#9BA3B4]">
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
                className="px-3 py-1 rounded-lg bg-[#131722] border border-[#262C3D] text-sm text-[#F4F6FA] focus:outline-none focus:border-[#F4F6FA]"
              />
              <button
                type="submit"
                className="p-1.5 rounded-full bg-[#F4F6FA] text-[#0B0D12]"
                title="Save name"
              >
                <Check className="w-3.5 h-3.5" />
              </button>
            </form>
          ) : (
            <div className="flex items-center gap-2">
              <h1 className="font-display text-2xl font-bold text-[#F4F6FA] truncate">
                {plName}
              </h1>
              <button
                type="button"
                title="Rename playlist"
                onClick={() => setRenaming(true)}
                className="p-1.5 rounded-full text-[#9BA3B4] hover:text-[#F4F6FA] hover:bg-[#1B202E]"
              >
                <Pencil className="w-3.5 h-3.5" />
              </button>
            </div>
          )}
          <p className="text-xs text-[#9BA3B4]">{tracks.length} tracks</p>
        </div>
        <div className="flex items-center gap-2">
          {tracks.length > 0 && (
            <>
              <button
                type="button"
                onClick={() => api.playTrack(tracks[0])}
                className="px-4 py-2 rounded-full bg-[#F4F6FA] text-[#0B0D12] text-xs font-semibold"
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
                className="px-3.5 py-2 rounded-full bg-[#1B202E] text-[#F4F6FA] text-xs font-medium border border-[#262C3D]"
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
            className="p-2 rounded-full bg-[#1B202E] text-[#9BA3B4] hover:text-[#FF5449] border border-[#262C3D]"
          >
            <Trash2 className="w-4 h-4" />
          </button>
        </div>
      </div>

      <div className="rounded-2xl bg-[#131722] border border-[#1D2230] px-2">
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
    <div className="flex flex-col gap-6 pb-6">
      <div className="relative overflow-hidden rounded-3xl bg-gradient-to-br from-[#1B2236] via-[#131722] to-[#0E111A] border border-[#262C3D] p-6">
        {profile?.artwork_url && (
          <img
            src={profile.artwork_url}
            alt=""
            className="absolute inset-0 w-full h-full object-cover opacity-20 blur-2xl scale-110 pointer-events-none"
          />
        )}
        <div className="relative flex flex-col sm:flex-row sm:items-end gap-5">
          <button
            type="button"
            onClick={onBack}
            className="self-start sm:self-start p-2 rounded-full bg-[#0B0D12]/60 border border-white/10 text-[#F4F6FA]"
          >
            <ArrowLeft className="w-4 h-4" />
          </button>
          <Artwork
            url={profile?.artwork_url ?? null}
            title={artistName}
            className="w-24 h-24 rounded-full border-2 border-white/15 shadow-2xl"
          />
          <div className="flex-1 min-w-0">
            <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full bg-white/10 text-[10px] font-mono-tech uppercase tracking-wider text-[#E2E8F5]">
              Artist Profile
            </span>
            <h1 className="font-display text-3xl md:text-4xl font-extrabold text-[#F4F6FA] truncate mt-1.5">
              {profile?.name ?? artistName}
            </h1>
            <p className="text-xs text-[#9BA3B4] mt-1">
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
                className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full bg-[#F4F6FA] text-[#0B0D12] text-xs font-semibold"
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
                className="px-3.5 py-2 rounded-full bg-[#1B202E] text-[#F4F6FA] text-xs font-medium border border-[#262C3D]"
              >
                Queue Top
              </button>
            </div>
          )}
        </div>
      </div>

      <section className="flex flex-col gap-3">
        <h2 className="font-display text-lg font-bold text-[#F4F6FA]">Popular Tracks</h2>
        <div className="rounded-2xl bg-[#131722] border border-[#1D2230] px-2">
          {loading ? (
            <p className="text-xs text-[#9BA3B4] p-4">Fetching tracks for {artistName}...</p>
          ) : profile && profile.top_tracks.length > 0 ? (
            profile.top_tracks.map((t, i) => (
              <TrackRow
                key={`art-${i}-${trackKey(t)}`}
                track={t}
                isFavorite={favSet.has(trackKey(t))}
              />
            ))
          ) : (
            <p className="text-xs text-[#9BA3B4] p-4">No tracks found for this artist.</p>
          )}
        </div>
      </section>

      {profile && profile.albums.length > 0 && (
        <section className="flex flex-col gap-3">
          <h2 className="font-display text-lg font-bold text-[#F4F6FA]">Albums & Singles</h2>
          <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 gap-3">
            {profile.albums.map((alb) => (
              <div
                key={alb.title}
                className="rounded-2xl bg-[#131722] border border-[#1D2230] p-3 flex flex-col gap-2"
              >
                {alb.artwork_url ? (
                  <Artwork url={alb.artwork_url} title={alb.title} className="w-full aspect-square rounded-xl" />
                ) : (
                  <div className="w-full aspect-square rounded-xl bg-[#1B202E] flex items-center justify-center text-[#6E7687]">
                    <Disc3 className="w-8 h-8" />
                  </div>
                )}
                <p className="text-xs font-semibold text-[#F4F6FA] truncate">{alb.title}</p>
                <p className="text-[11px] text-[#9BA3B4]">{alb.track_count} tracks</p>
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
        enabled ? "bg-[#F4F6FA]" : "bg-[#262C3D]"
      }`}
    >
      <div
        className={`w-5 h-5 rounded-full transition-transform ${
          enabled ? "translate-x-5 bg-[#0B0D12]" : "translate-x-0 bg-[#9BA3B4]"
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
  const [eightDPreset, setEightDPreset] = useState<"Chill" | "Balanced" | "Extreme">(init.eightDPreset);
  const [eightDSpeed, setEightDSpeed] = useState(init.eightDSpeed);
  const [eightDDepth, setEightDDepth] = useState(init.eightDDepth);
  const [reverbEnabled, setReverbEnabled] = useState(init.reverbEnabled);
  const [reverbPreset, setReverbPreset] = useState<"Room" | "Studio" | "Hall" | "Cathedral" | "Dreamy">(
    init.reverbPreset,
  );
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
      new CustomEvent("softify:toast", { detail: `Audio Lab error: ${String(err)}` }),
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

  const bands = ["32", "64", "125", "250", "500", "1k", "2k", "3k", "4k", "6k", "8k", "10k", "12k", "16k"];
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
    <div className="flex flex-col gap-6 pb-6">
      <div className="flex items-center justify-between gap-4">
        <h1 className="font-display text-3xl font-bold text-[#F4F6FA]">Audio Lab</h1>
        <span className="px-3 py-1 rounded-full bg-[#1F2536] border border-[#262C3D] font-mono-tech text-[11px] text-[#E2E8F5]">
          32-BIT FLOAT · MOCHY DSP
        </span>
      </div>

      {/* Equalizer Card with ON/OFF Toggle */}
      <div className="rounded-2xl bg-[#131722] border border-[#1D2230] p-5 flex flex-col gap-4">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold text-[#F4F6FA]">14-Band Parametric Equalizer</h2>
            <p className="text-xs text-[#9BA3B4]">{eqEnabled ? preset : "Bypassed"}</p>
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
                  ? "bg-[#F4F6FA] text-[#0B0D12]"
                  : "bg-[#1B202E] text-[#9BA3B4] hover:text-[#F4F6FA]"
              }`}
            >
              {p}
            </button>
          ))}
        </div>

        <div className={`flex flex-col gap-4 ${eqEnabled ? "" : "opacity-40 pointer-events-none"}`}>
          <div className="flex items-center justify-between">
            <label className="flex items-center gap-2 font-mono-tech text-[11px] text-[#9BA3B4]">
              <span>Preamp {preampDb > 0 ? `+${preampDb.toFixed(1)}` : preampDb.toFixed(1)} dB</span>
              <input
                type="range"
                min={-12}
                max={12}
                step={0.5}
                value={preampDb}
                onChange={(e) => applyEq(gainsDb, Number(e.target.value), preset)}
                className="w-28 accent-[#F4F6FA] cursor-pointer"
              />
            </label>
            <span className="font-mono-tech text-[11px] text-[#6E7687]">±12.0 dB · Zero-Latency</span>
          </div>
          <div className="grid grid-cols-[repeat(14,minmax(0,1fr))] gap-1.5 items-end pt-1">
            {bands.map((freq, idx) => {
              const val = gainsDb[idx] ?? 0;
              return (
                <div key={freq} className="flex flex-col items-center gap-2">
                  <span className="font-mono-tech text-[9px] text-[#9BA3B4] tabular-nums">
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
                    className="h-28 w-3 accent-[#F4F6FA] cursor-pointer"
                  />
                  <span className="font-mono-tech text-[9px] text-[#6E7687]">{freq}</span>
                </div>
              );
            })}
          </div>
        </div>
      </div>

      {/* 3D Sims Card with ON/OFF Toggle */}
      <div className="rounded-2xl bg-[#131722] border border-[#1D2230] p-5 flex flex-col gap-4">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold text-[#F4F6FA]">3D Sims · Spatial Width</h2>
            <p className="text-xs text-[#9BA3B4]">
              Mid/side stereo expansion and Haas early-reflection room depth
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
          <label className="flex items-center justify-between gap-4 text-xs text-[#9BA3B4]">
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
              className="w-56 accent-[#F4F6FA] cursor-pointer"
            />
          </label>
        )}
      </div>

      {/* Reverb Card with ON/OFF Toggle & Presets */}
      <div className="rounded-2xl bg-[#131722] border border-[#1D2230] p-5 flex flex-col gap-4">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold text-[#F4F6FA]">Reverb</h2>
            <p className="text-xs text-[#9BA3B4]">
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
                      ? "bg-[#F4F6FA] text-[#0B0D12]"
                      : "bg-[#1B202E] text-[#9BA3B4]"
                  }`}
                >
                  {name}
                </button>
              ))}
            </div>
            <label className="flex items-center justify-between gap-4 text-xs text-[#9BA3B4]">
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
                className="w-56 accent-[#F4F6FA] cursor-pointer"
              />
            </label>
            <label className="flex items-center justify-between gap-4 text-xs text-[#9BA3B4]">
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
                className="w-56 accent-[#F4F6FA] cursor-pointer"
              />
            </label>
            <label className="flex items-center justify-between gap-4 text-xs text-[#9BA3B4]">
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
                className="w-56 accent-[#F4F6FA] cursor-pointer"
              />
            </label>
          </>
        )}
      </div>

      {/* 8D Audio Card with ON/OFF Toggle & Presets */}
      <div className="rounded-2xl bg-[#131722] border border-[#1D2230] p-5 flex flex-col gap-4">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold text-[#F4F6FA]">8D Audio</h2>
            <p className="text-xs text-[#9BA3B4]">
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
                      ? "bg-[#F4F6FA] text-[#0B0D12]"
                      : "bg-[#1B202E] text-[#9BA3B4]"
                  }`}
                >
                  {name}
                </button>
              ))}
            </div>
            <label className="flex items-center justify-between gap-4 text-xs text-[#9BA3B4]">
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
                className="w-56 accent-[#F4F6FA] cursor-pointer"
              />
            </label>
            <label className="flex items-center justify-between gap-4 text-xs text-[#9BA3B4]">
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
                className="w-56 accent-[#F4F6FA] cursor-pointer"
              />
            </label>
          </>
        )}
      </div>

      {/* Mono Audio Toggle */}
      <div className="rounded-2xl bg-[#131722] border border-[#1D2230] p-5 flex items-center justify-between gap-3">
        <div>
          <h2 className="text-base font-semibold text-[#F4F6FA]">Mono Audio</h2>
          <p className="text-xs text-[#9BA3B4]">Combine left and right channels into one mono mix</p>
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
      <div className="rounded-2xl bg-[#131722] border border-[#1D2230] p-5 flex flex-col gap-4">
        <div className="flex items-center justify-between">
          <div>
            <h2 className="text-base font-semibold text-[#F4F6FA]">Transition</h2>
            <p className="text-xs text-[#9BA3B4]">
              Gapless album continuity and equal-power track crossfade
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
        <label className="flex items-center justify-between gap-4 text-xs text-[#9BA3B4]">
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
            className="w-56 accent-[#F4F6FA] cursor-pointer"
          />
        </label>
      </div>

      {/* Audio Quality */}
      <div className="rounded-2xl bg-[#131722] border border-[#1D2230] p-5 flex flex-col gap-3">
        <h2 className="text-base font-semibold text-[#F4F6FA]">Audio Quality</h2>
        <div className="flex flex-wrap gap-2">
          {[
            ["max", "Max Quality"],
            ["320", "320 Preferred"],
            ["saver", "Data Saver"],
          ].map(([id, label]) => (
            <button
              key={id}
              type="button"
              onClick={() => {
                setQuality(id);
                api.setQualityMode(id);
              }}
              className={`px-3.5 py-1.5 rounded-full text-xs font-medium ${
                quality === id ? "bg-[#F4F6FA] text-[#0B0D12]" : "bg-[#1B202E] text-[#9BA3B4]"
              }`}
            >
              {label}
            </button>
          ))}
        </div>
        {state.format_report && (
          <p className="font-mono-tech text-xs text-[#9BA3B4]">
            Active Output: {state.format_report.output_device} ·{" "}
            {state.format_report.source_sample_rate_hz} Hz -&gt;{" "}
            {state.format_report.output_sample_rate_hz} Hz · f32 interleaved PCM
          </p>
        )}
      </div>
    </div>
  );
}

function SettingsView({
  state,
  defaultSkin,
  onSelectDefaultSkin,
  romanizeLyrics,
  onToggleRomanizeLyrics,
  onOpenDiagnostics,
}: {
  state: AppStateSnapshot;
  defaultSkin: PlayerSkin;
  onSelectDefaultSkin: (s: PlayerSkin) => void;
  romanizeLyrics: boolean;
  onToggleRomanizeLyrics: (next: boolean) => void;
  onOpenDiagnostics: () => void;
}) {
  const [otaStatus, setOtaStatus] = useState<import("./api").OtaStatus | null>(null);
  const [otaBusy, setOtaBusy] = useState(false);
  const [otaMsg, setOtaMsg] = useState<string | null>(null);

  useEffect(() => {
    api.getOtaStatus().then(setOtaStatus).catch(() => {});
  }, []);

  return (
    <div className="flex flex-col gap-5 pb-6 max-w-3xl">
      <div className="flex items-center justify-between">
        <h1 className="font-display text-3xl font-bold text-[#F4F6FA]">Settings</h1>
        <span className="font-mono-tech text-xs text-[#6E7687]">
          Softify v5.0.0 · Rust Audio Core
        </span>
      </div>

      <div className="rounded-2xl bg-[#131722] border border-[#1D2230] p-5 flex flex-col gap-4">
        <div>
          <h2 className="text-lg font-semibold text-[#F4F6FA]">Customisation Studio</h2>
          <p className="text-xs text-[#9BA3B4]">
            Player skins, blur effects, and interface behavior
          </p>
        </div>

        <div className="flex flex-col gap-2">
          <span className="text-xs font-medium text-[#9BA3B4]">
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
                      ? "bg-[#F4F6FA] text-[#0B0D12]"
                      : "bg-[#1B202E] text-[#9BA3B4]"
                  }`}
                >
                  {skin}
                </button>
              )
            )}
          </div>
        </div>

        <div className="border-t border-[#1D2230] pt-4 flex items-center justify-between">
          <div>
            <p className="text-sm font-medium text-[#F4F6FA]">Reduce Effects</p>
            <p className="text-xs text-[#9BA3B4]">
              Disables ambient backdrop blur in Now Playing & Lyrics
            </p>
          </div>
          <button
            type="button"
            onClick={() => api.setReduceEffects(!state.reduce_effects)}
            className={`w-11 h-6 rounded-full transition-colors p-0.5 ${
              state.reduce_effects ? "bg-[#F4F6FA]" : "bg-[#262C3D]"
            }`}
          >
            <div
              className={`w-5 h-5 rounded-full transition-transform ${
                state.reduce_effects
                  ? "translate-x-5 bg-[#0B0D12]"
                  : "translate-x-0 bg-[#9BA3B4]"
              }`}
            />
          </button>
        </div>

        <div className="border-t border-[#1D2230] pt-4 flex items-center justify-between">
          <div>
            <p className="text-sm font-medium text-[#F4F6FA]">Romanize Lyrics</p>
            <p className="text-xs text-[#9BA3B4]">
              Transliterate non-Latin lyrics to Latin script for all songs
            </p>
          </div>
          <button
            type="button"
            onClick={() => onToggleRomanizeLyrics(!romanizeLyrics)}
            className={`w-11 h-6 rounded-full transition-colors p-0.5 ${
              romanizeLyrics ? "bg-[#F4F6FA]" : "bg-[#262C3D]"
            }`}
          >
            <div
              className={`w-5 h-5 rounded-full transition-transform ${
                romanizeLyrics
                  ? "translate-x-5 bg-[#0B0D12]"
                  : "translate-x-0 bg-[#9BA3B4]"
              }`}
            />
          </button>
        </div>
      </div>

      <div className="rounded-2xl bg-[#131722] border border-[#1D2230] p-5 flex flex-col gap-3">
        <div className="flex items-center justify-between gap-3">
          <div>
            <p className="text-sm font-semibold text-[#F4F6FA]">Over-The-Air UI Updates</p>
            <p className="text-xs text-[#9BA3B4]">
              {otaStatus?.ota_active
                ? `Active: OTA v${otaStatus.ota_version} (Built-in v${otaStatus.builtin_version})`
                : `Active: Built-in v${otaStatus?.builtin_version ?? "5.0.0"}`}
            </p>
            {otaMsg && <p className="font-mono-tech text-[11px] text-[#E2E8F5] mt-1">{otaMsg}</p>}
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={otaBusy}
              onClick={() => {
                setOtaBusy(true);
                setOtaMsg("Checking GitHub OTA manifest...");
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
                    const msg = `OTA check failed: ${String(err)}`;
                    setOtaMsg(msg);
                    window.dispatchEvent(new CustomEvent("softify:toast", { detail: msg }));
                  })
                  .finally(() => setOtaBusy(false));
              }}
              className="px-3.5 py-1.5 rounded-full bg-[#F4F6FA] text-[#0B0D12] text-xs font-semibold disabled:opacity-50"
            >
              {otaBusy ? "Checking..." : "Check UI Update"}
            </button>
            {otaStatus?.ota_active && (
              <>
                <button
                  type="button"
                  onClick={() => window.location.reload()}
                  className="px-3 py-1.5 rounded-full bg-[#1B202E] text-[#F4F6FA] text-xs font-medium border border-[#262C3D]"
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
                  className="px-3 py-1.5 rounded-full bg-[#1B202E] text-[#9BA3B4] text-xs font-medium"
                >
                  Revert
                </button>
              </>
            )}
          </div>
        </div>
      </div>

      <button
        type="button"
        onClick={onOpenDiagnostics}
        className="rounded-2xl bg-[#131722] border border-[#1D2230] p-5 flex items-center justify-between hover:bg-[#1B202E] text-left"
      >
        <div>
          <p className="text-sm font-semibold text-[#F4F6FA]">Diagnostics</p>
          <p className="text-xs text-[#9BA3B4]">
            Stream telemetry, pipeline diagram, and live core logs
          </p>
        </div>
        <Activity className="w-5 h-5 text-[#9BA3B4]" />
      </button>
    </div>
  );
}

function DiagnosticsView({ state }: { state: AppStateSnapshot }) {
  const f = state.format_report;
  const stages = [
    ["SOURCE", f ? `${f.source_bitrate_kbps ?? 0} ${f.source_codec.toUpperCase()}` : "IDLE"],
    ["DECODER", "f32 PCM"],
    [
      "RESAMPLER",
      f ? `${(f.source_sample_rate_hz / 1000).toFixed(1)} -> ${(f.output_sample_rate_hz / 1000).toFixed(1)}k` : "Bypass",
    ],
    ["OUTPUT", f?.output_device ?? "System"],
  ];

  return (
    <div className="flex flex-col gap-5 pb-6">
      <h1 className="font-display text-3xl font-bold text-[#F4F6FA]">Diagnostics</h1>
      {state.last_error && (
        <p className="text-xs text-[#FF5449] font-mono-tech">Last error: {state.last_error}</p>
      )}

      <div className="rounded-2xl bg-[#131722] border border-[#1D2230] p-4 grid grid-cols-4 gap-3 text-center">
        {stages.map(([label, val]) => (
          <div key={label} className="min-w-0">
            <p className="font-mono-tech text-[10px] text-[#6E7687]">{label}</p>
            <p className="font-mono-tech text-xs font-bold text-[#F4F6FA] truncate mt-1">
              {val}
            </p>
          </div>
        ))}
      </div>

      <div className="rounded-2xl bg-[#131722] border border-[#1D2230] p-4 space-y-1">
        <h2 className="text-sm font-semibold text-[#F4F6FA] mb-2">Provider Results</h2>
        {state.provider_diagnostics.map((d) => (
          <p
            key={d.provider_id}
            className={`font-mono-tech text-xs ${d.error ? "text-[#FF5449]" : "text-[#E2E8F5]"}`}
          >
            {d.provider_id}: {d.status} ({d.result_count})
            {d.error ? ` - ${d.error}` : ""}
          </p>
        ))}
      </div>

      <div className="flex flex-col gap-2">
        <h2 className="text-sm font-semibold text-[#F4F6FA]">Live Core Logs</h2>
        <div className="rounded-2xl bg-[#131722] border border-[#1D2230] p-3 max-h-64 overflow-y-auto space-y-1">
          {[...state.logs].reverse().map((line, i) => (
            <p key={i} className="font-mono-tech text-[11px] text-[#9BA3B4]">
              {line}
            </p>
          ))}
        </div>
      </div>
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
    <footer className="hidden md:flex h-[84px] shrink-0 bg-[#131722] border-t border-[#1D2230] px-5 items-center gap-4">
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
          <p className="text-sm font-semibold text-[#F4F6FA] truncate">
            {track?.title ?? "Nothing playing"}
          </p>
          <p className="text-xs text-[#9BA3B4] truncate">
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
            className="p-1.5 text-[#9BA3B4] hover:text-[#F4F6FA]"
          >
            <Heart className={`w-4 h-4 ${isFav ? "fill-[#F4F6FA] text-[#F4F6FA]" : ""}`} />
          </button>
        )}
      </div>

      <div className="flex-1 flex flex-col items-center gap-1.5">
        <div className="flex items-center gap-4">
          <button
            type="button"
            onClick={() => api.toggleShuffle()}
            className={state.shuffle ? "text-[#F4F6FA]" : "text-[#6E7687] hover:text-[#9BA3B4]"}
          >
            <Shuffle className="w-4 h-4" />
          </button>
          <button type="button" onClick={() => api.prev()} className="text-[#F4F6FA]">
            <SkipBack className="w-5 h-5 fill-current" />
          </button>
          <button
            type="button"
            onClick={() =>
              state.playback_status === "Playing" || state.playback_status === "Buffering"
                ? api.pause()
                : api.resume()
            }
            className="w-9 h-9 rounded-full bg-[#F4F6FA] text-[#0B0D12] flex items-center justify-center hover:scale-105 transition-transform"
          >
            {state.playback_status === "Playing" || state.playback_status === "Buffering" ? (
              <Pause className="w-4 h-4 fill-current" />
            ) : (
              <Play className="w-4 h-4 fill-current ml-0.5" />
            )}
          </button>
          <button type="button" onClick={() => api.next()} className="text-[#F4F6FA]">
            <SkipForward className="w-5 h-5 fill-current" />
          </button>
          <button
            type="button"
            onClick={() => api.cycleRepeat()}
            className={
              state.repeat_mode !== "off"
                ? "text-[#F4F6FA]"
                : "text-[#6E7687] hover:text-[#9BA3B4]"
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
          <span className="font-mono-tech text-[10px] text-[#6E7687] tabular-nums">
            {formatMs(state.position_ms)}
          </span>
          <input
            type="range"
            min={0}
            max={dur}
            value={Math.min(dur, state.position_ms)}
            onChange={(e) => api.seek(Number(e.target.value))}
            className="flex-1 accent-[#F4F6FA] cursor-pointer h-1 bg-[#262C3D] rounded-lg"
          />
          <span className="font-mono-tech text-[10px] text-[#6E7687] tabular-nums">
            {formatMs(state.duration_ms)}
          </span>
        </div>
      </div>

      <div className="w-[240px] flex items-center justify-end gap-2">
        {state.format_report && (
          <span className="px-2.5 py-1 rounded-full bg-[#1F2536] border border-[#262C3D] font-mono-tech text-[10px] text-[#E2E8F5]">
            {state.format_report.source_bitrate_kbps ?? 0}{" "}
            {state.format_report.source_codec.toUpperCase()}
          </span>
        )}
        <button
          type="button"
          disabled={!track}
          onClick={onOpenLyrics}
          className={`p-2 rounded-full hover:bg-[#1B202E] ${
            state.lyrics ? "text-[#F4F6FA]" : "text-[#9BA3B4]"
          }`}
        >
          <Mic2 className="w-4 h-4" />
        </button>
        <button
          type="button"
          onClick={onOpenQueue}
          className="p-2 rounded-full text-[#9BA3B4] hover:text-[#F4F6FA] hover:bg-[#1B202E]"
        >
          <ListMusic className="w-4 h-4" />
        </button>
      </div>
    </footer>
  );
}
