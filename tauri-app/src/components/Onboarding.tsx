import React, { useEffect, useState } from "react";
import {
  ArrowLeft,
  ArrowRight,
  Check,
  Disc3,
  Heart,
  Languages,
  Search,
  ShieldCheck,
  Sparkles,
  User,
  Wifi,
  X,
} from "lucide-react";

export const TERMS_VERSION = "2026-12-v1";

export interface OnboardingProps {
  open: boolean;
  initialName: string;
  isReplay?: boolean;
  onComplete: (displayName: string) => void;
  onClose?: () => void;
}

const TOTAL_STEPS = 7;

export function Onboarding({
  open,
  initialName,
  isReplay = false,
  onComplete,
  onClose,
}: OnboardingProps) {
  const [step, setStep] = useState(0);
  const [displayName, setDisplayName] = useState(initialName);
  const [agreedTerms, setAgreedTerms] = useState(isReplay);

  useEffect(() => {
    if (open) {
      setStep(0);
      setDisplayName(initialName);
      setAgreedTerms(isReplay);
    }
  }, [open, initialName, isReplay]);

  if (!open) return null;

  const isLastStep = step === TOTAL_STEPS - 1;

  const handleNext = () => {
    if (!isLastStep) {
      setStep((s) => Math.min(TOTAL_STEPS - 1, s + 1));
    } else if (agreedTerms) {
      onComplete(displayName.trim() || "Listener");
    }
  };

  const handleBack = () => {
    setStep((s) => Math.max(0, s - 1));
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/80 backdrop-blur-md"
      role="dialog"
      aria-modal="true"
      aria-label="Softify Welcome Guide"
    >
      <div className="sf-fade-in relative w-full max-w-xl rounded-2xl bg-[#111114] border border-white/[0.12] shadow-2xl overflow-hidden">
        {/* Top Bar: Step Dots & Optional Close on Replay */}
        <div className="flex items-center justify-between px-6 pt-5 pb-3">
          <div className="flex items-center gap-1.5">
            {Array.from({ length: TOTAL_STEPS }).map((_, idx) => (
              <span
                key={idx}
                className={`h-1.5 rounded-full transition-all ${
                  idx === step
                    ? "w-6 bg-[#FAFAFA]"
                    : idx < step
                      ? "w-2 bg-[#FAFAFA]/45"
                      : "w-2 bg-white/[0.12]"
                }`}
              />
            ))}
          </div>

          <div className="flex items-center gap-3">
            <span className="type-meta text-[11px] font-mono-tech text-[#71717A]">
              {step + 1} / {TOTAL_STEPS}
            </span>
            {isReplay && onClose && (
              <button
                type="button"
                onClick={onClose}
                className="p-1.5 rounded-full text-[#71717A] hover:text-[#FAFAFA] hover:bg-white/[0.06]"
                aria-label="Close guide"
              >
                <X className="w-4 h-4" />
              </button>
            )}
          </div>
        </div>

        {/* Step Content */}
        <div className="px-7 py-5 min-h-[320px] flex flex-col justify-center">
          {/* STEP 1: WELCOME */}
          {step === 0 && (
            <div className="space-y-4">
              <div className="w-14 h-14 rounded-2xl bg-[#18181C] border border-white/[0.12] flex items-center justify-center">
                <Disc3 className="w-7 h-7 text-[#FAFAFA]" />
              </div>
              <p className="type-meta text-[11px] uppercase tracking-[0.16em] text-[#71717A]">
                Welcome to Softify
              </p>
              <h2 className="type-heading text-2xl sm:text-3xl font-semibold tracking-tight text-[#FAFAFA]">
                Your Pure-Dark Listening Space
              </h2>
              <p className="type-body text-sm text-[#A1A1AA] leading-relaxed">
                Softify is a quiet, uncluttered space built for focused listening.
                No noisy feeds or algorithmic clutter—just your music, synced
                lyrics, and acoustic tuning in one clean home.
              </p>
            </div>
          )}

          {/* STEP 2: DISCOVER */}
          {step === 1 && (
            <div className="space-y-4">
              <div className="w-14 h-14 rounded-2xl bg-[#18181C] border border-white/[0.08] flex items-center justify-center">
                <Search className="w-7 h-7 text-[#FAFAFA]" />
              </div>
              <p className="type-meta text-[11px] uppercase tracking-[0.16em] text-[#71717A]">
                Discover
              </p>
              <h2 className="type-heading text-2xl font-semibold tracking-tight text-[#FAFAFA]">
                Instant Search &amp; Artist Worlds
              </h2>
              <p className="type-body text-sm text-[#A1A1AA] leading-relaxed">
                Find tracks, albums, and artists in moments. Click any artist name
                to open their profile, browse top songs and discographies, and
                queue what fits your mood.
              </p>
            </div>
          )}

          {/* STEP 3: COLLECTION */}
          {step === 2 && (
            <div className="space-y-4">
              <div className="w-14 h-14 rounded-2xl bg-[#18181C] border border-white/[0.08] flex items-center justify-center">
                <Heart className="w-7 h-7 text-[#FAFAFA] fill-[#FAFAFA]" />
              </div>
              <p className="type-meta text-[11px] uppercase tracking-[0.16em] text-[#71717A]">
                Collection
              </p>
              <h2 className="type-heading text-2xl font-semibold tracking-tight text-[#FAFAFA]">
                Playlists, Favorites &amp; Spotify Import
              </h2>
              <p className="type-body text-sm text-[#A1A1AA] leading-relaxed">
                Keep your liked songs, listening timeline, and custom playlists
                organized locally. Already have playlists on Spotify? Bring them
                over in seconds with the built-in importer.
              </p>
            </div>
          )}

          {/* STEP 4: LYRICS */}
          {step === 3 && (
            <div className="space-y-4">
              <div className="w-14 h-14 rounded-2xl bg-[#18181C] border border-white/[0.08] flex items-center justify-center">
                <Languages className="w-7 h-7 text-[#FAFAFA]" />
              </div>
              <p className="type-meta text-[11px] uppercase tracking-[0.16em] text-[#71717A]">
                Lyrics
              </p>
              <h2 className="type-heading text-2xl font-semibold tracking-tight text-[#FAFAFA]">
                Synced Lyrics &amp; Romanization
              </h2>
              <p className="type-body text-sm text-[#A1A1AA] leading-relaxed">
                Follow along line by line with time-synced lyrics. Listening to
                songs in Japanese, Korean, or other scripts? Enable automatic
                romanization to read phonetic pronunciations effortlessly.
              </p>
              <div className="p-3.5 rounded-2xl bg-[#18181C] border border-white/[0.08] space-y-1">
                <p className="text-sm font-medium text-[#FAFAFA]">
                  夜に駆ける
                </p>
                <p className="text-xs text-[#A1A1AA]">
                  Yoru ni kakeru
                </p>
              </div>
            </div>
          )}

          {/* STEP 5: YOUR IDENTITY */}
          {step === 4 && (
            <div className="space-y-4">
              <div className="w-14 h-14 rounded-2xl bg-[#18181C] border border-white/[0.08] flex items-center justify-center">
                <User className="w-7 h-7 text-[#FAFAFA]" />
              </div>
              <p className="type-meta text-[11px] uppercase tracking-[0.16em] text-[#71717A]">
                Your Identity
              </p>
              <h2 className="type-heading text-2xl font-semibold tracking-tight text-[#FAFAFA]">
                What should we call you?
              </h2>
              <p className="type-body text-sm text-[#A1A1AA] leading-relaxed">
                Stored only on this device to personalize your listening space.
              </p>
              <input
                type="text"
                value={displayName}
                onChange={(e) => setDisplayName(e.target.value)}
                placeholder="Enter your name (e.g. Alex)"
                maxLength={40}
                autoFocus
                className="w-full px-4 py-3 rounded-xl bg-[#09090B] border border-white/[0.12] text-base text-[#FAFAFA] placeholder:text-[#71717A] focus:outline-none focus:border-white/[0.32]"
              />
            </div>
          )}

          {/* STEP 6: PERMISSIONS */}
          {step === 5 && (
            <div className="space-y-4">
              <div className="w-14 h-14 rounded-2xl bg-[#18181C] border border-white/[0.08] flex items-center justify-center">
                <Wifi className="w-7 h-7 text-[#FAFAFA]" />
              </div>
              <p className="type-meta text-[11px] uppercase tracking-[0.16em] text-[#71717A]">
                Permissions
              </p>
              <h2 className="type-heading text-2xl font-semibold tracking-tight text-[#FAFAFA]">
                What Softify Uses &amp; Why
              </h2>
              <div className="space-y-2.5 pt-1">
                <div className="p-3.5 rounded-2xl bg-[#18181C] border border-white/[0.08]">
                  <p className="text-sm font-medium text-[#FAFAFA]">
                    Local Storage
                  </p>
                  <p className="text-xs text-[#A1A1AA] mt-0.5">
                    Saves your playlists, liked songs, listening history, and EQ
                    preferences directly on your device.
                  </p>
                </div>
                <div className="p-3.5 rounded-2xl bg-[#18181C] border border-white/[0.08]">
                  <p className="text-sm font-medium text-[#FAFAFA]">
                    Network &amp; Media Playback
                  </p>
                  <p className="text-xs text-[#A1A1AA] mt-0.5">
                    Streams audio, fetches artwork and lyrics, and checks for
                    optional interface updates.
                  </p>
                </div>
              </div>
            </div>
          )}

          {/* STEP 7: TERMS & CONDITIONS */}
          {step === 6 && (
            <div className="space-y-4">
              <div className="flex items-center gap-2.5">
                <ShieldCheck className="w-6 h-6 text-[#FAFAFA]" />
                <div>
                  <p className="type-meta text-[11px] uppercase tracking-[0.16em] text-[#71717A]">
                    Final Step
                  </p>
                  <h2 className="type-heading text-xl font-semibold tracking-tight text-[#FAFAFA]">
                    Terms &amp; Privacy Summary
                  </h2>
                </div>
              </div>

              <div className="h-44 overflow-y-auto p-4 rounded-2xl bg-[#09090B] border border-white/[0.08] text-xs text-[#A1A1AA] space-y-3 leading-relaxed">
                <p>
                  <strong className="text-[#FAFAFA]">
                    1. Local-First Data:
                  </strong>{" "}
                  Your display name, playlists, favorites, listening history, and
                  audio preferences are stored locally on your device. Softify does
                  not sell personal data or run third-party ad trackers.
                </p>
                <p>
                  <strong className="text-[#FAFAFA]">
                    2. Third-Party Media Sources:
                  </strong>{" "}
                  Softify searches and streams publicly accessible music metadata,
                  artwork, and lyrics from supported providers. Availability of
                  specific tracks depends on those external services.
                </p>
                <p>
                  <strong className="text-[#FAFAFA]">
                    3. Responsible Use:
                  </strong>{" "}
                  You agree to use Softify for personal, non-commercial listening
                  in accordance with applicable laws and the terms of any
                  connected services.
                </p>
                <p>
                  <strong className="text-[#FAFAFA]">
                    4. Software Updates:
                  </strong>{" "}
                  Optional over-the-air updates may refresh the app interface or
                  themes. You can roll back to the built-in release at any time in
                  Settings.
                </p>
                <p className="text-[#71717A]">
                  Version {TERMS_VERSION}
                </p>
              </div>

              <label className="flex items-center gap-3 p-3 rounded-2xl bg-[#18181C] border border-white/[0.08] cursor-pointer select-none">
                <input
                  type="checkbox"
                  checked={agreedTerms}
                  onChange={(e) => setAgreedTerms(e.target.checked)}
                  className="w-4 h-4 accent-[#FAFAFA] rounded cursor-pointer"
                />
                <span className="text-xs font-medium text-[#FAFAFA]">
                  I agree to the Terms and Conditions
                </span>
              </label>
            </div>
          )}
        </div>

        {/* Footer Navigation */}
        <div className="flex items-center justify-between px-7 py-5 border-t border-white/[0.08] bg-[#09090B]/60">
          <button
            type="button"
            onClick={handleBack}
            disabled={step === 0}
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full text-xs font-medium text-[#A1A1AA] hover:text-[#FAFAFA] disabled:opacity-30"
          >
            <ArrowLeft className="w-3.5 h-3.5" />
            Back
          </button>

          <button
            type="button"
            onClick={handleNext}
            disabled={isLastStep && !agreedTerms}
            className="inline-flex items-center gap-2 px-5 py-2.5 rounded-full text-xs font-semibold bg-[#FAFAFA] text-[#09090B] hover:bg-white disabled:opacity-40"
          >
            {isLastStep ? (
              <>
                <Check className="w-3.5 h-3.5" />
                Continue
              </>
            ) : (
              <>
                <Sparkles className="w-3.5 h-3.5" />
                Next
                <ArrowRight className="w-3.5 h-3.5" />
              </>
            )}
          </button>
        </div>
      </div>
    </div>
  );
}
