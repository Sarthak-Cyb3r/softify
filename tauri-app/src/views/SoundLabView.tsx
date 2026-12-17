import React, { useEffect, useMemo, useState } from "react";
import {
  AudioLines,
  Check,
  Headphones,
  RotateCcw,
  Sliders,
  Sparkles,
  Volume2,
} from "lucide-react";
import { api, type AudioFormatReport } from "../api";

export interface SoundLabViewProps {
  formatReport: AudioFormatReport | null;
  onShowToast: (msg: string) => void;
}

type QualityMode = "high" | "balanced" | "saver";
type LabModule = "equalizer" | "fx" | "transition" | "quality";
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
  category: "AutoEQ Target" | "Listening";
  subtitle: string;
  bands: number[];
}

const STORAGE_KEY = "softify.soundlab.prefs.v1";

// 14 DSP bands matching crates/sfy-dsp/src/lib.rs EQ_BAND_FREQS_HZ
const DSP_FREQS_HZ = [
  32, 64, 125, 250, 500, 1000, 2000, 3000, 4000, 6000, 8000, 10000, 12000,
  16000,
];

// 10 ISO bands exposed in the Bands slider view, mapped to DSP indices
const UI_TEN_BANDS: { label: string; dspIndex: number }[] = [
  { label: "32 Hz", dspIndex: 0 },
  { label: "64 Hz", dspIndex: 1 },
  { label: "125 Hz", dspIndex: 2 },
  { label: "250 Hz", dspIndex: 3 },
  { label: "500 Hz", dspIndex: 4 },
  { label: "1 kHz", dspIndex: 5 },
  { label: "2 kHz", dspIndex: 6 },
  { label: "4 kHz", dspIndex: 8 },
  { label: "8 kHz", dspIndex: 10 },
  { label: "16 kHz", dspIndex: 13 },
];

const EQ_PRESETS: EqPreset[] = [
  {
    name: "Flat",
    category: "Listening",
    subtitle: "Uncolored, neutral reference response.",
    bands: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
  },
  {
    name: "Acoustic",
    category: "Listening",
    subtitle: "Natural string shimmer and warm woody body.",
    bands: [3.0, 2.5, 1.5, 0.5, 1.0, 1.0, 1.5, 2.0, 2.5, 2.0, 2.0, 1.5, 1.0, 0.5],
  },
  {
    name: "Bass Booster",
    category: "Listening",
    subtitle: "Deep sub-bass punch with clean midrange.",
    bands: [6.0, 5.5, 4.0, 2.5, 1.0, 0.0, 0.0, 0.0, 0.0, 0.5, 0.5, 0.5, 0.0, 0.0],
  },
  {
    name: "Bass Reducer",
    category: "Listening",
    subtitle: "Tightens heavy low-end for late-night clarity.",
    bands: [-5.5, -4.5, -3.5, -2.0, -0.5, 0.0, 0.0, 0.5, 0.5, 0.5, 0.0, 0.0, 0.0, 0.0],
  },
  {
    name: "Classical",
    category: "Listening",
    subtitle: "Expansive concert hall air and string detail.",
    bands: [3.5, 3.0, 2.0, 1.0, -0.5, -0.5, 0.0, 1.0, 1.5, 2.0, 2.5, 2.5, 2.0, 1.5],
  },
  {
    name: "Dance",
    category: "Listening",
    subtitle: "Tight kick impact and crisp synth highs.",
    bands: [4.5, 5.0, 3.0, 0.5, 0.0, 1.0, 2.0, 2.5, 2.5, 2.0, 2.0, 1.5, 1.0, 0.5],
  },
  {
    name: "Deep",
    category: "Listening",
    subtitle: "Sub-bass weight with smoothed upper treble.",
    bands: [5.5, 5.0, 3.5, 2.0, 1.0, 0.0, -0.5, -0.5, 0.0, 0.5, 0.5, 0.0, -0.5, -1.0],
  },
  {
    name: "Electronic",
    category: "Listening",
    subtitle: "Energetic sub-lows and sparkling high-hat transients.",
    bands: [4.5, 4.0, 2.0, 0.0, -1.0, 0.5, 1.5, 2.0, 2.5, 3.0, 3.5, 3.0, 2.5, 2.0],
  },
  {
    name: "Hip-Hop",
    category: "Listening",
    subtitle: "808 sub extension with forward vocal snap.",
    bands: [5.5, 5.0, 3.0, 1.0, -0.5, 0.0, 1.0, 1.5, 2.0, 1.5, 1.5, 1.0, 0.5, 0.0],
  },
  {
    name: "Jazz",
    category: "Listening",
    subtitle: "Warm upright bass and silky brass presence.",
    bands: [3.0, 2.5, 1.5, 1.0, -0.5, -0.5, 0.5, 1.5, 2.0, 2.0, 2.0, 1.5, 1.0, 0.5],
  },
  {
    name: "Loudness",
    category: "Listening",
    subtitle: "Fletcher-Munson contour for rich low-volume playback.",
    bands: [4.5, 3.5, 1.5, 0.0, -1.0, -1.0, 0.0, 1.0, 2.0, 2.5, 3.0, 2.5, 1.5, 1.0],
  },
  {
    name: "Lounge",
    category: "Listening",
    subtitle: "Laid-back warmth with gentle treble roll-off.",
    bands: [-1.5, -0.5, 0.5, 1.5, 2.0, 1.0, 0.0, -0.5, 0.0, 0.5, 0.5, 0.0, -1.0, -1.5],
  },
  {
    name: "Piano",
    category: "Listening",
    subtitle: "Balanced hammers and natural harmonic overtones.",
    bands: [2.0, 1.5, 0.5, 1.0, 1.5, 1.0, 1.5, 2.0, 2.5, 2.0, 1.5, 1.0, 0.5, 0.0],
  },
  {
    name: "Pop",
    category: "Listening",
    subtitle: "Polished low-end and radio-ready vocal sheen.",
    bands: [-1.0, 1.0, 2.5, 3.0, 2.0, 0.0, -0.5, 0.5, 1.5, 2.0, 2.0, 1.5, 1.0, 0.5],
  },
  {
    name: "R&B",
    category: "Listening",
    subtitle: "Velvety sub-bass with intimate vocal midrange.",
    bands: [4.5, 4.0, 2.5, 0.5, -0.5, 0.5, 1.5, 2.0, 2.0, 1.5, 1.5, 1.0, 0.5, 0.0],
  },
  {
    name: "Rock",
    category: "Listening",
    subtitle: "Driving guitars and punchy snare presence.",
    bands: [4.0, 3.0, 1.5, 0.0, -1.0, -0.5, 1.0, 2.0, 2.5, 3.0, 3.0, 2.5, 2.0, 1.5],
  },
  {
    name: "Vocal Booster",
    category: "Listening",
    subtitle: "Lifts lead vocals and acoustic detail forward.",
    bands: [-2.0, -1.5, -1.0, 0.0, 1.5, 3.0, 3.5, 3.0, 2.5, 1.5, 1.0, 0.5, 0.0, 0.0],
  },
  {
    name: "Harman Over-Ear",
    category: "AutoEQ Target",
    subtitle: "Harman 2018 over-ear target with natural sub-bass lift and upper-mid clarity.",
    bands: [4.0, 4.5, 2.5, -0.5, -1.0, 0.0, 2.0, 3.0, 3.5, 2.5, 1.5, 1.0, 0.5, -0.5],
  },
  {
    name: "Harman IEM",
    category: "AutoEQ Target",
    subtitle: "Harman in-ear target tuned for deep bass seal and crisp vocal articulation.",
    bands: [5.5, 5.0, 2.0, -1.0, -1.5, 0.0, 2.5, 3.5, 4.0, 3.0, 1.5, 1.0, 0.0, -1.0],
  },
  {
    name: "Studio Neutral",
    category: "AutoEQ Target",
    subtitle: "Balanced reference curve for critical listening and acoustic detail.",
    bands: [0.5, 0.5, 0.0, -0.5, 0.0, 0.5, 1.5, 2.0, 2.0, 1.5, 1.0, 0.5, 0.5, 0.0],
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
  { name: "Chill", speedHz: 0.08, depthPct: 38 },
  { name: "Balanced", speedHz: 0.16, depthPct: 58 },
  { name: "Extreme", speedHz: 0.34, depthPct: 88 },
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
    description: "Maximum streaming fidelity and wide dynamic range.",
  },
  {
    id: "balanced",
    title: "Standard",
    spec: "192 kbps",
    description: "Crisp everyday clarity with lighter bandwidth usage.",
  },
  {
    id: "saver",
    title: "Data Saver",
    spec: "96 kbps",
    description: "Compact streams for metered or slower connections.",
  },
];

const DEFAULT_PREFS: SoundLabPrefs = {
  qualityMode: "high",
  gapless: true,
  crossfadeSec: 3,
  eqEnabled: false,
  eqPreset: "Flat",
  eqBands: [...EQ_PRESETS[0].bands],
  preampDb: 0,
  wideningEnabled: false,
  widening3dPct: 35,
  eightDEnabled: false,
  eightDSpeedHz: 0.16,
  eightDDepthPct: 58,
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
    .catch(() => {});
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
      className={`w-11 h-6 rounded-full p-0.5 transition-colors shrink-0 ${
        checked ? "bg-[#FAFAFA]" : "bg-[#27272A]"
      }`}
    >
      <span
        className={`block w-5 h-5 rounded-full bg-[#09090B] transition-transform ${
          checked ? "translate-x-5" : "translate-x-0"
        }`}
      />
    </button>
  );
}

export function SoundLabView({ formatReport, onShowToast }: SoundLabViewProps) {
  const [prefs, setPrefs] = useState<SoundLabPrefs>(() => loadSoundLabPrefs());
  const [activeModule, setActiveModule] = useState<LabModule>("equalizer");
  const [eqTab, setEqTab] = useState<EqTab>("graph");
  const [selectedNodeIdx, setSelectedNodeIdx] = useState<number>(0);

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
      .catch(() => {});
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
    api.setMixConfig(gapless, Math.round(crossfadeSec * 1000)).catch(() => {});
  };

  const toggleEq = (enabled: boolean) => {
    const next = { ...prefs, eqEnabled: enabled };
    persist(next);
    api.setEqEnabled(enabled).catch(() => {});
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

  const updateDspBand = (dspIdx: number, gainDb: number) => {
    const clamped = Math.max(-12, Math.min(12, gainDb));
    const updatedBands = [...prefs.eqBands];
    updatedBands[dspIdx] = clamped;
    const next: SoundLabPrefs = {
      ...prefs,
      eqEnabled: true,
      eqPreset: "Custom",
      eqBands: updatedBands,
    };
    persist(next);
    api.setEqEnabled(true).catch(() => {});
    api.setEqBands(updatedBands, next.preampDb).catch(() => {});
  };

  // Update a 10-band ISO slider and smoothly interpolate intermediate DSP bands (3k, 6k, 10k, 12k)
  const updateTenBand = (dspIdx: number, gainDb: number) => {
    const clamped = Math.max(-12, Math.min(12, gainDb));
    const b = [...prefs.eqBands];
    b[dspIdx] = clamped;
    // Interpolate non-ISO intermediate DSP bands so the 14-band engine stays smooth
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
      .catch(() => {});
  };

  const activeOutputLabel = formatReport
    ? `${
        formatReport.source_bitrate_kbps
          ? `${formatReport.source_bitrate_kbps} kbps · `
          : "Standard · "
      }${formatSampleRate(formatReport.output_sample_rate_hz)}`
    : null;

  const activeFxList = [
    prefs.reverbEnabled ? "REVERB" : null,
    prefs.eightDEnabled ? "8D" : null,
    prefs.wideningEnabled ? "3D" : null,
    prefs.monoEnabled ? "MONO" : null,
  ].filter(Boolean) as string[];

  const fxSummaryText =
    activeFxList.length === 0
      ? "BYPASSED"
      : activeFxList.length <= 2
        ? activeFxList.join(", ")
        : `${activeFxList.slice(0, 2).join(", ")} +${activeFxList.length - 2}`;

  const transitionMode: "off" | "crossmix" | "gapless" =
    prefs.crossfadeSec > 0 ? "crossmix" : prefs.gapless ? "gapless" : "off";

  const transitionLabel =
    transitionMode === "crossmix"
      ? `CROSSMIX · ${prefs.crossfadeSec}S`
      : transitionMode === "gapless"
        ? "GAPLESS"
        : "OFF";

  const qualitySummary =
    QUALITY_CARDS.find((q) => q.id === prefs.qualityMode)?.title.toUpperCase() ??
    "HIGH";

  // SVG Frequency Response Geometry (viewBox 0 0 600 180)
  const curveGeometry = useMemo(() => {
    const padL = 34;
    const padR = 16;
    const padT = 16;
    const padB = 26;
    const w = 600 - padL - padR;
    const h = 180 - padT - padB;
    const minLog = Math.log10(20);
    const maxLog = Math.log10(20000);

    const pts = DSP_FREQS_HZ.map((hz, i) => {
      const t = (Math.log10(hz) - minLog) / (maxLog - minLog);
      const x = padL + t * w;
      const db = prefs.eqBands[i] ?? 0;
      const y = padT + ((12 - db) / 24) * h;
      return { x, y, hz, db, idx: i };
    });

    const linePath = buildSmoothCurvePath(pts);
    const areaPath = `${linePath} L ${pts[pts.length - 1].x.toFixed(1)} ${(padT + h / 2).toFixed(1)} L ${pts[0].x.toFixed(1)} ${(padT + h / 2).toFixed(1)} Z`;
    return { pts, linePath, areaPath, padL, padR, padT, w, h };
  }, [prefs.eqBands]);

  const autoEqPresets = EQ_PRESETS.filter((p) => p.category === "AutoEQ Target");

  return (
    <div className="sf-view-enter mx-auto max-w-5xl space-y-5 pb-16">
      {/* Header + Active Hardware Output Pill */}
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p className="font-mono-tech text-[11px] uppercase tracking-[0.18em] text-[#71717A]">
            Acoustic Engine
          </p>
          <h1 className="type-heading text-3xl sm:text-4xl font-semibold tracking-tight text-[#FAFAFA] mt-1">
            Audio Lab
          </h1>
        </div>

        {activeOutputLabel && (
          <div className="inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full bg-[#161618] border border-white/[0.08] text-xs text-[#A1A1AA] self-start sm:self-auto max-w-full">
            <span className="w-2 h-2 rounded-full bg-emerald-400 shrink-0" />
            <span className="font-mono-tech text-[11px] text-[#FAFAFA] shrink-0">
              {activeOutputLabel}
            </span>
            {formatReport?.output_device && (
              <span className="text-[#71717A] truncate max-w-[160px] sm:max-w-[200px]">
                · {formatReport.output_device}
              </span>
            )}
          </div>
        )}
      </div>

      {/* BENTO HUB CARDS (Mochy v10 style) */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
        {/* 1. Equalizer Hub Card */}
        <button
          type="button"
          onClick={() => setActiveModule("equalizer")}
          className={`group relative overflow-hidden text-left rounded-2xl p-4 border transition-all ${
            activeModule === "equalizer"
              ? "bg-[#161618] border-white/[0.22]"
              : "bg-[#161618]/80 border-white/[0.07] hover:border-white/[0.15]"
          }`}
        >
          <div className="relative z-10 space-y-2.5">
            <div className="flex items-center gap-1.5">
              <span
                className={`w-1.5 h-1.5 rounded-full ${
                  prefs.eqEnabled ? "bg-emerald-400" : "bg-[#52525B]"
                }`}
              />
              <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA] truncate">
                {prefs.eqEnabled ? prefs.eqPreset.toUpperCase() : "BYPASSED"}
              </span>
            </div>
            <p className="text-base font-semibold text-[#FAFAFA]">Equalizer</p>
          </div>
          {/* Subtle Fader Watermark SVG */}
          <svg
            aria-hidden="true"
            viewBox="0 0 80 80"
            className="pointer-events-none absolute -right-2 -bottom-2 h-20 w-20 text-white/[0.07] group-hover:text-white/[0.11] transition-colors"
            fill="none"
            stroke="currentColor"
            strokeWidth="2.5"
          >
            <rect x="14" y="14" width="52" height="52" rx="12" transform="rotate(-12 40 40)" />
            <line x1="28" y1="22" x2="28" y2="58" />
            <line x1="40" y1="22" x2="40" y2="58" />
            <line x1="52" y1="22" x2="52" y2="58" />
            <circle cx="28" cy="44" r="4" fill="#161618" />
            <circle cx="40" cy="32" r="4" fill="#161618" />
            <circle cx="52" cy="48" r="4" fill="#161618" />
          </svg>
        </button>

        {/* 2. Audio Effect Hub Card */}
        <button
          type="button"
          onClick={() => setActiveModule("fx")}
          className={`group relative overflow-hidden text-left rounded-2xl p-4 border transition-all ${
            activeModule === "fx"
              ? "bg-[#161618] border-white/[0.22]"
              : "bg-[#161618]/80 border-white/[0.07] hover:border-white/[0.15]"
          }`}
        >
          <div className="relative z-10 space-y-2.5">
            <div className="flex items-center gap-1.5">
              <span
                className={`w-1.5 h-1.5 rounded-full ${
                  activeFxList.length > 0 ? "bg-emerald-400" : "bg-[#52525B]"
                }`}
              />
              <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA] truncate">
                {fxSummaryText}
              </span>
            </div>
            <p className="text-base font-semibold text-[#FAFAFA]">Audio Effect</p>
          </div>
          {/* Subtle FX Outline Watermark */}
          <svg
            aria-hidden="true"
            viewBox="0 0 90 64"
            className="pointer-events-none absolute -right-1 bottom-0 h-16 w-24 text-white/[0.07] group-hover:text-white/[0.11] transition-colors"
            fill="none"
            stroke="currentColor"
            strokeWidth="2.2"
          >
            <path d="M16 54 L16 14 L42 14 M16 33 L36 33" />
            <path d="M50 14 L78 54 M78 14 L50 54" />
          </svg>
        </button>

        {/* 3. Transition Hub Card */}
        <button
          type="button"
          onClick={() => setActiveModule("transition")}
          className={`group relative overflow-hidden text-left rounded-2xl p-4 border transition-all ${
            activeModule === "transition"
              ? "bg-[#161618] border-white/[0.22]"
              : "bg-[#161618]/80 border-white/[0.07] hover:border-white/[0.15]"
          }`}
        >
          <div className="relative z-10 space-y-2.5">
            <div className="flex items-center gap-1.5">
              <span
                className={`w-1.5 h-1.5 rounded-full ${
                  transitionMode !== "off" ? "bg-emerald-400" : "bg-[#52525B]"
                }`}
              />
              <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA] truncate">
                {transitionLabel}
              </span>
            </div>
            <p className="text-base font-semibold text-[#FAFAFA]">Transition</p>
          </div>
          {/* Subtle Crossfade X Watermark */}
          <svg
            aria-hidden="true"
            viewBox="0 0 64 64"
            className="pointer-events-none absolute right-2 bottom-1 h-14 w-14 text-white/[0.07] group-hover:text-white/[0.11] transition-colors"
            fill="none"
            stroke="currentColor"
            strokeWidth="2.5"
          >
            <path d="M10 14 C28 14, 36 50, 54 50" />
            <path d="M10 50 C28 50, 36 14, 54 14" />
          </svg>
        </button>

        {/* 4. Audio Quality Hub Card */}
        <button
          type="button"
          onClick={() => setActiveModule("quality")}
          className={`group relative overflow-hidden text-left rounded-2xl p-4 border transition-all ${
            activeModule === "quality"
              ? "bg-[#161618] border-white/[0.22]"
              : "bg-[#161618]/80 border-white/[0.07] hover:border-white/[0.15]"
          }`}
        >
          <div className="relative z-10 space-y-2.5">
            <div className="flex items-center gap-1.5">
              <span className="w-1.5 h-1.5 rounded-full bg-emerald-400" />
              <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA] truncate">
                STREAM · {qualitySummary}
              </span>
            </div>
            <p className="text-base font-semibold text-[#FAFAFA]">Audio Quality</p>
          </div>
          {/* Subtle Waveform Watermark */}
          <svg
            aria-hidden="true"
            viewBox="0 0 80 48"
            className="pointer-events-none absolute right-2 bottom-2 h-12 w-20 text-white/[0.08] group-hover:text-white/[0.12] transition-colors"
            fill="none"
            stroke="currentColor"
            strokeWidth="2.2"
            strokeLinecap="round"
          >
            {[16, 28, 38, 22, 14, 32, 42, 24, 18, 30, 20].map((h, i) => (
              <line
                key={i}
                x1={8 + i * 6.5}
                y1={24 - h / 2}
                x2={8 + i * 6.5}
                y2={24 + h / 2}
              />
            ))}
          </svg>
        </button>
      </div>

      {/* MODULE 1: EQUALIZER */}
      {activeModule === "equalizer" && (
        <section className="rounded-2xl bg-[#161618] border border-white/[0.08] p-5 sm:p-6 space-y-5">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-3">
              <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-[#09090B] border border-white/[0.08] text-[#FAFAFA]">
                <Sliders className="w-4 h-4" />
              </span>
              <div>
                <h2 className="type-heading text-lg font-semibold text-[#FAFAFA]">
                  Equalizer
                </h2>
                <p className="text-xs text-[#A1A1AA]">
                  {EQ_PRESETS.find((p) => p.name === prefs.eqPreset)?.subtitle ??
                    "Custom frequency response curve"}
                </p>
              </div>
            </div>

            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => applyPreset(EQ_PRESETS[0])}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full text-xs text-[#A1A1AA] hover:text-[#FAFAFA] bg-[#09090B] border border-white/[0.08]"
              >
                <RotateCcw className="w-3.5 h-3.5" />
                Reset
              </button>
              <button
                type="button"
                role="switch"
                aria-checked={prefs.eqEnabled}
                onClick={() => toggleEq(!prefs.eqEnabled)}
                className={`inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full text-xs font-semibold border transition-colors ${
                  prefs.eqEnabled
                    ? "bg-[#FAFAFA] text-[#09090B] border-[#FAFAFA]"
                    : "bg-[#09090B] text-[#A1A1AA] border-white/[0.08] hover:text-[#FAFAFA]"
                }`}
              >
                {prefs.eqEnabled ? "EQ Active" : "Bypassed"}
              </button>
            </div>
          </div>

          {/* Graph / Bands / AutoEQ Segmented Control */}
          <div className="inline-flex items-center gap-1 rounded-full bg-[#09090B] border border-white/[0.08] p-1">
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
                className={`px-4 py-1.5 rounded-full text-xs font-medium transition-colors ${
                  eqTab === tab.id
                    ? "bg-[#FAFAFA] text-[#09090B]"
                    : "text-[#A1A1AA] hover:text-[#FAFAFA]"
                }`}
              >
                {tab.label}
              </button>
            ))}
          </div>

          {/* Horizontal Scrollable Presets Strip */}
          <div className="flex gap-2 overflow-x-auto pb-1 scrollbar-none">
            {EQ_PRESETS.filter((p) => p.category === "Listening").map((preset) => {
              const active = prefs.eqEnabled && prefs.eqPreset === preset.name;
              return (
                <button
                  key={preset.name}
                  type="button"
                  onClick={() => applyPreset(preset)}
                  className={`shrink-0 px-3.5 py-1.5 rounded-full text-xs font-medium border transition-colors ${
                    active
                      ? "bg-[#FAFAFA] text-[#09090B] border-[#FAFAFA]"
                      : "bg-[#09090B] text-[#A1A1AA] border-white/[0.08] hover:text-[#FAFAFA] hover:border-white/[0.16]"
                  }`}
                >
                  {preset.name}
                </button>
              );
            })}
          </div>

          {/* TAB 1: INTERACTIVE SVG FREQUENCY RESPONSE CURVE */}
          {eqTab === "graph" && (
            <div className="space-y-3">
              <div className="rounded-2xl bg-[#09090B] border border-white/[0.08] p-3 sm:p-4">
                <div className="flex items-center justify-between mb-2 px-1">
                  <span className="font-mono-tech text-[10px] uppercase tracking-[0.16em] text-[#71717A]">
                    Frequency Response
                  </span>
                  <span className="font-mono-tech text-[11px] text-[#A1A1AA]">
                    {DSP_FREQS_HZ[selectedNodeIdx] >= 1000
                      ? `${DSP_FREQS_HZ[selectedNodeIdx] / 1000} kHz`
                      : `${DSP_FREQS_HZ[selectedNodeIdx]} Hz`}{" "}
                    · {(prefs.eqBands[selectedNodeIdx] ?? 0) > 0 ? "+" : ""}
                    {(prefs.eqBands[selectedNodeIdx] ?? 0).toFixed(1)} dB
                  </span>
                </div>

                <svg
                  viewBox="0 0 600 180"
                  className={`w-full h-44 sm:h-52 select-none transition-opacity ${
                    prefs.eqEnabled ? "opacity-100" : "opacity-50"
                  }`}
                >
                  <defs>
                    <linearGradient id="eqAreaGrad" x1="0" y1="0" x2="0" y2="1">
                      <stop offset="0%" stopColor="#FAFAFA" stopOpacity="0.22" />
                      <stop offset="100%" stopColor="#FAFAFA" stopOpacity="0.0" />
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
                              : "rgba(255,255,255,0.06)"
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
                    { hz: 32, label: "32" },
                    { hz: 64, label: "64" },
                    { hz: 125, label: "125" },
                    { hz: 250, label: "250" },
                    { hz: 500, label: "500" },
                    { hz: 1000, label: "1k" },
                    { hz: 2000, label: "2k" },
                    { hz: 4000, label: "4k" },
                    { hz: 8000, label: "8k" },
                    { hz: 16000, label: "16k" },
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
                          stroke="rgba(255,255,255,0.05)"
                          strokeWidth="1"
                        />
                        <text
                          x={x}
                          y={172}
                          textAnchor="middle"
                          className="fill-[#71717A] text-[9px] font-mono"
                        >
                          {g.label}
                        </text>
                      </g>
                    );
                  })}

                  {/* Curve Fill & Stroke */}
                  <path d={curveGeometry.areaPath} fill="url(#eqAreaGrad)" />
                  <path
                    d={curveGeometry.linePath}
                    fill="none"
                    stroke="#FAFAFA"
                    strokeWidth="2.2"
                    strokeLinecap="round"
                  />

                  {/* Interactive Band Nodes */}
                  {curveGeometry.pts.map((pt) => {
                    const selected = pt.idx === selectedNodeIdx;
                    return (
                      <g
                        key={pt.idx}
                        className="cursor-pointer"
                        onClick={() => setSelectedNodeIdx(pt.idx)}
                      >
                        <circle cx={pt.x} cy={pt.y} r="10" fill="transparent" />
                        <circle
                          cx={pt.x}
                          cy={pt.y}
                          r={selected ? 5.5 : 3.5}
                          fill={selected ? "#FAFAFA" : "#161618"}
                          stroke="#FAFAFA"
                          strokeWidth={selected ? 2 : 1.5}
                        />
                      </g>
                    );
                  })}
                </svg>
              </div>

              {/* Selected Node Fine-Tuning + Preamp */}
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div className="rounded-2xl bg-[#09090B] border border-white/[0.08] p-4 space-y-2">
                  <div className="flex items-center justify-between text-xs">
                    <span className="text-[#A1A1AA]">
                      Selected Node (
                      {DSP_FREQS_HZ[selectedNodeIdx] >= 1000
                        ? `${DSP_FREQS_HZ[selectedNodeIdx] / 1000} kHz`
                        : `${DSP_FREQS_HZ[selectedNodeIdx]} Hz`}
                      )
                    </span>
                    <span className="font-mono-tech text-[#FAFAFA]">
                      {(prefs.eqBands[selectedNodeIdx] ?? 0) > 0 ? "+" : ""}
                      {(prefs.eqBands[selectedNodeIdx] ?? 0).toFixed(1)} dB
                    </span>
                  </div>
                  <input
                    type="range"
                    min={-12}
                    max={12}
                    step={0.5}
                    value={prefs.eqBands[selectedNodeIdx] ?? 0}
                    onChange={(e) =>
                      updateDspBand(selectedNodeIdx, Number(e.target.value))
                    }
                    className="w-full accent-[#FAFAFA] cursor-pointer"
                  />
                </div>

                <div className="rounded-2xl bg-[#09090B] border border-white/[0.08] p-4 space-y-2">
                  <div className="flex items-center justify-between text-xs">
                    <span className="text-[#A1A1AA]">Preamp Gain</span>
                    <span className="font-mono-tech text-[#FAFAFA]">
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
                    className="w-full accent-[#FAFAFA] cursor-pointer"
                  />
                </div>
              </div>
            </div>
          )}

          {/* TAB 2: 10-BAND VERTICAL SLIDERS */}
          {eqTab === "bands" && (
            <div
              className={`rounded-2xl bg-[#09090B] border border-white/[0.08] p-4 transition-opacity ${
                prefs.eqEnabled ? "opacity-100" : "opacity-55"
              }`}
            >
              <div className="grid grid-cols-5 sm:grid-cols-10 gap-y-4 gap-x-1">
                {UI_TEN_BANDS.map((band) => {
                  const val = prefs.eqBands[band.dspIndex] ?? 0;
                  return (
                    <div
                      key={band.label}
                      className="flex flex-col items-center gap-2 py-1"
                    >
                      <span className="font-mono-tech text-[10px] text-[#FAFAFA]">
                        {val > 0 ? `+${val.toFixed(1)}` : val.toFixed(1)}
                      </span>
                      <div className="h-28 sm:h-32 flex items-center justify-center">
                        <input
                          type="range"
                          min={-12}
                          max={12}
                          step={0.5}
                          value={val}
                          aria-label={`${band.label} band`}
                          onChange={(e) =>
                            updateTenBand(band.dspIndex, Number(e.target.value))
                          }
                          className="w-24 sm:w-28 -rotate-90 accent-[#FAFAFA] cursor-pointer"
                        />
                      </div>
                      <span className="font-mono-tech text-[10px] text-[#71717A] whitespace-nowrap">
                        {band.label}
                      </span>
                    </div>
                  );
                })}
              </div>
            </div>
          )}

          {/* TAB 3: AUTOEQ TARGET CURVES */}
          {eqTab === "autoeq" && (
            <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
              {autoEqPresets.map((preset) => {
                const active = prefs.eqEnabled && prefs.eqPreset === preset.name;
                return (
                  <button
                    key={preset.name}
                    type="button"
                    onClick={() => applyPreset(preset)}
                    className={`text-left p-4 rounded-2xl border transition-all ${
                      active
                        ? "bg-[#1F1F23] border-[#FAFAFA]/40"
                        : "bg-[#09090B] border-white/[0.08] hover:border-white/[0.16]"
                    }`}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-sm font-semibold text-[#FAFAFA]">
                        {preset.name}
                      </span>
                      {active && <Check className="w-4 h-4 text-[#FAFAFA]" />}
                    </div>
                    <p className="text-xs text-[#A1A1AA] mt-1.5 leading-relaxed">
                      {preset.subtitle}
                    </p>
                  </button>
                );
              })}
            </div>
          )}
        </section>
      )}

      {/* MODULE 2: AUDIO FX */}
      {activeModule === "fx" && (
        <section className="space-y-4">
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
            {/* REVERB CARD */}
            <div className="rounded-2xl bg-[#161618] border border-white/[0.08] p-5 space-y-4">
              <div className="flex items-center justify-between gap-3">
                <div className="flex items-center gap-2.5">
                  <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#09090B] border border-white/[0.08] text-[#FAFAFA]">
                    <Sparkles className="w-4 h-4" />
                  </span>
                  <div>
                    <h3 className="text-base font-semibold text-[#FAFAFA]">
                      Reverb
                    </h3>
                    <p className="text-xs text-[#A1A1AA]">
                      Acoustic room &amp; hall reflections
                    </p>
                  </div>
                </div>
                <TogglePill
                  checked={prefs.reverbEnabled}
                  onChange={() =>
                    updateSpatial({ reverbEnabled: !prefs.reverbEnabled })
                  }
                  label="Toggle Reverb"
                />
              </div>

              {/* Reverb Presets */}
              <div className="flex flex-wrap gap-1.5">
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
                      className={`px-3 py-1 rounded-full text-xs font-medium border transition-colors ${
                        active
                          ? "bg-[#FAFAFA] text-[#09090B] border-[#FAFAFA]"
                          : "bg-[#09090B] text-[#A1A1AA] border-white/[0.08] hover:text-[#FAFAFA]"
                      }`}
                    >
                      {rp.name}
                    </button>
                  );
                })}
              </div>

              {/* Mix / Room Size / Damping Sliders */}
              <div className="space-y-3 pt-1">
                {[
                  {
                    label: "Mix",
                    value: prefs.reverbMixPct,
                    max: 80,
                    onChange: (v: number) => updateSpatial({ reverbMixPct: v }),
                  },
                  {
                    label: "Room Size",
                    value: prefs.reverbRoomPct,
                    max: 100,
                    onChange: (v: number) => updateSpatial({ reverbRoomPct: v }),
                  },
                  {
                    label: "Damping",
                    value: prefs.reverbDampPct,
                    max: 100,
                    onChange: (v: number) => updateSpatial({ reverbDampPct: v }),
                  },
                ].map((s) => (
                  <div key={s.label} className="space-y-1">
                    <div className="flex items-center justify-between text-xs">
                      <span className="text-[#A1A1AA]">{s.label}</span>
                      <span className="font-mono-tech text-[#FAFAFA]">
                        {s.value}%
                      </span>
                    </div>
                    <input
                      type="range"
                      min={0}
                      max={s.max}
                      value={s.value}
                      disabled={!prefs.reverbEnabled}
                      onChange={(e) => s.onChange(Number(e.target.value))}
                      className="w-full accent-[#FAFAFA] disabled:opacity-40 cursor-pointer"
                    />
                  </div>
                ))}
              </div>
            </div>

            {/* 8D AUDIO CARD */}
            <div className="rounded-2xl bg-[#161618] border border-white/[0.08] p-5 space-y-4">
              <div className="flex items-center justify-between gap-3">
                <div className="flex items-center gap-2.5">
                  <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#09090B] border border-white/[0.08] text-[#FAFAFA]">
                    <Headphones className="w-4 h-4" />
                  </span>
                  <div>
                    <h3 className="text-base font-semibold text-[#FAFAFA]">
                      8D Audio
                    </h3>
                    <p className="text-xs text-[#A1A1AA]">
                      360° circular orbit panning
                    </p>
                  </div>
                </div>
                <TogglePill
                  checked={prefs.eightDEnabled}
                  onChange={() =>
                    updateSpatial({ eightDEnabled: !prefs.eightDEnabled })
                  }
                  label="Toggle 8D Audio"
                />
              </div>

              {/* Circular Radar / Headphone SVG Visual */}
              <div className="flex items-center justify-center py-2 rounded-xl bg-[#09090B] border border-white/[0.06]">
                <svg viewBox="0 0 180 96" className="h-24 w-44">
                  <circle
                    cx="90"
                    cy="48"
                    r="38"
                    fill="none"
                    stroke="rgba(255,255,255,0.07)"
                    strokeDasharray="3 3"
                  />
                  <circle
                    cx="90"
                    cy="48"
                    r="24"
                    fill="none"
                    stroke="rgba(255,255,255,0.12)"
                  />
                  {/* Listener Head */}
                  <circle
                    cx="90"
                    cy="48"
                    r="11"
                    fill="#161618"
                    stroke="#FAFAFA"
                    strokeWidth="1.5"
                  />
                  <path d="M86 38 L90 32 L94 38" fill="none" stroke="#FAFAFA" strokeWidth="1.5" />
                  {/* Orbiting Sound Source */}
                  <circle
                    cx={90 + Math.cos(prefs.eightDSpeedHz * 8) * (18 + prefs.eightDDepthPct * 0.2)}
                    cy={48 + Math.sin(prefs.eightDSpeedHz * 8) * (18 + prefs.eightDDepthPct * 0.2)}
                    r="4.5"
                    fill={prefs.eightDEnabled ? "#34D399" : "#52525B"}
                  />
                </svg>
              </div>

              {/* Chill / Balanced / Extreme Presets */}
              <div className="flex flex-wrap gap-1.5">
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
                      className={`px-3.5 py-1 rounded-full text-xs font-medium border transition-colors ${
                        active
                          ? "bg-[#FAFAFA] text-[#09090B] border-[#FAFAFA]"
                          : "bg-[#09090B] text-[#A1A1AA] border-white/[0.08] hover:text-[#FAFAFA]"
                      }`}
                    >
                      {p.name}
                    </button>
                  );
                })}
              </div>

              {/* Speed & Depth Sliders */}
              <div className="space-y-3 pt-1">
                <div className="space-y-1">
                  <div className="flex items-center justify-between text-xs">
                    <span className="text-[#A1A1AA]">Orbit Speed</span>
                    <span className="font-mono-tech text-[#FAFAFA]">
                      {prefs.eightDSpeedHz.toFixed(2)} Hz
                    </span>
                  </div>
                  <input
                    type="range"
                    min={0.05}
                    max={0.5}
                    step={0.01}
                    value={prefs.eightDSpeedHz}
                    disabled={!prefs.eightDEnabled}
                    onChange={(e) =>
                      updateSpatial({ eightDSpeedHz: Number(e.target.value) })
                    }
                    className="w-full accent-[#FAFAFA] disabled:opacity-40 cursor-pointer"
                  />
                </div>
                <div className="space-y-1">
                  <div className="flex items-center justify-between text-xs">
                    <span className="text-[#A1A1AA]">Depth</span>
                    <span className="font-mono-tech text-[#FAFAFA]">
                      {prefs.eightDDepthPct}%
                    </span>
                  </div>
                  <input
                    type="range"
                    min={10}
                    max={100}
                    value={prefs.eightDDepthPct}
                    disabled={!prefs.eightDEnabled}
                    onChange={(e) =>
                      updateSpatial({ eightDDepthPct: Number(e.target.value) })
                    }
                    className="w-full accent-[#FAFAFA] disabled:opacity-40 cursor-pointer"
                  />
                </div>
              </div>
            </div>
          </div>

          {/* 3D SPATIAL / CROSSFEED + MONO */}
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
            <div className="rounded-2xl bg-[#161618] border border-white/[0.08] p-5 space-y-4">
              <div className="flex items-center justify-between gap-3">
                <div>
                  <h3 className="text-base font-semibold text-[#FAFAFA]">
                    3D Spatial &amp; Crossfeed
                  </h3>
                  <p className="text-xs text-[#A1A1AA]">
                    Widens stereo soundstage around your headphones
                  </p>
                </div>
                <TogglePill
                  checked={prefs.wideningEnabled}
                  onChange={() =>
                    updateSpatial({ wideningEnabled: !prefs.wideningEnabled })
                  }
                  label="Toggle 3D Spatial"
                />
              </div>

              <div className="flex items-center justify-center py-2 rounded-xl bg-[#09090B] border border-white/[0.06]">
                <svg viewBox="0 0 180 72" className="h-16 w-44">
                  <circle cx="64" cy="36" r="3.5" fill="#60A5FA" />
                  <circle cx="116" cy="36" r="3.5" fill="#F472B6" />
                  <path
                    d="M64 36 Q90 12 116 36"
                    fill="none"
                    stroke="rgba(255,255,255,0.22)"
                    strokeDasharray="3 3"
                  />
                  <circle
                    cx="90"
                    cy="38"
                    r="11"
                    fill="#161618"
                    stroke="#FAFAFA"
                    strokeWidth="1.5"
                  />
                  <path d="M86 28 L90 22 L94 28" fill="none" stroke="#FAFAFA" strokeWidth="1.5" />
                </svg>
              </div>

              <div className="space-y-1">
                <div className="flex items-center justify-between text-xs">
                  <span className="text-[#A1A1AA]">Soundstage Width</span>
                  <span className="font-mono-tech text-[#FAFAFA]">
                    {prefs.widening3dPct}%
                  </span>
                </div>
                <input
                  type="range"
                  min={0}
                  max={100}
                  value={prefs.widening3dPct}
                  disabled={!prefs.wideningEnabled}
                  onChange={(e) =>
                    updateSpatial({ widening3dPct: Number(e.target.value) })
                  }
                  className="w-full accent-[#FAFAFA] disabled:opacity-40 cursor-pointer"
                />
              </div>
            </div>

            <div className="rounded-2xl bg-[#161618] border border-white/[0.08] p-5 flex items-center justify-between gap-4">
              <div className="flex items-center gap-3 min-w-0">
                <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-[#09090B] border border-white/[0.08] text-[#FAFAFA]">
                  <Volume2 className="w-4 h-4" />
                </span>
                <div className="min-w-0">
                  <h3 className="text-base font-semibold text-[#FAFAFA]">
                    Mono Audio
                  </h3>
                  <p className="text-xs text-[#A1A1AA] mt-0.5">
                    Sum left and right channels for single-ear listening
                  </p>
                </div>
              </div>
              <TogglePill
                checked={prefs.monoEnabled}
                onChange={() => updateSpatial({ monoEnabled: !prefs.monoEnabled })}
                label="Toggle Mono Audio"
              />
            </div>
          </div>
        </section>
      )}

      {/* MODULE 3: TRANSITION (CROSSMIX) */}
      {activeModule === "transition" && (
        <section className="rounded-2xl bg-[#161618] border border-white/[0.08] p-5 sm:p-6 space-y-5">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 className="type-heading text-lg font-semibold text-[#FAFAFA]">
                Transition &amp; CrossMix
              </h2>
              <p className="text-xs text-[#A1A1AA]">
                Choose how tracks blend or flow seamlessly from one to the next
              </p>
            </div>

            {/* Off / CrossMix / Gapless Pills */}
            <div className="inline-flex items-center gap-1 rounded-full bg-[#09090B] border border-white/[0.08] p-1">
              {(
                [
                  { id: "off", label: "Off" },
                  { id: "crossmix", label: "CrossMix" },
                  { id: "gapless", label: "Gapless" },
                ] as const
              ).map((m) => (
                <button
                  key={m.id}
                  type="button"
                  onClick={() => {
                    if (m.id === "off") updateMix(false, 0);
                    else if (m.id === "gapless") updateMix(true, 0);
                    else updateMix(true, prefs.crossfadeSec > 0 ? prefs.crossfadeSec : 6);
                  }}
                  className={`px-4 py-1.5 rounded-full text-xs font-medium transition-colors ${
                    transitionMode === m.id
                      ? "bg-[#FAFAFA] text-[#09090B]"
                      : "text-[#A1A1AA] hover:text-[#FAFAFA]"
                  }`}
                >
                  {m.label}
                </button>
              ))}
            </div>
          </div>

          {/* Dual-Waveform SVG Visual */}
          <div className="rounded-2xl bg-[#09090B] border border-white/[0.08] p-4">
            <svg viewBox="0 0 560 110" className="w-full h-28">
              {/* Track A & Track B bars */}
              {Array.from({ length: 44 }).map((_, i) => {
                const x = 18 + i * 12;
                const amp = 14 + Math.abs(Math.sin(i * 0.65)) * 28;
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
                        ? "#FAFAFA"
                        : "rgba(255,255,255,0.35)"
                    }
                    strokeWidth="2.5"
                    strokeLinecap="round"
                  />
                );
              })}
              {/* Crossfade Envelope Curves */}
              <path
                d="M 18 18 L 190 18 C 250 18, 310 92, 370 92 L 542 92"
                fill="none"
                stroke="#FAFAFA"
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

          {/* Short / Medium / Long Length Pills + Fine Slider */}
          <div className="rounded-2xl bg-[#09090B] border border-white/[0.08] p-4 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <span className="text-xs font-medium text-[#FAFAFA]">
                CrossMix Length
              </span>
              <div className="flex items-center gap-1.5">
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
                      className={`px-3 py-1 rounded-full text-xs font-medium border transition-colors ${
                        active
                          ? "bg-[#FAFAFA] text-[#09090B] border-[#FAFAFA]"
                          : "bg-[#161618] text-[#A1A1AA] border-white/[0.08] hover:text-[#FAFAFA]"
                      }`}
                    >
                      {opt.label} ({opt.sec}s)
                    </button>
                  );
                })}
              </div>
            </div>

            <div className="flex items-center gap-3">
              <input
                type="range"
                min={0}
                max={12}
                step={1}
                value={prefs.crossfadeSec}
                onChange={(e) => updateMix(prefs.gapless, Number(e.target.value))}
                className="flex-1 accent-[#FAFAFA] cursor-pointer"
              />
              <span className="font-mono-tech text-xs text-[#FAFAFA] w-10 text-right">
                {prefs.crossfadeSec === 0 ? "0s" : `${prefs.crossfadeSec}s`}
              </span>
            </div>
          </div>
        </section>
      )}

      {/* MODULE 4: AUDIO QUALITY */}
      {activeModule === "quality" && (
        <section className="rounded-2xl bg-[#161618] border border-white/[0.08] p-5 sm:p-6 space-y-4">
          <div className="flex items-center gap-3">
            <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-[#09090B] border border-white/[0.08] text-[#FAFAFA]">
              <AudioLines className="w-4 h-4" />
            </span>
            <div>
              <h2 className="type-heading text-lg font-semibold text-[#FAFAFA]">
                Audio Quality
              </h2>
              <p className="text-xs text-[#A1A1AA]">
                Select preferred streaming bitrate tier
              </p>
            </div>
          </div>

          <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
            {QUALITY_CARDS.map((card) => {
              const selected = prefs.qualityMode === card.id;
              return (
                <button
                  key={card.id}
                  type="button"
                  onClick={() => updateQuality(card.id)}
                  className={`text-left p-4 rounded-2xl border transition-all ${
                    selected
                      ? "bg-[#1F1F23] border-[#FAFAFA]/40"
                      : "bg-[#09090B] border-white/[0.08] hover:border-white/[0.16]"
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-sm font-semibold text-[#FAFAFA]">
                      {card.title}
                    </span>
                    <span
                      className={`font-mono-tech px-2.5 py-0.5 rounded-full text-[11px] ${
                        selected
                          ? "bg-[#FAFAFA] text-[#09090B] font-semibold"
                          : "bg-[#161618] text-[#A1A1AA] border border-white/[0.08]"
                      }`}
                    >
                      {card.spec}
                    </span>
                  </div>
                  <p className="text-xs text-[#A1A1AA] mt-2 leading-relaxed">
                    {card.description}
                  </p>
                  {selected && (
                    <div className="flex items-center gap-1 text-[11px] font-medium text-[#FAFAFA] mt-3">
                      <Check className="w-3.5 h-3.5" />
                      Active
                    </div>
                  )}
                </button>
              );
            })}
          </div>
        </section>
      )}
    </div>
  );
}
