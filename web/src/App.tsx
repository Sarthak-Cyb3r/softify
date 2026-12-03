import { useEffect, useMemo, useRef, useState } from "react"
import UseAnimations from "react-useanimations"
import activity from "react-useanimations/lib/activity"
import heart from "react-useanimations/lib/heart"
import playPause from "react-useanimations/lib/playPause"
import repeatAnim from "react-useanimations/lib/repeat"
import settingsAnim from "react-useanimations/lib/settings"
import shuffleAnim from "react-useanimations/lib/shuffle"
import volumeAnim from "react-useanimations/lib/volume"

import { FlaticonIcon, formatSeconds } from "@/components/FlaticonIcon"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card"
import { Input } from "@/components/ui/input"
import { Separator } from "@/components/ui/separator"
import { Slider } from "@/components/ui/slider"
import { Switch } from "@/components/ui/switch"
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs"
import {
  DEFAULT_LYRICS,
  EQ_BANDS,
  EQ_FREQUENCIES,
  EQ_PRESETS,
  INITIAL_TRACKS,
  parseLrcLines,
  type LyricLineItem,
  type TrackItem,
} from "@/data/mockCatalog"

type NavKey = "home" | "search" | "library" | "settings"

const NAV_ITEMS: { key: NavKey; label: string; icon: "home" | "search" | "library" | "settings" }[] = [
  { key: "home", label: "Home", icon: "home" },
  { key: "search", label: "Search", icon: "search" },
  { key: "library", label: "Library", icon: "library" },
  { key: "settings", label: "Settings", icon: "settings" },
]

function canonicalTitle(title: string): string {
  return title
    .toLowerCase()
    .replace(/\([^)]*\)|\[[^\]]*\]/g, " ")
    .replace(/\s+-\s+(remix|lofi|lo-fi|live|acoustic|slowed|reverb|instrumental|karaoke|cover|edit).*$/i, "")
    .replace(/[^a-z0-9\s]/g, " ")
    .replace(/\s+/g, " ")
    .trim()
}

export function App() {
  const [darkMode, setDarkMode] = useState(true)
  const [nav, setNav] = useState<NavKey>("home")
  const [tracks, setTracks] = useState<TrackItem[]>(INITIAL_TRACKS)
  const [currentId, setCurrentId] = useState<string>(INITIAL_TRACKS[0].id)
  const [isPlaying, setIsPlaying] = useState(false)
  const [positionSec, setPositionSec] = useState(0)
  const [durationSec, setDurationSec] = useState(INITIAL_TRACKS[0].durationSec)
  const [shuffle, setShuffle] = useState(false)
  const [repeat, setRepeat] = useState(false)
  const [muted, setMuted] = useState(false)
  const [query, setQuery] = useState("")
  const [showVariants, setShowVariants] = useState(false)
  const [fullPlayerOpen, setFullPlayerOpen] = useState(false)
  const [searching, setSearching] = useState(false)
  const [eqEnabled, setEqEnabled] = useState(true)
  const [presetName, setPresetName] = useState("Flat")
  const [bandGains, setBandGains] = useState<number[]>(EQ_PRESETS.Flat)
  const [loudness, setLoudness] = useState<"Normal" | "Loud" | "Quiet" | "Off">("Normal")
  const [fleetStatus, setFleetStatus] = useState<"checking" | "online" | "offline">("checking")
  const [lyrics, setLyrics] = useState<LyricLineItem[]>(DEFAULT_LYRICS)
  const [playbackNotice, setPlaybackNotice] = useState<string | null>(null)

  const audioRef = useRef<HTMLAudioElement | null>(null)
  const fileInputRef = useRef<HTMLInputElement | null>(null)
  const audioCtxRef = useRef<AudioContext | null>(null)
  const filtersRef = useRef<BiquadFilterNode[]>([])
  const gainRef = useRef<GainNode | null>(null)

  useEffect(() => {
    document.documentElement.classList.toggle("dark", darkMode)
  }, [darkMode])

  useEffect(() => {
    fetch("http://localhost:3000/health")
      .then((res) => (res.ok ? setFleetStatus("online") : setFleetStatus("offline")))
      .catch(() => setFleetStatus("offline"))
  }, [])

  const currentTrack = useMemo(
    () => tracks.find((t) => t.id === currentId) ?? tracks[0],
    [tracks, currentId]
  )

  const ensureWebAudioChain = () => {
    const audioEl = audioRef.current
    if (!audioEl || audioCtxRef.current) return
    const ctx = new window.AudioContext()
    const source = ctx.createMediaElementSource(audioEl)
    const filters = EQ_FREQUENCIES.map((freq) => {
      const f = ctx.createBiquadFilter()
      f.type = "peaking"
      f.frequency.value = freq
      f.Q.value = 1.4
      f.gain.value = 0
      return f
    })
    const gainNode = ctx.createGain()
    let prev: AudioNode = source
    for (const f of filters) {
      prev.connect(f)
      prev = f
    }
    prev.connect(gainNode)
    gainNode.connect(ctx.destination)
    audioCtxRef.current = ctx
    filtersRef.current = filters
    gainRef.current = gainNode
  }

  useEffect(() => {
    filtersRef.current.forEach((f, idx) => {
      f.gain.value = eqEnabled ? (bandGains[idx] ?? 0) : 0
    })
  }, [bandGains, eqEnabled])

  useEffect(() => {
    if (!gainRef.current) return
    const mult =
      loudness === "Loud" ? 1.0 : loudness === "Normal" ? 0.82 : loudness === "Quiet" ? 0.6 : 0.9
    gainRef.current.gain.value = muted ? 0 : mult
  }, [loudness, muted])

  useEffect(() => {
    const q = query.trim()
    if (q.length < 2) return
    const timer = window.setTimeout(async () => {
      setSearching(true)
      try {
        const res = await fetch(
          `https://itunes.apple.com/search?term=${encodeURIComponent(q)}&entity=song&limit=12`
        )
        if (res.ok) {
          const data = (await res.json()) as {
            results?: Array<{
              trackId: number
              trackName: string
              artistName: string
              collectionName?: string
              trackTimeMillis?: number
              previewUrl?: string
              artworkUrl100?: string
            }>
          }
          const remote: TrackItem[] = (data.results ?? []).map((r) => ({
            id: `itunes_${r.trackId}`,
            title: r.trackName,
            artist: r.artistName,
            album: r.collectionName ?? "Single",
            durationSec: Math.round((r.trackTimeMillis ?? 30000) / 1000),
            liked: false,
            genre: "Online",
            streamUrl: r.previewUrl,
            coverUrl: r.artworkUrl100,
          }))
          setTracks((prev) => {
            const existing = new Map(prev.map((t) => [t.id, t]))
            for (const item of remote) {
              if (!existing.has(item.id)) existing.set(item.id, item)
            }
            return Array.from(existing.values())
          })
        }
      } catch {
        // Offline or blocked network; local filter still works
      } finally {
        setSearching(false)
      }
    }, 350)
    return () => window.clearTimeout(timer)
  }, [query])

  const filteredTracks = useMemo(() => {
    const q = query.trim().toLowerCase()
    const base = !q
      ? tracks
      : tracks.filter(
          (t) =>
            t.title.toLowerCase().includes(q) ||
            t.artist.toLowerCase().includes(q) ||
            t.album.toLowerCase().includes(q)
        )
    if (showVariants) return base
    const seen = new Set<string>()
    return base.filter((t) => {
      const key = `${canonicalTitle(t.title)}|${t.artist.toLowerCase().split(",")[0].trim()}`
      if (seen.has(key)) return false
      seen.add(key)
      return true
    })
  }, [tracks, query, showVariants])

  const loadLyricsForTrack = async (track: TrackItem) => {
    setLyrics(DEFAULT_LYRICS)
    try {
      const res = await fetch(
        `https://lrclib.net/api/get?track_name=${encodeURIComponent(track.title)}&artist_name=${encodeURIComponent(track.artist)}`
      )
      if (!res.ok) return
      const json = (await res.json()) as { syncedLyrics?: string; plainLyrics?: string }
      if (json.syncedLyrics) {
        const parsed = parseLrcLines(json.syncedLyrics)
        if (parsed.length > 0) setLyrics(parsed)
      } else if (json.plainLyrics) {
        setLyrics(
          json.plainLyrics
            .split(/\r?\n/)
            .filter(Boolean)
            .map((text, idx) => ({ timeSec: idx * 4, text }))
        )
      }
    } catch {
      // Keep fallback lyrics
    }
  }

  const resolvePreviewIfNeeded = async (track: TrackItem): Promise<string | undefined> => {
    if (track.streamUrl) return track.streamUrl
    try {
      const res = await fetch(
        `https://itunes.apple.com/search?term=${encodeURIComponent(`${track.title} ${track.artist}`)}&entity=song&limit=1`
      )
      if (!res.ok) return undefined
      const data = (await res.json()) as { results?: Array<{ previewUrl?: string; artworkUrl100?: string }> }
      const first = data.results?.[0]
      if (first?.previewUrl) {
        setTracks((prev) =>
          prev.map((t) =>
            t.id === track.id
              ? { ...t, streamUrl: first.previewUrl, coverUrl: first.artworkUrl100 ?? t.coverUrl }
              : t
          )
        )
        return first.previewUrl
      }
    } catch {
      return undefined
    }
    return undefined
  }

  const selectTrack = async (id: string) => {
    const track = tracks.find((t) => t.id === id)
    if (!track) return
    setCurrentId(id)
    setPositionSec(0)
    setDurationSec(track.durationSec)
    setPlaybackNotice(null)
    void loadLyricsForTrack(track)

    const url = await resolvePreviewIfNeeded(track)
    const audioEl = audioRef.current
    if (audioEl && url) {
      ensureWebAudioChain()
      if (audioCtxRef.current?.state === "suspended") {
        await audioCtxRef.current.resume()
      }
      audioEl.crossOrigin = "anonymous"
      audioEl.src = url
      audioEl.muted = muted
      try {
        await audioEl.play()
        setIsPlaying(true)
      } catch {
        setPlaybackNotice("Click Play to start browser audio playback")
        setIsPlaying(false)
      }
    } else {
      setPlaybackNotice("Add local audio files in Library or search online previews")
      setIsPlaying(false)
    }
  }

  const togglePlayPause = async () => {
    const audioEl = audioRef.current
    if (!audioEl) return
    if (!audioEl.src) {
      await selectTrack(currentId)
      return
    }
    ensureWebAudioChain()
    if (audioCtxRef.current?.state === "suspended") {
      await audioCtxRef.current.resume()
    }
    if (isPlaying) {
      audioEl.pause()
      setIsPlaying(false)
    } else {
      await audioEl.play().catch(() => {})
      setIsPlaying(true)
    }
  }

  const toggleLike = (id: string) => {
    setTracks((prev) =>
      prev.map((t) => (t.id === id ? { ...t, liked: !t.liked } : t))
    )
  }

  const stepTrack = (delta: number) => {
    const idx = tracks.findIndex((t) => t.id === currentId)
    if (idx < 0 || tracks.length === 0) return
    const nextIdx = shuffle
      ? (idx + 2) % tracks.length
      : (idx + delta + tracks.length) % tracks.length
    void selectTrack(tracks[nextIdx].id)
  }

  const handleLocalFiles = (files: FileList | null) => {
    if (!files || files.length === 0) return
    const added: TrackItem[] = Array.from(files).map((f, idx) => ({
      id: `local_${Date.now()}_${idx}`,
      title: f.name.replace(/\.[^.]+$/, ""),
      artist: "Local Audio File",
      album: "Device Storage",
      durationSec: 180,
      liked: false,
      genre: "Local",
      streamUrl: URL.createObjectURL(f),
    }))
    setTracks((prev) => [...added, ...prev])
    if (added[0]) {
      setTimeout(() => void selectTrack(added[0].id), 0)
    }
  }

  return (
    <div className="flex min-h-svh flex-col bg-background text-foreground md:flex-row">
      <audio
        ref={audioRef}
        onTimeUpdate={() => {
          if (audioRef.current) setPositionSec(audioRef.current.currentTime)
        }}
        onLoadedMetadata={() => {
          if (audioRef.current && Number.isFinite(audioRef.current.duration)) {
            setDurationSec(Math.round(audioRef.current.duration))
          }
        }}
        onEnded={() => {
          if (repeat && audioRef.current) {
            audioRef.current.currentTime = 0
            void audioRef.current.play()
          } else {
            stepTrack(1)
          }
        }}
      />
      <input
        ref={fileInputRef}
        type="file"
        accept="audio/*"
        multiple
        className="hidden"
        onChange={(e) => handleLocalFiles(e.target.files)}
      />

      {/* MD3 Navigation Rail / Drawer */}
      <aside className="hidden w-60 shrink-0 flex-col border-r border-border bg-sidebar p-4 md:flex">
        <div className="mb-6 flex items-center justify-between px-2">
          <div className="flex items-center gap-2.5">
            <FlaticonIcon name="music" alt="Softify" className="size-6" />
            <span className="text-xl font-semibold tracking-tight text-primary">
              Softify
            </span>
          </div>
          <Badge variant="secondary">MD3</Badge>
        </div>

        <nav className="flex flex-col gap-1.5" aria-label="Primary navigation">
          {NAV_ITEMS.map((item) => {
            const active = nav === item.key
            return (
              <Button
                key={item.key}
                variant={active ? "secondary" : "ghost"}
                className="h-11 justify-start gap-3 rounded-full px-4"
                onClick={() => setNav(item.key)}
              >
                <FlaticonIcon name={item.icon} alt={item.label} />
                <span>{item.label}</span>
              </Button>
            )
          })}
        </nav>

        <div className="mt-auto space-y-3 rounded-2xl bg-card p-3">
          <div className="flex items-center justify-between text-xs text-muted-foreground">
            <span>Rust Fleet Server</span>
            <Badge variant={fleetStatus === "online" ? "default" : "outline"}>
              {fleetStatus}
            </Badge>
          </div>
          <div className="flex items-center justify-between text-xs">
            <span>Dark Theme</span>
            <Switch checked={darkMode} onCheckedChange={setDarkMode} />
          </div>
        </div>
      </aside>

      {/* Main Content Pane */}
      <main className="flex-1 overflow-y-auto p-4 pb-32 md:p-6 md:pb-6">
        <div className="mx-auto max-w-5xl space-y-6">
          <header className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h1 className="text-2xl font-semibold tracking-tight">
                {NAV_ITEMS.find((n) => n.key === nav)?.label}
              </h1>
              <p className="text-sm text-muted-foreground">
                Material Design 3 • Web Audio DSP • Live LRCLIB &amp; Search
              </p>
            </div>
            <div className="flex items-center gap-2">
              <Button
                size="sm"
                variant="outline"
                className="rounded-full"
                onClick={() => fileInputRef.current?.click()}
              >
                Add Local Audio
              </Button>
              <UseAnimations
                animation={activity}
                size={24}
                strokeColor="var(--md-sys-color-primary)"
                autoplay={isPlaying}
                loop={isPlaying}
              />
              <Badge variant="secondary">
                {loudness} LUFS • {presetName}
              </Badge>
            </div>
          </header>

          {playbackNotice && (
            <div className="rounded-xl border border-border bg-card px-4 py-2 text-xs text-muted-foreground">
              {playbackNotice}
            </div>
          )}

          {nav === "home" && (
            <section className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
              {tracks.map((track) => {
                const active = track.id === currentId
                return (
                  <Card
                    key={track.id}
                    className={
                      active
                        ? "border-primary/40 bg-accent/40 transition-colors"
                        : "transition-colors"
                    }
                  >
                    <CardHeader className="pb-2">
                      <div className="flex items-start justify-between gap-2">
                        <div className="flex items-center gap-3">
                          <div className="flex size-11 items-center justify-center overflow-hidden rounded-xl bg-secondary">
                            {track.coverUrl ? (
                              <img
                                src={track.coverUrl}
                                alt={track.title}
                                className="size-full object-cover"
                              />
                            ) : (
                              <FlaticonIcon name="music" alt={track.title} />
                            )}
                          </div>
                          <div className="min-w-0">
                            <CardTitle className="truncate text-base">
                              {track.title}
                            </CardTitle>
                            <CardDescription className="truncate">
                              {track.artist}
                            </CardDescription>
                          </div>
                        </div>
                        <button
                          type="button"
                          onClick={() => toggleLike(track.id)}
                          aria-label={`Favorite ${track.title}`}
                          className="rounded-full p-1 text-primary hover:bg-secondary"
                        >
                          <UseAnimations
                            animation={heart}
                            size={22}
                            active={track.liked}
                            strokeColor="var(--md-sys-color-primary)"
                            fillColor="var(--md-sys-color-primary)"
                          />
                        </button>
                      </div>
                    </CardHeader>
                    <CardContent className="flex items-center justify-between pt-2">
                      <span className="text-xs text-muted-foreground">
                        {track.album} • {formatSeconds(track.durationSec)}
                      </span>
                      <Button
                        size="sm"
                        className="rounded-full"
                        onClick={() =>
                          active ? void togglePlayPause() : void selectTrack(track.id)
                        }
                      >
                        <FlaticonIcon
                          name={active && isPlaying ? "pause" : "play"}
                          alt={active && isPlaying ? "Pause" : "Play"}
                          className="mr-1.5 size-4"
                        />
                        {active && isPlaying ? "Pause" : "Play"}
                      </Button>
                    </CardContent>
                  </Card>
                )
              })}
            </section>
          )}

          {nav === "search" && (
            <section className="space-y-4">
              <div className="flex flex-wrap items-center gap-2">
                <div className="relative flex-1">
                  <Input
                    value={query}
                    onChange={(e) => setQuery(e.target.value)}
                    placeholder="Search tracks, artists, or albums..."
                    className="h-11 rounded-full pl-11"
                  />
                  <div className="pointer-events-none absolute top-3 left-3.5">
                    <FlaticonIcon name="search" alt="Search" />
                  </div>
                </div>
                <Button
                  size="sm"
                  variant={showVariants ? "default" : "outline"}
                  className="rounded-full"
                  onClick={() => setShowVariants((v) => !v)}
                >
                  {showVariants ? "All Versions" : "Originals Only"}
                </Button>
              </div>
              {searching && (
                <p className="text-xs text-muted-foreground">Searching online catalog...</p>
              )}
              <div className="divide-y divide-border rounded-2xl border bg-card">
                {filteredTracks.map((track) => (
                  <div
                    key={track.id}
                    className="flex items-center justify-between gap-3 px-4 py-3"
                  >
                    <div className="flex items-center gap-3">
                      <FlaticonIcon name="music" alt={track.title} />
                      <div>
                        <div className="font-medium">{track.title}</div>
                        <div className="text-xs text-muted-foreground">
                          {track.artist} • {track.album}
                        </div>
                      </div>
                    </div>
                    <Button
                      size="sm"
                      variant="secondary"
                      className="rounded-full"
                      onClick={() => void selectTrack(track.id)}
                    >
                      Play
                    </Button>
                  </div>
                ))}
              </div>
            </section>
          )}

          {nav === "library" && (
            <Tabs defaultValue="all" className="w-full">
              <div className="flex items-center justify-between">
                <TabsList>
                  <TabsTrigger value="all">All Tracks</TabsTrigger>
                  <TabsTrigger value="liked">Liked</TabsTrigger>
                </TabsList>
                <Button
                  size="sm"
                  variant="secondary"
                  className="rounded-full"
                  onClick={() => fileInputRef.current?.click()}
                >
                  Open Local Audio
                </Button>
              </div>
              {(["all", "liked"] as const).map((tab) => {
                const list =
                  tab === "liked" ? tracks.filter((t) => t.liked) : tracks
                return (
                  <TabsContent key={tab} value={tab} className="mt-4">
                    <div className="divide-y divide-border rounded-2xl border bg-card">
                      {list.map((t) => (
                        <div
                          key={t.id}
                          className="flex items-center justify-between px-4 py-3"
                        >
                          <div>
                            <div className="font-medium">{t.title}</div>
                            <div className="text-xs text-muted-foreground">
                              {t.artist}
                            </div>
                          </div>
                          <Button
                            size="sm"
                            variant="ghost"
                            onClick={() => void selectTrack(t.id)}
                          >
                            {formatSeconds(t.durationSec)}
                          </Button>
                        </div>
                      ))}
                    </div>
                  </TabsContent>
                )
              })}
            </Tabs>
          )}

          {nav === "settings" && (
            <div className="space-y-4">
              <Card>
                <CardHeader>
                  <div className="flex items-center justify-between">
                    <div>
                      <CardTitle>10-Band Parametric Equalizer</CardTitle>
                      <CardDescription>
                        Live Web Audio BiquadFilterNode Cascade &amp; Gain Limiter
                      </CardDescription>
                    </div>
                    <Switch checked={eqEnabled} onCheckedChange={setEqEnabled} />
                  </div>
                </CardHeader>
                <CardContent className="space-y-5">
                  <div className="flex flex-wrap gap-2">
                    {Object.keys(EQ_PRESETS).map((name) => (
                      <Button
                        key={name}
                        size="sm"
                        variant={presetName === name ? "default" : "secondary"}
                        className="rounded-full"
                        onClick={() => {
                          setPresetName(name)
                          setBandGains(EQ_PRESETS[name])
                        }}
                      >
                        {name}
                      </Button>
                    ))}
                  </div>

                  <div className="flex flex-wrap gap-2">
                    {(["Normal", "Loud", "Quiet", "Off"] as const).map((p) => (
                      <Button
                        key={p}
                        size="sm"
                        variant={loudness === p ? "default" : "outline"}
                        className="rounded-full"
                        onClick={() => setLoudness(p)}
                      >
                        LUFS: {p}
                      </Button>
                    ))}
                  </div>

                  <Separator />

                  <div className="space-y-3">
                    {EQ_BANDS.map((band, idx) => (
                      <div key={band} className="grid grid-cols-12 items-center gap-3">
                        <span className="col-span-2 text-xs font-medium text-muted-foreground">
                          {band}
                        </span>
                        <div className="col-span-8">
                          <Slider
                            min={-12}
                            max={12}
                            step={0.5}
                            disabled={!eqEnabled}
                            value={[bandGains[idx]]}
                            onValueChange={(vals) => {
                              const nextVal = Array.isArray(vals) ? vals[0] : vals
                              setPresetName("Custom")
                              setBandGains((prev) =>
                                prev.map((g, i) => (i === idx ? nextVal : g))
                              )
                            }}
                          />
                        </div>
                        <span className="col-span-2 text-right font-mono text-xs">
                          {bandGains[idx] > 0 ? `+${bandGains[idx]}` : bandGains[idx]} dB
                        </span>
                      </div>
                    ))}
                  </div>
                </CardContent>
              </Card>

              <Card>
                <CardHeader>
                  <div className="flex items-center gap-2">
                    <UseAnimations
                      animation={settingsAnim}
                      size={24}
                      strokeColor="var(--md-sys-color-primary)"
                    />
                    <CardTitle>Platform &amp; Theme Preferences</CardTitle>
                  </div>
                </CardHeader>
                <CardContent className="space-y-4">
                  <div className="flex items-center justify-between">
                    <div>
                      <div className="font-medium">Material 3 Dark Scheme</div>
                      <div className="text-xs text-muted-foreground">
                        Uses neutral charcoal &amp; indigo --md-sys-color-* tokens
                      </div>
                    </div>
                    <Switch checked={darkMode} onCheckedChange={setDarkMode} />
                  </div>
                  <Separator />
                  <div className="flex items-center justify-between text-sm">
                    <span>Backend Endpoint</span>
                    <code className="rounded bg-muted px-2 py-1 text-xs">
                      http://localhost:3000 ({fleetStatus})
                    </code>
                  </div>
                </CardContent>
              </Card>
            </div>
          )}
        </div>
      </main>

      {/* MD3 Side Now Playing + Synced Lyrics Pane */}
      <aside className="hidden w-80 shrink-0 flex-col gap-4 border-l border-border bg-sidebar p-4 lg:flex">
        <div
          role="button"
          tabIndex={0}
          onClick={() => setFullPlayerOpen(true)}
          onKeyDown={(e) => {
            if (e.key === "Enter" || e.key === " ") setFullPlayerOpen(true)
          }}
          className="flex cursor-pointer items-center gap-3 rounded-2xl bg-accent/60 p-4 transition-opacity hover:opacity-90"
        >
          <div className="flex size-12 items-center justify-center overflow-hidden rounded-xl bg-primary text-primary-foreground">
            {currentTrack.coverUrl ? (
              <img
                src={currentTrack.coverUrl}
                alt={currentTrack.title}
                className="size-full object-cover"
              />
            ) : (
              <FlaticonIcon name="music" alt={currentTrack.title} className="size-7 invert" />
            )}
          </div>
          <div className="min-w-0 flex-1">
            <div className="truncate font-semibold">{currentTrack.title}</div>
            <div className="truncate text-xs text-muted-foreground">
              {currentTrack.artist}
            </div>
          </div>
        </div>

        <div className="space-y-1.5">
          <Slider
            min={0}
            max={Math.max(1, durationSec)}
            value={[Math.min(positionSec, Math.max(1, durationSec))]}
            onValueChange={(vals) => {
              const nextPos = Array.isArray(vals) ? vals[0] : vals
              setPositionSec(nextPos)
              if (audioRef.current) audioRef.current.currentTime = nextPos
            }}
          />
          <div className="flex justify-between font-mono text-xs text-muted-foreground">
            <span>{formatSeconds(positionSec)}</span>
            <span>{formatSeconds(durationSec)}</span>
          </div>
        </div>

        <div className="flex items-center justify-between">
          <button
            type="button"
            onClick={() => setShuffle((s) => !s)}
            aria-label="Shuffle"
            className="rounded-full p-1.5 hover:bg-secondary"
          >
            <UseAnimations
              animation={shuffleAnim}
              size={20}
              active={shuffle}
              strokeColor={shuffle ? "var(--md-sys-color-primary)" : "currentColor"}
            />
          </button>
          <Button size="icon" variant="ghost" onClick={() => stepTrack(-1)}>
            <FlaticonIcon name="prev" alt="Previous" />
          </Button>
          <button
            type="button"
            onClick={() => void togglePlayPause()}
            aria-label={isPlaying ? "Pause" : "Play"}
            className="flex size-12 items-center justify-center rounded-full bg-primary text-primary-foreground shadow-sm"
          >
            <UseAnimations
              animation={playPause}
              size={26}
              active={isPlaying}
              strokeColor="var(--md-sys-color-on-primary)"
            />
          </button>
          <Button size="icon" variant="ghost" onClick={() => stepTrack(1)}>
            <FlaticonIcon name="next" alt="Next" />
          </Button>
          <button
            type="button"
            onClick={() => setRepeat((r) => !r)}
            aria-label="Repeat"
            className="rounded-full p-1.5 hover:bg-secondary"
          >
            <UseAnimations
              animation={repeatAnim}
              size={20}
              active={repeat}
              strokeColor={repeat ? "var(--md-sys-color-primary)" : "currentColor"}
            />
          </button>
        </div>

        <div className="flex items-center justify-between rounded-xl bg-card px-3 py-2">
          <div className="flex items-center gap-2 text-xs font-medium">
            <FlaticonIcon name="lyrics" alt="Lyrics" className="size-4" />
            <span>Synced Lyrics</span>
          </div>
          <button
            type="button"
            onClick={() => {
              const nextMuted = !muted
              setMuted(nextMuted)
              if (audioRef.current) audioRef.current.muted = nextMuted
            }}
            aria-label="Toggle Mute"
          >
            <UseAnimations
              animation={volumeAnim}
              size={20}
              active={muted}
              strokeColor="currentColor"
            />
          </button>
        </div>

        <div className="flex-1 space-y-2.5 overflow-y-auto rounded-2xl bg-card p-3 text-sm">
          {lyrics.map((line, i) => {
            const active = positionSec >= line.timeSec
            return (
              <p
                key={`${line.timeSec}_${i}`}
                className={
                  active
                    ? "font-medium text-primary transition-colors"
                    : "text-muted-foreground"
                }
              >
                {line.text}
              </p>
            )
          })}
        </div>
      </aside>

      {/* Compact Mobile Bottom Mini-Player + MD3 Nav Bar */}
      <div className="fixed inset-x-0 bottom-0 border-t border-border bg-sidebar/95 backdrop-blur md:hidden">
        <div className="flex items-center justify-between px-4 py-2">
          <button
            type="button"
            onClick={() => setFullPlayerOpen(true)}
            className="flex min-w-0 flex-1 items-center gap-2.5 text-left"
          >
            <FlaticonIcon name="music" alt={currentTrack.title} />
            <div className="min-w-0">
              <div className="truncate text-sm font-medium">{currentTrack.title}</div>
              <div className="truncate text-xs text-muted-foreground">
                {currentTrack.artist}
              </div>
            </div>
          </button>
          <div className="flex items-center gap-1">
            <button
              type="button"
              onClick={() => void togglePlayPause()}
              aria-label="Play or Pause"
              className="rounded-full bg-primary p-2 text-primary-foreground"
            >
              <UseAnimations
                animation={playPause}
                size={20}
                active={isPlaying}
                strokeColor="var(--md-sys-color-on-primary)"
              />
            </button>
            <Button size="icon" variant="ghost" onClick={() => stepTrack(1)}>
              <FlaticonIcon name="next" alt="Next" />
            </Button>
          </div>
        </div>
        <nav className="grid grid-cols-4 border-t border-border py-1">
          {NAV_ITEMS.map((item) => (
            <button
              key={item.key}
              type="button"
              onClick={() => setNav(item.key)}
              className={`flex flex-col items-center gap-0.5 py-1 text-[11px] ${
                nav === item.key ? "font-semibold text-primary" : "text-muted-foreground"
              }`}
            >
              <FlaticonIcon name={item.icon} alt={item.label} className="size-4" />
              <span>{item.label}</span>
            </button>
          ))}
        </nav>
      </div>

      {fullPlayerOpen && (
        <div className="fixed inset-0 z-50 flex flex-col bg-background/95 p-6 backdrop-blur-lg">
          <div className="mx-auto flex w-full max-w-4xl flex-1 flex-col justify-between gap-6">
            <div className="flex items-center justify-between">
              <Button variant="ghost" className="rounded-full" onClick={() => setFullPlayerOpen(false)}>
                Minimize
              </Button>
              <Badge variant="secondary">{loudness} LUFS • {presetName}</Badge>
            </div>
            <div className="grid flex-1 items-center gap-8 md:grid-cols-2">
              <div className="flex flex-col items-center gap-5">
                <div className="flex size-64 items-center justify-center overflow-hidden rounded-3xl bg-accent">
                  {currentTrack.coverUrl ? (
                    <img src={currentTrack.coverUrl} alt={currentTrack.title} className="size-full object-cover" />
                  ) : (
                    <FlaticonIcon name="music" alt={currentTrack.title} className="size-24" />
                  )}
                </div>
                <div className="text-center">
                  <h2 className="text-2xl font-semibold">{currentTrack.title}</h2>
                  <p className="text-sm text-muted-foreground">{currentTrack.artist} • {currentTrack.album}</p>
                </div>
                <div className="w-full space-y-2">
                  <Slider
                    min={0}
                    max={Math.max(1, durationSec)}
                    value={[Math.min(positionSec, Math.max(1, durationSec))]}
                    onValueChange={(vals) => {
                      const nextPos = Array.isArray(vals) ? vals[0] : vals
                      setPositionSec(nextPos)
                      if (audioRef.current) audioRef.current.currentTime = nextPos
                    }}
                  />
                  <div className="flex justify-between font-mono text-xs text-muted-foreground">
                    <span>{formatSeconds(positionSec)}</span>
                    <span>{formatSeconds(durationSec)}</span>
                  </div>
                </div>
                <div className="flex items-center gap-4">
                  <Button size="icon" variant="ghost" onClick={() => stepTrack(-1)}>
                    <FlaticonIcon name="prev" alt="Previous" />
                  </Button>
                  <button
                    type="button"
                    onClick={() => void togglePlayPause()}
                    className="flex size-14 items-center justify-center rounded-full bg-primary text-primary-foreground"
                  >
                    <UseAnimations animation={playPause} size={28} active={isPlaying} strokeColor="var(--md-sys-color-on-primary)" />
                  </button>
                  <Button size="icon" variant="ghost" onClick={() => stepTrack(1)}>
                    <FlaticonIcon name="next" alt="Next" />
                  </Button>
                </div>
              </div>
              <div className="h-96 space-y-2.5 overflow-y-auto rounded-2xl border bg-card p-5 text-sm">
                <div className="text-xs font-semibold tracking-wide text-muted-foreground uppercase">
                  Synced Lyrics
                </div>
                {lyrics.map((line, i) => (
                  <p
                    key={`fs_${line.timeSec}_${i}`}
                    className={positionSec >= line.timeSec ? "font-semibold text-primary" : "text-muted-foreground"}
                  >
                    {line.text}
                  </p>
                ))}
              </div>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

export default App
