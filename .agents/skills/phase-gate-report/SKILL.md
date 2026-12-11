---
name: phase-gate-report
description: >-
  Close out a Softify development phase and produce the mandatory Section 12 report.
  Use at the end of Phase 0–9 after completing tasks to run all CI/verification checks,
  audit stubs and [VERIFY] items, and generate the phone + Linux manual test checklist.
---

# Softify Phase Gate & Report

Follow `PLAN.md` Operating Rules 1, 3, 4, 8, 9, 10 and Section 12.

## Pre-Report Checks

1. **Run real checks** (never claim anything passes without running it after the final edit):
   - `cargo fmt --check`
   - `cargo clippy --workspace --all-targets -- -D warnings`
   - `cargo test --workspace`
   - `cargo deny check` (when configured)
   - Boundary-check script (when configured)
   - Linux build + Android APK build (local or CI workflow status)
2. **Audit honesty:**
   - Every stubbed item in code is marked `// STUB`, never shown as working in UI, and listed under **Not done / stubs**.
   - Every unverified external fact is marked `[VERIFY]`.
   - No fake or hardcoded audio quality values.

## Required Output Structure (`PLAN.md` Section 12)

1. **Implemented** (what actually works, verified with observed output)
2. **Files changed** (clickable file links)
3. **Tests run** (exact commands + real pass/fail counts)
4. **Not done / stubs** (explicit list)
5. **Decisions made** (and links to ADRs in `docs/adr/`)
6. **Risks and technical debt**
7. **`[VERIFY]` items** still open
8. **Manual test checklist** for the Director (physical Android phone via CI APK + Diagnostics screen, and Linux Desktop), with exact steps and expected results
9. **Proposed next step** (stop and wait for Director approval before starting the next phase)
