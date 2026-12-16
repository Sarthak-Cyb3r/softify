import React, { useEffect, useState } from "react";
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

const EQ_FREQUENCIES = [
  "32 Hz",
  "64 Hz",
  "125 Hz",
  "250 Hz",
  "500 Hz",
  "1 kHz",
  "2 kHz",
  "4 kHz",
  "6 kHz",
  "8 kHz",
  "10 kHz",
  "12 kHz",
  "14 kHz",
  "16 kHz",
];

const EQ_PRESETS: EqPreset[] = [
  {
    name: "Flat",
    category: "Listening",
    subtitle: "Uncolored, neutral reference response.",
    bands: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
  },
  {
    name: "Harman Over-Ear",
    category: "AutoEQ Target",
    subtitle: "Harman 2018 over-ear target with natural sub-bass lift and upper-mid clarity.",
    bands: [4.0, 4.5, 2.5, -0.5, -1.0, 0.0, 2.0, 3.5, 2.5, 1.5, 1.0, 0.5, 0.0, -0.5],
  },
  {
    name: "Harman IEM",
    category: "AutoEQ Target",
    subtitle: "Harman in-ear target tuned for deep bass seal and crisp vocal articulation.",
    bands: [5.5, 5.0, 2.0, -1.0, -1.5, 0.0, 2.5, 4.0, 3.0, 1.5, 1.0, 0.5, -0.5, -1.0],
  },
  {
    name: "Studio Neutral",
    category: "AutoEQ Target",
    subtitle: "Balanced reference curve for critical listening and acoustic detail.",
    bands: [0.5, 0.5, 0.0, -0.5, 0.0, 0.5, 1.5, 2.0, 1.5, 1.0, 0.5, 0.5, 0.0, 0.0],
  },
  {
    name: "Warm Analog",
    category: "Listening",
    subtitle: "Rich low-end body with softened upper-treble edges.",
    bands: [2.5, 3.0, 2.5, 1.5, 0.5, 0.0, -0.5, 0.5, 1.0, 1.0, 0.5, 0.0, -0.5, -1.0],
  },
  {
    name: "Late Night",
    category: "Listening",
    subtitle: "Gentle bass and presence contour for low-volume evening sessions.",
    bands: [3.0, 2.5, 1.5, 0.0, -1.0, -1.0, 0.0, 1.0, 1.5, 1.0, 0.5, 0.0, -0.5, -1.0],
  },
  {
    name: "Vocal Presence",
    category: "Listening",
    subtitle: "Brings lead vocals and acoustic instruments forward in the mix.",
    bands: [-2.0, -1.5, -1.0, 0.0, 1.5, 3.0, 3.5, 3.0, 2.0, 1.0, 0.5, 0.0, 0.0, 0.0],
  },
  {
    name: "Deep Bass",
    category: "Listening",
    subtitle: "Full sub-bass weight without clouding the midrange.",
    bands: [6.0, 5.5, 4.0, 2.5, 1.0, 0.0, -0.5, 0.0, 0.5, 1.0, 1.5, 1.0, 0.5, 0.0],
  },
];

const QUALITY_CARDS: {
  id: QualityMode;
  title: string;
  spec: string;
  description: string;
}[] = [
  {
    id: "high",
    title: "High Quality",
    spec: "320 kbps",
    description: "Rich detail and wide dynamic range for home listening.",
  },
  {
    id: "balanced",
    title: "Balanced",
    spec: "192 kbps",
    description: "Warm clarity with smooth streaming on everyday connections.",
  },
  {
    id: "saver",
    title: "Data Saver",
    spec: "96 kbps",
    description: "Lightweight streaming when bandwidth is limited.",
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
  eightDSpeedHz: 0.15,
  eightDDepthPct: 50,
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
            typeof v === "number" ? Math.max(-12, Math.min(12, v)) : 0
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

export function SoundLabView({ formatReport, onShowToast }: SoundLabViewProps) {
  const [prefs, setPrefs] = useState<SoundLabPrefs>(() => loadSoundLabPrefs());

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

  const updateBand = (index: number, gainDb: number) => {
    const updatedBands = [...prefs.eqBands];
    updatedBands[index] = gainDb;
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
          : "Standard Quality · "
      }${formatSampleRate(formatReport.output_sample_rate_hz)}`
    : null;

  const activePresetMeta = EQ_PRESETS.find((p) => p.name === prefs.eqPreset);
  const autoEqPresets = EQ_PRESETS.filter((p) => p.category === "AutoEQ Target");
  const listeningPresets = EQ_PRESETS.filter((p) => p.category === "Listening");

  return (
    <div className="sf-view-enter mx-auto max-w-6xl space-y-7 px-4 sm:px-6 py-6 sm:py-7 pb-16">
      {/* Header */}
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p className="type-meta text-[11px] uppercase tracking-[0.18em] text-[var(--sf-accent)]">
            Acoustic Tuning
          </p>
          <h1 className="type-editorial text-3xl sm:text-4xl font-semibold text-[var(--sf-text-primary)] mt-1">
            Sound Lab
          </h1>
        </div>

        {activeOutputLabel && (
          <div className="inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full bg-[var(--sf-surface-pill)] border border-[var(--sf-border-subtle)] text-xs text-[var(--sf-text-secondary)] self-start sm:self-auto max-w-full">
            <span className="w-2 h-2 rounded-full bg-[var(--sf-success)] shrink-0" />
            <span className="type-meta text-[var(--sf-text-primary)] shrink-0">
              {activeOutputLabel}
            </span>
            {formatReport?.output_device && (
              <span className="text-[var(--sf-text-muted)] truncate max-w-[160px] sm:max-w-[200px]">
                · {formatReport.output_device}
              </span>
            )}
          </div>
        )}
      </div>

      {/* SECTION 1: AUDIO QUALITY & TRANSITIONS */}
      <section className="rounded-[26px] bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 sm:p-6 space-y-5">
        <div className="flex items-center gap-2.5">
          <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-2xl bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)]">
            <AudioLines className="w-4.5 h-4.5" />
          </span>
          <div className="min-w-0">
            <h2 className="type-heading text-base sm:text-lg font-semibold text-[var(--sf-text-primary)]">
              Audio Quality &amp; Transitions
            </h2>
            <p className="type-body text-xs text-[var(--sf-text-secondary)]">
              Choose streaming fidelity and how tracks blend together
            </p>
          </div>
        </div>

        {/* 3 Tactile Quality Cards */}
        <div className="grid grid-cols-1 md:grid-cols-3 gap-3.5">
          {QUALITY_CARDS.map((card) => {
            const selected = prefs.qualityMode === card.id;
            return (
              <button
                key={card.id}
                type="button"
                onClick={() => updateQuality(card.id)}
                className={`text-left p-4 rounded-[20px] border transition-all ${
                  selected
                    ? "bg-[var(--sf-bg-accent-soft)] border-[var(--sf-accent)]/70"
                    : "bg-[var(--sf-bg-elevated)] border-[var(--sf-border-subtle)] hover:border-[var(--sf-border-strong)]"
                }`}
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="text-sm font-semibold text-[var(--sf-text-primary)]">
                    {card.title}
                  </span>
                  <span
                    className={`type-meta px-2.5 py-0.5 rounded-full text-[11px] ${
                      selected
                        ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] font-semibold"
                        : "bg-[var(--sf-surface-pill)] text-[var(--sf-text-secondary)]"
                    }`}
                  >
                    {card.spec}
                  </span>
                </div>
                <p className="type-body text-xs text-[var(--sf-text-secondary)] mt-2 leading-relaxed">
                  {card.description}
                </p>
                {selected && (
                  <div className="flex items-center gap-1 text-[11px] font-medium text-[var(--sf-accent)] mt-3">
                    <Check className="w-3.5 h-3.5" />
                    Active
                  </div>
                )}
              </button>
            );
          })}
        </div>

        {/* Gapless & Smooth Crossfade */}
        <div className="grid grid-cols-1 md:grid-cols-2 gap-3.5 pt-3 border-t border-[var(--sf-border-subtle)]">
          <div className="flex items-center justify-between gap-4 p-4 rounded-[20px] bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)]">
            <div className="min-w-0">
              <p className="text-sm font-medium text-[var(--sf-text-primary)]">
                Gapless Playback
              </p>
              <p className="type-body text-xs text-[var(--sf-text-secondary)] mt-0.5">
                Seamless album flow with zero silence between tracks
              </p>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={prefs.gapless}
              onClick={() => updateMix(!prefs.gapless, prefs.crossfadeSec)}
              className={`w-11 h-6 rounded-full p-0.5 transition-colors shrink-0 ${
                prefs.gapless
                  ? "bg-[var(--sf-accent)]"
                  : "bg-[var(--sf-border-strong)]"
              }`}
            >
              <span
                className={`block w-5 h-5 rounded-full bg-[var(--sf-bg-base)] transition-transform ${
                  prefs.gapless ? "translate-x-5" : "translate-x-0"
                }`}
              />
            </button>
          </div>

          <div className="p-4 rounded-[20px] bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] space-y-2.5">
            <div className="flex items-center justify-between">
              <span className="text-sm font-medium text-[var(--sf-text-primary)]">
                Smooth Crossfade
              </span>
              <span className="type-meta text-xs text-[var(--sf-accent)]">
                {prefs.crossfadeSec === 0 ? "Off" : `${prefs.crossfadeSec}s`}
              </span>
            </div>
            <input
              type="range"
              min={0}
              max={12}
              step={1}
              value={prefs.crossfadeSec}
              onChange={(e) => updateMix(prefs.gapless, Number(e.target.value))}
              className="w-full accent-[var(--sf-accent)] cursor-pointer"
            />
            <div className="type-meta flex justify-between text-[10px] text-[var(--sf-text-muted)]">
              <span>0s</span>
              <span>6s</span>
              <span>12s</span>
            </div>
          </div>
        </div>
      </section>

      {/* SECTION 2: EQUALIZER & AUTOEQ TARGETS */}
      <section className="rounded-[26px] bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-5 sm:p-6 space-y-5">
        {/* EQ Header + Master Toggle */}
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div className="flex items-center gap-2.5 min-w-0">
            <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-2xl bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)]">
              <Sliders className="w-4.5 h-4.5" />
            </span>
            <div className="min-w-0">
              <h2 className="type-heading text-base sm:text-lg font-semibold text-[var(--sf-text-primary)]">
                Equalizer &amp; AutoEQ Curves
              </h2>
              <p className="type-body text-xs text-[var(--sf-text-secondary)]">
                {activePresetMeta
                  ? activePresetMeta.subtitle
                  : "Custom 14-band acoustic curve"}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2.5">
            <button
              type="button"
              onClick={() => applyPreset(EQ_PRESETS[0])}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full text-xs text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)] bg-[var(--sf-surface-pill)] border border-[var(--sf-border-subtle)]"
            >
              <RotateCcw className="w-3.5 h-3.5" />
              Reset
            </button>
            <button
              type="button"
              role="switch"
              aria-checked={prefs.eqEnabled}
              onClick={() => toggleEq(!prefs.eqEnabled)}
              className={`inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full text-xs font-medium border transition-colors ${
                prefs.eqEnabled
                  ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] border-[var(--sf-accent)]"
                  : "bg-[var(--sf-surface-pill)] text-[var(--sf-text-secondary)] border-[var(--sf-border-subtle)]"
              }`}
            >
              {prefs.eqEnabled ? "EQ Active" : "EQ Bypassed"}
            </button>
          </div>
        </div>

        {/* AutoEQ Target Curves + Listening Presets */}
        <div className="space-y-3">
          <div className="space-y-1.5">
            <p className="type-meta text-[10px] uppercase tracking-[0.16em] text-[var(--sf-text-muted)]">
              AutoEQ Target Curves
            </p>
            <div className="flex flex-wrap gap-2">
              {autoEqPresets.map((preset) => {
                const active = prefs.eqEnabled && prefs.eqPreset === preset.name;
                return (
                  <button
                    key={preset.name}
                    type="button"
                    onClick={() => applyPreset(preset)}
                    className={`px-3.5 py-1.5 rounded-full text-xs font-medium border transition-colors ${
                      active
                        ? "bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)] border-[var(--sf-accent)]/60"
                        : "bg-[var(--sf-surface-pill)] text-[var(--sf-text-secondary)] border-[var(--sf-border-subtle)] hover:text-[var(--sf-text-primary)]"
                    }`}
                  >
                    {preset.name}
                  </button>
                );
              })}
            </div>
          </div>

          <div className="space-y-1.5">
            <p className="type-meta text-[10px] uppercase tracking-[0.16em] text-[var(--sf-text-muted)]">
              Listening Presets
            </p>
            <div className="flex flex-wrap gap-2">
              {listeningPresets.map((preset) => {
                const active = prefs.eqEnabled && prefs.eqPreset === preset.name;
                return (
                  <button
                    key={preset.name}
                    type="button"
                    onClick={() => applyPreset(preset)}
                    className={`px-3.5 py-1.5 rounded-full text-xs font-medium border transition-colors ${
                      active
                        ? "bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)] border-[var(--sf-accent)]/60"
                        : "bg-[var(--sf-surface-pill)] text-[var(--sf-text-secondary)] border-[var(--sf-border-subtle)] hover:text-[var(--sf-text-primary)]"
                    }`}
                  >
                    {preset.name}
                  </button>
                );
              })}
            </div>
          </div>
        </div>

        {/* 14-Band Vertical Sliders */}
        <div
          className={`p-3.5 sm:p-4 rounded-[20px] bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] transition-opacity ${
            prefs.eqEnabled ? "opacity-100" : "opacity-60"
          }`}
        >
          <div className="grid grid-cols-7 lg:grid-cols-14 gap-y-4 gap-x-1">
            {EQ_FREQUENCIES.map((freq, idx) => {
              const val = prefs.eqBands[idx] ?? 0;
              return (
                <div
                  key={freq}
                  className="flex flex-col items-center gap-2 py-1"
                >
                  <span className="type-meta text-[10px] text-[var(--sf-accent)]">
                    {val > 0 ? `+${val.toFixed(1)}` : val.toFixed(1)}
                  </span>
                  <div className="h-28 sm:h-32 flex items-center justify-center">
                    <input
                      type="range"
                      min={-12}
                      max={12}
                      step={0.5}
                      value={val}
                      aria-label={`${freq} band`}
                      onChange={(e) => updateBand(idx, Number(e.target.value))}
                      className="w-24 sm:w-28 -rotate-90 accent-[var(--sf-accent)] cursor-pointer"
                    />
                  </div>
                  <span className="type-meta text-[10px] text-[var(--sf-text-muted)] whitespace-nowrap">
                    {freq}
                  </span>
                </div>
              );
            })}
          </div>
        </div>

        {/* Spatial Room Controls */}
        <div className="pt-3 border-t border-[var(--sf-border-subtle)] space-y-4">
          <div className="flex items-center gap-2">
            <Headphones className="w-4 h-4 text-[var(--sf-accent)]" />
            <h3 className="type-heading text-sm font-semibold text-[var(--sf-text-primary)]">
              Spatial Room
            </h3>
          </div>

          <div className="grid grid-cols-1 md:grid-cols-2 gap-3.5">
            {/* 3D Soundstage */}
            <div className="p-4 rounded-[20px] bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] space-y-3">
              <div className="flex items-center justify-between gap-3">
                <div className="min-w-0">
                  <p className="text-sm font-medium text-[var(--sf-text-primary)]">
                    3D Soundstage
                  </p>
                  <p className="type-body text-xs text-[var(--sf-text-secondary)]">
                    Gently widens stereo depth around your headphones
                  </p>
                </div>
                <button
                  type="button"
                  role="switch"
                  aria-checked={prefs.wideningEnabled}
                  onClick={() =>
                    updateSpatial({ wideningEnabled: !prefs.wideningEnabled })
                  }
                  className={`w-10 h-5 rounded-full p-0.5 transition-colors shrink-0 ${
                    prefs.wideningEnabled
                      ? "bg-[var(--sf-accent)]"
                      : "bg-[var(--sf-border-strong)]"
                  }`}
                >
                  <span
                    className={`block w-4 h-4 rounded-full bg-[var(--sf-bg-base)] transition-transform ${
                      prefs.wideningEnabled ? "translate-x-5" : "translate-x-0"
                    }`}
                  />
                </button>
              </div>
              <div className="flex items-center gap-3">
                <span className="text-[11px] text-[var(--sf-text-muted)] w-12">
                  Width
                </span>
                <input
                  type="range"
                  min={0}
                  max={100}
                  value={prefs.widening3dPct}
                  disabled={!prefs.wideningEnabled}
                  onChange={(e) =>
                    updateSpatial({ widening3dPct: Number(e.target.value) })
                  }
                  className="flex-1 accent-[var(--sf-accent)] disabled:opacity-40"
                />
                <span className="type-meta text-[11px] text-[var(--sf-text-secondary)] w-9 text-right">
                  {prefs.widening3dPct}%
                </span>
              </div>
            </div>

            {/* 8D Motion */}
            <div className="p-4 rounded-[20px] bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] space-y-3">
              <div className="flex items-center justify-between gap-3">
                <div className="min-w-0">
                  <p className="text-sm font-medium text-[var(--sf-text-primary)]">
                    8D Motion
                  </p>
                  <p className="type-body text-xs text-[var(--sf-text-secondary)]">
                    Slow circular panning for immersive headphone sessions
                  </p>
                </div>
                <button
                  type="button"
                  role="switch"
                  aria-checked={prefs.eightDEnabled}
                  onClick={() =>
                    updateSpatial({ eightDEnabled: !prefs.eightDEnabled })
                  }
                  className={`w-10 h-5 rounded-full p-0.5 transition-colors shrink-0 ${
                    prefs.eightDEnabled
                      ? "bg-[var(--sf-accent)]"
                      : "bg-[var(--sf-border-strong)]"
                  }`}
                >
                  <span
                    className={`block w-4 h-4 rounded-full bg-[var(--sf-bg-base)] transition-transform ${
                      prefs.eightDEnabled ? "translate-x-5" : "translate-x-0"
                    }`}
                  />
                </button>
              </div>
              <div className="flex items-center gap-3">
                <span className="text-[11px] text-[var(--sf-text-muted)] w-12">
                  Depth
                </span>
                <input
                  type="range"
                  min={10}
                  max={100}
                  value={prefs.eightDDepthPct}
                  disabled={!prefs.eightDEnabled}
                  onChange={(e) =>
                    updateSpatial({ eightDDepthPct: Number(e.target.value) })
                  }
                  className="flex-1 accent-[var(--sf-accent)] disabled:opacity-40"
                />
                <span className="type-meta text-[11px] text-[var(--sf-text-secondary)] w-9 text-right">
                  {prefs.eightDDepthPct}%
                </span>
              </div>
            </div>

            {/* Warm Reverb */}
            <div className="p-4 rounded-[20px] bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] space-y-3">
              <div className="flex items-center justify-between gap-3">
                <div className="flex items-center gap-2 min-w-0">
                  <Sparkles className="w-4 h-4 shrink-0 text-[var(--sf-accent)]" />
                  <div className="min-w-0">
                    <p className="text-sm font-medium text-[var(--sf-text-primary)]">
                      Warm Reverb
                    </p>
                    <p className="type-body text-xs text-[var(--sf-text-secondary)]">
                      Subtle acoustic room ambience
                    </p>
                  </div>
                </div>
                <button
                  type="button"
                  role="switch"
                  aria-checked={prefs.reverbEnabled}
                  onClick={() =>
                    updateSpatial({ reverbEnabled: !prefs.reverbEnabled })
                  }
                  className={`w-10 h-5 rounded-full p-0.5 transition-colors shrink-0 ${
                    prefs.reverbEnabled
                      ? "bg-[var(--sf-accent)]"
                      : "bg-[var(--sf-border-strong)]"
                  }`}
                >
                  <span
                    className={`block w-4 h-4 rounded-full bg-[var(--sf-bg-base)] transition-transform ${
                      prefs.reverbEnabled ? "translate-x-5" : "translate-x-0"
                    }`}
                  />
                </button>
              </div>
              <div className="flex items-center gap-3">
                <span className="text-[11px] text-[var(--sf-text-muted)] w-12">
                  Mix
                </span>
                <input
                  type="range"
                  min={0}
                  max={80}
                  value={prefs.reverbMixPct}
                  disabled={!prefs.reverbEnabled}
                  onChange={(e) =>
                    updateSpatial({ reverbMixPct: Number(e.target.value) })
                  }
                  className="flex-1 accent-[var(--sf-accent)] disabled:opacity-40"
                />
                <span className="type-meta text-[11px] text-[var(--sf-text-secondary)] w-9 text-right">
                  {prefs.reverbMixPct}%
                </span>
              </div>
            </div>

            {/* Mono */}
            <div className="p-4 rounded-[20px] bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] flex items-center justify-between gap-4">
              <div className="flex items-center gap-2.5 min-w-0">
                <Volume2 className="w-4 h-4 shrink-0 text-[var(--sf-text-secondary)]" />
                <div className="min-w-0">
                  <p className="text-sm font-medium text-[var(--sf-text-primary)]">
                    Mono Audio
                  </p>
                  <p className="type-body text-xs text-[var(--sf-text-secondary)]">
                    Combine left and right channels for single-ear listening
                  </p>
                </div>
              </div>
              <button
                type="button"
                role="switch"
                aria-checked={prefs.monoEnabled}
                onClick={() =>
                  updateSpatial({ monoEnabled: !prefs.monoEnabled })
                }
                className={`w-10 h-5 rounded-full p-0.5 transition-colors shrink-0 ${
                  prefs.monoEnabled
                    ? "bg-[var(--sf-accent)]"
                    : "bg-[var(--sf-border-strong)]"
                }`}
              >
                <span
                  className={`block w-4 h-4 rounded-full bg-[var(--sf-bg-base)] transition-transform ${
                    prefs.monoEnabled ? "translate-x-5" : "translate-x-0"
                  }`}
                />
              </button>
            </div>
          </div>
        </div>
      </section>
    </div>
  );
}
