import React, { useEffect, useState } from "react";
import {
  Bell,
  Check,
  Languages,
  Palette,
  RefreshCw,
  RotateCcw,
  ShieldCheck,
  Sliders,
  Sparkles,
  User,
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

  return (
    <div className="sf-fade-in mx-auto max-w-4xl space-y-6 px-4 sm:px-6 py-6 sm:py-7 pb-16">
      {/* Header + Section Switcher */}
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p className="type-meta text-[11px] uppercase tracking-[0.16em] text-[#71717A]">
            Preferences
          </p>
          <h1 className="type-heading text-2xl sm:text-3xl font-semibold tracking-tight text-[#FAFAFA] mt-1">
            {activeSection === "audiolab" ? "Audio Lab" : "Settings"}
          </h1>
        </div>

        <div className="inline-flex w-fit items-center gap-1 rounded-full border border-white/[0.08] bg-[#111114] p-1">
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
        <>
          {/* 1. PROFILE */}
          <section className="rounded-2xl bg-[#111114] border border-white/[0.08] p-6 space-y-5">
            <div className="flex items-center gap-2.5">
              <User className="w-5 h-5 text-[#FAFAFA]" />
              <div>
                <h2 className="type-heading text-lg font-semibold text-[#FAFAFA]">
                  Profile
                </h2>
                <p className="type-body text-xs text-[#A1A1AA]">
                  Personalize how Softify greets you
                </p>
              </div>
            </div>

            <form
              onSubmit={handleSaveName}
              className="flex flex-col sm:flex-row gap-3 items-stretch sm:items-center"
            >
              <input
                type="text"
                value={nameDraft}
                onChange={(e) => setNameDraft(e.target.value)}
                placeholder="Your display name"
                maxLength={40}
                className="flex-1 px-4 py-2.5 rounded-xl bg-[#09090B] border border-white/[0.08] text-sm text-[#FAFAFA] placeholder:text-[#71717A] focus:outline-none focus:border-white/[0.24]"
              />
              <button
                type="submit"
                className="inline-flex items-center justify-center gap-1.5 px-5 py-2.5 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white"
              >
                <Check className="w-3.5 h-3.5" />
                Save
              </button>
            </form>

            <div className="pt-3 border-t border-white/[0.08] flex flex-wrap items-center justify-between gap-3">
              <div>
                <p className="text-sm font-medium text-[#FAFAFA]">
                  Welcome Guide
                </p>
                <p className="text-xs text-[#A1A1AA]">
                  Walk through Softify&apos;s features and setup again anytime
                </p>
              </div>
              <button
                type="button"
                onClick={onRevisitOnboarding}
                className="px-4 py-2 rounded-full text-xs font-medium bg-[#18181C] text-[#FAFAFA] border border-white/[0.08] hover:bg-[#27272A]"
              >
                Replay Welcome Guide
              </button>
            </div>
          </section>

          {/* 2. APPEARANCE & SEASONAL THEMES */}
          <section className="rounded-2xl bg-[#111114] border border-white/[0.08] p-6 space-y-5">
            <div className="flex items-center gap-2.5">
              <Palette className="w-5 h-5 text-[#FAFAFA]" />
              <div>
                <h2 className="type-heading text-lg font-semibold text-[#FAFAFA]">
                  Appearance &amp; Seasonal Themes
                </h2>
                <p className="type-body text-xs text-[#A1A1AA]">
                  Surface depth, motion comfort, and seasonal theme readiness
                </p>
              </div>
            </div>

            <div className="p-4 rounded-2xl border border-white/[0.12] bg-gradient-to-br from-[#18181C] to-[#09090B] flex flex-col sm:flex-row sm:items-center justify-between gap-4">
              <div className="space-y-1">
                <div className="inline-flex items-center gap-1.5 text-[11px] font-medium text-[#A1A1AA]">
                  <Sparkles className="w-3.5 h-3.5 text-[#FAFAFA]" />
                  Active Theme
                </div>
                <p className="text-sm font-semibold text-[#FAFAFA]">
                  Obsidian Dark — Default
                </p>
                <p className="text-xs text-[#A1A1AA] leading-relaxed">
                  Softify&apos;s tokenized theme architecture is ready for future OTA
                  seasonal themes (such as Christmas 2026) without requiring a full
                  app reinstall.
                </p>
              </div>
              <div className="flex items-center gap-1.5 shrink-0">
                <span className="w-5 h-5 rounded-full bg-[#09090B] border border-white/[0.2]" />
                <span className="w-5 h-5 rounded-full bg-[#18181C] border border-white/[0.2]" />
                <span className="w-5 h-5 rounded-full bg-[#FAFAFA] border border-white/[0.2]" />
              </div>
            </div>

            {/* Liquid Glass Toggle */}
            <div className="flex items-center justify-between gap-4 p-4 rounded-2xl bg-[#18181C] border border-white/[0.08]">
              <div>
                <p className="text-sm font-medium text-[#FAFAFA]">
                  Liquid Glass
                </p>
                <p className="text-xs text-[#A1A1AA] mt-0.5">
                  Subtle translucent layered surfaces on bars and sheets (lightweight for integrated GPUs; blur softens if Reduce Motion is on)
                </p>
              </div>
              <button
                type="button"
                role="switch"
                aria-checked={liquidGlass}
                onClick={() => onToggleLiquidGlass(!liquidGlass)}
                className={`w-11 h-6 rounded-full p-0.5 transition-colors shrink-0 ${
                  liquidGlass ? "bg-[#FAFAFA]" : "bg-[#27272A]"
                }`}
              >
                <span
                  className={`block w-5 h-5 rounded-full bg-[#09090B] transition-transform ${
                    liquidGlass ? "translate-x-5" : "translate-x-0"
                  }`}
                />
              </button>
            </div>

            <div className="flex items-center justify-between gap-4 p-4 rounded-2xl bg-[#18181C] border border-white/[0.08]">
              <div>
                <p className="text-sm font-medium text-[#FAFAFA]">
                  Reduce Motion &amp; Backdrop Effects
                </p>
                <p className="text-xs text-[#A1A1AA] mt-0.5">
                  Disables ambient artwork blur and minimizes UI animations
                </p>
              </div>
              <button
                type="button"
                role="switch"
                aria-checked={reduceEffects}
                onClick={() => onToggleReduceEffects(!reduceEffects)}
                className={`w-11 h-6 rounded-full p-0.5 transition-colors shrink-0 ${
                  reduceEffects ? "bg-[#FAFAFA]" : "bg-[#27272A]"
                }`}
              >
                <span
                  className={`block w-5 h-5 rounded-full bg-[#09090B] transition-transform ${
                    reduceEffects ? "translate-x-5" : "translate-x-0"
                  }`}
                />
              </button>
            </div>
          </section>

          {/* 3. NOTIFICATIONS */}
          <section className="rounded-2xl bg-[#111114] border border-white/[0.08] p-6 space-y-5">
            <div className="flex items-center gap-2.5">
              <Bell className="w-5 h-5 text-[#FAFAFA]" />
              <div>
                <h2 className="type-heading text-lg font-semibold text-[#FAFAFA]">
                  Notifications
                </h2>
                <p className="type-body text-xs text-[#A1A1AA]">
                  Manage local notification categories for this device
                </p>
              </div>
            </div>

            <div className="space-y-2.5">
              {(
                [
                  {
                    key: "newReleases",
                    title: "New Releases",
                    desc: "Alerts when artists you follow drop new music",
                  },
                  {
                    key: "appUpdates",
                    title: "App Updates",
                    desc: "Notifications when a new Softify release is ready",
                  },
                  {
                    key: "announcements",
                    title: "Announcements",
                    desc: "Occasional notes on seasonal themes and new features",
                  },
                ] as const
              ).map((item) => {
                const enabled = deviceState.preferences[item.key];
                return (
                  <div
                    key={item.key}
                    className="flex items-center justify-between gap-4 p-4 rounded-2xl bg-[#18181C] border border-white/[0.08]"
                  >
                    <div>
                      <p className="text-sm font-medium text-[#FAFAFA]">
                        {item.title}
                      </p>
                      <p className="text-xs text-[#A1A1AA] mt-0.5">
                        {item.desc}
                      </p>
                    </div>
                    <button
                      type="button"
                      role="switch"
                      aria-checked={enabled}
                      onClick={() => toggleNotificationPref(item.key)}
                      className={`w-11 h-6 rounded-full p-0.5 transition-colors shrink-0 ${
                        enabled ? "bg-[#FAFAFA]" : "bg-[#27272A]"
                      }`}
                    >
                      <span
                        className={`block w-5 h-5 rounded-full bg-[#09090B] transition-transform ${
                          enabled ? "translate-x-5" : "translate-x-0"
                        }`}
                      />
                    </button>
                  </div>
                );
              })}
            </div>

            <div className="p-4 rounded-2xl bg-[#18181C] border border-white/[0.08] space-y-2">
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                <span className="text-[#71717A]">Device ID</span>
                <code className="font-mono-tech text-[11px] text-[#A1A1AA] bg-[#09090B] px-2.5 py-1 rounded-lg border border-white/[0.08]">
                  {deviceState.deviceId}
                </code>
              </div>
              <p className="text-xs text-[#A1A1AA] leading-relaxed">
                {deviceState.remoteDeliveryNote}
              </p>
            </div>
          </section>

          {/* 4. LYRICS */}
          <section className="rounded-2xl bg-[#111114] border border-white/[0.08] p-6 space-y-4">
            <div className="flex items-center gap-2.5">
              <Languages className="w-5 h-5 text-[#FAFAFA]" />
              <div>
                <h2 className="type-heading text-lg font-semibold text-[#FAFAFA]">
                  Lyrics
                </h2>
                <p className="type-body text-xs text-[#A1A1AA]">
                  Reading comfort for multilingual songs
                </p>
              </div>
            </div>

            <div className="flex items-center justify-between gap-4 p-4 rounded-2xl bg-[#18181C] border border-white/[0.08]">
              <div>
                <p className="text-sm font-medium text-[#FAFAFA]">
                  Automatic Romanization
                </p>
                <p className="text-xs text-[#A1A1AA] mt-0.5">
                  Display phonetic Latin-script lines alongside non-Latin lyrics
                  across all songs
                </p>
              </div>
              <button
                type="button"
                role="switch"
                aria-checked={autoRomanize}
                onClick={() => onToggleAutoRomanize(!autoRomanize)}
                className={`w-11 h-6 rounded-full p-0.5 transition-colors shrink-0 ${
                  autoRomanize ? "bg-[#FAFAFA]" : "bg-[#27272A]"
                }`}
              >
                <span
                  className={`block w-5 h-5 rounded-full bg-[#09090B] transition-transform ${
                    autoRomanize ? "translate-x-5" : "translate-x-0"
                  }`}
                />
              </button>
            </div>
          </section>

          {/* 5. APP UPDATES (OTA) */}
          <section className="rounded-2xl bg-[#111114] border border-white/[0.08] p-6 space-y-4">
            <div className="flex items-center gap-2.5">
              <RefreshCw className="w-5 h-5 text-[#FAFAFA]" />
              <div>
                <h2 className="type-heading text-lg font-semibold text-[#FAFAFA]">
                  App Updates
                </h2>
                <p className="type-body text-xs text-[#A1A1AA]">
                  Over-the-air UI updates and safe rollback
                </p>
              </div>
            </div>

            <div className="p-4 rounded-2xl bg-[#18181C] border border-white/[0.08] flex flex-col sm:flex-row sm:items-center justify-between gap-4">
              <div className="space-y-1">
                <p className="text-sm font-medium text-[#FAFAFA]">
                  Built-in v{otaStatus?.builtin_version ?? "—"}
                  {otaStatus?.ota_active && otaStatus.ota_version && (
                    <span className="ml-2 px-2 py-0.5 rounded-full text-[11px] font-mono-tech bg-white/[0.08] text-[#FAFAFA]">
                      OTA v{otaStatus.ota_version} active
                    </span>
                  )}
                </p>
                <p className="text-xs text-[#A1A1AA]">
                  {otaStatus?.last_error
                    ? `Last check note: ${otaStatus.last_error}`
                    : otaStatus?.update_available
                      ? "An update is ready to apply."
                      : "Softify checks for lightweight interface & theme updates."}
                </p>
              </div>

              <div className="flex flex-wrap items-center gap-2">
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
                    className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full text-xs font-medium bg-[#111114] text-[#A1A1AA] hover:text-[#FAFAFA] border border-white/[0.08] disabled:opacity-50"
                  >
                    <RotateCcw className="w-3.5 h-3.5" />
                    Rollback
                  </button>
                )}
              </div>
            </div>
          </section>

          {/* 6. LEGAL */}
          <section className="rounded-2xl bg-[#111114] border border-white/[0.08] p-6 flex flex-wrap items-center justify-between gap-4">
            <div className="flex items-center gap-2.5">
              <ShieldCheck className="w-5 h-5 text-[#FAFAFA]" />
              <div>
                <h2 className="type-heading text-lg font-semibold text-[#FAFAFA]">
                  Legal &amp; Privacy
                </h2>
                <p className="type-body text-xs text-[#A1A1AA]">
                  Review Softify&apos;s Terms &amp; Conditions and local-first privacy
                  commitment
                </p>
              </div>
            </div>

            <button
              type="button"
              onClick={onOpenTerms}
              className="px-4 py-2 rounded-full text-xs font-medium bg-[#18181C] text-[#FAFAFA] border border-white/[0.08] hover:bg-[#27272A]"
            >
              View Terms &amp; Privacy
            </button>
          </section>
        </>
      )}
    </div>
  );
}
