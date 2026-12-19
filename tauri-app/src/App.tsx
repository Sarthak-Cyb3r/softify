import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  Bell,
  Compass,
  FolderHeart,
  Home,
  Search,
  Settings,
} from "lucide-react";
import { SoftifyLogo } from "./components/SoftifyLogo";
import {
  api,
  trackKey,
  type AppStateSnapshot,
  type ArtistAlbumDto,
  type ArtistProfileDto,
  type TrackMeta,
} from "./api";
import {
  loadStoredNotifications,
  loadUnreadIds,
  pollAdminClientState,
  registerDeviceWithAdmin,
  saveStoredNotifications,
  saveUnreadIds,
  type RemoteConfig,
  type RemoteNotification,
} from "./adminClient";
import { NotificationsView } from "./views/NotificationsView";
import { applySoftifyTheme, SOFTIFY_WARM_DARK } from "./theme";
import {
  getNotificationDeviceState,
  parseDeepLink,
  type DeepLinkTarget,
} from "./notifications";
import { MiniPlayerDock } from "./components/MiniPlayerDock";
import { NowPlayingStage } from "./components/NowPlayingStage";
import { Onboarding, TERMS_VERSION } from "./components/Onboarding";
import {
  AddToPlaylistDialog,
  CreatePlaylistDialog,
  QueueSheet,
  SpotifyImportDialog,
  TermsDialog,
} from "./components/Overlays";
import { HomeView } from "./views/HomeView";
import { SearchView } from "./views/SearchView";
import { LibraryView } from "./views/LibraryView";
import { SettingsView, type SettingsSection } from "./views/SettingsView";
import { syncStoredSoundLabToEngine } from "./views/SoundLabView";
import { AlbumView, ArtistView } from "./views/ArtistAlbumViews";

type NavTab = "home" | "search" | "library" | "settings" | "notifications";

interface AlbumRoute {
  title: string;
  artist: string;
  artworkUrl?: string | null;
  tracks: TrackMeta[];
}

const DISPLAY_NAME_KEY = "softify.user.displayName.v1";
const ONBOARDING_DONE_KEY = "softify.onboarding.done.v1";
const TERMS_ACCEPTED_KEY = "softify.terms.acceptedVersion.v1";
const AUTO_ROMANIZE_KEY = "softify.lyrics.autoRomanize.v1";
const LIQUID_GLASS_KEY = "softify.appearance.liquidGlass.v1";

function loadStoredBool(key: string, fallback: boolean): boolean {
  try {
    const raw = localStorage.getItem(key);
    if (raw === "true") return true;
    if (raw === "false") return false;
    return fallback;
  } catch {
    return fallback;
  }
}

function loadStoredString(key: string, fallback: string): string {
  try {
    return localStorage.getItem(key) ?? fallback;
  } catch {
    return fallback;
  }
}

export default function App() {
  const [snap, setSnap] = useState<AppStateSnapshot | null>(null);
  const [activeTab, setActiveTab] = useState<NavTab>("home");
  const [settingsSection, setSettingsSection] = useState<SettingsSection>("general");
  const [selectedPlaylistId, setSelectedPlaylistId] = useState<string | null>(null);

  // Artist & Album drill-down routes
  const [artistRoute, setArtistRoute] = useState<string | null>(null);
  const [artistProfile, setArtistProfile] = useState<ArtistProfileDto | null>(null);
  const [artistLoading, setArtistLoading] = useState(false);
  const [albumRoute, setAlbumRoute] = useState<AlbumRoute | null>(null);

  // Overlays & modals
  const [nowPlayingOpen, setNowPlayingOpen] = useState(false);
  const [nowPlayingTab, setNowPlayingTab] = useState<"player" | "lyrics" | "queue">("player");
  const [queueSheetOpen, setQueueSheetOpen] = useState(false);
  const [createPlaylistOpen, setCreatePlaylistOpen] = useState(false);
  const [spotifyImportOpen, setSpotifyImportOpen] = useState(false);
  const [addToPlaylistTrack, setAddToPlaylistTrack] = useState<TrackMeta | null>(null);
  const [termsOpen, setTermsOpen] = useState(false);
  const [notifPopoverOpen, setNotifPopoverOpen] = useState(false);
  const notifContainerRef = useRef<HTMLDivElement | null>(null);

  // User prefs & onboarding
  const [displayName, setDisplayName] = useState(() =>
    loadStoredString(DISPLAY_NAME_KEY, "Listener")
  );
  const [onboardingOpen, setOnboardingOpen] = useState(() => {
    const done = loadStoredBool(ONBOARDING_DONE_KEY, false);
    const acceptedVer = loadStoredString(TERMS_ACCEPTED_KEY, "");
    return !done || acceptedVer !== TERMS_VERSION;
  });
  const [onboardingReplay, setOnboardingReplay] = useState(false);
  const [autoRomanize, setAutoRomanize] = useState(() =>
    loadStoredBool(AUTO_ROMANIZE_KEY, false)
  );
  const [liquidGlass, setLiquidGlass] = useState(() =>
    loadStoredBool(LIQUID_GLASS_KEY, false)
  );
  const [toastMsg, setToastMsg] = useState<string | null>(null);
  const [remoteConfig, setRemoteConfig] = useState<RemoteConfig | null>(null);
  const [adminNotifications, setAdminNotifications] = useState<RemoteNotification[]>(() =>
    loadStoredNotifications()
  );
  const [unreadNotifIds, setUnreadNotifIds] = useState<Set<string>>(() =>
    loadUnreadIds()
  );

  const showToast = useCallback((msg: string) => {
    setToastMsg(msg);
  }, []);

  useEffect(() => {
    if (!toastMsg) return;
    const t = window.setTimeout(() => setToastMsg(null), 3200);
    return () => window.clearTimeout(t);
  }, [toastMsg]);

  useEffect(() => {
    applySoftifyTheme(SOFTIFY_WARM_DARK);
    syncStoredSoundLabToEngine();
  }, []);

  const runAdminPoll = useCallback(async () => {
    const payload = await pollAdminClientState();
    if (!payload) return;
    setRemoteConfig(payload.config);
    if (payload.config.maintenanceMode) {
      api.pause().catch(() => {});
    }
    const incoming = payload.notifications || [];
    if (incoming.length > 0) {
      setAdminNotifications((prev) => {
        const seen = new Set(prev.map((n) => n.id));
        const fresh = incoming.filter((n) => !seen.has(n.id));
        if (fresh.length === 0) return prev;
        const merged = [...fresh, ...prev].slice(0, 100);
        saveStoredNotifications(merged);
        setUnreadNotifIds((oldUnread) => {
          const next = new Set(oldUnread);
          for (const n of fresh) next.add(n.id);
          saveUnreadIds(next);
          return next;
        });
        showToast(`${fresh[0].title}: ${fresh[0].body}`);
        return merged;
      });
    }
  }, [showToast]);

  useEffect(() => {
    registerDeviceWithAdmin(displayName).catch(() => {});
    runAdminPoll();
    const timer = window.setInterval(runAdminPoll, 15000);
    return () => {
      window.clearInterval(timer);
    };
  }, [displayName, runAdminPoll]);

  useEffect(() => {
    const body = document.body;
    if (snap?.reduce_effects) {
      body.classList.add("sf-reduce-motion");
    } else {
      body.classList.remove("sf-reduce-motion");
    }
  }, [snap?.reduce_effects]);

  useEffect(() => {
    const body = document.body;
    if (liquidGlass) {
      body.classList.add("sf-liquid-glass");
    } else {
      body.classList.remove("sf-liquid-glass");
    }
  }, [liquidGlass]);

  useEffect(() => {
    if (!notifPopoverOpen) return;
    const onPointerDown = (e: MouseEvent) => {
      if (
        notifContainerRef.current &&
        !notifContainerRef.current.contains(e.target as Node)
      ) {
        setNotifPopoverOpen(false);
      }
    };
    window.addEventListener("mousedown", onPointerDown);
    return () => window.removeEventListener("mousedown", onPointerDown);
  }, [notifPopoverOpen]);

  const refreshState = useCallback(() => {
    api
      .getState()
      .then((s) => setSnap(s))
      .catch(() => {});
  }, []);

  useEffect(() => {
    refreshState();
    let unlisten: (() => void) | null = null;
    api
      .subscribe((nextSnap) => setSnap(nextSnap))
      .then((fn) => {
        unlisten = fn;
      })
      .catch(() => {});

    const handleToast = (e: Event) => {
      const detail = (e as CustomEvent<string>).detail;
      if (detail) showToast(detail);
    };
    window.addEventListener("softify:toast", handleToast);

    return () => {
      if (unlisten) unlisten();
      window.removeEventListener("softify:toast", handleToast);
    };
  }, [refreshState, showToast]);

  const openArtist = useCallback((name: string) => {
    const clean = name.trim();
    if (!clean) return;
    setAlbumRoute(null);
    setNowPlayingOpen(false);
    setQueueSheetOpen(false);
    setArtistRoute(clean);
    setArtistProfile(null);
    setArtistLoading(true);
    api
      .getArtistProfile(clean)
      .then((prof) => setArtistProfile(prof))
      .catch(() => setArtistProfile(null))
      .finally(() => setArtistLoading(false));
  }, []);

  const handleDeepLink = useCallback(
    (target: DeepLinkTarget | null) => {
      if (!target) return;
      setArtistRoute(null);
      setAlbumRoute(null);
      if (target.route === "home") setActiveTab("home");
      else if (target.route === "search") setActiveTab("search");
      else if (target.route === "library") setActiveTab("library");
      else if (target.route === "artist") openArtist(target.artistName);
    },
    [openArtist]
  );

  useEffect(() => {
    if (window.location.hash.startsWith("#softify://")) {
      handleDeepLink(parseDeepLink(window.location.hash.slice(1)));
    }
  }, [handleDeepLink]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const tag = (e.target as HTMLElement | null)?.tagName;
      const isInput = tag === "INPUT" || tag === "TEXTAREA";
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        setArtistRoute(null);
        setAlbumRoute(null);
        setActiveTab("search");
        return;
      }
      if (e.code === "Space" && !isInput && !onboardingOpen) {
        e.preventDefault();
        if (snap?.playback_status === "Playing") {
          api.pause().catch(() => {});
        } else {
          api.resume().catch(() => {});
        }
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [snap?.playback_status, onboardingOpen]);

  const favoriteKeys = useMemo(() => {
    const set = new Set<string>();
    for (const f of snap?.favorites ?? []) {
      set.add(trackKey(f));
    }
    return set;
  }, [snap?.favorites]);

  const handlePlayTrack = useCallback(
    (t: TrackMeta) => {
      api.playTrack(t).catch((err) => showToast(String(err)));
    },
    [showToast]
  );

  const handlePlayNext = useCallback(
    (t: TrackMeta) => {
      api
        .playNext(t)
        .then(() => showToast(`Playing "${t.title}" next`))
        .catch((err) => showToast(String(err)));
    },
    [showToast]
  );

  const handleEnqueue = useCallback(
    (t: TrackMeta) => {
      api
        .enqueue(t)
        .then(() => showToast(`Added "${t.title}" to Up Next`))
        .catch((err) => showToast(String(err)));
    },
    [showToast]
  );

  const handleToggleFavorite = useCallback(
    (t: TrackMeta) => {
      api
        .toggleFavorite(t)
        .then((added) =>
          showToast(added ? `Saved "${t.title}" to Liked` : `Removed from Liked`)
        )
        .catch((err) => showToast(String(err)));
    },
    [showToast]
  );

  const handleTogglePlayPause = useCallback(() => {
    if (snap?.playback_status === "Playing") {
      api.pause().catch(() => {});
    } else {
      api.resume().catch(() => {});
    }
  }, [snap?.playback_status]);

  const handleUpdateDisplayName = useCallback(
    (name: string) => {
      const clean = name.trim() || "Listener";
      setDisplayName(clean);
      try {
        localStorage.setItem(DISPLAY_NAME_KEY, clean);
      } catch {
        // ignore
      }
      showToast(`Display name updated to ${clean}`);
    },
    [showToast]
  );

  const handleCompleteOnboarding = useCallback((name: string) => {
    const clean = name.trim() || "Listener";
    setDisplayName(clean);
    try {
      localStorage.setItem(DISPLAY_NAME_KEY, clean);
      localStorage.setItem(ONBOARDING_DONE_KEY, "true");
      localStorage.setItem(TERMS_ACCEPTED_KEY, TERMS_VERSION);
    } catch {
      // ignore
    }
    setOnboardingOpen(false);
    setOnboardingReplay(false);
    setActiveTab("home");
  }, []);

  const handleToggleAutoRomanize = useCallback((v: boolean) => {
    setAutoRomanize(v);
    try {
      localStorage.setItem(AUTO_ROMANIZE_KEY, v ? "true" : "false");
    } catch {
      // ignore
    }
  }, []);

  const handleToggleLiquidGlass = useCallback((v: boolean) => {
    setLiquidGlass(v);
    try {
      localStorage.setItem(LIQUID_GLASS_KEY, v ? "true" : "false");
    } catch {
      // ignore
    }
  }, []);

  const openAlbumFromArtist = useCallback(
    (album: ArtistAlbumDto) => {
      const matching = (artistProfile?.top_tracks ?? []).filter(
        (t) => (t.album ?? "").toLowerCase() === album.title.toLowerCase()
      );
      setAlbumRoute({
        title: album.title,
        artist: artistRoute ?? "Artist",
        artworkUrl: album.artwork_url,
        tracks: matching.length > 0 ? matching : artistProfile?.top_tracks ?? [],
      });
    },
    [artistProfile, artistRoute]
  );

  const navItems: { id: NavTab; label: string; icon: typeof Home }[] = [
    { id: "home", label: "Home", icon: Home },
    { id: "search", label: "Search", icon: Compass },
    { id: "library", label: "Library", icon: FolderHeart },
    { id: "settings", label: "Settings", icon: Settings },
  ];

  const notifState = useMemo(() => getNotificationDeviceState(), [notifPopoverOpen]);
  const currentTrack = snap?.current_track ?? null;
  const currentFav = currentTrack ? favoriteKeys.has(trackKey(currentTrack)) : false;
  const queueCount = useMemo(() => {
    if (!snap) return 0;
    const idx = snap.queue_index ?? -1;
    return idx >= 0 && idx < snap.queue.length
      ? snap.queue.length - idx - 1
      : snap.queue.length;
  }, [snap]);

  return (
    <div
      className={`relative flex h-screen w-screen flex-col overflow-hidden text-[var(--sf-text-primary)] select-none ${
        liquidGlass ? "bg-[var(--sf-bg-base)]" : "bg-[#000000]"
      }`}
    >
      {/* Main Workspace: Desktop Sidebar + Content Column */}
      <div className="flex min-h-0 flex-1 overflow-hidden">
        {/* Desktop Left Sidebar */}
        <aside
          className={`hidden w-[220px] shrink-0 flex-col justify-between border-r px-3 py-4 md:flex ${
            liquidGlass
              ? "border-[var(--sf-border-subtle)] bg-[var(--sf-surface-sidebar)]"
              : "border-white/[0.06] bg-[#121214]"
          }`}
        >
          <div className="space-y-6">
            <button
              type="button"
              onClick={() => {
                setArtistRoute(null);
                setAlbumRoute(null);
                setActiveTab("home");
              }}
              className="flex w-full items-center gap-2.5 rounded-xl px-2.5 py-1.5 text-left"
            >
              <SoftifyLogo size={28} />
              <span className="type-heading text-sm font-semibold tracking-tight text-[var(--sf-text-primary)]">
                Softify
              </span>
            </button>

            <nav aria-label="Sidebar" className="space-y-1">
              {navItems.map(({ id, label, icon: Icon }) => {
                const isActive =
                  !artistRoute &&
                  !albumRoute &&
                  activeTab === id &&
                  !(id === "settings" && settingsSection === "audiolab");
                return (
                  <button
                    key={id}
                    type="button"
                    onClick={() => {
                      setNotifPopoverOpen(false);
                      setArtistRoute(null);
                      setAlbumRoute(null);
                      if (id !== "library") setSelectedPlaylistId(null);
                      if (id === "settings") setSettingsSection("general");
                      setActiveTab(id);
                    }}
                    className={`flex w-full items-center gap-3 rounded-xl px-3 py-2 text-xs font-medium transition-colors ${
                      isActive
                        ? "bg-[var(--sf-bg-surface)] text-[var(--sf-text-primary)]"
                        : "text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface)]/60 hover:text-[var(--sf-text-primary)]"
                    }`}
                  >
                    <Icon className="h-4 w-4 shrink-0" />
                    <span>{label}</span>
                  </button>
                );
              })}

              <button
                type="button"
                onClick={() => {
                  setNotifPopoverOpen(false);
                  setArtistRoute(null);
                  setAlbumRoute(null);
                  setSettingsSection("audiolab");
                  setActiveTab("settings");
                }}
                className={`flex w-full items-center gap-3 rounded-xl px-3 py-2 text-xs font-medium transition-colors ${
                  !artistRoute &&
                  !albumRoute &&
                  activeTab === "settings" &&
                  settingsSection === "audiolab"
                    ? "bg-[var(--sf-bg-surface)] text-[var(--sf-text-primary)]"
                    : "text-[var(--sf-text-secondary)] hover:bg-[var(--sf-bg-surface)]/60 hover:text-[var(--sf-text-primary)]"
                }`}
              >
                <Compass className="hidden" />
                <span className="flex h-4 w-4 items-center justify-center text-[11px] font-mono-tech">
                  EQ
                </span>
                <span>Audio Lab</span>
              </button>
            </nav>
          </div>

          <button
            type="button"
            onClick={() => {
              setArtistRoute(null);
              setAlbumRoute(null);
              setSettingsSection("general");
              setActiveTab("settings");
            }}
            className="flex w-full items-center gap-2.5 rounded-xl border border-[var(--sf-border-subtle)] bg-[var(--sf-bg-elevated)] px-2.5 py-2 text-left text-xs font-medium text-[var(--sf-text-primary)] hover:border-[var(--sf-border-strong)]"
          >
            <span className="flex h-6 w-6 shrink-0 items-center justify-center rounded-full bg-[var(--sf-bg-accent-soft)] text-[11px] font-semibold text-[var(--sf-accent)]">
              {displayName.slice(0, 1).toUpperCase()}
            </span>
            <span className="min-w-0 flex-1 truncate">{displayName}</span>
          </button>
        </aside>

        {/* Right Column: Top Header + Scrollable Canvas */}
        <div className="flex min-w-0 flex-1 flex-col overflow-hidden">
          <header
            className={`sf-glass-chrome z-20 shrink-0 border-b px-4 py-2.5 sm:px-6 ${
              liquidGlass
                ? "border-[var(--sf-border-subtle)] bg-[var(--sf-bg-base)]"
                : "border-white/[0.06] bg-[#000000]"
            }`}
          >
            <div className="mx-auto flex max-w-[1140px] items-center justify-between gap-3">
              {/* Brand on mobile / Search shortcut on desktop */}
              <button
                type="button"
                onClick={() => {
                  setArtistRoute(null);
                  setAlbumRoute(null);
                  setActiveTab("home");
                }}
                className="flex items-center gap-2 rounded-lg py-1 text-left md:hidden"
              >
                <SoftifyLogo size={28} />
                <span className="type-heading text-sm font-semibold tracking-tight text-[var(--sf-text-primary)]">
                  Softify
                </span>
              </button>

              <button
                type="button"
                onClick={() => {
                  setArtistRoute(null);
                  setAlbumRoute(null);
                  setActiveTab("search");
                }}
                title="Search (Ctrl+K)"
                className="hidden items-center gap-2 rounded-xl border border-[var(--sf-border-subtle)] bg-[var(--sf-bg-elevated)] px-3 py-1.5 text-xs text-[var(--sf-text-secondary)] hover:border-[var(--sf-border-strong)] hover:text-[var(--sf-text-primary)] md:flex"
              >
                <Search className="h-3.5 w-3.5" />
                <span>Search music, artists, albums…</span>
                <kbd className="type-meta rounded bg-[var(--sf-bg-surface)] px-1.5 py-0.5 text-[10px] text-[var(--sf-text-muted)]">
                  ⌘K
                </kbd>
              </button>

              {/* Right Quick Actions */}
              <div ref={notifContainerRef} className="relative flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => {
                    setArtistRoute(null);
                    setAlbumRoute(null);
                    setActiveTab("search");
                  }}
                  aria-label="Search"
                  className="flex h-8 w-8 items-center justify-center rounded-lg border border-[var(--sf-border-subtle)] bg-[var(--sf-bg-elevated)] text-[var(--sf-text-secondary)] hover:border-[var(--sf-border-strong)] hover:text-[var(--sf-text-primary)] md:hidden"
                >
                  <Search className="h-4 w-4" />
                </button>

                <button
                  type="button"
                  onClick={() => {
                    setArtistRoute(null);
                    setAlbumRoute(null);
                    setNotifPopoverOpen(false);
                    setActiveTab("notifications");
                  }}
                  aria-label="Notifications"
                  className="relative flex h-8 w-8 items-center justify-center rounded-lg border border-[var(--sf-border-subtle)] bg-[var(--sf-bg-elevated)] text-[var(--sf-text-secondary)] hover:border-[var(--sf-border-strong)] hover:text-[var(--sf-text-primary)]"
                >
                  <Bell className="h-4 w-4" />
                  {unreadNotifIds.size > 0 && (
                    <span className="absolute -right-0.5 -top-0.5 h-2.5 w-2.5 rounded-full bg-amber-300 ring-2 ring-[#0C0C10]" />
                  )}
                </button>

                <button
                  type="button"
                  onClick={() => {
                    setArtistRoute(null);
                    setAlbumRoute(null);
                    setSettingsSection("general");
                    setActiveTab("settings");
                  }}
                  className="flex h-8 w-8 items-center justify-center rounded-lg border border-[var(--sf-border-subtle)] bg-[var(--sf-bg-elevated)] text-xs font-semibold text-[var(--sf-accent)] hover:border-[var(--sf-border-strong)] md:hidden"
                >
                  {displayName.slice(0, 1).toUpperCase()}
                </button>

                {notifPopoverOpen && (
                  <div className="sf-view-enter absolute right-0 top-10 z-40 w-72 rounded-2xl border border-[var(--sf-border-strong)] bg-[var(--sf-bg-elevated)] p-4 shadow-2xl">
                    <div className="flex items-center justify-between">
                      <p className="type-heading text-sm text-[var(--sf-text-primary)]">
                        Notifications
                      </p>
                      <button
                        type="button"
                        onClick={() => {
                          setNotifPopoverOpen(false);
                          setArtistRoute(null);
                          setAlbumRoute(null);
                          setSettingsSection("general");
                          setActiveTab("settings");
                        }}
                        className="text-xs font-medium text-[var(--sf-accent)] hover:underline"
                      >
                        Manage
                      </button>
                    </div>
                    <p className="type-body mt-2 text-xs leading-relaxed text-[var(--sf-text-secondary)]">
                      {notifState.remoteDeliveryNote}
                    </p>
                    <div className="mt-3 rounded-xl bg-[var(--sf-bg-surface)] px-3 py-2">
                      <p className="type-meta text-[11px] text-[var(--sf-text-muted)]">
                        Device ready · {notifState.deviceId.slice(0, 12)}…
                      </p>
                    </div>
                  </div>
                )}
              </div>
            </div>
          </header>

          {remoteConfig &&
            (remoteConfig.maintenanceMode ||
              (remoteConfig.announcementEnabled &&
                remoteConfig.announcementBanner.trim())) && (
              <div className="mx-4 mt-3 sm:mx-6 rounded-2xl border border-amber-200/15 bg-amber-200/[0.07] px-4 py-2.5 text-xs text-amber-100">
                {remoteConfig.maintenanceMode
                  ? remoteConfig.maintenanceMessage
                  : remoteConfig.announcementBanner}
              </div>
            )}

          {/* Main Centered Scrollable Canvas */}
          <main className="flex-1 overflow-y-auto px-4 pb-8 pt-6 sm:px-7">
            <div className="mx-auto max-w-[1140px]">
          {albumRoute ? (
            <AlbumView
              albumTitle={albumRoute.title}
              artistName={albumRoute.artist}
              artworkUrl={albumRoute.artworkUrl}
              tracks={albumRoute.tracks}
              currentTrack={currentTrack}
              favoriteKeys={favoriteKeys}
              onBack={() => setAlbumRoute(null)}
              onPlayTrack={handlePlayTrack}
              onPlayNext={handlePlayNext}
              onEnqueue={handleEnqueue}
              onToggleFavorite={handleToggleFavorite}
              onAddToPlaylist={(t) => setAddToPlaylistTrack(t)}
            />
          ) : artistRoute ? (
            <ArtistView
              artistName={artistRoute}
              profile={artistProfile}
              loading={artistLoading}
              currentTrack={currentTrack}
              favoriteKeys={favoriteKeys}
              onBack={() => setArtistRoute(null)}
              onPlayTrack={handlePlayTrack}
              onPlayNext={handlePlayNext}
              onEnqueue={handleEnqueue}
              onToggleFavorite={handleToggleFavorite}
              onAddToPlaylist={(t) => setAddToPlaylistTrack(t)}
              onOpenAlbum={openAlbumFromArtist}
            />
          ) : activeTab === "home" ? (
            <HomeView
              displayName={displayName}
              currentTrack={currentTrack}
              playbackStatus={snap?.playback_status ?? "Stopped"}
              activeProvider={snap?.active_provider ?? null}
              formatReport={snap?.format_report ?? null}
              history={snap?.history ?? []}
              favorites={snap?.favorites ?? []}
              playlists={snap?.playlists ?? []}
              favoriteKeys={favoriteKeys}
              onPlayTrack={handlePlayTrack}
              onPlayNext={handlePlayNext}
              onEnqueue={handleEnqueue}
              onToggleFavorite={handleToggleFavorite}
              onAddToPlaylist={(t) => setAddToPlaylistTrack(t)}
              onOpenArtist={openArtist}
              onOpenNowPlaying={() => {
                setNowPlayingTab("player");
                setNowPlayingOpen(true);
              }}
              onNavigate={(tab) => setActiveTab(tab)}
              onOpenPlaylist={(id) => {
                setSelectedPlaylistId(id);
                setActiveTab("library");
              }}
            />
          ) : activeTab === "search" ? (
            <SearchView
              currentTrack={currentTrack}
              favoriteKeys={favoriteKeys}
              onPlayTrack={handlePlayTrack}
              onPlayNext={handlePlayNext}
              onEnqueue={handleEnqueue}
              onToggleFavorite={handleToggleFavorite}
              onAddToPlaylist={(t) => setAddToPlaylistTrack(t)}
              onOpenArtist={openArtist}
            />
          ) : activeTab === "notifications" ? (
            <NotificationsView
              notifications={adminNotifications}
              unreadIds={unreadNotifIds}
              onBack={() => setActiveTab("home")}
              onRefresh={runAdminPoll}
              onMarkAllRead={() => {
                const empty = new Set<string>();
                setUnreadNotifIds(empty);
                saveUnreadIds(empty);
              }}
              onClearAll={() => {
                setAdminNotifications([]);
                saveStoredNotifications([]);
                const empty = new Set<string>();
                setUnreadNotifIds(empty);
                saveUnreadIds(empty);
              }}
              onNavigateDeepLink={(target) => {
                if (target.route === "artist") {
                  openArtist(target.artistName);
                } else {
                  setActiveTab(target.route);
                }
              }}
            />
          ) : activeTab === "library" ? (
            <LibraryView
              favorites={snap?.favorites ?? []}
              history={snap?.history ?? []}
              playlists={snap?.playlists ?? []}
              currentTrack={currentTrack}
              favoriteKeys={favoriteKeys}
              selectedPlaylistId={selectedPlaylistId}
              onSelectPlaylist={setSelectedPlaylistId}
              onPlayTrack={handlePlayTrack}
              onPlayNext={handlePlayNext}
              onEnqueue={handleEnqueue}
              onToggleFavorite={handleToggleFavorite}
              onAddToPlaylist={(t) => setAddToPlaylistTrack(t)}
              onOpenArtist={openArtist}
              onOpenAlbum={(album) => setAlbumRoute(album)}
              onOpenCreatePlaylist={() => setCreatePlaylistOpen(true)}
              onOpenSpotifyImport={() => setSpotifyImportOpen(true)}
              onRefreshState={refreshState}
            />
          ) : (
            <SettingsView
              displayName={displayName}
              onUpdateDisplayName={handleUpdateDisplayName}
              reduceEffects={snap?.reduce_effects ?? false}
              onToggleReduceEffects={(v) => {
                api.setReduceEffects(v).catch(() => {});
              }}
              liquidGlass={liquidGlass}
              onToggleLiquidGlass={handleToggleLiquidGlass}
              autoRomanize={autoRomanize}
              onToggleAutoRomanize={handleToggleAutoRomanize}
              formatReport={snap?.format_report ?? null}
              activeSection={settingsSection}
              onSectionChange={setSettingsSection}
              onRevisitOnboarding={() => {
                setOnboardingReplay(true);
                setOnboardingOpen(true);
              }}
              onOpenTerms={() => setTermsOpen(true)}
              onShowToast={showToast}
            />
          )}
            </div>
          </main>
        </div>
      </div>

      {/* Bottom Area: Single Full-Width Player Bar + Mobile-only Bottom Navigation */}
      <div className="z-30 shrink-0">
        <MiniPlayerDock
          track={currentTrack}
          playbackStatus={snap?.playback_status ?? "Stopped"}
          positionMs={snap?.position_ms ?? 0}
          durationMs={snap?.duration_ms ?? currentTrack?.duration_ms ?? null}
          isFavorite={currentFav}
          queueCount={queueCount}
          onTogglePlayPause={handleTogglePlayPause}
          onNext={() => api.next().catch(() => {})}
          onPrev={() => api.prev().catch(() => {})}
          onToggleFavorite={() => currentTrack && handleToggleFavorite(currentTrack)}
          onOpenNowPlaying={() => {
            setNowPlayingTab("player");
            setNowPlayingOpen(true);
          }}
          onOpenQueue={() => setQueueSheetOpen(true)}
          onOpenLyrics={() => {
            setNowPlayingTab("lyrics");
            setNowPlayingOpen(true);
          }}
          onOpenAudioLab={() => {
            setNotifPopoverOpen(false);
            setNowPlayingOpen(false);
            setQueueSheetOpen(false);
            setArtistRoute(null);
            setAlbumRoute(null);
            setSettingsSection("audiolab");
            setActiveTab("settings");
          }}
          onOpenArtist={openArtist}
        />

        <div className="flex justify-center px-4 pb-3 pt-1.5 md:hidden">
          <nav
            aria-label="Primary"
            className="sf-glass-chrome inline-flex items-center gap-1 rounded-full bg-[#161618]/95 border border-white/[0.08] px-2 py-1.5 shadow-2xl backdrop-blur-xl"
          >
            {navItems.map(({ id, label, icon: Icon }) => {
              const isActive = !artistRoute && !albumRoute && activeTab === id;
              return (
                <button
                  key={id}
                  type="button"
                  onClick={() => {
                    setNotifPopoverOpen(false);
                    setArtistRoute(null);
                    setAlbumRoute(null);
                    if (id !== "library") setSelectedPlaylistId(null);
                    if (id === "settings") setSettingsSection("general");
                    setActiveTab(id);
                  }}
                  aria-label={label}
                  className={`flex items-center justify-center gap-1.5 rounded-full px-3.5 py-2 text-xs font-medium transition-all duration-200 ${
                    isActive
                      ? "bg-[#2C2C30] text-white shadow-sm"
                      : "text-white/55 hover:bg-white/[0.05] hover:text-white"
                  }`}
                >
                  <Icon className="h-4 w-4 shrink-0" />
                  <span className="hidden xs:inline sm:inline">{label}</span>
                </button>
              );
            })}
          </nav>
        </div>
      </div>

      {/* Full-Screen Immersive Now Playing Stage */}
      <NowPlayingStage
        open={nowPlayingOpen}
        initialTab={nowPlayingTab}
        track={currentTrack}
        playbackStatus={snap?.playback_status ?? "Stopped"}
        positionMs={snap?.position_ms ?? 0}
        durationMs={snap?.duration_ms ?? currentTrack?.duration_ms ?? null}
        formatReport={snap?.format_report ?? null}
        shuffle={snap?.shuffle ?? false}
        repeatMode={snap?.repeat_mode ?? "off"}
        isFavorite={currentFav}
        queue={snap?.queue ?? []}
        queueIndex={snap?.queue_index ?? null}
        lyrics={snap?.lyrics ?? null}
        autoRomanize={autoRomanize}
        onToggleAutoRomanize={handleToggleAutoRomanize}
        onClose={() => setNowPlayingOpen(false)}
        onTogglePlayPause={handleTogglePlayPause}
        onNext={() => api.next().catch(() => {})}
        onPrev={() => api.prev().catch(() => {})}
        onSeek={(ms) => api.seek(ms).catch(() => {})}
        onToggleShuffle={() => api.toggleShuffle().catch(() => {})}
        onCycleRepeat={() => api.cycleRepeat().catch(() => {})}
        onToggleFavorite={() => currentTrack && handleToggleFavorite(currentTrack)}
        onAddToPlaylist={(t) => setAddToPlaylistTrack(t)}
        onOpenArtist={openArtist}
        onPlayQueueTrack={handlePlayTrack}
        onClearQueue={() => api.clearQueue().catch(() => {})}
        onAdjustLyricsOffset={(deltaMs) =>
          api.adjustLyricsOffset(deltaMs).catch(() => {})
        }
      />

      {/* Queue Slide-Over Sheet */}
      <QueueSheet
        open={queueSheetOpen}
        queue={snap?.queue ?? []}
        queueIndex={snap?.queue_index ?? null}
        currentTrack={currentTrack}
        onClose={() => setQueueSheetOpen(false)}
        onPlayTrack={handlePlayTrack}
        onClearQueue={() => api.clearQueue().catch(() => {})}
        onOpenArtist={openArtist}
      />

      {/* Dialogs */}
      <CreatePlaylistDialog
        open={createPlaylistOpen}
        onClose={() => setCreatePlaylistOpen(false)}
        onCreate={(name) => {
          api
            .createPlaylist(name)
            .then((id) => {
              setSelectedPlaylistId(id);
              setActiveTab("library");
              refreshState();
              showToast(`Created playlist "${name}"`);
            })
            .catch((err) => showToast(String(err)));
        }}
      />

      <SpotifyImportDialog
        open={spotifyImportOpen}
        onClose={() => setSpotifyImportOpen(false)}
        onImported={(summary) => {
          setSelectedPlaylistId(summary.playlist_id);
          setActiveTab("library");
          refreshState();
          showToast(
            `Imported "${summary.playlist_name}" (${summary.matched}/${summary.total} matched)`
          );
        }}
      />

      <AddToPlaylistDialog
        open={Boolean(addToPlaylistTrack)}
        track={addToPlaylistTrack}
        playlists={snap?.playlists ?? []}
        onClose={() => setAddToPlaylistTrack(null)}
        onSelectPlaylist={(playlistId) => {
          if (!addToPlaylistTrack) return;
          api
            .addToPlaylist(playlistId, addToPlaylistTrack)
            .then(() => {
              refreshState();
              showToast(`Added "${addToPlaylistTrack.title}" to playlist`);
              setAddToPlaylistTrack(null);
            })
            .catch((err) => showToast(String(err)));
        }}
        onCreateNew={() => {
          setAddToPlaylistTrack(null);
          setCreatePlaylistOpen(true);
        }}
      />

      <TermsDialog
        open={termsOpen}
        onClose={() => setTermsOpen(false)}
        termsVersion={TERMS_VERSION}
      />

      {/* First-Launch / Replay Onboarding */}
      <Onboarding
        open={onboardingOpen}
        initialName={displayName}
        isReplay={onboardingReplay}
        onComplete={handleCompleteOnboarding}
        onClose={
          onboardingReplay
            ? () => {
                setOnboardingOpen(false);
                setOnboardingReplay(false);
              }
            : undefined
        }
      />

      {/* Subtle Toast */}
      {toastMsg && (
        <div className="sf-sheet-up pointer-events-none fixed left-1/2 top-20 z-50 -translate-x-1/2 rounded-full border border-[var(--sf-border-strong)] bg-[var(--sf-bg-elevated)] px-4 py-2 text-xs font-medium text-[var(--sf-text-primary)] shadow-xl">
          {toastMsg}
        </div>
      )}

      {/* Full-Screen Blocking Maintenance Mode Lock */}
      {remoteConfig?.maintenanceMode && (
        <div
          className="fixed inset-0 z-[999] flex items-center justify-center bg-[#09090D]/95 p-6 backdrop-blur-md"
          role="alertdialog"
          aria-modal="true"
          aria-label="Maintenance Mode"
        >
          <div className="w-full max-w-md rounded-[28px] border border-white/[0.1] bg-[#14141B] p-8 text-center shadow-2xl">
            <div className="mx-auto mb-5 flex justify-center">
              <SoftifyLogo size={56} />
            </div>
            <span className="inline-flex items-center gap-2 rounded-full border border-red-400/25 bg-red-400/10 px-3 py-1 text-[11px] font-semibold uppercase tracking-wider text-red-300">
              <span className="h-1.5 w-1.5 rounded-full bg-red-400" />
              Maintenance Mode
            </span>
            <h2 className="mt-4 text-2xl font-extrabold tracking-tight text-[#F5F5F7]">
              We&apos;ll be right back
            </h2>
            <p className="mt-2.5 text-sm leading-relaxed text-[#A6A6B2]">
              {remoteConfig.maintenanceMessage ||
                "Softify is temporarily paused for maintenance. Please check back shortly."}
            </p>
            <button
              type="button"
              onClick={runAdminPoll}
              className="mt-6 inline-flex items-center justify-center rounded-full bg-[#F3D2B3] px-6 py-2.5 text-xs font-bold text-[#111116] hover:bg-[#f7dec6]"
            >
              Check Again
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
