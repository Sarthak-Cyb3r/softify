export interface TrackItem {
  id: string
  title: string
  artist: string
  album: string
  durationSec: number
  liked: boolean
  genre: string
  streamUrl?: string
  coverUrl?: string
}

export interface LyricLineItem {
  timeSec: number
  text: string
}

export const INITIAL_TRACKS: TrackItem[] = [
  {
    id: "itunes_demo_1",
    title: "Nightcall",
    artist: "Kavinsky",
    album: "OutRun",
    durationSec: 258,
    liked: true,
    genre: "Synthwave",
  },
  {
    id: "itunes_demo_2",
    title: "Midnight City",
    artist: "M83",
    album: "Hurry Up, We're Dreaming",
    durationSec: 243,
    liked: true,
    genre: "Synthwave",
  },
  {
    id: "itunes_demo_3",
    title: "Tum Hi Ho",
    artist: "Arijit Singh",
    album: "Aashiqui 2",
    durationSec: 262,
    liked: false,
    genre: "Vocals",
  },
  {
    id: "itunes_demo_4",
    title: "Blinding Lights",
    artist: "The Weeknd",
    album: "After Hours",
    durationSec: 200,
    liked: false,
    genre: "Vocals",
  },
  {
    id: "itunes_demo_5",
    title: "Starboy",
    artist: "The Weeknd",
    album: "Starboy",
    durationSec: 230,
    liked: false,
    genre: "Vocals",
  },
  {
    id: "itunes_demo_6",
    title: "Resonance",
    artist: "HOME",
    album: "Odyssey",
    durationSec: 212,
    liked: false,
    genre: "Synthwave",
  },
]

export const EQ_FREQUENCIES = [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000]

export const EQ_BANDS = [
  "31Hz",
  "62Hz",
  "125Hz",
  "250Hz",
  "500Hz",
  "1kHz",
  "2kHz",
  "4kHz",
  "8kHz",
  "16kHz",
]

export const EQ_PRESETS: Record<string, number[]> = {
  Flat: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
  "Bass Booster": [6, 5, 4, 2.5, 1, 0, 0, 0, 0, 0],
  "Vocal Booster": [-2, -1, 0, 1.5, 4, 4.5, 3.5, 2, 0.5, 0],
  Rock: [4.5, 3.5, 2.5, 0.5, -1, 0, 2, 3.5, 4.5, 5],
  Electronic: [5, 4.5, 3.5, 1, -0.5, 0.5, 2.5, 4, 4.5, 5],
}

export const DEFAULT_LYRICS: LyricLineItem[] = [
  { timeSec: 5, text: "Softify Web Audio DSP ready" },
  { timeSec: 12, text: "Load local audio files or search tracks online" },
  { timeSec: 20, text: "10-band Web Audio BiquadFilter EQ active" },
  { timeSec: 28, text: "Synced lyrics fetched live from LRCLIB" },
]

export function parseLrcLines(lrc: string): LyricLineItem[] {
  const out: LyricLineItem[] = []
  for (const raw of lrc.split(/\r?\n/)) {
    const match = /^\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?\]\s*(.*)$/.exec(raw.trim())
    if (!match) continue
    const mins = Number(match[1])
    const secs = Number(match[2])
    const frac = match[3] ? Number(`0.${match[3]}`) : 0
    const text = match[4].trim()
    if (text) {
      out.push({ timeSec: mins * 60 + secs + frac, text })
    }
  }
  return out.sort((a, b) => a.timeSec - b.timeSec)
}
