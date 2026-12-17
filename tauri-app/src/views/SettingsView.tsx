import React, { useEffect, useMemo, useState } from "react";
import {
  AudioLines,
  Bell,
  Check,
  ChevronRight,
  Languages,
  Palette,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldCheck,
  Sliders,
  Sparkles,
  User,
  X,
} from "lucide-react";
import { api, type AudioFormatReport, type OtaStatus } from "../api";
import {
  getNotificationDeviceState,
  saveNotificationPreferences,
  type NotificationDeviceState,
  type NotificationPreferences,
} from "../notifications";
import { SoundLabView } from "./SoundLabView";

export type SettingsSection = "general" | "audiolab";

export interface SettingsViewProps {
  displayName: string;
  onUpdateDisplayName: (name: string) => void;
  reduceEffects: boolean;
  onToggleReduceEffects: (val: boolean) => void;
  liquidGlass: boolean;
  onToggleLiquidGlass: (val: boolean) => void;
  autoRomanize: boolean;
  onToggleAutoRomanize: (val: boolean) => void;
  formatReport: AudioFormatReport | null;
  activeSection: SettingsSection;
  onSectionChange: (sec: SettingsSection) => void;
  onRevisitOnboarding: () => void;
  onOpenTerms: () => void;
  onShowToast: (msg: string) => void;
}

function ToggleSwitch({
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

export function SettingsView({
  displayName,
  onUpdateDisplayName,
  reduceEffects,
  onToggleReduceEffects,
  liquidGlass,
  onToggleLiquidGlass,
  autoRomanize,
  onToggleAutoRomanize,
  formatReport,
  activeSection,
  onSectionChange,
  onRevisitOnboarding,
  onOpenTerms,
  onShowToast,
}: SettingsViewProps) {
  const [nameDraft, setNameDraft] = useState(displayName);
  const [editingName, setEditingName] = useState(false);
  const [searchQuery, setSearchQuery] = useState("");
  const [deviceState, setDeviceState] = useState<NotificationDeviceState>(() =>
    getNotificationDeviceState(),
  );
  const [otaStatus, setOtaStatus] = useState<OtaStatus | null>(null);
  const [otaBusy, setOtaBusy] = useState(false);

  useEffect(() => {
    setNameDraft(displayName);
  }, [displayName]);

  useEffect(() => {
    api
      .getOtaStatus()
      .then(setOtaStatus)
      .catch(() => {});
  }, []);

  const handleSaveName = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = nameDraft.trim();
    if (!trimmed) {
      onShowToast("Please enter a display name.");
      return;
    }
    onUpdateDisplayName(trimmed);
    setEditingName(false);
    onShowToast("Display name updated");
  };

  const toggleNotificationPref = (key: keyof NotificationPreferences) => {
    const nextPrefs: NotificationPreferences = {
      ...deviceState.preferences,
      [key]: !deviceState.preferences[key],
    };
    saveNotificationPreferences(nextPrefs);
    setDeviceState((prev) => ({
      ...prev,
      preferences: nextPrefs,
    }));
  };

  const handleCheckOta = async () => {
    setOtaBusy(true);
    try {
      const status = await api.checkOtaUpdate();
      setOtaStatus(status);
      if (status.update_available) {
        onShowToast(
          status.ota_version
            ? `Update ready: v${status.ota_version}`
            : "An update is available.",
        );
      } else {
        onShowToast("You are on the latest version.");
      }
    } catch (err) {
      onShowToast(`Update check failed: ${String(err)}`);
    } finally {
      setOtaBusy(false);
    }
  };

  const handleRollbackOta = async () => {
    setOtaBusy(true);
    try {
      const status = await api.rollbackOta();
      setOtaStatus(status);
      onShowToast("Reverted to built-in release.");
    } catch (err) {
      onShowToast(`Rollback failed: ${String(err)}`);
    } finally {
      setOtaBusy(false);
    }
  };

  const q = searchQuery.trim().toLowerCase();
  const matches = useMemo(() => {
    const has = (terms: string) => !q || terms.toLowerCase().includes(q);
    return {
      profile: has("profile display name version 5.0.0 ota update"),
      audioLab: has("audio lab equalizer eq spatial reverb 8d crossmix quality"),
      playback: has("playback output device sample rate bitrate crossfade gapless"),
      liquidGlass: has("liquid glass translucent blur surface customisation looks"),
      reduceEffects: has("reduce effects motion backdrop animations performance"),
      romanize: has("romanize lyrics phonetic latin multilingual"),
      onboarding: has("revisit onboarding welcome guide tour"),
      notifications: has("notifications alerts new releases app updates announcements device id"),
      updates: has("updates ota rollback version 5.0.0 app info"),
      legal: has("legal privacy terms conditions"),
    };
  }, [q]);

  const showAudioStuff = matches.audioLab || matches.playback;
  const showCustomisation =
    matches.liquidGlass ||
    matches.reduceEffects ||
    matches.romanize ||
    matches.onboarding;
  const showBehaviour = showCustomisation || matches.notifications;
  const showUpdatesSection = matches.updates || matches.legal;
  const hasAnyMatch =
    matches.profile || showAudioStuff || showBehaviour || showUpdatesSection;

  const outputSampleRate = formatReport
    ? `${(formatReport.output_sample_rate_hz / 1000).toFixed(
        Number.isInteger(formatReport.output_sample_rate_hz / 1000) ? 0 : 1,
      )} kHz`
    : "48 kHz";

  return (
    <div className="sf-fade-in mx-auto max-w-5xl space-y-6 px-4 sm:px-6 py-6 sm:py-7 pb-16">
      {/* Top Bar: Large Header + Section Switcher */}
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p className="font-mono-tech text-[11px] uppercase tracking-[0.18em] text-[#71717A]">
            {activeSection === "audiolab" ? "Sound Engine" : "Preferences"}
          </p>
          <h1 className="type-heading text-3xl sm:text-4xl font-semibold tracking-tight text-[#FAFAFA] mt-1">
            {activeSection === "audiolab" ? "Audio Lab" : "Settings"}
          </h1>
        </div>

        <div className="inline-flex w-fit items-center gap-1 rounded-full border border-white/[0.08] bg-[#161618] p-1">
          <button
            type="button"
            onClick={() => onSectionChange("general")}
            className={`rounded-full px-4 py-1.5 text-xs font-medium transition-colors ${
              activeSection === "general"
                ? "bg-[#FAFAFA] text-[#09090B] shadow-sm"
                : "text-[#A1A1AA] hover:text-[#FAFAFA]"
            }`}
          >
            General
          </button>
          <button
            type="button"
            onClick={() => onSectionChange("audiolab")}
            className={`inline-flex items-center gap-1.5 rounded-full px-4 py-1.5 text-xs font-medium transition-colors ${
              activeSection === "audiolab"
                ? "bg-[#FAFAFA] text-[#09090B] shadow-sm"
                : "text-[#A1A1AA] hover:text-[#FAFAFA]"
            }`}
          >
            <Sliders className="h-3.5 w-3.5" />
            Audio Lab
          </button>
        </div>
      </div>

      {activeSection === "audiolab" ? (
        <SoundLabView formatReport={formatReport} onShowToast={onShowToast} />
      ) : (
        <div className="space-y-6">
          {/* Search Settings Pill */}
          <div className="relative">
            <Search className="pointer-events-none absolute left-4 top-1/2 -translate-y-1/2 h-4 w-4 text-[#71717A]" />
            <input
              type="text"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Search settings"
              aria-label="Search settings"
              className="w-full rounded-full bg-[#161618] border border-white/[0.08] pl-11 pr-10 py-3 text-sm text-[#FAFAFA] placeholder:text-[#71717A] focus:outline-none focus:border-white/[0.22] transition-colors"
            />
            {searchQuery && (
              <button
                type="button"
                onClick={() => setSearchQuery("")}
                aria-label="Clear search"
                className="absolute right-3.5 top-1/2 -translate-y-1/2 rounded-full p-1 text-[#71717A] hover:text-[#FAFAFA]"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            )}
          </div>

          {!hasAnyMatch ? (
            <div className="rounded-2xl bg-[#161618] border border-white/[0.08] p-8 text-center space-y-3">
              <p className="text-sm font-medium text-[#FAFAFA]">
                No settings match &ldquo;{searchQuery}&rdquo;
              </p>
              <button
                type="button"
                onClick={() => setSearchQuery("")}
                className="px-4 py-2 rounded-full text-xs font-medium bg-[#09090B] text-[#FAFAFA] border border-white/[0.1] hover:border-white/[0.24]"
              >
                Clear search
              </button>
            </div>
          ) : (
            <>
              {/* PROFILE BENTO CARD */}
              {matches.profile && (
                <section className="relative overflow-hidden rounded-2xl bg-[#161618] border border-white/[0.08] p-5 sm:p-6">
                  <div className="relative z-10 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                    <div className="flex items-center gap-4 min-w-0">
                      <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-[#09090B] border border-white/[0.1] text-[#FAFAFA]">
                        <User className="w-5 h-5" />
                      </div>
                      <div className="min-w-0">
                        <div className="flex flex-wrap items-center gap-2">
                          <h2 className="text-base sm:text-lg font-semibold text-[#FAFAFA] truncate">
                            {displayName || "Listener"}
                          </h2>
                          <span className="font-mono-tech px-2 py-0.5 rounded-full text-[10px] uppercase tracking-wider bg-[#09090B] border border-white/[0.1] text-[#A1A1AA]">
                            Softify v5.0.0
                          </span>
                          {otaStatus?.ota_active && otaStatus.ota_version && (
                            <span className="font-mono-tech px-2 py-0.5 rounded-full text-[10px] bg-emerald-500/15 text-emerald-300 border border-emerald-500/20">
                              OTA v{otaStatus.ota_version}
                            </span>
                          )}
                        </div>
                        <p className="text-xs text-[#A1A1AA] mt-0.5">
                          {otaStatus?.update_available
                            ? "An OTA update is ready to apply"
                            : `Built-in v${otaStatus?.builtin_version ?? "5.0.0"} · Local-first profile`}
                        </p>
                      </div>
                    </div>

                    <div className="flex flex-wrap items-center gap-2 shrink-0">
                      <button
                        type="button"
                        onClick={() => setEditingName((v) => !v)}
                        className="px-3.5 py-2 rounded-full text-xs font-medium bg-[#09090B] text-[#FAFAFA] border border-white/[0.08] hover:border-white/[0.2]"
                      >
                        {editingName ? "Cancel" : "Edit Name"}
                      </button>
                      <button
                        type="button"
                        disabled={otaBusy}
                        onClick={handleCheckOta}
                        className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white disabled:opacity-50"
                      >
                        <RefreshCw
                          className={`w-3.5 h-3.5 ${otaBusy ? "animate-spin" : ""}`}
                        />
                        Check Update
                      </button>
                    </div>
                  </div>

                  {editingName && (
                    <form
                      onSubmit={handleSaveName}
                      className="relative z-10 mt-4 pt-4 border-t border-white/[0.08] flex flex-col sm:flex-row gap-2.5"
                    >
                      <input
                        type="text"
                        value={nameDraft}
                        onChange={(e) => setNameDraft(e.target.value)}
                        placeholder="Your display name"
                        maxLength={40}
                        className="flex-1 px-4 py-2 rounded-xl bg-[#09090B] border border-white/[0.1] text-sm text-[#FAFAFA] placeholder:text-[#71717A] focus:outline-none focus:border-white/[0.24]"
                      />
                      <button
                        type="submit"
                        className="inline-flex items-center justify-center gap-1.5 px-5 py-2 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white"
                      >
                        <Check className="w-3.5 h-3.5" />
                        Save
                      </button>
                    </form>
                  )}
                </section>
              )}

              {/* SECTION 1: AUDIO STUFF */}
              {showAudioStuff && (
                <section className="space-y-3">
                  <h2 className="font-mono-tech text-[11px] uppercase tracking-[0.16em] text-[#71717A] px-1">
                    Audio Stuff
                  </h2>
                  <div className="grid grid-cols-1 md:grid-cols-2 gap-3.5">
                    {matches.audioLab && (
                      <button
                        type="button"
                        onClick={() => onSectionChange("audiolab")}
                        className="group relative overflow-hidden text-left rounded-2xl bg-[#161618] border border-white/[0.08] hover:border-white/[0.18] p-5 transition-all"
                      >
                        <div className="relative z-10 space-y-2">
                          <div className="flex items-center justify-between">
                            <span className="inline-flex items-center gap-1.5 font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA]">
                              <span className="w-1.5 h-1.5 rounded-full bg-emerald-400" />
                              DSP &amp; EQ
                            </span>
                            <ChevronRight className="w-4 h-4 text-[#71717A] group-hover:text-[#FAFAFA] transition-colors" />
                          </div>
                          <p className="text-base font-semibold text-[#FAFAFA]">
                            Audio Lab
                          </p>
                          <p className="text-xs text-[#A1A1AA] max-w-[80%]">
                            Equalizer, Reverb, 8D Audio, 3D Spatial, and CrossMix
                          </p>
                        </div>
                        <svg
                          aria-hidden="true"
                          viewBox="0 0 80 80"
                          className="pointer-events-none absolute -right-2 -bottom-2 h-24 w-24 text-white/[0.06] group-hover:text-white/[0.1] transition-colors"
                          fill="none"
                          stroke="currentColor"
                          strokeWidth="2.4"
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
                    )}

                    {matches.playback && (
                      <button
                        type="button"
                        onClick={() => onSectionChange("audiolab")}
                        className="group relative overflow-hidden text-left rounded-2xl bg-[#161618] border border-white/[0.08] hover:border-white/[0.18] p-5 transition-all"
                      >
                        <div className="relative z-10 space-y-2">
                          <div className="flex items-center justify-between">
                            <span className="inline-flex items-center gap-1.5 font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA]">
                              <AudioLines className="w-3 h-3 text-[#A1A1AA]" />
                              {outputSampleRate}
                              {formatReport?.source_bitrate_kbps
                                ? ` · ${formatReport.source_bitrate_kbps} KBPS`
                                : ""}
                            </span>
                            <ChevronRight className="w-4 h-4 text-[#71717A] group-hover:text-[#FAFAFA] transition-colors" />
                          </div>
                          <p className="text-base font-semibold text-[#FAFAFA]">
                            Playback
                          </p>
                          <p className="text-xs text-[#A1A1AA] truncate max-w-[82%]">
                            {formatReport?.output_device
                              ? `Output: ${formatReport.output_device}`
                              : "Gapless, CrossMix transitions & streaming quality"}
                          </p>
                        </div>
                        <svg
                          aria-hidden="true"
                          viewBox="0 0 80 48"
                          className="pointer-events-none absolute right-2 bottom-2 h-14 w-24 text-white/[0.06] group-hover:text-white/[0.1] transition-colors"
                          fill="none"
                          stroke="currentColor"
                          strokeWidth="2.4"
                          strokeLinecap="round"
                        >
                          {[14, 26, 38, 22, 16, 34, 40, 24, 18, 28].map((h, i) => (
                            <line
                              key={i}
                              x1={10 + i * 6.8}
                              y1={24 - h / 2}
                              x2={10 + i * 6.8}
                              y2={24 + h / 2}
                            />
                          ))}
                        </svg>
                      </button>
                    )}
                  </div>
                </section>
              )}

              {/* SECTION 2: APP BEHAVIOUR & LOOKS */}
              {showBehaviour && (
                <section className="space-y-3">
                  <h2 className="font-mono-tech text-[11px] uppercase tracking-[0.16em] text-[#71717A] px-1">
                    App Behaviour &amp; Looks
                  </h2>

                  <div className="grid grid-cols-1 md:grid-cols-2 gap-3.5">
                    {showCustomisation && (
                      <div className="relative overflow-hidden rounded-2xl bg-[#161618] border border-white/[0.08] p-5 space-y-4">
                        <div className="relative z-10 flex items-center gap-2.5">
                          <span className="flex h-8 w-8 items-center justify-center rounded-xl bg-[#09090B] border border-white/[0.08] text-[#FAFAFA]">
                            <Palette className="w-4 h-4" />
                          </span>
                          <div>
                            <h3 className="text-base font-semibold text-[#FAFAFA]">
                              Customisation
                            </h3>
                            <p className="text-xs text-[#A1A1AA]">
                              Surface glass, motion &amp; lyrics
                            </p>
                          </div>
                        </div>

                        <div className="relative z-10 space-y-2.5">
                          {matches.liquidGlass && (
                            <div className="flex items-center justify-between gap-3 p-3 rounded-xl bg-[#09090B]/90 border border-white/[0.07]">
                              <div className="min-w-0">
                                <p className="text-sm font-medium text-[#FAFAFA]">
                                  Liquid Glass
                                </p>
                                <p className="text-[11px] text-[#71717A]">
                                  Translucent layered surfaces on bars and sheets
                                </p>
                              </div>
                              <ToggleSwitch
                                checked={liquidGlass}
                                onChange={() => onToggleLiquidGlass(!liquidGlass)}
                                label="Toggle Liquid Glass"
                              />
                            </div>
                          )}

                          {matches.reduceEffects && (
                            <div className="flex items-center justify-between gap-3 p-3 rounded-xl bg-[#09090B]/90 border border-white/[0.07]">
                              <div className="min-w-0">
                                <p className="text-sm font-medium text-[#FAFAFA]">
                                  Reduce Effects
                                </p>
                                <p className="text-[11px] text-[#71717A]">
                                  Minimizes ambient blur and UI animations
                                </p>
                              </div>
                              <ToggleSwitch
                                checked={reduceEffects}
                                onChange={() =>
                                  onToggleReduceEffects(!reduceEffects)
                                }
                                label="Toggle Reduce Effects"
                              />
                            </div>
                          )}

                          {matches.romanize && (
                            <div className="flex items-center justify-between gap-3 p-3 rounded-xl bg-[#09090B]/90 border border-white/[0.07]">
                              <div className="flex items-center gap-2.5 min-w-0">
                                <Languages className="w-4 h-4 shrink-0 text-[#A1A1AA]" />
                                <div className="min-w-0">
                                  <p className="text-sm font-medium text-[#FAFAFA]">
                                    Romanize Lyrics
                                  </p>
                                  <p className="text-[11px] text-[#71717A]">
                                    Phonetic Latin lines for non-Latin songs
                                  </p>
                                </div>
                              </div>
                              <ToggleSwitch
                                checked={autoRomanize}
                                onChange={() =>
                                  onToggleAutoRomanize(!autoRomanize)
                                }
                                label="Toggle Romanize Lyrics"
                              />
                            </div>
                          )}

                          {matches.onboarding && (
                            <button
                              type="button"
                              onClick={onRevisitOnboarding}
                              className="w-full flex items-center justify-between gap-3 p-3 rounded-xl bg-[#09090B]/90 border border-white/[0.07] hover:border-white/[0.18] text-left transition-colors"
                            >
                              <div className="flex items-center gap-2.5">
                                <Sparkles className="w-4 h-4 text-[#A1A1AA]" />
                                <div>
                                  <p className="text-sm font-medium text-[#FAFAFA]">
                                    Revisit Onboarding
                                  </p>
                                  <p className="text-[11px] text-[#71717A]">
                                    Replay the Softify welcome walkthrough
                                  </p>
                                </div>
                              </div>
                              <ChevronRight className="w-4 h-4 text-[#71717A]" />
                            </button>
                          )}
                        </div>

                        <svg
                          aria-hidden="true"
                          viewBox="0 0 80 80"
                          className="pointer-events-none absolute -right-3 -bottom-3 h-24 w-24 text-white/[0.04]"
                          fill="none"
                          stroke="currentColor"
                          strokeWidth="2"
                        >
                          <circle cx="40" cy="40" r="28" />
                          <circle cx="40" cy="40" r="16" />
                          <circle cx="40" cy="40" r="5" />
                        </svg>
                      </div>
                    )}

                    {matches.notifications && (
                      <div className="relative overflow-hidden rounded-2xl bg-[#161618] border border-white/[0.08] p-5 space-y-4">
                        <div className="relative z-10 flex items-center gap-2.5">
                          <span className="flex h-8 w-8 items-center justify-center rounded-xl bg-[#09090B] border border-white/[0.08] text-[#FAFAFA]">
                            <Bell className="w-4 h-4" />
                          </span>
                          <div>
                            <h3 className="text-base font-semibold text-[#FAFAFA]">
                              Notifications
                            </h3>
                            <p className="text-xs text-[#A1A1AA]">
                              Local preferences for this device
                            </p>
                          </div>
                        </div>

                        <div className="relative z-10 space-y-2.5">
                          {(
                            [
                              {
                                key: "newReleases",
                                title: "New Releases",
                                desc: "Artists you follow drop new music",
                              },
                              {
                                key: "appUpdates",
                                title: "App Updates",
                                desc: "When a new Softify release is ready",
                              },
                              {
                                key: "announcements",
                                title: "Announcements",
                                desc: "Seasonal themes & feature notes",
                              },
                            ] as const
                          ).map((item) => {
                            const enabled = deviceState.preferences[item.key];
                            return (
                              <div
                                key={item.key}
                                className="flex items-center justify-between gap-3 p-3 rounded-xl bg-[#09090B]/90 border border-white/[0.07]"
                              >
                                <div className="min-w-0">
                                  <p className="text-sm font-medium text-[#FAFAFA]">
                                    {item.title}
                                  </p>
                                  <p className="text-[11px] text-[#71717A]">
                                    {item.desc}
                                  </p>
                                </div>
                                <ToggleSwitch
                                  checked={enabled}
                                  onChange={() =>
                                    toggleNotificationPref(item.key)
                                  }
                                  label={`Toggle ${item.title}`}
                                />
                              </div>
                            );
                          })}

                          <div className="p-3 rounded-xl bg-[#09090B]/90 border border-white/[0.07] flex items-center justify-between gap-2 text-[11px]">
                            <span className="text-[#71717A]">Device ID</span>
                            <code className="font-mono-tech text-[#A1A1AA] truncate max-w-[180px]">
                              {deviceState.deviceId}
                            </code>
                          </div>
                        </div>
                      </div>
                    )}
                  </div>
                </section>
              )}

              {/* SECTION 3: UPDATES & APP INFO */}
              {showUpdatesSection && (
                <section className="space-y-3">
                  <h2 className="font-mono-tech text-[11px] uppercase tracking-[0.16em] text-[#71717A] px-1">
                    Updates &amp; App Info
                  </h2>
                  <div className="grid grid-cols-1 md:grid-cols-2 gap-3.5">
                    {matches.updates && (
                      <div className="relative overflow-hidden rounded-2xl bg-[#161618] border border-white/[0.08] p-5 space-y-4">
                        <div className="relative z-10 space-y-1">
                          <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA]">
                            V{otaStatus?.builtin_version ?? "5.0.0"}
                            {otaStatus?.ota_active && otaStatus.ota_version
                              ? ` · OTA V${otaStatus.ota_version}`
                              : ""}
                          </span>
                          <h3 className="text-base font-semibold text-[#FAFAFA]">
                            App Updates
                          </h3>
                          <p className="text-xs text-[#A1A1AA]">
                            {otaStatus?.last_error
                              ? otaStatus.last_error
                              : otaStatus?.update_available
                                ? "An update is ready to apply."
                                : "Over-the-air interface & theme updates."}
                          </p>
                        </div>

                        <div className="relative z-10 flex flex-wrap items-center gap-2">
                          <button
                            type="button"
                            disabled={otaBusy}
                            onClick={handleCheckOta}
                            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white disabled:opacity-50"
                          >
                            <RefreshCw
                              className={`w-3.5 h-3.5 ${otaBusy ? "animate-spin" : ""}`}
                            />
                            Check for Updates
                          </button>

                          {otaStatus?.ota_active && (
                            <button
                              type="button"
                              disabled={otaBusy}
                              onClick={handleRollbackOta}
                              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full text-xs font-medium bg-[#09090B] text-[#A1A1AA] hover:text-[#FAFAFA] border border-white/[0.08] disabled:opacity-50"
                            >
                              <RotateCcw className="w-3.5 h-3.5" />
                              Rollback
                            </button>
                          )}
                        </div>

                        <svg
                          aria-hidden="true"
                          viewBox="0 0 64 64"
                          className="pointer-events-none absolute right-2 bottom-2 h-16 w-16 text-white/[0.05]"
                          fill="none"
                          stroke="currentColor"
                          strokeWidth="2.2"
                        >
                          <path d="M50 32a18 18 0 1 1-5.3-12.7" />
                          <polyline points="46 12 46 20 38 20" />
                        </svg>
                      </div>
                    )}

                    {matches.legal && (
                      <button
                        type="button"
                        onClick={onOpenTerms}
                        className="group relative overflow-hidden text-left rounded-2xl bg-[#161618] border border-white/[0.08] hover:border-white/[0.18] p-5 flex flex-col justify-between gap-4 transition-all"
                      >
                        <div className="relative z-10 space-y-1">
                          <span className="font-mono-tech text-[10px] uppercase tracking-[0.14em] text-[#A1A1AA]">
                            LOCAL-FIRST PRIVACY
                          </span>
                          <h3 className="text-base font-semibold text-[#FAFAFA]">
                            Legal &amp; Privacy
                          </h3>
                          <p className="text-xs text-[#A1A1AA] max-w-[82%]">
                            Review Softify&apos;s Terms &amp; Conditions and privacy commitment
                          </p>
                        </div>

                        <div className="relative z-10 inline-flex items-center gap-1.5 text-xs font-medium text-[#FAFAFA]">
                          <span>View Terms &amp; Privacy</span>
                          <ChevronRight className="w-3.5 h-3.5 text-[#71717A] group-hover:text-[#FAFAFA]" />
                        </div>

                        <ShieldCheck
                          aria-hidden="true"
                          className="pointer-events-none absolute right-3 bottom-3 h-16 w-16 text-white/[0.05] group-hover:text-white/[0.09] transition-colors"
                        />
                      </button>
                    )}
                  </div>
                </section>
              )}
            </>
          )}
        </div>
      )}
    </div>
  );
}
