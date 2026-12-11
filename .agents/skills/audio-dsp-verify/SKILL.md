---
name: audio-dsp-verify
description: >-
  Verify changes to sfy-audio or sfy-dsp in Softify. Use when implementing or modifying
  the HTTP Range source, Symphonia/Opus decoders, resampler, gapless/crossfade mixer,
  rtrb ring buffer, cpal output, or DSP Effect implementations.
---

# Softify Audio & DSP Verification

Enforces `PLAN.md` Sections 3.4, 5, 6, and 7 on every audio or DSP change.

## Non-Negotiable Invariants

- **Real-time callback safety:** Zero heap allocations, zero mutexes/locks, and zero IO inside the `cpal` audio callback. Drain only from `rtrb`; swap DSP parameters/chains only via atomics or `ArcSwap`.
- **Quality honesty:** Never label a stream with a bitrate/codec it does not have. Preserve source streams without hidden transcoding or fake upscaling; report resampling explicitly.
- **Sample-accurate position:** Derive playback position from samples actually delivered to output, not wall-clock timers.
- **Modular DSP:** Adding an effect = one file implementing `Effect` (`prepare` allocates, `process` is real-time safe, `set_params` is lock-free). Bypassed effects must cost nothing.

## Verification Checklist

1. **DSP math & safety tests (`sfy-dsp`):**
   - Silence input produces silence output.
   - NaN / subnormal / denormal safety (no runaway values).
   - Frequency-response / impulse assertions for EQ & filters.
   - Toggle-without-glitch tests during active processing.
2. **Playback & fault-injection tests (`sfy-audio` with `FakeOutput` + fake clock):**
   - Seek accuracy.
   - URL expiry (`403`/`410`) transparent re-resolve and retry.
   - Network drop / slow stream recovery.
   - Gapless transition and equal-power crossfade (no double-trigger or gap).
3. **Run:** `cargo test -p sfy-audio -p sfy-dsp -p sfy-quality` and report exact pass/fail counts.
