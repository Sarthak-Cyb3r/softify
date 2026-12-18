import React, { useEffect, useMemo, useState } from "react";
import {
  AudioLines,
  Bell,
  Check,
  ChevronLeft,
  ChevronRight,
  Languages,
  Palette,
  Pencil,
  Play,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldCheck,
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
      className={`w-12 h-7 rounded-full p-1 transition-colors shrink-0 ${
        checked ? "bg-white" : "bg-[#323236]"
      }`}
    >
      <span
        className={`block w-5 h-5 rounded-full transition-transform ${
          checked
            ? "translate-x-5 bg-[#000000]"
            : "translate-x-0 bg-[#A1A1AA]"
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
      audioLab: has("audio lab equalizer eq spatial reverb 8d crossmix quality"),
      playback: has("playback output device sample rate bitrate crossfade gapless"),
      liquidGlass: has("liquid glass translucent blur surface customisation looks"),
      reduceEffects: has("reduce effects motion backdrop animations performance"),
      romanize: has("romanize lyrics phonetic latin multilingual"),
      onboarding: has("revisit onboarding welcome guide tour"),
      notifications: has(
        "notifications alerts new releases app updates announcements device id",
      ),
      profile: has(
        "profile display name version 5.0.0 ota update rollback app info",
      ),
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
  const showUpdatesSection = matches.profile || matches.legal;
  const hasAnyMatch = showAudioStuff || showBehaviour || showUpdatesSection;

  const outputSampleRate = formatReport
    ? `${(formatReport.output_sample_rate_hz / 1000).toFixed(
        Number.isInteger(formatReport.output_sample_rate_hz / 1000) ? 0 : 1,
      )} kHz`
    : "48 kHz";

  if (activeSection === "audiolab") {
    return (
      <div className="min-h-full bg-[#000000] text-white">
        <div className="mx-auto max-w-4xl px-4 sm:px-6 pt-5 pb-16 space-y-5">
          <div className="flex items-center gap-3">
            <button
              type="button"
              onClick={() => onSectionChange("general")}
              aria-label="Back to Settings"
              className="inline-flex h-9 w-9 items-center justify-center rounded-full bg-[#222225] border border-white/[0.06] text-white/80 hover:text-white transition-colors"
            >
              <ChevronLeft className="h-4 w-4" />
            </button>
            <h1 className="text-4xl font-extrabold tracking-tight text-white">
              Audio Lab
            </h1>
          </div>

          <SoundLabView formatReport={formatReport} onShowToast={onShowToast} />
        </div>
      </div>
    );
  }

  return (
    <div className="min-h-full bg-[#000000] text-white">
      <div className="sf-fade-in mx-auto max-w-4xl px-4 sm:px-6 pt-5 pb-20 space-y-5">
        {/* Top Header */}
        <header className="space-y-4">
          <div className="flex items-center justify-between">
            <div className="space-y-1">
              <div className="inline-flex items-center justify-center h-7 w-7 rounded-lg bg-[#18181A] border border-white/[0.06] text-white/90">
                <Play className="h-3.5 w-3.5 fill-white/90" />
              </div>
              <h1 className="text-4xl font-extrabold tracking-tight text-white">
                Settings
              </h1>
            </div>

            <button
              type="button"
              onClick={() => setEditingName((v) => !v)}
              aria-label="Edit profile name"
              className="inline-flex h-9 w-9 items-center justify-center rounded-full bg-[#18181A] border border-white/[0.06] text-white/80 hover:text-white transition-colors"
            >
              <User className="h-4 w-4" />
            </button>
          </div>

          {/* Search Settings Pill */}
          <div className="relative">
            <Search className="pointer-events-none absolute left-4 top-1/2 -translate-y-1/2 h-4 w-4 text-[#71717A]" />
            <input
              type="text"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Search settings"
              aria-label="Search settings"
              className="w-full rounded-full bg-[#18181A] border border-white/[0.07] pl-11 pr-10 py-3 text-sm text-white placeholder:text-[#71717A] focus:outline-none focus:border-white/[0.2] transition-colors"
            />
            {searchQuery && (
              <button
                type="button"
                onClick={() => setSearchQuery("")}
                aria-label="Clear search"
                className="absolute right-3.5 top-1/2 -translate-y-1/2 rounded-full p-1 text-[#71717A] hover:text-white"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            )}
          </div>
        </header>

        {!hasAnyMatch ? (
          <div className="rounded-[22px] bg-[#18181A] border border-white/[0.06] p-8 text-center space-y-3">
            <p className="text-sm font-medium text-white">
              No settings match &ldquo;{searchQuery}&rdquo;
            </p>
            <button
              type="button"
              onClick={() => setSearchQuery("")}
              className="px-4 py-2 rounded-full text-xs font-medium bg-[#222225] text-white border border-white/[0.06] hover:border-white/[0.18]"
            >
              Clear search
            </button>
          </div>
        ) : (
          <div className="space-y-6">
            {/* SECTION 1: AUDIO STUFF */}
            {showAudioStuff && (
              <section className="space-y-2.5">
                <h2 className="text-[13px] font-medium text-[#A1A1AA] px-1">
                  Audio Stuff
                </h2>
                <div className="grid grid-cols-2 gap-3">
                  {matches.audioLab && (
                    <button
                      type="button"
                      onClick={() => onSectionChange("audiolab")}
                      className="group relative overflow-hidden text-left rounded-[22px] bg-[#18181A] border border-white/[0.06] hover:border-white/[0.14] p-4 min-h-[112px] flex flex-col justify-between transition-colors"
                    >
                      <AudioLines className="relative z-10 h-4 w-4 text-white/90" />
                      <div className="relative z-10 pt-5">
                        <p className="text-[15px] font-semibold text-white">
                          Audio Lab
                        </p>
                        <p className="text-[11px] text-[#8E8E93] mt-0.5 line-clamp-1">
                          EQ, Spatial, Reverb &amp; CrossMix
                        </p>
                      </div>

                      {/* Subtle green diagonal bar SVG watermark */}
                      <svg
                        aria-hidden="true"
                        viewBox="0 0 120 110"
                        className="pointer-events-none absolute -right-2 -bottom-2 h-28 w-28 text-emerald-400/[0.22] group-hover:text-emerald-400/[0.3] transition-colors"
                        fill="currentColor"
                      >
                        <rect
                          x="28"
                          y="10"
                          width="12"
                          height="76"
                          rx="6"
                          transform="rotate(28 34 48)"
                        />
                        <rect
                          x="56"
                          y="-4"
                          width="12"
                          height="92"
                          rx="6"
                          transform="rotate(28 62 42)"
                        />
                        <rect
                          x="84"
                          y="12"
                          width="12"
                          height="84"
                          rx="6"
                          transform="rotate(28 90 54)"
                        />
                      </svg>
                    </button>
                  )}

                  {matches.playback && (
                    <button
                      type="button"
                      onClick={() => onSectionChange("audiolab")}
                      className="group relative overflow-hidden text-left rounded-[22px] bg-[#18181A] border border-white/[0.06] hover:border-white/[0.14] p-4 min-h-[112px] flex flex-col justify-between transition-colors"
                    >
                      <Play className="relative z-10 h-4 w-4 text-white/90 fill-white/90" />
                      <div className="relative z-10 pt-5">
                        <p className="text-[15px] font-semibold text-white">
                          Playback
                        </p>
                        <p className="text-[11px] text-[#8E8E93] mt-0.5 truncate">
                          {outputSampleRate}
                          {formatReport?.source_bitrate_kbps
                            ? ` · ${formatReport.source_bitrate_kbps} kbps`
                            : " · Gapless & CrossMix"}
                        </p>
                      </div>

                      {/* Subtle purple play triangle SVG watermark */}
                      <svg
                        aria-hidden="true"
                        viewBox="0 0 100 100"
                        className="pointer-events-none absolute -right-3 -bottom-3 h-28 w-28 text-violet-500/[0.2] group-hover:text-violet-500/[0.28] transition-colors"
                        fill="currentColor"
                      >
                        <path d="M26 20c0-6.2 6.8-10 12.1-6.8l46 28c5.1 3.1 5.1 10.5 0 13.6l-46 28C32.8 86 26 82.2 26 76V20z" />
                      </svg>
                    </button>
                  )}
                </div>
              </section>
            )}

            {/* SECTION 2: APP BEHAVIOUR & LOOKS */}
            {showBehaviour && (
              <section className="space-y-2.5">
                <h2 className="text-[13px] font-medium text-[#A1A1AA] px-1">
                  App Behaviour &amp; looks
                </h2>

                <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                  {showCustomisation && (
                    <div className="relative overflow-hidden rounded-[22px] bg-[#18181A] border border-white/[0.06] p-5 space-y-4">
                      <div className="relative z-10 flex items-center gap-2.5">
                        <Palette className="h-4 w-4 text-white/90" />
                        <h3 className="text-[15px] font-semibold text-white">
                          Customisation
                        </h3>
                      </div>

                      <div className="relative z-10 space-y-2">
                        {matches.liquidGlass && (
                          <div className="flex items-center justify-between gap-3 px-3.5 py-3 rounded-[16px] bg-[#222225]">
                            <div className="min-w-0">
                              <p className="text-sm font-medium text-white">
                                Liquid Glass
                              </p>
                              <p className="text-[11px] text-[#8E8E93]">
                                Translucent layered bars and sheets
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
                          <div className="flex items-center justify-between gap-3 px-3.5 py-3 rounded-[16px] bg-[#222225]">
                            <div className="min-w-0">
                              <p className="text-sm font-medium text-white">
                                Reduce Effects
                              </p>
                              <p className="text-[11px] text-[#8E8E93]">
                                Minimizes ambient blur and animations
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
                          <div className="flex items-center justify-between gap-3 px-3.5 py-3 rounded-[16px] bg-[#222225]">
                            <div className="flex items-center gap-2.5 min-w-0">
                              <Languages className="w-4 h-4 shrink-0 text-[#A1A1AA]" />
                              <div className="min-w-0">
                                <p className="text-sm font-medium text-white">
                                  Romanize Lyrics
                                </p>
                                <p className="text-[11px] text-[#8E8E93]">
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
                            className="w-full flex items-center justify-between gap-3 px-3.5 py-3 rounded-[16px] bg-[#222225] hover:bg-[#2A2A2E] text-left transition-colors"
                          >
                            <div className="flex items-center gap-2.5">
                              <Sparkles className="w-4 h-4 text-[#A1A1AA]" />
                              <div>
                                <p className="text-sm font-medium text-white">
                                  Revisit Onboarding
                                </p>
                                <p className="text-[11px] text-[#8E8E93]">
                                  Replay the Softify welcome walkthrough
                                </p>
                              </div>
                            </div>
                            <ChevronRight className="w-4 h-4 text-[#71717A]" />
                          </button>
                        )}
                      </div>

                      {/* Subtle multi-color palette dots SVG watermark */}
                      <svg
                        aria-hidden="true"
                        viewBox="0 0 140 140"
                        className="pointer-events-none absolute -right-4 -top-4 h-36 w-36 opacity-25"
                      >
                        <circle cx="80" cy="70" r="56" fill="#27272A" />
                        <circle cx="62" cy="42" r="9" fill="#3B82F6" />
                        <circle cx="96" cy="48" r="9" fill="#EF4444" />
                        <circle cx="104" cy="82" r="9" fill="#22C55E" />
                        <circle cx="72" cy="100" r="9" fill="#EAB308" />
                      </svg>
                    </div>
                  )}

                  {matches.notifications && (
                    <div className="relative overflow-hidden rounded-[22px] bg-[#18181A] border border-white/[0.06] p-5 space-y-4">
                      <div className="relative z-10 flex items-center gap-2.5">
                        <Bell className="h-4 w-4 text-white/90" />
                        <h3 className="text-[15px] font-semibold text-white">
                          Notifications
                        </h3>
                      </div>

                      <div className="relative z-10 space-y-2">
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
                              className="flex items-center justify-between gap-3 px-3.5 py-3 rounded-[16px] bg-[#222225]"
                            >
                              <div className="min-w-0">
                                <p className="text-sm font-medium text-white">
                                  {item.title}
                                </p>
                                <p className="text-[11px] text-[#8E8E93]">
                                  {item.desc}
                                </p>
                              </div>
                              <ToggleSwitch
                                checked={enabled}
                                onChange={() => toggleNotificationPref(item.key)}
                                label={`Toggle ${item.title}`}
                              />
                            </div>
                          );
                        })}

                        <div className="px-3.5 py-2.5 rounded-[16px] bg-[#222225] flex items-center justify-between gap-2 text-[11px]">
                          <span className="text-[#8E8E93]">Device ID</span>
                          <code className="font-mono text-[#A1A1AA] truncate max-w-[180px]">
                            {deviceState.deviceId}
                          </code>
                        </div>
                      </div>

                      {/* Subtle bell SVG watermark */}
                      <svg
                        aria-hidden="true"
                        viewBox="0 0 100 100"
                        className="pointer-events-none absolute -right-3 -bottom-3 h-28 w-28 text-white/[0.04]"
                        fill="currentColor"
                      >
                        <path d="M50 14a4 4 0 0 1 4 4v3.3c12.5 2.1 22 13 22 26.2V64l7 7v4H17v-4l7-7V47.5c0-13.2 9.5-24.1 22-26.2V18a4 4 0 0 1 4-4zm-9 65h18a9 9 0 0 1-18 0z" />
                      </svg>
                    </div>
                  )}
                </div>
              </section>
            )}

            {/* SECTION 3: UPDATES & APP INFO */}
            {showUpdatesSection && (
              <section className="space-y-2.5">
                <h2 className="text-[13px] font-medium text-[#A1A1AA] px-1">
                  Updates &amp; App Info
                </h2>

                <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                  {matches.profile && (
                    <div className="relative overflow-hidden rounded-[22px] bg-[#18181A] border border-white/[0.06] p-5 space-y-4">
                      <div className="relative z-10 flex items-start justify-between gap-3">
                        <div className="flex items-center gap-3 min-w-0">
                          <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-full bg-[#222225] border border-white/[0.06] text-white">
                            <User className="w-5 h-5" />
                          </div>
                          <div className="min-w-0">
                            <div className="flex flex-wrap items-center gap-2">
                              <h3 className="text-[15px] font-semibold text-white truncate">
                                {displayName || "Listener"}
                              </h3>
                              <button
                                type="button"
                                onClick={() => setEditingName((v) => !v)}
                                aria-label="Edit display name"
                                className="inline-flex items-center gap-1 rounded-full bg-[#222225] px-2.5 py-0.5 text-[11px] font-medium text-[#A1A1AA] hover:text-white transition-colors"
                              >
                                <Pencil className="h-2.5 w-2.5" />
                                {editingName ? "Cancel" : "Edit"}
                              </button>
                            </div>
                            <div className="flex flex-wrap items-center gap-2 mt-1">
                              <span className="text-xs text-[#8E8E93]">
                                Softify v5.0.0
                              </span>
                              {otaStatus?.ota_active && otaStatus.ota_version && (
                                <span className="px-2 py-0.5 rounded-full text-[10px] font-medium bg-emerald-500/15 text-emerald-300 border border-emerald-500/20">
                                  OTA v{otaStatus.ota_version}
                                </span>
                              )}
                            </div>
                          </div>
                        </div>
                      </div>

                      {editingName && (
                        <form
                          onSubmit={handleSaveName}
                          className="relative z-10 flex items-center gap-2"
                        >
                          <input
                            type="text"
                            value={nameDraft}
                            onChange={(e) => setNameDraft(e.target.value)}
                            placeholder="Your display name"
                            maxLength={40}
                            className="flex-1 px-3.5 py-2 rounded-full bg-[#222225] border border-white/[0.08] text-sm text-white placeholder:text-[#71717A] focus:outline-none focus:border-white/[0.2]"
                          />
                          <button
                            type="submit"
                            className="inline-flex items-center gap-1 px-4 py-2 rounded-full text-xs font-semibold bg-white text-black hover:bg-white/90"
                          >
                            <Check className="w-3.5 h-3.5" />
                            Save
                          </button>
                        </form>
                      )}

                      <p className="relative z-10 text-xs text-[#8E8E93]">
                        {otaStatus?.last_error
                          ? otaStatus.last_error
                          : otaStatus?.update_available
                            ? "An update is ready to apply."
                            : `Built-in v${otaStatus?.builtin_version ?? "5.0.0"} · Over-the-air updates`}
                      </p>

                      <div className="relative z-10 flex flex-wrap items-center gap-2">
                        <button
                          type="button"
                          disabled={otaBusy}
                          onClick={handleCheckOta}
                          className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full text-xs font-semibold bg-emerald-500/20 text-emerald-300 border border-emerald-500/30 hover:bg-emerald-500/30 disabled:opacity-50 transition-colors"
                        >
                          <RefreshCw
                            className={`w-3.5 h-3.5 ${otaBusy ? "animate-spin" : ""}`}
                          />
                          {otaStatus?.update_available ? "Update" : "Check Update"}
                        </button>

                        {otaStatus?.ota_active && (
                          <button
                            type="button"
                            disabled={otaBusy}
                            onClick={handleRollbackOta}
                            className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full text-xs font-medium bg-[#222225] text-[#A1A1AA] hover:text-white border border-white/[0.06] disabled:opacity-50 transition-colors"
                          >
                            <RotateCcw className="w-3.5 h-3.5" />
                            Rollback
                          </button>
                        )}
                      </div>
                    </div>
                  )}

                  {matches.legal && (
                    <button
                      type="button"
                      onClick={onOpenTerms}
                      className="group relative overflow-hidden text-left rounded-[22px] bg-[#18181A] border border-white/[0.06] hover:border-white/[0.14] p-5 flex flex-col justify-between gap-4 transition-colors"
                    >
                      <div className="relative z-10 space-y-1.5">
                        <ShieldCheck className="h-4 w-4 text-white/90" />
                        <h3 className="text-[15px] font-semibold text-white pt-1">
                          Legal &amp; Privacy
                        </h3>
                        <p className="text-xs text-[#8E8E93] max-w-[85%]">
                          Review Softify&apos;s Terms &amp; Conditions and
                          local-first privacy commitment
                        </p>
                      </div>

                      <div className="relative z-10 inline-flex items-center gap-1.5 text-xs font-medium text-white">
                        <span>View Terms &amp; Privacy</span>
                        <ChevronRight className="w-3.5 h-3.5 text-[#71717A] group-hover:text-white transition-colors" />
                      </div>

                      <ShieldCheck
                        aria-hidden="true"
                        className="pointer-events-none absolute right-3 bottom-3 h-20 w-20 text-white/[0.04] group-hover:text-white/[0.08] transition-colors"
                      />
                    </button>
                  )}
                </div>
              </section>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
