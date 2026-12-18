import React, { useEffect, useMemo, useState } from "react";
import {
  Check,
  ChevronLeft,
  RotateCcw,
  Search,
  Volume2,
} from "lucide-react";
import { api, type AudioFormatReport } from "../api";

export interface SoundLabViewProps {
  formatReport: AudioFormatReport | null;
  onShowToast: (msg: string) => void;
}

type QualityMode = "high" | "balanced" | "saver";
type LabView = "hub" | "equalizer" | "fx" | "quality" | "transition";
type EqTab = "graph" | "bands" | "autoeq";

interface SoundLabPrefs {
  qualityMode: QualityMode;
  gapless: boolean;
  crossfadeSec: number;
  eqEnabled: boolean;
  eqPreset: string;
  eqBands: number[];
  preampDb: number;
  wideningEnabled: boolean;
  widening3dPct: number;
  eightDEnabled: boolean;
  eightDSpeedHz: number;
  eightDDepthPct: number;
  reverbEnabled: boolean;
  reverbMixPct: number;
  reverbRoomPct: number;
  reverbDampPct: number;
  monoEnabled: boolean;
}

interface EqPreset {
  name: string;
  subtitle: string;
  bands: number[];
}

interface AutoEqProfile {
  model: string;
  source: string;
  bands: number[];
}

const STORAGE_KEY = "softify.soundlab.prefs.v1";

// 14 DSP bands matching crates/sfy-dsp/src/lib.rs EQ_BAND_FREQS_HZ
const DSP_FREQS_HZ = [
  32, 64, 125, 250, 500, 1000, 2000, 3000, 4000, 6000, 8000, 10000, 12000,
  16000,
];

// 10 ISO bands exposed in Graph & Bands views, mapped to DSP indices with vibrant node colors
const UI_TEN_BANDS: {
  label: string;
  shortLabel: string;
  dspIndex: number;
  hz: number;
  color: string;
}[] = [
  { label: "31Hz", shortLabel: "31", dspIndex: 0, hz: 32, color: "#F43F5E" },
  { label: "62Hz", shortLabel: "62", dspIndex: 1, hz: 64, color: "#FB923C" },
  { label: "125Hz", shortLabel: "125", dspIndex: 2, hz: 125, color: "#FACC15" },
  { label: "250Hz", shortLabel: "250", dspIndex: 3, hz: 250, color: "#4ADE80" },
  { label: "500Hz", shortLabel: "500", dspIndex: 4, hz: 500, color: "#2DD4BF" },
  { label: "1.0k", shortLabel: "1.0k", dspIndex: 5, hz: 1000, color: "#38BDF8" },
  { label: "2.0k", shortLabel: "2.0k", dspIndex: 6, hz: 2000, color: "#60A5FA" },
  { label: "4.0k", shortLabel: "4.0k", dspIndex: 8, hz: 4000, color: "#818CF8" },
  { label: "8.0k", shortLabel: "8.0k", dspIndex: 10, hz: 8000, color: "#C084FC" },
  { label: "16k", shortLabel: "16k", dspIndex: 13, hz: 16000, color: "#F472B6" },
];

const EQ_PRESETS: EqPreset[] = [
  {
    name: "Flat",
    subtitle: "Uncolored, neutral reference response.",
    bands: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
  },
  {
    name: "Acoustic",
    subtitle: "Natural string shimmer and warm woody body.",
    bands: [3.0, 2.5, 1.5, 0.5, 1.0, 1.0, 1.5, 2.0, 2.5, 2.0, 2.0, 1.5, 1.0, 0.5],
  },
  {
    name: "Bass Booster",
    subtitle: "Deep sub-bass punch with clean midrange.",
    bands: [6.0, 5.5, 4.0, 2.5, 1.0, 0.0, 0.0, 0.0, 0.0, 0.5, 0.5, 0.5, 0.0, 0.0],
  },
  {
    name: "Bass Reducer",
    subtitle: "Tightens heavy low-end for late-night clarity.",
    bands: [-5.5, -4.5, -3.5, -2.0, -0.5, 0.0, 0.0, 0.5, 0.5, 0.5, 0.0, 0.0, 0.0, 0.0],
  },
  {
    name: "Classical",
    subtitle: "Expansive concert hall air and string detail.",
    bands: [3.5, 3.0, 2.0, 1.0, -0.5, -0.5, 0.0, 1.0, 1.5, 2.0, 2.5, 2.5, 2.0, 1.5],
  },
  {
    name: "Dance",
    subtitle: "Tight kick impact and crisp synth highs.",
    bands: [4.5, 5.0, 3.0, 0.5, 0.0, 1.0, 2.0, 2.5, 2.5, 2.0, 2.0, 1.5, 1.0, 0.5],
  },
  {
    name: "Deep",
    subtitle: "Sub-bass weight with smoothed upper treble.",
    bands: [5.5, 5.0, 3.5, 2.0, 1.0, 0.0, -0.5, -0.5, 0.0, 0.5, 0.5, 0.0, -0.5, -1.0],
  },
  {
    name: "Electronic",
    subtitle: "Energetic sub-lows and sparkling high-hat transients.",
    bands: [4.5, 4.0, 2.0, 0.0, -1.0, 0.5, 1.5, 2.0, 2.5, 3.0, 3.5, 3.0, 2.5, 2.0],
  },
  {
    name: "Hip-Hop",
    subtitle: "808 sub extension with forward vocal snap.",
    bands: [5.5, 5.0, 3.0, 1.0, -0.5, 0.0, 1.0, 1.5, 2.0, 1.5, 1.5, 1.0, 0.5, 0.0],
  },
  {
    name: "Jazz",
    subtitle: "Warm upright bass and silky brass presence.",
    bands: [3.0, 2.5, 1.5, 1.0, -0.5, -0.5, 0.5, 1.5, 2.0, 2.0, 2.0, 1.5, 1.0, 0.5],
  },
  {
    name: "Loudness",
    subtitle: "Fletcher-Munson contour for rich low-volume playback.",
    bands: [4.5, 3.5, 1.5, 0.0, -1.0, -1.0, 0.0, 1.0, 2.0, 2.5, 3.0, 2.5, 1.5, 1.0],
  },
  {
    name: "Lounge",
    subtitle: "Laid-back warmth with gentle treble roll-off.",
    bands: [-1.5, -0.5, 0.5, 1.5, 2.0, 1.0, 0.0, -0.5, 0.0, 0.5, 0.5, 0.0, -1.0, -1.5],
  },
  {
    name: "Piano",
    subtitle: "Balanced hammers and natural harmonic overtones.",
    bands: [2.0, 1.5, 0.5, 1.0, 1.5, 1.0, 1.5, 2.0, 2.5, 2.0, 1.5, 1.0, 0.5, 0.0],
  },
  {
    name: "Pop",
    subtitle: "Polished low-end and radio-ready vocal sheen.",
    bands: [-1.0, 1.0, 2.5, 3.0, 2.0, 0.0, -0.5, 0.5, 1.5, 2.0, 2.0, 1.5, 1.0, 0.5],
  },
  {
    name: "R&B",
    subtitle: "Velvety sub-bass with intimate vocal midrange.",
    bands: [4.5, 4.0, 2.5, 0.5, -0.5, 0.5, 1.5, 2.0, 2.0, 1.5, 1.5, 1.0, 0.5, 0.0],
  },
  {
    name: "Rock",
    subtitle: "Driving guitars and punchy snare presence.",
    bands: [4.0, 3.0, 1.5, 0.0, -1.0, -0.5, 1.0, 2.0, 2.5, 3.0, 3.0, 2.5, 2.0, 1.5],
  },
  {
    name: "Vocal Booster",
    subtitle: "Lifts lead vocals and acoustic detail forward.",
    bands: [-2.0, -1.5, -1.0, 0.0, 1.5, 3.0, 3.5, 3.0, 2.5, 1.5, 1.0, 0.5, 0.0, 0.0],
  },
];

const AUTOEQ_PROFILES: AutoEqProfile[] = [
  {
    model: "Sennheiser HD 600",
    source: "oratory1990 · Harman Over-Ear",
    bands: [5.5, 4.5, 2.0, 0.0, -1.0, 0.0, 0.5, -1.5, -1.0, 0.5, 1.5, 1.0, 0.5, 0.0],
  },
  {
    model: "Sony WH-1000XM5",
    source: "oratory1990 · Harman Over-Ear",
    bands: [-2.5, -3.5, -4.0, -2.5, 1.0, 2.0, 2.5, 2.0, 1.5, 1.0, 0.5, 1.0, 1.5, 1.0],
  },
  {
    model: "Apple AirPods Pro 2",
    source: "crinacle · 711",
    bands: [1.5, 1.0, -1.0, -1.5, 0.0, 0.5, 1.5, 2.0, 1.5, 0.5, 0.0, 0.5, 1.0, 0.5],
  },
  {
    model: "Beyerdynamic DT 770 Pro",
    source: "oratory1990 · 250 Ohm",
    bands: [2.5, 2.0, 0.5, -1.5, 1.5, 1.0, 0.5, -1.0, -2.5, -4.0, -4.5, -2.5, -1.0, 0.0],
  },
  {
    model: "Audio-Technica ATH-M50x",
    source: "oratory1990 · Harman Over-Ear",
    bands: [1.0, -1.5, -2.5, -1.0, 1.5, 1.0, 0.5, -0.5, -1.5, -2.0, -1.5, 0.0, 0.5, 0.0],
  },
  {
    model: "Moondrop Chu II",
    source: "crinacle · 711",
    bands: [1.5, 1.0, 0.0, -0.5, 0.5, 0.5, 0.0, -1.0, -0.5, 0.5, 1.0, 0.5, 0.0, -0.5],
  },
  {
    model: "Samsung Galaxy Buds2 Pro",
    source: "crinacle · 711",
    bands: [-1.0, -1.5, -2.0, -0.5, 0.5, 0.5, 0.0, -1.5, -2.5, -1.5, 0.0, 1.0, 1.5, 1.0],
  },
  {
    model: "Sennheiser IE 200",
    source: "oratory1990 · Harman IEM",
    bands: [3.0, 2.5, 1.0, -0.5, 0.0, 0.5, 1.0, 0.5, -1.0, -2.0, -1.0, 0.5, 1.0, 0.5],
  },
];

const REVERB_PRESETS: {
  name: string;
  mix: number;
  room: number;
  damp: number;
}[] = [
  { name: "Room", mix: 18, room: 32, damp: 45 },
  { name: "Studio", mix: 14, room: 24, damp: 60 },
  { name: "Bathroom", mix: 28, room: 22, damp: 18 },
  { name: "Plate", mix: 24, room: 48, damp: 32 },
  { name: "Hall", mix: 30, room: 68, damp: 38 },
  { name: "Cathedral", mix: 42, room: 88, damp: 28 },
  { name: "Stadium", mix: 36, room: 95, damp: 42 },
  { name: "Dreamy", mix: 50, room: 82, damp: 20 },
];

const EIGHT_D_PRESETS: {
  name: string;
  speedHz: number;
  depthPct: number;
}[] = [
  { name: "Chill", speedHz: 0.1, depthPct: 75 },
  { name: "Balanced", speedHz: 0.18, depthPct: 88 },
  { name: "Extreme", speedHz: 0.3, depthPct: 100 },
];

const SPATIAL_PRESETS: { name: string; pct: number }[] = [
  { name: "Light", pct: 35 },
  { name: "Natural", pct: 65 },
  { name: "Strong", pct: 95 },
];

const QUALITY_CARDS: {
  id: QualityMode;
  title: string;
  spec: string;
  description: string;
}[] = [
  {
    id: "high",
    title: "High",
    spec: "320 kbps",
    description: "The best the streamer has; less compression, more fidelity.",
  },
  {
    id: "balanced",
    title: "Standard",
    spec: "192 kbps",
    description: "Around 192 kbps, crisp everyday balance and lighter data.",
  },
  {
    id: "saver",
    title: "Data Saver",
    spec: "96 kbps",
    description: "The smallest streams, for metered or slow connections.",
  },
];

const DEFAULT_PREFS: SoundLabPrefs = {
  qualityMode: "high",
  gapless: true,
  crossfadeSec: 6,
  eqEnabled: false,
  eqPreset: "Flat",
  eqBands: [...EQ_PRESETS[0].bands],
  preampDb: 0,
  wideningEnabled: false,
  widening3dPct: 60,
  eightDEnabled: false,
  eightDSpeedHz: 0.18,
  eightDDepthPct: 85,
  reverbEnabled: false,
  reverbMixPct: 22,
  reverbRoomPct: 45,
  reverbDampPct: 40,
  monoEnabled: false,
};

function loadSoundLabPrefs(): SoundLabPrefs {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return { ...DEFAULT_PREFS };
    const parsed = JSON.parse(raw) as Partial<SoundLabPrefs>;
    const validBands =
      Array.isArray(parsed.eqBands) && parsed.eqBands.length === 14
        ? parsed.eqBands.map((v) =>
            typeof v === "number" ? Math.max(-12, Math.min(12, v)) : 0,
          )
        : [...DEFAULT_PREFS.eqBands];

    return {
      qualityMode:
        parsed.qualityMode === "high" ||
        parsed.qualityMode === "balanced" ||
        parsed.qualityMode === "saver"
          ? parsed.qualityMode
          : DEFAULT_PREFS.qualityMode,
      gapless:
        typeof parsed.gapless === "boolean"
          ? parsed.gapless
          : DEFAULT_PREFS.gapless,
      crossfadeSec:
        typeof parsed.crossfadeSec === "number"
          ? Math.max(0, Math.min(12, parsed.crossfadeSec))
          : DEFAULT_PREFS.crossfadeSec,
      eqEnabled:
        typeof parsed.eqEnabled === "boolean"
          ? parsed.eqEnabled
          : DEFAULT_PREFS.eqEnabled,
      eqPreset:
        typeof parsed.eqPreset === "string"
          ? parsed.eqPreset
          : DEFAULT_PREFS.eqPreset,
      eqBands: validBands,
      preampDb:
        typeof parsed.preampDb === "number"
          ? parsed.preampDb
          : DEFAULT_PREFS.preampDb,
      wideningEnabled:
        typeof parsed.wideningEnabled === "boolean"
          ? parsed.wideningEnabled
          : DEFAULT_PREFS.wideningEnabled,
      widening3dPct:
        typeof parsed.widening3dPct === "number"
          ? parsed.widening3dPct
          : DEFAULT_PREFS.widening3dPct,
      eightDEnabled:
        typeof parsed.eightDEnabled === "boolean"
          ? parsed.eightDEnabled
          : DEFAULT_PREFS.eightDEnabled,
      eightDSpeedHz:
        typeof parsed.eightDSpeedHz === "number"
          ? parsed.eightDSpeedHz
          : DEFAULT_PREFS.eightDSpeedHz,
      eightDDepthPct:
        typeof parsed.eightDDepthPct === "number"
          ? parsed.eightDDepthPct
          : DEFAULT_PREFS.eightDDepthPct,
      reverbEnabled:
        typeof parsed.reverbEnabled === "boolean"
          ? parsed.reverbEnabled
          : DEFAULT_PREFS.reverbEnabled,
      reverbMixPct:
        typeof parsed.reverbMixPct === "number"
          ? parsed.reverbMixPct
          : DEFAULT_PREFS.reverbMixPct,
      reverbRoomPct:
        typeof parsed.reverbRoomPct === "number"
          ? parsed.reverbRoomPct
          : DEFAULT_PREFS.reverbRoomPct,
      reverbDampPct:
        typeof parsed.reverbDampPct === "number"
          ? parsed.reverbDampPct
          : DEFAULT_PREFS.reverbDampPct,
      monoEnabled:
        typeof parsed.monoEnabled === "boolean"
          ? parsed.monoEnabled
          : DEFAULT_PREFS.monoEnabled,
    };
  } catch {
    return { ...DEFAULT_PREFS };
  }
}

function formatSampleRate(hz: number): string {
  const khz = hz / 1000;
  return Number.isInteger(khz) ? `${khz} kHz` : `${khz.toFixed(1)} kHz`;
}

export function syncStoredSoundLabToEngine(): void {
  const p = loadSoundLabPrefs();
  api.setQualityMode(p.qualityMode).catch(() => {});
  api.setMixConfig(p.gapless, p.crossfadeSec * 1000).catch(() => {});
  api.setEqEnabled(p.eqEnabled).catch(() => {});
  api.setEqBands(p.eqBands, p.preampDb).catch(() => {});
  api
    .setSpatialConfig({
      wideningEnabled: p.wideningEnabled,
      widening3dPct: p.widening3dPct,
      eightDEnabled: p.eightDEnabled,
      eightDSpeedHz: p.eightDSpeedHz,
      eightDDepthPct: p.eightDDepthPct,
      reverbEnabled: p.reverbEnabled,
      reverbMixPct: p.reverbMixPct,
      reverbRoomPct: p.reverbRoomPct,
      reverbDampPct: p.reverbDampPct,
      monoEnabled: p.monoEnabled,
    })
    .catch((err) => {
      console.error("syncStoredSoundLabToEngine setSpatialConfig failed:", err);
    });
}

function buildSmoothCurvePath(points: { x: number; y: number }[]): string {
  if (points.length === 0) return "";
  if (points.length === 1) return `M ${points[0].x} ${points[0].y}`;
  let d = `M ${points[0].x.toFixed(1)} ${points[0].y.toFixed(1)}`;
  for (let i = 0; i < points.length - 1; i++) {
    const p0 = points[i];
    const p1 = points[i + 1];
    const mx = ((p0.x + p1.x) / 2).toFixed(1);
    d += ` C ${mx} ${p0.y.toFixed(1)}, ${mx} ${p1.y.toFixed(1)}, ${p1.x.toFixed(1)} ${p1.y.toFixed(1)}`;
  }
  return d;
}

function TogglePill({
  checked,
  onChange,
  label,
}: {
  checked: boolean;
  onChange: () => void;
  label: string;
}) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      onClick={onChange}
      className={`w-12 h-7 rounded-full p-1 transition-colors shrink-0 ${
        checked ? "bg-white" : "bg-[#2C2C30]"
      }`}
    >
      <span
        className={`block w-5 h-5 rounded-full transition-transform ${
          checked ? "translate-x-5 bg-[#09090B]" : "translate-x-0 bg-[#9CA3AF]"
        }`}
      />
    </button>
  );
}

function BackToHubButton({ onBack }: { onBack: () => void }) {
  return (
    <button
      type="button"
      onClick={onBack}
      className="inline-flex items-center gap-1.5 rounded-full bg-[#18181A] border border-white/[0.08] pl-1.5 pr-3.5 py-1 text-xs font-medium text-[#E4E4E7] hover:bg-[#222225] transition-colors"
    >
      <span className="flex h-6 w-6 items-center justify-center rounded-full bg-[#222225] text-white">
        <ChevronLeft className="w-3.5 h-3.5" />
      </span>
      <span>Audio Lab</span>
    </button>
  );
}

export function SoundLabView({ formatReport, onShowToast }: SoundLabViewProps) {
  const [prefs, setPrefs] = useState<SoundLabPrefs>(() => loadSoundLabPrefs());
  const [activeView, setActiveView] = useState<LabView>("hub");
  const [eqTab, setEqTab] = useState<EqTab>("graph");
  const [selectedTenBandIdx, setSelectedTenBandIdx] = useState<number>(0);
  const [autoEqQuery, setAutoEqQuery] = useState<string>("");

  const persist = (next: SoundLabPrefs) => {
    setPrefs(next);
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
    } catch {
      // ignore storage failure
    }
  };

  useEffect(() => {
    api.setQualityMode(prefs.qualityMode).catch(() => {});
    api.setMixConfig(prefs.gapless, prefs.crossfadeSec * 1000).catch(() => {});
    api.setEqEnabled(prefs.eqEnabled).catch(() => {});
    api.setEqBands(prefs.eqBands, prefs.preampDb).catch(() => {});
    api
      .setSpatialConfig({
        wideningEnabled: prefs.wideningEnabled,
        widening3dPct: prefs.widening3dPct,
        eightDEnabled: prefs.eightDEnabled,
        eightDSpeedHz: prefs.eightDSpeedHz,
        eightDDepthPct: prefs.eightDDepthPct,
        reverbEnabled: prefs.reverbEnabled,
        reverbMixPct: prefs.reverbMixPct,
        reverbRoomPct: prefs.reverbRoomPct,
        reverbDampPct: prefs.reverbDampPct,
        monoEnabled: prefs.monoEnabled,
      })
      .catch((err) => {
        console.error("Initial setSpatialConfig failed:", err);
      });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const updateQuality = (mode: QualityMode) => {
    const next = { ...prefs, qualityMode: mode };
    persist(next);
    api
      .setQualityMode(mode)
      .then(() => {
        const label =
          QUALITY_CARDS.find((c) => c.id === mode)?.title ?? "Quality";
        onShowToast(`Streaming quality set to ${label}`);
      })
      .catch((err) => onShowToast(`Could not update quality: ${String(err)}`));
  };

  const updateMix = (gapless: boolean, crossfadeSec: number) => {
    const next = { ...prefs, gapless, crossfadeSec };
    persist(next);
    api
      .setMixConfig(gapless, Math.round(crossfadeSec * 1000))
      .catch((err) => onShowToast(`Could not update transition: ${String(err)}`));
  };

  const toggleEq = (enabled: boolean) => {
    const next = { ...prefs, eqEnabled: enabled };
    persist(next);
    api.setEqEnabled(enabled).catch((err) => {
      onShowToast(`Could not toggle EQ: ${String(err)}`);
    });
  };

  const applyPreset = (preset: { name: string; bands: number[] }) => {
    const next: SoundLabPrefs = {
      ...prefs,
      eqEnabled: true,
      eqPreset: preset.name,
      eqBands: [...preset.bands],
    };
    persist(next);
    api.setEqEnabled(true).catch(() => {});
    api.setEqBands(next.eqBands, next.preampDb).catch(() => {});
    onShowToast(`Applied ${preset.name} EQ`);
  };

  // Update a 10-band ISO slider/node and smoothly interpolate intermediate DSP bands (3k, 6k, 10k, 12k)
  const updateTenBand = (dspIdx: number, gainDb: number) => {
    const clamped = Math.max(-12, Math.min(12, gainDb));
    const b = [...prefs.eqBands];
    b[dspIdx] = clamped;
    b[7] = Number(((b[6] + b[8]) / 2).toFixed(1)); // 3k between 2k & 4k
    b[9] = Number(((b[8] + b[10]) / 2).toFixed(1)); // 6k between 4k & 8k
    b[11] = Number(((b[10] * 2 + b[13]) / 3).toFixed(1)); // 10k
    b[12] = Number(((b[10] + b[13] * 2) / 3).toFixed(1)); // 12k

    const next: SoundLabPrefs = {
      ...prefs,
      eqEnabled: true,
      eqPreset: "Custom",
      eqBands: b,
    };
    persist(next);
    api.setEqEnabled(true).catch(() => {});
    api.setEqBands(b, next.preampDb).catch(() => {});
  };

  const updatePreamp = (preampDb: number) => {
    const next = { ...prefs, preampDb };
    persist(next);
    api.setEqBands(next.eqBands, preampDb).catch(() => {});
  };

  const updateSpatial = (patch: Partial<SoundLabPrefs>) => {
    const next = { ...prefs, ...patch };
    persist(next);
    api
      .setSpatialConfig({
        wideningEnabled: next.wideningEnabled,
        widening3dPct: next.widening3dPct,
        eightDEnabled: next.eightDEnabled,
        eightDSpeedHz: next.eightDSpeedHz,
        eightDDepthPct: next.eightDDepthPct,
        reverbEnabled: next.reverbEnabled,
        reverbMixPct: next.reverbMixPct,
        reverbRoomPct: next.reverbRoomPct,
        reverbDampPct: next.reverbDampPct,
        monoEnabled: next.monoEnabled,
      })
      .catch((err) => {
        console.error("setSpatialConfig failed:", err);
        onShowToast(`Audio FX error: ${String(err)}`);
      });
  };

  const activeOutputLabel = formatReport
    ? `${
        formatReport.source_bitrate_kbps
          ? `${formatReport.source_bitrate_kbps} kbps · `
          : "Standard · "
      }${formatSampleRate(formatReport.output_sample_rate_hz)}`
    : null;

  const activeFxNames = [
    prefs.wideningEnabled ? "3D SPATIAL" : null,
    prefs.reverbEnabled ? "REVERB" : null,
    prefs.eightDEnabled ? "8D AUDIO" : null,
    prefs.monoEnabled ? "MONO" : null,
  ].filter(Boolean) as string[];

  const fxStatusText =
    activeFxNames.length === 0
      ? "BYPASSED"
      : activeFxNames.length <= 2
        ? activeFxNames.join(", ")
        : `${activeFxNames.slice(0, 2).join(", ")} AND ${activeFxNames.length - 2} MORE`;

  const transitionMode: "off" | "crossmix" | "gapless" =
    prefs.crossfadeSec > 0 ? "crossmix" : prefs.gapless ? "gapless" : "off";

  const transitionStatusText =
    transitionMode === "crossmix"
      ? "CROSSMIX"
      : transitionMode === "gapless"
        ? "GAPLESS"
        : "OFF";

  const qualityCard =
    QUALITY_CARDS.find((q) => q.id === prefs.qualityMode) ?? QUALITY_CARDS[0];

  // SVG Frequency Response Geometry (viewBox 0 0 600 186) for Graph tab (10 colorful nodes)
  const curveGeometry = useMemo(() => {
    const padL = 32;
    const padR = 16;
    const padT = 16;
    const padB = 26;
    const w = 600 - padL - padR;
    const h = 186 - padT - padB;
    const minLog = Math.log10(20);
    const maxLog = Math.log10(20000);

    const pts = UI_TEN_BANDS.map((band, i) => {
      const t = (Math.log10(band.hz) - minLog) / (maxLog - minLog);
      const x = padL + t * w;
      const db = prefs.eqBands[band.dspIndex] ?? 0;
      const y = padT + ((12 - db) / 24) * h;
      return {
        x,
        y,
        hz: band.hz,
        db,
        idx: i,
        dspIndex: band.dspIndex,
        color: band.color,
        label: band.label,
      };
    });

    const linePath = buildSmoothCurvePath(pts);
    const areaPath = `${linePath} L ${pts[pts.length - 1].x.toFixed(1)} ${(padT + h / 2).toFixed(1)} L ${pts[0].x.toFixed(1)} ${(padT + h / 2).toFixed(1)} Z`;
    return { pts, linePath, areaPath, padL, padR, padT, w, h };
  }, [prefs.eqBands]);

  // AutoEQ 14-band response geometry
  const autoEqGeometry = useMemo(() => {
    const padL = 32;
    const padR = 16;
    const padT = 16;
    const padB = 26;
    const w = 600 - padL - padR;
    const h = 176 - padT - padB;
    const minLog = Math.log10(20);
    const maxLog = Math.log10(20000);

    const pts = DSP_FREQS_HZ.map((hz, i) => {
      const t = (Math.log10(hz) - minLog) / (maxLog - minLog);
      const x = padL + t * w;
      const db = prefs.eqBands[i] ?? 0;
      const y = padT + ((15 - db) / 30) * h;
      return { x, y };
    });

    return {
      linePath: buildSmoothCurvePath(pts),
      padL,
      padR,
      padT,
      w,
      h,
    };
  }, [prefs.eqBands]);

  const filteredAutoEq = useMemo(() => {
    const q = autoEqQuery.trim().toLowerCase();
    if (!q) return AUTOEQ_PROFILES;
    return AUTOEQ_PROFILES.filter(
      (p) =>
        p.model.toLowerCase().includes(q) ||
        p.source.toLowerCase().includes(q),
    );
  }, [autoEqQuery]);

  const selectedBand = UI_TEN_BANDS[selectedTenBandIdx] ?? UI_TEN_BANDS[0];
  const selectedBandDb = prefs.eqBands[selectedBand.dspIndex] ?? 0;

  return (
    <div className="sf-view-enter min-h-full bg-[#000000] text-white px-2 sm:px-4 pb-20">
      <div className="mx-auto max-w-3xl space-y-5 pt-2">
        {/* ======================== HUB VIEW ======================== */}
        {activeView === "hub" && (
          <>
            <div className="flex items-end justify-between gap-4 pt-1">
              <h1 className="text-4xl font-extrabold tracking-tight text-white leading-none">
                Audio
                <br />
                Lab
              </h1>

              {activeOutputLabel && (
                <div className="inline-flex items-center gap-2 px-3 py-1.5 rounded-full bg-[#18181A] border border-white/[0.06] text-xs text-[#A1A1AA] max-w-[60%]">
                  <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 shrink-0" />
                  <span className="font-mono-tech text-[11px] text-white shrink-0">
                    {activeOutputLabel}
                  </span>
                  {formatReport?.output_device && (
                    <span className="text-[#71717A] truncate">
                      · {formatReport.output_device}
                    </span>
                  )}
                </div>
              )}
            </div>

            {/* 4 Stacked Full-Width Horizontal Cards */}
            <div className="space-y-3">
              {/* 1. Equalizer */}
              <button
                type="button"
                onClick={() => setActiveView("equalizer")}
                className="group relative w-full overflow-hidden text-left rounded-[22px] bg-[#18181A] border border-white/[0.06] hover:border-white/[0.14] px-5 py-6 transition-all"
              >
                <div className="relative z-10 space-y-2.5">
                  <div className="flex items-center gap-2">
                    <span
                      className={`w-1.5 h-1.5 rounded-full ${
                        prefs.eqEnabled ? "bg-emerald-400" : "bg-[#52525B]"
                      }`}
                    />
                    <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA]">
                      {prefs.eqEnabled ? prefs.eqPreset.toUpperCase() : "FLAT"}
                    </span>
                  </div>
                  <p className="text-xl font-bold tracking-tight text-white">
                    Equalizer
                  </p>
                </div>

                {/* Tilted Sliders Watermark */}
                <svg
                  aria-hidden="true"
                  viewBox="0 0 110 110"
                  className="pointer-events-none absolute -right-2 -bottom-4 h-28 w-28 text-white/[0.14] group-hover:text-white/[0.2] transition-colors"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.4"
                >
                  <rect
                    x="18"
                    y="18"
                    width="74"
                    height="74"
                    rx="16"
                    transform="rotate(-14 55 55)"
                  />
                  <line x1="39" y1="30" x2="39" y2="82" transform="rotate(-14 55 55)" />
                  <line x1="55" y1="30" x2="55" y2="82" transform="rotate(-14 55 55)" />
                  <line x1="71" y1="30" x2="71" y2="82" transform="rotate(-14 55 55)" />
                  <circle cx="39" cy="60" r="5" fill="#18181A" transform="rotate(-14 55 55)" />
                  <circle cx="55" cy="43" r="5" fill="#18181A" transform="rotate(-14 55 55)" />
                  <circle cx="71" cy="64" r="5" fill="#18181A" transform="rotate(-14 55 55)" />
                </svg>
              </button>

              {/* 2. Audio Effect */}
              <button
                type="button"
                onClick={() => setActiveView("fx")}
                className="group relative w-full overflow-hidden text-left rounded-[22px] bg-[#18181A] border border-white/[0.06] hover:border-white/[0.14] px-5 py-6 transition-all"
              >
                <div className="relative z-10 space-y-2.5 max-w-[72%]">
                  <div className="flex items-center gap-2">
                    <span
                      className={`w-1.5 h-1.5 rounded-full ${
                        activeFxNames.length > 0 ? "bg-emerald-400" : "bg-[#52525B]"
                      }`}
                    />
                    <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA] truncate">
                      {fxStatusText}
                    </span>
                  </div>
                  <p className="text-xl font-bold tracking-tight text-white">
                    Audio Effect
                  </p>
                </div>

                {/* Large FX Outline Typography */}
                <svg
                  aria-hidden="true"
                  viewBox="0 0 140 84"
                  className="pointer-events-none absolute -right-1 bottom-0 h-24 w-36 text-white/[0.14] group-hover:text-white/[0.2] transition-colors"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.2"
                  strokeLinejoin="round"
                >
                  <path d="M18 76 L26 14 L74 14 L72 24 L37 24 L35 39 L64 39 L62 49 L33 49 L29 76 Z" />
                  <path d="M76 14 L92 14 L104 35 L122 14 L136 14 L111 44 L128 76 L113 76 L101 53 L83 76 L69 76 L94 44 Z" />
                </svg>
              </button>

              {/* 3. Audio Quality */}
              <button
                type="button"
                onClick={() => setActiveView("quality")}
                className="group relative w-full overflow-hidden text-left rounded-[22px] bg-[#18181A] border border-white/[0.06] hover:border-white/[0.14] px-5 py-6 transition-all"
              >
                <div className="relative z-10 space-y-2.5">
                  <div className="flex items-center gap-2">
                    <span className="w-1.5 h-1.5 rounded-full bg-emerald-400" />
                    <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA]">
                      {`${qualityCard.title.toUpperCase()} · ${qualityCard.spec.toUpperCase()}`}
                    </span>
                  </div>
                  <p className="text-xl font-bold tracking-tight text-white">
                    Audio Quality
                  </p>
                </div>

                {/* Waveform Bars Watermark */}
                <svg
                  aria-hidden="true"
                  viewBox="0 0 130 64"
                  className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 h-16 w-32 text-white/[0.18] group-hover:text-white/[0.25] transition-colors"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.4"
                  strokeLinecap="round"
                >
                  {[
                    10, 18, 28, 16, 12, 34, 48, 26, 14, 38, 52, 30, 18, 42, 24,
                    14, 30, 16,
                  ].map((h, i) => (
                    <line
                      key={i}
                      x1={8 + i * 6.5}
                      y1={32 - h / 2}
                      x2={8 + i * 6.5}
                      y2={32 + h / 2}
                    />
                  ))}
                </svg>
              </button>

              {/* 4. Transition */}
              <button
                type="button"
                onClick={() => setActiveView("transition")}
                className="group relative w-full overflow-hidden text-left rounded-[22px] bg-[#18181A] border border-white/[0.06] hover:border-white/[0.14] px-5 py-6 transition-all"
              >
                <div className="relative z-10 space-y-2.5">
                  <div className="flex items-center gap-2">
                    <span
                      className={`w-1.5 h-1.5 rounded-full ${
                        transitionMode !== "off"
                          ? "bg-emerald-400"
                          : "bg-[#52525B]"
                      }`}
                    />
                    <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA]">
                      {transitionStatusText}
                    </span>
                  </div>
                  <p className="text-xl font-bold tracking-tight text-white">
                    Transition
                  </p>
                </div>

                {/* CrossMix X Arcs Watermark */}
                <svg
                  aria-hidden="true"
                  viewBox="0 0 84 84"
                  className="pointer-events-none absolute right-4 top-1/2 -translate-y-1/2 h-20 w-20 text-white/[0.16] group-hover:text-white/[0.24] transition-colors"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.8"
                  strokeLinecap="round"
                >
                  <path d="M12 18 C34 18, 50 66, 72 66" />
                  <path d="M12 66 C34 66, 50 18, 72 18" />
                </svg>
              </button>
            </div>
          </>
        )}

        {/* ======================== SUB-PAGE 1: EQUALIZER ======================== */}
        {activeView === "equalizer" && (
          <div className="space-y-4">
            <BackToHubButton onBack={() => setActiveView("hub")} />

            <h1 className="text-3xl sm:text-4xl font-extrabold tracking-tight text-white leading-none">
              Equalizer
            </h1>

            {/* Top Enable Card */}
            <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] px-4 py-3.5 flex items-center justify-between gap-3">
              <div className="flex items-center gap-3 min-w-0">
                <span
                  className={`w-2.5 h-2.5 rounded-full shrink-0 ${
                    prefs.eqEnabled ? "bg-white" : "bg-[#52525B]"
                  }`}
                />
                <div className="min-w-0">
                  <p className="text-sm font-semibold text-white">Equalizer</p>
                  <p className="text-xs text-[#A1A1AA] truncate">
                    {prefs.eqEnabled ? "On" : "Off"} · {prefs.eqPreset}
                  </p>
                </div>
              </div>
              <TogglePill
                checked={prefs.eqEnabled}
                onChange={() => toggleEq(!prefs.eqEnabled)}
                label="Toggle Equalizer"
              />
            </div>

            {/* Segmented Control: Graph | Bands | AutoEQ */}
            <div className="grid grid-cols-3 gap-1 rounded-full bg-[#111113] border border-white/[0.06] p-1">
              {(
                [
                  { id: "graph", label: "Graph" },
                  { id: "bands", label: "Bands" },
                  { id: "autoeq", label: "AutoEQ" },
                ] as const
              ).map((tab) => (
                <button
                  key={tab.id}
                  type="button"
                  onClick={() => setEqTab(tab.id)}
                  className={`py-2 rounded-full text-xs font-semibold transition-colors ${
                    eqTab === tab.id
                      ? "bg-white text-black"
                      : "text-[#A1A1AA] hover:text-white"
                  }`}
                >
                  {tab.label}
                </button>
              ))}
            </div>

            {/* PRESETS Header + Horizontal Scrollable Pills */}
            {eqTab !== "autoeq" && (
              <div className="space-y-2.5">
                <div className="flex items-center justify-between px-1">
                  <span className="font-mono-tech text-[10px] uppercase tracking-[0.16em] text-[#71717A]">
                    PRESETS
                  </span>
                  <button
                    type="button"
                    onClick={() => applyPreset(EQ_PRESETS[0])}
                    className="inline-flex items-center gap-1.5 text-xs font-medium text-[#A1A1AA] hover:text-white transition-colors"
                  >
                    <RotateCcw className="w-3.5 h-3.5" />
                    Reset
                  </button>
                </div>

                <div className="flex gap-2 overflow-x-auto pb-1 scrollbar-none">
                  {EQ_PRESETS.map((preset) => {
                    const active =
                      prefs.eqEnabled && prefs.eqPreset === preset.name;
                    return (
                      <button
                        key={preset.name}
                        type="button"
                        onClick={() => applyPreset(preset)}
                        className={`shrink-0 px-3.5 py-1.5 rounded-full text-xs font-medium border transition-colors ${
                          active
                            ? "bg-white text-black border-white font-semibold"
                            : "bg-[#18181A] text-[#A1A1AA] border-white/[0.06] hover:text-white"
                        }`}
                      >
                        {preset.name}
                      </button>
                    );
                  })}
                </div>
              </div>
            )}

            {/* TAB 1: GRAPH EDITOR */}
            {eqTab === "graph" && (
              <div className="space-y-3.5">
                <p className="font-mono-tech text-[10px] uppercase tracking-[0.16em] text-[#71717A] px-1">
                  GRAPH EDITOR
                </p>

                <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] p-4 space-y-2">
                  <div className="flex items-center justify-between px-1">
                    <span className="font-mono-tech text-[10px] uppercase tracking-[0.16em] text-[#71717A]">
                      FREQUENCY RESPONSE
                    </span>
                    <span
                      className="font-mono-tech text-xs font-semibold"
                      style={{ color: selectedBand.color }}
                    >
                      {selectedBand.label} {selectedBandDb > 0 ? "+" : ""}
                      {selectedBandDb.toFixed(1)} dB
                    </span>
                  </div>

                  <svg
                    viewBox="0 0 600 186"
                    className={`w-full h-44 sm:h-52 select-none transition-opacity ${
                      prefs.eqEnabled ? "opacity-100" : "opacity-55"
                    }`}
                  >
                    <defs>
                      <linearGradient
                        id="mochyEqAreaGrad"
                        x1="0"
                        y1="0"
                        x2="0"
                        y2="1"
                      >
                        <stop offset="0%" stopColor="#FFFFFF" stopOpacity="0.18" />
                        <stop offset="100%" stopColor="#FFFFFF" stopOpacity="0.0" />
                      </linearGradient>
                    </defs>

                    {/* Horizontal dB Grid */}
                    {[12, 6, 0, -6, -12].map((db) => {
                      const y =
                        curveGeometry.padT +
                        ((12 - db) / 24) * curveGeometry.h;
                      return (
                        <g key={db}>
                          <line
                            x1={curveGeometry.padL}
                            y1={y}
                            x2={600 - curveGeometry.padR}
                            y2={y}
                            stroke={
                              db === 0
                                ? "rgba(255,255,255,0.16)"
                                : "rgba(255,255,255,0.05)"
                            }
                            strokeWidth="1"
                          />
                          <text
                            x={curveGeometry.padL - 6}
                            y={y + 3}
                            textAnchor="end"
                            className="fill-[#71717A] text-[9px] font-mono"
                          >
                            {db > 0 ? `+${db}` : db}
                          </text>
                        </g>
                      );
                    })}

                    {/* Vertical Frequency Grid */}
                    {[
                      { hz: 20, label: "20" },
                      { hz: 50, label: "50" },
                      { hz: 100, label: "100" },
                      { hz: 200, label: "200" },
                      { hz: 500, label: "500" },
                      { hz: 1000, label: "1k" },
                      { hz: 2000, label: "2k" },
                      { hz: 5000, label: "5k" },
                      { hz: 10000, label: "10k" },
                      { hz: 20000, label: "20k" },
                    ].map((g) => {
                      const t =
                        (Math.log10(g.hz) - Math.log10(20)) /
                        (Math.log10(20000) - Math.log10(20));
                      const x = curveGeometry.padL + t * curveGeometry.w;
                      return (
                        <g key={g.hz}>
                          <line
                            x1={x}
                            y1={curveGeometry.padT}
                            x2={x}
                            y2={curveGeometry.padT + curveGeometry.h}
                            stroke="rgba(255,255,255,0.04)"
                            strokeWidth="1"
                          />
                          <text
                            x={x}
                            y={178}
                            textAnchor="middle"
                            className="fill-[#71717A] text-[9px] font-mono"
                          >
                            {g.label}
                          </text>
                        </g>
                      );
                    })}

                    {/* Smooth Curve */}
                    <path
                      d={curveGeometry.areaPath}
                      fill="url(#mochyEqAreaGrad)"
                    />
                    <path
                      d={curveGeometry.linePath}
                      fill="none"
                      stroke="#FFFFFF"
                      strokeWidth="2.2"
                      strokeLinecap="round"
                    />

                    {/* 10 Colorful Glowing Nodes */}
                    {curveGeometry.pts.map((pt) => {
                      const selected = pt.idx === selectedTenBandIdx;
                      return (
                        <g
                          key={pt.idx}
                          className="cursor-pointer"
                          onClick={() => setSelectedTenBandIdx(pt.idx)}
                        >
                          <circle cx={pt.x} cy={pt.y} r="14" fill="transparent" />
                          <circle
                            cx={pt.x}
                            cy={pt.y}
                            r={selected ? 11 : 7}
                            fill={pt.color}
                            fillOpacity={selected ? 0.25 : 0.14}
                          />
                          {selected && (
                            <circle
                              cx={pt.x}
                              cy={pt.y}
                              r={8.5}
                              fill="none"
                              stroke={pt.color}
                              strokeWidth="1.5"
                            />
                          )}
                          <circle
                            cx={pt.x}
                            cy={pt.y}
                            r={selected ? 5.2 : 4.2}
                            fill={pt.color}
                            stroke="#18181A"
                            strokeWidth="1.2"
                          />
                        </g>
                      );
                    })}
                  </svg>

                  <p className="text-[11px] text-[#71717A] px-1">
                    Select a node to shape the sound
                  </p>
                </div>

                {/* Colorful Dot Frequency Pills */}
                <div className="flex gap-2 overflow-x-auto pb-1 scrollbar-none">
                  {UI_TEN_BANDS.map((band, idx) => {
                    const selected = idx === selectedTenBandIdx;
                    return (
                      <button
                        key={band.label}
                        type="button"
                        onClick={() => setSelectedTenBandIdx(idx)}
                        className={`shrink-0 inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full text-xs font-medium border transition-colors ${
                          selected
                            ? "bg-white text-black border-white font-semibold"
                            : "bg-[#18181A] text-[#E4E4E7] border-white/[0.06] hover:border-white/[0.16]"
                        }`}
                      >
                        <span
                          className="w-2 h-2 rounded-full shrink-0"
                          style={{ backgroundColor: band.color }}
                        />
                        <span>{band.label}</span>
                      </button>
                    );
                  })}
                </div>

                {/* Selected Node GAIN Card */}
                <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] p-4 space-y-3">
                  <div className="flex items-center justify-between">
                    <div className="flex items-center gap-2.5">
                      <span
                        className="w-2.5 h-2.5 rounded-full shrink-0"
                        style={{ backgroundColor: selectedBand.color }}
                      />
                      <div>
                        <p className="text-sm font-semibold text-white">
                          {selectedBand.label} node
                        </p>
                        <p className="text-[11px] text-[#71717A]">
                          peak · {selectedBandDb > 0 ? "+" : ""}
                          {selectedBandDb.toFixed(1)} dB
                        </p>
                      </div>
                    </div>
                    <span className="font-mono-tech text-xs text-white">
                      {selectedBandDb > 0 ? "+" : ""}
                      {selectedBandDb.toFixed(1)} dB
                    </span>
                  </div>

                  <div className="space-y-1.5">
                    <div className="flex items-center justify-between">
                      <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#71717A]">
                        GAIN
                      </span>
                      <span className="font-mono-tech text-xs text-[#E4E4E7]">
                        {selectedBandDb > 0 ? "+" : ""}
                        {selectedBandDb.toFixed(1)} dB
                      </span>
                    </div>
                    <input
                      type="range"
                      min={-12}
                      max={12}
                      step={0.5}
                      value={selectedBandDb}
                      onChange={(e) =>
                        updateTenBand(
                          selectedBand.dspIndex,
                          Number(e.target.value),
                        )
                      }
                      className="w-full accent-white cursor-pointer"
                    />
                  </div>
                </div>

                {/* OUTPUT Preamp Card */}
                <div className="space-y-2">
                  <p className="font-mono-tech text-[10px] uppercase tracking-[0.16em] text-[#71717A] px-1">
                    OUTPUT
                  </p>
                  <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] p-4 space-y-2">
                    <div className="flex items-center justify-between text-xs">
                      <span className="font-semibold text-white">Preamp</span>
                      <span className="font-mono-tech text-white">
                        {prefs.preampDb > 0 ? "+" : ""}
                        {prefs.preampDb.toFixed(1)} dB
                      </span>
                    </div>
                    <input
                      type="range"
                      min={-12}
                      max={6}
                      step={0.5}
                      value={prefs.preampDb}
                      onChange={(e) => updatePreamp(Number(e.target.value))}
                      className="w-full accent-white cursor-pointer"
                    />
                  </div>
                </div>
              </div>
            )}

            {/* TAB 2: BANDS (10 Vertical Slider Columns) */}
            {eqTab === "bands" && (
              <div className="space-y-3.5">
                <p className="font-mono-tech text-[10px] uppercase tracking-[0.16em] text-[#71717A] px-1">
                  BANDS
                </p>

                <div
                  className={`rounded-[22px] bg-[#18181A] border border-white/[0.06] p-4 transition-opacity ${
                    prefs.eqEnabled ? "opacity-100" : "opacity-55"
                  }`}
                >
                  <div className="grid grid-cols-5 sm:grid-cols-10 gap-y-4 gap-x-1">
                    {UI_TEN_BANDS.map((band) => {
                      const val = prefs.eqBands[band.dspIndex] ?? 0;
                      const pct = ((val + 12) / 24) * 100;
                      return (
                        <div
                          key={band.label}
                          className="flex flex-col items-center gap-2 py-1"
                        >
                          <span className="font-mono-tech text-[11px] text-[#E4E4E7]">
                            {val > 0
                              ? `+${Number.isInteger(val) ? val : val.toFixed(1)}`
                              : Number.isInteger(val)
                                ? val
                                : val.toFixed(1)}
                          </span>

                          {/* Vertical Track + Pill Thumb */}
                          <div className="relative h-36 w-7 flex items-center justify-center">
                            <div className="h-32 w-1 rounded-full bg-[#222225] overflow-hidden relative">
                              <div
                                className="absolute bottom-0 left-0 right-0 rounded-full transition-all"
                                style={{
                                  height: `${pct}%`,
                                  backgroundColor:
                                    val === 0
                                      ? "rgba(255,255,255,0.22)"
                                      : band.color,
                                }}
                              />
                            </div>
                            <div
                              className="pointer-events-none absolute w-5 h-2 rounded-full bg-white shadow"
                              style={{
                                bottom: `calc(${pct}% * 0.88 + 4px)`,
                              }}
                            />
                            <input
                              type="range"
                              min={-12}
                              max={12}
                              step={0.5}
                              value={val}
                              aria-label={`${band.label} band`}
                              onChange={(e) =>
                                updateTenBand(
                                  band.dspIndex,
                                  Number(e.target.value),
                                )
                              }
                              className="absolute w-32 h-7 -rotate-90 opacity-0 cursor-pointer"
                            />
                          </div>

                          <span className="font-mono-tech text-[10px] text-[#71717A] whitespace-nowrap">
                            {band.shortLabel}
                          </span>
                        </div>
                      );
                    })}
                  </div>
                </div>

                {/* OUTPUT Preamp Card */}
                <div className="space-y-2">
                  <p className="font-mono-tech text-[10px] uppercase tracking-[0.16em] text-[#71717A] px-1">
                    OUTPUT
                  </p>
                  <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] p-4 space-y-2">
                    <div className="flex items-center justify-between text-xs">
                      <span className="font-semibold text-white">Preamp</span>
                      <span className="font-mono-tech text-white">
                        {prefs.preampDb > 0 ? "+" : ""}
                        {prefs.preampDb.toFixed(1)} dB
                      </span>
                    </div>
                    <input
                      type="range"
                      min={-12}
                      max={6}
                      step={0.5}
                      value={prefs.preampDb}
                      onChange={(e) => updatePreamp(Number(e.target.value))}
                      className="w-full accent-white cursor-pointer"
                    />
                  </div>
                </div>
              </div>
            )}

            {/* TAB 3: AUTOEQ HEADPHONE CORRECTION */}
            {eqTab === "autoeq" && (
              <div className="space-y-4">
                <p className="font-mono-tech text-[10px] uppercase tracking-[0.16em] text-[#71717A] px-1">
                  HEADPHONE CORRECTION
                </p>

                {/* Headphone Correction Graph */}
                <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] p-4 space-y-2">
                  <div className="flex items-center justify-between gap-2 px-1">
                    <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#71717A]">
                      FREQUENCY RESPONSE
                    </span>
                    <div className="flex items-center gap-3 text-[10px] text-[#A1A1AA]">
                      <span className="inline-flex items-center gap-1">
                        <span className="w-1.5 h-1.5 rounded-full bg-[#60A5FA]" />
                        Original
                      </span>
                      <span className="inline-flex items-center gap-1">
                        <span className="w-1.5 h-1.5 rounded-full bg-[#A1A1AA]" />
                        Target
                      </span>
                      <span className="inline-flex items-center gap-1">
                        <span className="w-1.5 h-1.5 rounded-full bg-[#F43F5E]" />
                        Corrected
                      </span>
                    </div>
                  </div>

                  <svg viewBox="0 0 600 176" className="w-full h-40 select-none">
                    {[15, 10, 5, 0, -5, -10, -15].map((db) => {
                      const y =
                        autoEqGeometry.padT +
                        ((15 - db) / 30) * autoEqGeometry.h;
                      return (
                        <g key={db}>
                          <line
                            x1={autoEqGeometry.padL}
                            y1={y}
                            x2={600 - autoEqGeometry.padR}
                            y2={y}
                            stroke={
                              db === 0
                                ? "rgba(255,255,255,0.16)"
                                : "rgba(255,255,255,0.05)"
                            }
                            strokeWidth="1"
                          />
                          <text
                            x={autoEqGeometry.padL - 6}
                            y={y + 3}
                            textAnchor="end"
                            className="fill-[#71717A] text-[9px] font-mono"
                          >
                            {db}
                          </text>
                        </g>
                      );
                    })}
                    {[
                      { hz: 20, label: "20" },
                      { hz: 50, label: "50" },
                      { hz: 100, label: "100" },
                      { hz: 200, label: "200" },
                      { hz: 500, label: "500" },
                      { hz: 1000, label: "1k" },
                      { hz: 2000, label: "2k" },
                      { hz: 5000, label: "5k" },
                      { hz: 10000, label: "10k" },
                      { hz: 20000, label: "20k" },
                    ].map((g) => {
                      const t =
                        (Math.log10(g.hz) - Math.log10(20)) /
                        (Math.log10(20000) - Math.log10(20));
                      const x = autoEqGeometry.padL + t * autoEqGeometry.w;
                      return (
                        <g key={g.hz}>
                          <line
                            x1={x}
                            y1={autoEqGeometry.padT}
                            x2={x}
                            y2={autoEqGeometry.padT + autoEqGeometry.h}
                            stroke="rgba(255,255,255,0.04)"
                            strokeWidth="1"
                          />
                          <text
                            x={x}
                            y={168}
                            textAnchor="middle"
                            className="fill-[#71717A] text-[9px] font-mono"
                          >
                            {g.label}
                          </text>
                        </g>
                      );
                    })}
                    <path
                      d={autoEqGeometry.linePath}
                      fill="none"
                      stroke="#F43F5E"
                      strokeWidth="2.2"
                      strokeLinecap="round"
                    />
                  </svg>

                  <p className="text-[11px] text-[#71717A] px-1">
                    {prefs.eqEnabled &&
                    AUTOEQ_PROFILES.some((p) => p.model === prefs.eqPreset)
                      ? `Active profile: ${prefs.eqPreset}`
                      : "Pick your headphones below"}
                  </p>
                </div>

                {/* Searchable Database Card */}
                <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] p-4 space-y-3">
                  <div className="flex items-center justify-between px-1">
                    <div>
                      <p className="text-sm font-semibold text-white">
                        Database
                      </p>
                      <p className="text-[11px] text-[#71717A]">
                        AutoEQ · measured by reviewers
                      </p>
                    </div>
                    <span className="font-mono-tech text-xs text-[#A1A1AA]">
                      {AUTOEQ_PROFILES.length} models
                    </span>
                  </div>

                  <div className="relative">
                    <Search className="w-4 h-4 text-[#71717A] absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
                    <input
                      type="text"
                      value={autoEqQuery}
                      onChange={(e) => setAutoEqQuery(e.target.value)}
                      placeholder="Search model (e.g. HD 600)"
                      className="w-full rounded-full bg-[#111113] border border-white/[0.06] pl-10 pr-4 py-2 text-xs text-white placeholder-[#71717A] focus:outline-none focus:border-white/[0.2]"
                    />
                  </div>

                  <div className="space-y-1.5 max-h-72 overflow-y-auto pr-1">
                    {filteredAutoEq.map((profile) => {
                      const active =
                        prefs.eqEnabled && prefs.eqPreset === profile.model;
                      return (
                        <button
                          key={profile.model}
                          type="button"
                          onClick={() =>
                            applyPreset({
                              name: profile.model,
                              bands: profile.bands,
                            })
                          }
                          className={`w-full text-left rounded-2xl px-3.5 py-2.5 border flex items-center justify-between gap-3 transition-colors ${
                            active
                              ? "bg-[#222225] border-white/[0.2]"
                              : "bg-[#111113] border-white/[0.04] hover:border-white/[0.12]"
                          }`}
                        >
                          <div className="min-w-0">
                            <p className="text-xs font-semibold text-white truncate">
                              {profile.model}
                            </p>
                            <p className="text-[11px] text-[#71717A] truncate">
                              {profile.source}
                            </p>
                          </div>
                          {active && (
                            <Check className="w-4 h-4 text-emerald-400 shrink-0" />
                          )}
                        </button>
                      );
                    })}
                    {filteredAutoEq.length === 0 && (
                      <p className="text-xs text-[#71717A] text-center py-4">
                        No matching headphone profiles
                      </p>
                    )}
                  </div>
                </div>
              </div>
            )}
          </div>
        )}

        {/* ======================== SUB-PAGE 2: AUDIO FX ======================== */}
        {activeView === "fx" && (
          <div className="space-y-4">
            <BackToHubButton onBack={() => setActiveView("hub")} />

            {/* Header with subtle stacked card preview on right */}
            <div className="flex items-center justify-between gap-4">
              <div>
                <p className="text-xl font-bold text-[#A1A1AA] leading-none">
                  Audio
                </p>
                <h1 className="text-4xl font-extrabold tracking-tight text-white leading-none mt-0.5">
                  FX
                </h1>
              </div>

              <div className="relative h-14 w-32 hidden sm:flex items-center justify-end">
                <div className="absolute right-6 top-1 h-12 w-20 rounded-xl bg-[#18181A] border border-white/[0.06] rotate-[-6deg] flex items-center justify-center">
                  <span className="font-mono-tech text-[9px] text-[#71717A]">
                    REVERB
                  </span>
                </div>
                <div className="relative h-12 w-20 rounded-xl bg-[#222225] border border-white/[0.1] rotate-[4deg] flex flex-col items-center justify-center">
                  <span className="font-mono-tech text-[8px] text-emerald-400">
                    {activeFxNames.length} ACTIVE
                  </span>
                  <span className="font-mono-tech text-[10px] font-bold text-white">
                    SPATIAL
                  </span>
                </div>
              </div>
            </div>

            {/* 1. REVERB CARD */}
            <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] p-4 space-y-4">
              {/* Acoustic Arc SVG Box */}
              <div className="rounded-2xl bg-[#111113] border border-white/[0.05] h-20 flex items-center justify-center">
                <svg viewBox="0 0 220 64" className="h-14 w-52">
                  <path
                    d="M28 24 L36 24 L44 17 L44 47 L36 40 L28 40 Z"
                    fill="none"
                    stroke="#A1A1AA"
                    strokeWidth="1.8"
                    strokeLinejoin="round"
                  />
                  <path
                    d="M74 16 C86 24, 86 40, 74 48"
                    fill="none"
                    stroke="rgba(255,255,255,0.4)"
                    strokeWidth="1.6"
                    strokeLinecap="round"
                  />
                  <path
                    d="M116 12 C132 22, 132 42, 116 52"
                    fill="none"
                    stroke="rgba(255,255,255,0.22)"
                    strokeWidth="1.6"
                    strokeLinecap="round"
                  />
                  <line
                    x1="158"
                    y1="10"
                    x2="158"
                    y2="54"
                    stroke="#FFFFFF"
                    strokeWidth="2.4"
                    strokeLinecap="round"
                  />
                </svg>
              </div>

              <div className="flex items-center justify-between">
                <h2 className="text-base font-bold text-white">Reverb</h2>
                <TogglePill
                  checked={prefs.reverbEnabled}
                  onChange={() =>
                    updateSpatial({ reverbEnabled: !prefs.reverbEnabled })
                  }
                  label="Toggle Reverb"
                />
              </div>

              {/* Reverb Preset Pills */}
              <div className="flex gap-1.5 overflow-x-auto pb-1 scrollbar-none">
                {REVERB_PRESETS.map((rp) => {
                  const active =
                    prefs.reverbEnabled &&
                    prefs.reverbMixPct === rp.mix &&
                    prefs.reverbRoomPct === rp.room &&
                    prefs.reverbDampPct === rp.damp;
                  return (
                    <button
                      key={rp.name}
                      type="button"
                      onClick={() =>
                        updateSpatial({
                          reverbEnabled: true,
                          reverbMixPct: rp.mix,
                          reverbRoomPct: rp.room,
                          reverbDampPct: rp.damp,
                        })
                      }
                      className={`shrink-0 px-3.5 py-1.5 rounded-full text-xs font-medium border transition-colors ${
                        active
                          ? "bg-white text-black border-white font-semibold"
                          : "bg-[#111113] text-[#A1A1AA] border-white/[0.06] hover:text-white"
                      }`}
                    >
                      {rp.name}
                    </button>
                  );
                })}
              </div>

              {/* Mix / Room size / Damping Sliders */}
              <div className="space-y-3">
                {[
                  {
                    label: "Mix",
                    value: prefs.reverbMixPct,
                    max: 80,
                    onChange: (v: number) =>
                      updateSpatial({ reverbEnabled: true, reverbMixPct: v }),
                  },
                  {
                    label: "Room size",
                    value: prefs.reverbRoomPct,
                    max: 100,
                    onChange: (v: number) =>
                      updateSpatial({ reverbEnabled: true, reverbRoomPct: v }),
                  },
                  {
                    label: "Damping",
                    value: prefs.reverbDampPct,
                    max: 100,
                    onChange: (v: number) =>
                      updateSpatial({ reverbEnabled: true, reverbDampPct: v }),
                  },
                ].map((s) => (
                  <div key={s.label} className="space-y-1">
                    <div className="flex items-center justify-between text-xs">
                      <span className="text-[#E4E4E7]">{s.label}</span>
                      <span className="font-mono-tech text-[#A1A1AA]">
                        {s.value}%
                      </span>
                    </div>
                    <input
                      type="range"
                      min={0}
                      max={s.max}
                      value={s.value}
                      onChange={(e) => s.onChange(Number(e.target.value))}
                      className="w-full accent-white cursor-pointer"
                    />
                  </div>
                ))}
              </div>
            </div>

            {/* 2. 8D AUDIO CARD */}
            <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] p-4 space-y-4">
              <div className="flex items-center justify-between gap-3">
                <div>
                  <h2 className="text-base font-bold text-white">8D Audio</h2>
                  <p className="text-xs text-[#A1A1AA]">
                    Rotating spatial sound that moves around you
                  </p>
                </div>
                <TogglePill
                  checked={prefs.eightDEnabled}
                  onChange={() =>
                    updateSpatial({ eightDEnabled: !prefs.eightDEnabled })
                  }
                  label="Toggle 8D Audio"
                />
              </div>

              {/* Circular Radar / Headphone SVG */}
              <div className="rounded-2xl bg-[#111113] border border-white/[0.05] py-3 flex items-center justify-center">
                <svg viewBox="0 0 180 100" className="h-24 w-44">
                  <circle
                    cx="90"
                    cy="50"
                    r="40"
                    fill="none"
                    stroke="rgba(255,255,255,0.06)"
                  />
                  <circle
                    cx="90"
                    cy="50"
                    r="26"
                    fill="none"
                    stroke="rgba(255,255,255,0.1)"
                    strokeDasharray="3 3"
                  />
                  {/* Headphone glyph */}
                  <path
                    d="M82 54 V48 A8 8 0 0 1 98 48 V54"
                    fill="none"
                    stroke="#FFFFFF"
                    strokeWidth="2"
                    strokeLinecap="round"
                  />
                  <rect x="79" y="51" width="4" height="8" rx="2" fill="#FFFFFF" />
                  <rect x="97" y="51" width="4" height="8" rx="2" fill="#FFFFFF" />
                  {/* Orbiting Dot */}
                  <circle
                    cx={
                      90 +
                      Math.cos(prefs.eightDSpeedHz * 12) *
                        (18 + prefs.eightDDepthPct * 0.22)
                    }
                    cy={
                      50 +
                      Math.sin(prefs.eightDSpeedHz * 12) *
                        (18 + prefs.eightDDepthPct * 0.22)
                    }
                    r="4.5"
                    fill={prefs.eightDEnabled ? "#FFFFFF" : "#71717A"}
                  />
                </svg>
              </div>

              {/* Chill / Balanced / Extreme Pills */}
              <div className="grid grid-cols-3 gap-2">
                {EIGHT_D_PRESETS.map((p) => {
                  const active =
                    prefs.eightDEnabled &&
                    Math.abs(prefs.eightDSpeedHz - p.speedHz) < 0.01 &&
                    prefs.eightDDepthPct === p.depthPct;
                  return (
                    <button
                      key={p.name}
                      type="button"
                      onClick={() =>
                        updateSpatial({
                          eightDEnabled: true,
                          eightDSpeedHz: p.speedHz,
                          eightDDepthPct: p.depthPct,
                        })
                      }
                      className={`py-1.5 rounded-full text-xs font-medium border transition-colors ${
                        active
                          ? "bg-white text-black border-white font-semibold"
                          : "bg-[#111113] text-[#A1A1AA] border-white/[0.06] hover:text-white"
                      }`}
                    >
                      {p.name}
                    </button>
                  );
                })}
              </div>

              {/* Rotation speed & Spatial depth Sliders */}
              <div className="space-y-3">
                <div className="space-y-1">
                  <div className="flex items-center justify-between text-xs">
                    <span className="text-[#E4E4E7]">Rotation speed</span>
                    <span className="font-mono-tech text-[#A1A1AA]">
                      {prefs.eightDSpeedHz.toFixed(2)} Hz (~
                      {(1 / Math.max(0.05, prefs.eightDSpeedHz)).toFixed(1)}
                      s/round)
                    </span>
                  </div>
                  <input
                    type="range"
                    min={0.05}
                    max={0.5}
                    step={0.01}
                    value={prefs.eightDSpeedHz}
                    onChange={(e) =>
                      updateSpatial({
                        eightDEnabled: true,
                        eightDSpeedHz: Number(e.target.value),
                      })
                    }
                    className="w-full accent-white cursor-pointer"
                  />
                </div>

                <div className="space-y-1">
                  <div className="flex items-center justify-between text-xs">
                    <span className="text-[#E4E4E7]">Spatial depth</span>
                    <span className="font-mono-tech text-[#A1A1AA]">
                      {prefs.eightDDepthPct}%
                    </span>
                  </div>
                  <input
                    type="range"
                    min={10}
                    max={100}
                    value={prefs.eightDDepthPct}
                    onChange={(e) =>
                      updateSpatial({
                        eightDEnabled: true,
                        eightDDepthPct: Number(e.target.value),
                      })
                    }
                    className="w-full accent-white cursor-pointer"
                  />
                </div>
              </div>
            </div>

            {/* 3. 3D SPATIAL & CROSSFEED CARD */}
            <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] p-4 space-y-4">
              <div className="rounded-2xl bg-[#111113] border border-white/[0.05] h-20 flex items-center justify-center">
                <svg viewBox="0 0 180 72" className="h-16 w-44">
                  <circle cx="66" cy="38" r="3.5" fill="#60A5FA" />
                  <circle cx="114" cy="38" r="3.5" fill="#F472B6" />
                  <path
                    d="M66 38 Q90 12 114 38"
                    fill="none"
                    stroke="rgba(255,255,255,0.22)"
                    strokeDasharray="3 3"
                  />
                  <circle
                    cx="90"
                    cy="40"
                    r="11"
                    fill="#18181A"
                    stroke="#FFFFFF"
                    strokeWidth="1.6"
                  />
                  <path
                    d="M86 30 L90 24 L94 30"
                    fill="none"
                    stroke="#FFFFFF"
                    strokeWidth="1.6"
                  />
                </svg>
              </div>

              <div className="flex items-center justify-between">
                <h2 className="text-base font-bold text-white">
                  3D Spatial &amp; Crossfeed
                </h2>
                <TogglePill
                  checked={prefs.wideningEnabled}
                  onChange={() =>
                    updateSpatial({ wideningEnabled: !prefs.wideningEnabled })
                  }
                  label="Toggle 3D Spatial"
                />
              </div>

              <div className="grid grid-cols-3 gap-2">
                {SPATIAL_PRESETS.map((sp) => {
                  const active =
                    prefs.wideningEnabled && prefs.widening3dPct === sp.pct;
                  return (
                    <button
                      key={sp.name}
                      type="button"
                      onClick={() =>
                        updateSpatial({
                          wideningEnabled: true,
                          widening3dPct: sp.pct,
                        })
                      }
                      className={`py-1.5 rounded-full text-xs font-medium border transition-colors ${
                        active
                          ? "bg-white text-black border-white font-semibold"
                          : "bg-[#111113] text-[#A1A1AA] border-white/[0.06] hover:text-white"
                      }`}
                    >
                      {sp.name}
                    </button>
                  );
                })}
              </div>

              <div className="space-y-1">
                <div className="flex items-center justify-between text-xs">
                  <span className="text-[#E4E4E7]">Amount</span>
                  <span className="font-mono-tech text-[#A1A1AA]">
                    {prefs.widening3dPct}%
                  </span>
                </div>
                <input
                  type="range"
                  min={0}
                  max={100}
                  value={prefs.widening3dPct}
                  onChange={(e) =>
                    updateSpatial({
                      wideningEnabled: true,
                      widening3dPct: Number(e.target.value),
                    })
                  }
                  className="w-full accent-white cursor-pointer"
                />
              </div>
            </div>

            {/* 4. MONO AUDIO CARD */}
            <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] px-4 py-3.5 flex items-center justify-between gap-4">
              <div className="flex items-center gap-3 min-w-0">
                <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-[#222225] text-white">
                  <Volume2 className="w-4 h-4" />
                </span>
                <div className="min-w-0">
                  <p className="text-sm font-semibold text-white">Mono audio</p>
                  <p className="text-xs text-[#A1A1AA] truncate">
                    Combine left &amp; right channels into one
                  </p>
                </div>
              </div>
              <TogglePill
                checked={prefs.monoEnabled}
                onChange={() =>
                  updateSpatial({ monoEnabled: !prefs.monoEnabled })
                }
                label="Toggle Mono Audio"
              />
            </div>
          </div>
        )}

        {/* ======================== SUB-PAGE 3: AUDIO QUALITY ======================== */}
        {activeView === "quality" && (
          <div className="space-y-4">
            <BackToHubButton onBack={() => setActiveView("hub")} />

            <div className="space-y-1">
              <h1 className="text-4xl font-extrabold tracking-tight text-white leading-none">
                Audio
                <br />
                Quality
              </h1>
              <p className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#71717A] pt-1">
                STREAMING · {qualityCard.title.toUpperCase()}
              </p>
            </div>

            <div className="space-y-2">
              <p className="text-sm font-semibold text-white px-1">
                Streaming
              </p>

              <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] p-3 space-y-2">
                {QUALITY_CARDS.map((card) => {
                  const selected = prefs.qualityMode === card.id;
                  return (
                    <button
                      key={card.id}
                      type="button"
                      onClick={() => updateQuality(card.id)}
                      className={`w-full text-left rounded-2xl px-4 py-3.5 border flex items-center justify-between gap-3 transition-colors ${
                        selected
                          ? "bg-[#222225] border-white/[0.14]"
                          : "bg-[#111113] border-white/[0.04] hover:border-white/[0.12]"
                      }`}
                    >
                      <div className="min-w-0">
                        <div className="flex items-center gap-2">
                          <span className="text-sm font-semibold text-white">
                            {card.title}
                          </span>
                          <span className="font-mono-tech text-[11px] text-[#A1A1AA]">
                            ({card.spec})
                          </span>
                        </div>
                        <p className="text-xs text-[#71717A] mt-0.5">
                          {card.description}
                        </p>
                      </div>
                      {selected && (
                        <Check className="w-4 h-4 text-white shrink-0" />
                      )}
                    </button>
                  );
                })}
              </div>
            </div>
          </div>
        )}

        {/* ======================== SUB-PAGE 4: TRANSITION ======================== */}
        {activeView === "transition" && (
          <div className="space-y-4">
            <BackToHubButton onBack={() => setActiveView("hub")} />

            <div className="space-y-1">
              <h1 className="text-4xl font-extrabold tracking-tight text-white leading-none">
                Transition
              </h1>
              <p className="text-xs text-[#A1A1AA]">Music transitions</p>
            </div>

            {/* Off / Gapless / CrossMix Cards */}
            <div className="space-y-2.5">
              <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] px-4 py-3.5 flex items-center justify-between">
                <span className="text-sm font-semibold text-white">Off</span>
                <TogglePill
                  checked={transitionMode === "off"}
                  onChange={() => {
                    if (transitionMode === "off") updateMix(true, 0);
                    else updateMix(false, 0);
                  }}
                  label="Toggle Transitions Off"
                />
              </div>

              <div className="grid grid-cols-2 gap-2.5">
                <button
                  type="button"
                  onClick={() => updateMix(true, 0)}
                  className={`rounded-[22px] p-4 text-left border transition-colors ${
                    transitionMode === "gapless"
                      ? "bg-[#222225] border-white/[0.2]"
                      : "bg-[#18181A] border-white/[0.06] hover:border-white/[0.14]"
                  }`}
                >
                  <div className="flex items-center justify-between">
                    <span className="text-sm font-semibold text-white">
                      Gapless
                    </span>
                    {transitionMode === "gapless" && (
                      <Check className="w-4 h-4 text-white" />
                    )}
                  </div>
                  <p className="text-[11px] text-[#71717A] mt-1">
                    Zero-gap album playback
                  </p>
                </button>

                <button
                  type="button"
                  onClick={() =>
                    updateMix(
                      true,
                      prefs.crossfadeSec > 0 ? prefs.crossfadeSec : 6,
                    )
                  }
                  className={`rounded-[22px] p-4 text-left border transition-colors ${
                    transitionMode === "crossmix"
                      ? "bg-[#222225] border-white/[0.2]"
                      : "bg-[#18181A] border-white/[0.06] hover:border-white/[0.14]"
                  }`}
                >
                  <div className="flex items-center justify-between">
                    <span className="text-sm font-semibold text-white">
                      CrossMix
                    </span>
                    {transitionMode === "crossmix" && (
                      <Check className="w-4 h-4 text-white" />
                    )}
                  </div>
                  <p className="text-[11px] text-[#71717A] mt-1">
                    Smooth track blending
                  </p>
                </button>
              </div>
            </div>

            {/* CrossMix Waveform & Length Card */}
            <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] p-4 space-y-4">
              <div className="flex items-center justify-between">
                <span className="text-base font-bold text-white">CrossMix</span>
                <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA]">
                  {transitionMode === "crossmix"
                    ? "SELECTED"
                    : transitionMode.toUpperCase()}
                </span>
              </div>

              {/* Dual Overlapping Sine-Waveform SVG */}
              <div className="rounded-2xl bg-[#111113] border border-white/[0.05] p-3">
                <svg viewBox="0 0 560 110" className="w-full h-28">
                  {Array.from({ length: 44 }).map((_, i) => {
                    const x = 18 + i * 12;
                    const amp = 12 + Math.abs(Math.sin(i * 0.65)) * 28;
                    const inCross = i >= 14 && i <= 29;
                    return (
                      <line
                        key={i}
                        x1={x}
                        y1={55 - amp}
                        x2={x}
                        y2={55 + amp}
                        stroke={
                          inCross && transitionMode === "crossmix"
                            ? "#FFFFFF"
                            : "rgba(255,255,255,0.32)"
                        }
                        strokeWidth="2.4"
                        strokeLinecap="round"
                      />
                    );
                  })}
                  <path
                    d="M 18 18 L 190 18 C 250 18, 310 92, 370 92 L 542 92"
                    fill="none"
                    stroke="#FFFFFF"
                    strokeWidth="1.8"
                    strokeOpacity={transitionMode === "off" ? 0.25 : 0.85}
                  />
                  <path
                    d="M 18 92 L 190 92 C 250 92, 310 18, 370 18 L 542 18"
                    fill="none"
                    stroke="#A1A1AA"
                    strokeWidth="1.8"
                    strokeOpacity={transitionMode === "off" ? 0.25 : 0.85}
                  />
                </svg>
              </div>

              {/* Length Pills + Slider */}
              <div className="space-y-3">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-semibold text-white">
                    Length
                  </span>
                  <span className="font-mono-tech text-xs text-[#A1A1AA]">
                    {prefs.crossfadeSec}s
                  </span>
                </div>

                <div className="grid grid-cols-3 gap-2">
                  {[
                    { label: "Short", sec: 3 },
                    { label: "Medium", sec: 6 },
                    { label: "Long", sec: 10 },
                  ].map((opt) => {
                    const active =
                      transitionMode === "crossmix" &&
                      prefs.crossfadeSec === opt.sec;
                    return (
                      <button
                        key={opt.label}
                        type="button"
                        onClick={() => updateMix(true, opt.sec)}
                        className={`py-1.5 rounded-full text-xs font-medium border transition-colors ${
                          active
                            ? "bg-white text-black border-white font-semibold"
                            : "bg-[#111113] text-[#A1A1AA] border-white/[0.06] hover:text-white"
                        }`}
                      >
                        {opt.label} ({opt.sec}s)
                      </button>
                    );
                  })}
                </div>

                <input
                  type="range"
                  min={0}
                  max={12}
                  step={1}
                  value={prefs.crossfadeSec}
                  onChange={(e) =>
                    updateMix(prefs.gapless, Number(e.target.value))
                  }
                  className="w-full accent-white cursor-pointer"
                />
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
