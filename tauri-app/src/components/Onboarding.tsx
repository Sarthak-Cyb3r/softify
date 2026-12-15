import React, { useState } from "react";
import {
  AudioWaveform,
  Bell,
  Check,
  ChevronLeft,
  ChevronRight,
  Compass,
  FileCheck2,
  Library,
  Mic2,
  Sparkles,
  User,
} from "lucide-react";
import {
  getNotificationDeviceState,
  loadNotificationPreferences,
  saveNotificationPreferences,
  type NotificationPreferences,
} from "../notifications";

export const TERMS_VERSION = "5.0.0";

const ONBOARDING_DONE_KEY = "softify.onboarding.completed.v1";
const DISPLAY_NAME_KEY = "softify.user.displayName.v1";
const TERMS_ACCEPTED_KEY = "softify.terms.accepted.v1";

export interface TermsAcceptance {
  accepted: boolean;
  version: string;
  acceptedAt: string;
}

export function getUserDisplayName(): string {
  try {
    return localStorage.getItem(DISPLAY_NAME_KEY)?.trim() ?? "";
  } catch {
    return "";
  }
}

export function setUserDisplayName(name: string): void {
  try {
    localStorage.setItem(DISPLAY_NAME_KEY, name.trim());
  } catch {
    // ignore storage errors
  }
}

export function hasCompletedOnboarding(): boolean {
  try {
    const done = localStorage.getItem(ONBOARDING_DONE_KEY) === "true";
    const rawTerms = localStorage.getItem(TERMS_ACCEPTED_KEY);
    if (!done || !rawTerms) return false;
    const parsed = JSON.parse(rawTerms) as Partial<TermsAcceptance>;
    return Boolean(parsed.accepted && parsed.version === TERMS_VERSION);
  } catch {
    return false;
  }
}

export function saveOnboardingCompletion(displayName: string): void {
  setUserDisplayName(displayName);
  try {
    localStorage.setItem(ONBOARDING_DONE_KEY, "true");
    const terms: TermsAcceptance = {
      accepted: true,
      version: TERMS_VERSION,
      acceptedAt: new Date().toISOString(),
    };
    localStorage.setItem(TERMS_ACCEPTED_KEY, JSON.stringify(terms));
  } catch {
    // ignore storage errors
  }
}

export function Onboarding({
  initialName,
  onComplete,
}: {
  initialName?: string;
  onComplete: (displayName: string) => void;
}) {
  const [step, setStep] = useState(0);
  const [displayName, setDisplayName] = useState(() => initialName ?? getUserDisplayName());
  const [notifPrefs, setNotifPrefs] = useState<NotificationPreferences>(() =>
    loadNotificationPreferences(),
  );
  const [termsAccepted, setTermsAccepted] = useState(false);

  const totalSteps = 7;
  const deviceState = getNotificationDeviceState();

  const togglePref = (key: keyof NotificationPreferences) => {
    const next = { ...notifPrefs, [key]: !notifPrefs[key] };
    setNotifPrefs(next);
    saveNotificationPreferences(next);
  };

  const handleFinish = () => {
    if (!termsAccepted) return;
    saveNotificationPreferences(notifPrefs);
    const cleaned = displayName.trim();
    saveOnboardingCompletion(cleaned);
    onComplete(cleaned);
  };

  const stepMeta = [
    { label: "Welcome", icon: Sparkles },
    { label: "Discover", icon: Compass },
    { label: "Library", icon: Library },
    { label: "Lyrics", icon: Mic2 },
    { label: "Your Identity", icon: User },
    { label: "Preferences", icon: Bell },
    { label: "Terms", icon: FileCheck2 },
  ];

  const CurrentIcon = stepMeta[step].icon;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4 sm:p-6 overflow-y-auto"
      style={{
        backgroundColor: "var(--sf-bg-base)",
        backgroundImage: "var(--sf-grad-onboarding)",
      }}
    >
      <div className="w-full max-w-xl rounded-3xl bg-[var(--sf-surface-card)] border border-[var(--sf-border-subtle)] shadow-2xl overflow-hidden flex flex-col">
        {/* Progress Header */}
        <div className="px-6 pt-6 pb-4 border-b border-[var(--sf-border-subtle)] flex items-center justify-between gap-4">
          <div className="flex items-center gap-2.5">
            <span className="w-8 h-8 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] flex items-center justify-center">
              <AudioWaveform className="w-4 h-4" />
            </span>
            <div>
              <p className="font-display text-sm font-bold text-[var(--sf-text-primary)]">
                Softify
              </p>
              <p className="text-[11px] text-[var(--sf-text-muted)]">
                Step {step + 1} of {totalSteps} · {stepMeta[step].label}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-1.5">
            {stepMeta.map((s, idx) => (
              <span
                key={s.label}
                className={`h-1.5 rounded-full transition-all duration-200 ${
                  idx === step
                    ? "w-6 bg-[var(--sf-accent)]"
                    : idx < step
                      ? "w-2.5 bg-[var(--sf-accent)]/60"
                      : "w-2 bg-[var(--sf-border-strong)]"
                }`}
              />
            ))}
          </div>
        </div>

        {/* Step Body */}
        <div className="p-6 sm:p-8 flex-1 flex flex-col gap-5 min-h-[320px]">
          <div className="w-11 h-11 rounded-2xl bg-[var(--sf-bg-accent-soft)] border border-[var(--sf-border-subtle)] text-[var(--sf-accent)] flex items-center justify-center">
            <CurrentIcon className="w-5 h-5" />
          </div>

          {step === 0 && (
            <div className="flex flex-col gap-3">
              <h1 className="font-display text-2xl sm:text-3xl font-bold text-[var(--sf-text-primary)]">
                Welcome to your warm listening space
              </h1>
              <p className="text-sm leading-relaxed text-[var(--sf-text-secondary)]">
                Softify is crafted for calm, distraction-free music listening. Settle in with rich
                album artwork, thoughtful playback controls, and an inviting dark atmosphere designed
                to stay fast and gentle on your hardware.
              </p>
              <div className="mt-2 grid grid-cols-1 sm:grid-cols-3 gap-2.5">
                {[
                  ["Cozy Design", "Warm espresso surfaces easy on the eyes"],
                  ["Smooth Playback", "High quality streaming & gapless flow"],
                  ["Yours Locally", "Playlists & preferences stay on your device"],
                ].map(([title, desc]) => (
                  <div
                    key={title}
                    className="rounded-2xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] p-3"
                  >
                    <p className="text-xs font-semibold text-[var(--sf-text-primary)]">{title}</p>
                    <p className="text-[11px] text-[var(--sf-text-muted)] mt-1">{desc}</p>
                  </div>
                ))}
              </div>
            </div>
          )}

          {step === 1 && (
            <div className="flex flex-col gap-3">
              <h2 className="font-display text-2xl font-bold text-[var(--sf-text-primary)]">
                Discover music effortlessly
              </h2>
              <p className="text-sm leading-relaxed text-[var(--sf-text-secondary)]">
                Search across songs, albums, and artists, or browse curated moods right from Search.
                Tap any artist name to open their full profile with top tracks and releases.
              </p>
              <div className="rounded-2xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] p-4 flex flex-col gap-2 text-xs text-[var(--sf-text-secondary)]">
                <p className="font-semibold text-[var(--sf-text-primary)]">Quick tips</p>
                <p>• Click any song to play immediately, or queue it for later.</p>
                <p>• Use mood chips on Home and genre cards in Search for instant inspiration.</p>
              </div>
            </div>
          )}

          {step === 2 && (
            <div className="flex flex-col gap-3">
              <h2 className="font-display text-2xl font-bold text-[var(--sf-text-primary)]">
                Your Library, neatly organized
              </h2>
              <p className="text-sm leading-relaxed text-[var(--sf-text-secondary)]">
                Keep your favorite tracks, listening history, and custom playlists in one place. You
                can also import existing playlists via link or CSV whenever you want.
              </p>
              <div className="rounded-2xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] p-4 flex flex-col gap-2 text-xs text-[var(--sf-text-secondary)]">
                <p className="font-semibold text-[var(--sf-text-primary)]">Everything at hand</p>
                <p>• Heart any track to save it to Likes.</p>
                <p>• Create, rename, or queue full playlists with one click.</p>
              </div>
            </div>
          )}

          {step === 3 && (
            <div className="flex flex-col gap-3">
              <h2 className="font-display text-2xl font-bold text-[var(--sf-text-primary)]">
                Sing along with synced Lyrics
              </h2>
              <p className="text-sm leading-relaxed text-[var(--sf-text-secondary)]">
                Open the Lyrics view from the player bar or Now Playing screen to follow line-by-line
                synced lyrics, tap any line to jump there, adjust timing, or turn on Romanized text
                in Settings.
              </p>
              <div className="rounded-2xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] p-4 flex flex-col gap-2 text-xs text-[var(--sf-text-secondary)]">
                <p className="font-semibold text-[var(--sf-text-primary)]">Player Skins</p>
                <p>• Switch between Flagship, Turntable, Cassette, Click-Wheel, and Minimal.</p>
              </div>
            </div>
          )}

          {step === 4 && (
            <div className="flex flex-col gap-3">
              <h2 className="font-display text-2xl font-bold text-[var(--sf-text-primary)]">
                What should we call you?
              </h2>
              <p className="text-sm leading-relaxed text-[var(--sf-text-secondary)]">
                Personalize your Home greeting. This name is stored only on your device and can be
                updated anytime.
              </p>
              <label className="flex flex-col gap-2 mt-1">
                <span className="text-xs font-medium text-[var(--sf-text-secondary)]">
                  Display Name (optional)
                </span>
                <input
                  type="text"
                  maxLength={40}
                  value={displayName}
                  onChange={(e) => setDisplayName(e.target.value)}
                  placeholder="e.g. Alex"
                  className="w-full px-4 py-3 rounded-2xl bg-[var(--sf-surface-input)] border border-[var(--sf-border-strong)] text-sm text-[var(--sf-text-primary)] placeholder-[var(--sf-text-muted)] focus:outline-none focus:border-[var(--sf-accent)]"
                />
              </label>
              <p className="text-xs text-[var(--sf-text-muted)]">
                Preview:{" "}
                <span className="text-[var(--sf-text-primary)] font-medium">
                  Good evening{displayName.trim() ? `, ${displayName.trim()}` : ""}
                </span>
              </p>
            </div>
          )}

          {step === 5 && (
            <div className="flex flex-col gap-3">
              <h2 className="font-display text-2xl font-bold text-[var(--sf-text-primary)]">
                Local Notification Preferences
              </h2>
              <p className="text-sm leading-relaxed text-[var(--sf-text-secondary)]">
                Choose which updates you would like to hear about. These preferences are saved
                locally on this device. Remote push delivery will activate later when connected to
                the future Softify admin dashboard.
              </p>

              <div className="flex flex-col gap-2 mt-1">
                {(
                  [
                    [
                      "newReleases",
                      "New Releases",
                      "Updates when artists you follow drop new music",
                    ],
                    [
                      "appUpdates",
                      "App & Theme Updates",
                      "Notices when a new Softify release or theme is ready",
                    ],
                    [
                      "announcements",
                      "Announcements",
                      "Occasional highlights and seasonal notes",
                    ],
                  ] as const
                ).map(([key, title, desc]) => {
                  const active = notifPrefs[key];
                  return (
                    <button
                      key={key}
                      type="button"
                      onClick={() => togglePref(key)}
                      className="flex items-center justify-between gap-3 p-3.5 rounded-2xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] hover:bg-[var(--sf-surface-card-hover)] text-left"
                    >
                      <div>
                        <p className="text-sm font-medium text-[var(--sf-text-primary)]">{title}</p>
                        <p className="text-xs text-[var(--sf-text-muted)]">{desc}</p>
                      </div>
                      <span
                        className={`w-10 h-6 rounded-full p-0.5 transition-colors shrink-0 flex items-center ${
                          active ? "bg-[var(--sf-accent)]" : "bg-[var(--sf-border-strong)]"
                        }`}
                      >
                        <span
                          className={`w-5 h-5 rounded-full transition-transform ${
                            active
                              ? "translate-x-4 bg-[var(--sf-accent-contrast)]"
                              : "translate-x-0 bg-[var(--sf-text-secondary)]"
                          }`}
                        />
                      </span>
                    </button>
                  );
                })}
              </div>

              <p className="text-[11px] text-[var(--sf-text-muted)] mt-1">
                Local Device ID: <span className="font-mono-tech">{deviceState.deviceId}</span> ·
                Remote push: awaiting admin dashboard
              </p>
            </div>
          )}

          {step === 6 && (
            <div className="flex flex-col gap-3">
              <h2 className="font-display text-2xl font-bold text-[var(--sf-text-primary)]">
                Terms & Conditions
              </h2>
              <p className="text-xs text-[var(--sf-text-secondary)]">
                Please review and accept the Softify Terms & Conditions (v{TERMS_VERSION}) to
                continue.
              </p>

              <div className="h-44 overflow-y-auto rounded-2xl bg-[var(--sf-surface-input)] border border-[var(--sf-border-subtle)] p-4 text-xs leading-relaxed text-[var(--sf-text-secondary)] space-y-2.5">
                <p className="font-semibold text-[var(--sf-text-primary)]">
                  Softify Desktop Player — Terms of Use (Version {TERMS_VERSION})
                </p>
                <p>
                  1. Personal Listening: Softify is provided for personal, non-commercial audio
                  playback and library organization on your own device.
                </p>
                <p>
                  2. Local Data & Privacy: Your display name, playlists, favorites, audio
                  preferences, and local device registration ID are stored locally on your machine.
                  Softify does not sell or share your personal listening habits.
                </p>
                <p>
                  3. Third-Party Content: Track metadata, artwork, lyrics, and audio streams
                  accessed through Softify remain the property of their respective rights holders
                  and source services.
                </p>
                <p>
                  4. Updates & Notifications: Optional UI updates and future remote notification
                  features require explicit connectivity and may be configured or disabled at any
                  time in Settings.
                </p>
                <p>
                  5. Acceptance: By checking the box below, you confirm that you have read and
                  agree to these terms for Softify v{TERMS_VERSION}.
                </p>
              </div>

              <label className="flex items-start gap-3 p-3 rounded-2xl bg-[var(--sf-bg-elevated)] border border-[var(--sf-border-subtle)] cursor-pointer select-none">
                <input
                  type="checkbox"
                  checked={termsAccepted}
                  onChange={(e) => setTermsAccepted(e.target.checked)}
                  className="sr-only"
                />
                <span
                  className={`mt-0.5 w-5 h-5 rounded-md border flex items-center justify-center shrink-0 transition-colors ${
                    termsAccepted
                      ? "bg-[var(--sf-accent)] border-[var(--sf-accent)] text-[var(--sf-accent-contrast)]"
                      : "bg-[var(--sf-surface-input)] border-[var(--sf-border-strong)]"
                  }`}
                >
                  {termsAccepted && <Check className="w-3.5 h-3.5 stroke-[2.5]" />}
                </span>
                <span className="text-xs leading-relaxed text-[var(--sf-text-primary)]">
                  I have read and agree to the Softify Terms & Conditions (v{TERMS_VERSION}).
                </span>
              </label>
            </div>
          )}
        </div>

        {/* Footer Controls */}
        <div className="px-6 py-4 border-t border-[var(--sf-border-subtle)] bg-[var(--sf-bg-elevated)] flex items-center justify-between gap-3">
          <button
            type="button"
            disabled={step === 0}
            onClick={() => setStep((s) => Math.max(0, s - 1))}
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full border border-[var(--sf-border-strong)] text-xs font-medium text-[var(--sf-text-secondary)] hover:text-[var(--sf-text-primary)] disabled:opacity-35"
          >
            <ChevronLeft className="w-4 h-4" />
            Back
          </button>

          {step < totalSteps - 1 ? (
            <button
              type="button"
              onClick={() => setStep((s) => Math.min(totalSteps - 1, s + 1))}
              className="inline-flex items-center gap-1.5 px-5 py-2 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] text-xs font-semibold hover:brightness-105"
            >
              Continue
              <ChevronRight className="w-4 h-4" />
            </button>
          ) : (
            <button
              type="button"
              disabled={!termsAccepted}
              onClick={handleFinish}
              className="inline-flex items-center gap-1.5 px-5 py-2 rounded-full bg-[var(--sf-accent)] text-[var(--sf-accent-contrast)] text-xs font-semibold disabled:opacity-40"
            >
              Continue to Softify
              <Check className="w-4 h-4" />
            </button>
          )}
        </div>
      </div>
    </div>
  );
}
