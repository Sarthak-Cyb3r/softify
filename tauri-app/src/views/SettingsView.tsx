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
    <div className="sf-fade-in space-y-6 pb-10 max-w-4xl">
      {/* Header + Section Switcher */}
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p className="type-meta text-[11px] uppercase tracking-[0.16em] text-[var(--sf-text-muted)]">
            Preferences
          </p>
          <h1 className="type-editorial font-display text-2xl sm:text-3xl font-semibold text-[var(--sf-text-primary)] mt-1">
            {activeSection === "audiolab" ? "Audio Lab" : "Settings"}
          </h1>
        </div>

        <div className="inline-flex w-fit items-center gap-1 rounded-full border border-[var(--sf-border-subtle)] bg-[var(--sf-surface-pill)] p-1">
          <button
            type="button"
            onClick={() => onSectionChange("general")}
            className={`rounded-full px-4 py-1.5 text-xs font-medium transition-colors ${
              activeSection === "general"
                ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] shadow-sm"
                : "text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)]"
            }`}
          >
            General
          </button>
          <button
            type="button"
            onClick={() => onSectionChange("audiolab")}
            className={`inline-flex items-center gap-1.5 rounded-full px-4 py-1.5 text-xs font-medium transition-colors ${
              activeSection === "audiolab"
                ? "bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] shadow-sm"
                : "text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)]"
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
      <section className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-6 space-y-5">
        <div className="flex items-center gap-2.5">
          <User className="w-5 h-5 text-[var(--sf-accent)]" />
          <div>
            <h2 className="type-heading font-display text-lg font-semibold text-[var(--sf-text-primary)]">
              Profile
            </h2>
            <p className="type-body text-xs text-[var(--sf-text-secondary)]">
              Personalize how Softify greets you in your listening room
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
            className="flex-1 px-4 py-2.5 rounded-2xl bg-[var(--sf-surface-input)] border border-[var(--sf-border-subtle)] text-sm text-[var(--sf-text-primary)] placeholder:text-[var(--sf-text-muted)] focus:outline-none focus:border-[var(--sf-accent)]"
          />
          <button
            type="submit"
            className="inline-flex items-center justify-center gap-1.5 px-5 py-2.5 rounded-full text-xs font-semibold bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] hover:bg-[var(--sf-accent-hover)]"
          >
            <Check className="w-3.5 h-3.5" />
            Save
          </button>
        </form>

        <div className="pt-3 border-t border-[var(--sf-border-subtle)] flex flex-wrap items-center justify-between gap-3">
          <div>
            <p className="text-sm font-medium text-[var(--sf-text-primary)]">
              Welcome Guide
            </p>
            <p className="text-xs text-[var(--sf-text-secondary)]">
              Walk through Softify&apos;s features and setup again anytime
            </p>
          </div>
          <button
            type="button"
            onClick={onRevisitOnboarding}
            className="px-4 py-2 rounded-full text-xs font-medium bg-[var(--sf-surface-pill)] text-[var(--sf-text-primary)] border border-[var(--sf-border-subtle)] hover:bg-[var(--sf-bg-surface-hover)]"
          >
            Replay Welcome Guide
          </button>
        </div>
      </section>

      {/* 2. APPEARANCE & SEASONAL THEMES */}
      <section className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-6 space-y-5">
        <div className="flex items-center gap-2.5">
          <Palette className="w-5 h-5 text-[var(--sf-accent)]" />
          <div>
            <h2 className="type-heading font-display text-lg font-semibold text-[var(--sf-text-primary)]">
              Appearance &amp; Seasonal Themes
            </h2>
            <p className="type-body text-xs text-[var(--sf-text-secondary)]">
              Surface warmth, motion comfort, and seasonal theme readiness
            </p>
          </div>
        </div>

        <div
          className="p-4 rounded-2xl border border-[var(--sf-border-strong)] flex flex-col sm:flex-row sm:items-center justify-between gap-4"
          style={{ background: "var(--sf-grad-hero)" }}
        >
          <div className="space-y-1">
            <div className="inline-flex items-center gap-1.5 text-[11px] font-medium text-[var(--sf-accent)]">
              <Sparkles className="w-3.5 h-3.5" />
              Active Theme
            </div>
            <p className="text-sm font-semibold text-[var(--sf-text-primary)]">
              Warm Listening Room — Default
            </p>
            <p className="text-xs text-[var(--sf-text-secondary)] leading-relaxed">
              Softify&apos;s tokenized theme architecture is ready for future OTA
              seasonal themes (such as Christmas 2026) without requiring a full
              app reinstall.
            </p>
          </div>
          <div className="flex items-center gap-1.5 shrink-0">
            <span className="w-5 h-5 rounded-full bg-[#100e0d] border border-[var(--sf-border-strong)]" />
            <span className="w-5 h-5 rounded-full bg-[#1f1b18] border border-[var(--sf-border-strong)]" />
            <span className="w-5 h-5 rounded-full bg-[#e8a87c] border border-[var(--sf-border-strong)]" />
          </div>
        </div>

        {/* Liquid Glass Toggle */}
        <div className="flex items-center justify-between gap-4 p-4 rounded-2xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)]">
          <div>
            <p className="text-sm font-medium text-[var(--sf-text-primary)]">
              Liquid Glass
            </p>
            <p className="text-xs text-[var(--sf-text-secondary)] mt-0.5">
              Subtle translucent layered surfaces on bars and sheets (lightweight for integrated GPUs; blur softens if Reduce Motion is on)
            </p>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={liquidGlass}
            onClick={() => onToggleLiquidGlass(!liquidGlass)}
            className={`w-11 h-6 rounded-full p-0.5 transition-colors shrink-0 ${
              liquidGlass
                ? "bg-[var(--sf-accent)]"
                : "bg-[var(--sf-border-strong)]"
            }`}
          >
            <span
              className={`block w-5 h-5 rounded-full bg-[var(--sf-bg-base)] transition-transform ${
                liquidGlass ? "translate-x-5" : "translate-x-0"
              }`}
            />
          </button>
        </div>

        <div className="flex items-center justify-between gap-4 p-4 rounded-2xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)]">
          <div>
            <p className="text-sm font-medium text-[var(--sf-text-primary)]">
              Reduce Motion &amp; Backdrop Effects
            </p>
            <p className="text-xs text-[var(--sf-text-secondary)] mt-0.5">
              Disables ambient artwork blur and minimizes UI animations
            </p>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={reduceEffects}
            onClick={() => onToggleReduceEffects(!reduceEffects)}
            className={`w-11 h-6 rounded-full p-0.5 transition-colors shrink-0 ${
              reduceEffects
                ? "bg-[var(--sf-accent)]"
                : "bg-[var(--sf-border-strong)]"
            }`}
          >
            <span
              className={`block w-5 h-5 rounded-full bg-[var(--sf-bg-base)] transition-transform ${
                reduceEffects ? "translate-x-5" : "translate-x-0"
              }`}
            />
          </button>
        </div>
      </section>

      {/* 3. NOTIFICATIONS */}
      <section className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-6 space-y-5">
        <div className="flex items-center gap-2.5">
          <Bell className="w-5 h-5 text-[var(--sf-accent)]" />
          <div>
            <h2 className="type-heading font-display text-lg font-semibold text-[var(--sf-text-primary)]">
              Notifications
            </h2>
            <p className="type-body text-xs text-[var(--sf-text-secondary)]">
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
                className="flex items-center justify-between gap-4 p-4 rounded-2xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)]"
              >
                <div>
                  <p className="text-sm font-medium text-[var(--sf-text-primary)]">
                    {item.title}
                  </p>
                  <p className="text-xs text-[var(--sf-text-secondary)] mt-0.5">
                    {item.desc}
                  </p>
                </div>
                <button
                  type="button"
                  role="switch"
                  aria-checked={enabled}
                  onClick={() => toggleNotificationPref(item.key)}
                  className={`w-11 h-6 rounded-full p-0.5 transition-colors shrink-0 ${
                    enabled
                      ? "bg-[var(--sf-accent)]"
                      : "bg-[var(--sf-border-strong)]"
                  }`}
                >
                  <span
                    className={`block w-5 h-5 rounded-full bg-[var(--sf-bg-base)] transition-transform ${
                      enabled ? "translate-x-5" : "translate-x-0"
                    }`}
                  />
                </button>
              </div>
            );
          })}
        </div>

        <div className="p-4 rounded-2xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] space-y-2">
          <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
            <span className="text-[var(--sf-text-muted)]">Device ID</span>
            <code className="font-mono-tech text-[11px] text-[var(--sf-text-secondary)] bg-[var(--sf-surface-input)] px-2.5 py-1 rounded-lg border border-[var(--sf-border-subtle)]">
              {deviceState.deviceId}
            </code>
          </div>
          <p className="text-xs text-[var(--sf-text-secondary)] leading-relaxed">
            {deviceState.remoteDeliveryNote}
          </p>
        </div>
      </section>

      {/* 4. LYRICS */}
      <section className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-6 space-y-4">
        <div className="flex items-center gap-2.5">
          <Languages className="w-5 h-5 text-[var(--sf-accent)]" />
          <div>
            <h2 className="type-heading font-display text-lg font-semibold text-[var(--sf-text-primary)]">
              Lyrics
            </h2>
            <p className="type-body text-xs text-[var(--sf-text-secondary)]">
              Reading comfort for multilingual songs
            </p>
          </div>
        </div>

        <div className="flex items-center justify-between gap-4 p-4 rounded-2xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)]">
          <div>
            <p className="text-sm font-medium text-[var(--sf-text-primary)]">
              Automatic Romanization
            </p>
            <p className="text-xs text-[var(--sf-text-secondary)] mt-0.5">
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
              autoRomanize
                ? "bg-[var(--sf-accent)]"
                : "bg-[var(--sf-border-strong)]"
            }`}
          >
            <span
              className={`block w-5 h-5 rounded-full bg-[var(--sf-bg-base)] transition-transform ${
                autoRomanize ? "translate-x-5" : "translate-x-0"
              }`}
            />
          </button>
        </div>
      </section>

      {/* 5. APP UPDATES (OTA) */}
      <section className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-6 space-y-4">
        <div className="flex items-center gap-2.5">
          <RefreshCw className="w-5 h-5 text-[var(--sf-accent)]" />
          <div>
            <h2 className="type-heading font-display text-lg font-semibold text-[var(--sf-text-primary)]">
              App Updates
            </h2>
            <p className="type-body text-xs text-[var(--sf-text-secondary)]">
              Over-the-air UI updates and safe rollback
            </p>
          </div>
        </div>

        <div className="p-4 rounded-2xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div className="space-y-1">
            <p className="text-sm font-medium text-[var(--sf-text-primary)]">
              Built-in v{otaStatus?.builtin_version ?? "—"}
              {otaStatus?.ota_active && otaStatus.ota_version && (
                <span className="ml-2 px-2 py-0.5 rounded-full text-[11px] font-mono-tech bg-[var(--sf-bg-accent-soft)] text-[var(--sf-accent)]">
                  OTA v{otaStatus.ota_version} active
                </span>
              )}
            </p>
            <p className="text-xs text-[var(--sf-text-secondary)]">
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
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full text-xs font-semibold bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] hover:bg-[var(--sf-accent-hover)] disabled:opacity-50"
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
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full text-xs font-medium bg-[var(--sf-surface-pill)] text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)] border border-[var(--sf-border-subtle)] disabled:opacity-50"
              >
                <RotateCcw className="w-3.5 h-3.5" />
                Rollback
              </button>
            )}
          </div>
        </div>
      </section>

      {/* 6. LEGAL */}
      <section className="rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] p-6 flex flex-wrap items-center justify-between gap-4">
        <div className="flex items-center gap-2.5">
          <ShieldCheck className="w-5 h-5 text-[var(--sf-accent)]" />
          <div>
            <h2 className="type-heading font-display text-lg font-semibold text-[var(--sf-text-primary)]">
              Legal &amp; Privacy
            </h2>
            <p className="type-body text-xs text-[var(--sf-text-secondary)]">
              Review Softify&apos;s Terms &amp; Conditions and local-first privacy
              commitment
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={onOpenTerms}
          className="px-4 py-2 rounded-full text-xs font-medium bg-[var(--sf-surface-pill)] text-[var(--sf-text-primary)] border border-[var(--sf-border-subtle)] hover:bg-[var(--sf-bg-surface-hover)]"
        >
          View Terms &amp; Privacy
        </button>
      </section>
        </>
      )}
    </div>
  );
}
