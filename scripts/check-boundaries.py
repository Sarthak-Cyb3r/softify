#!/usr/bin/env python3
"""Enforce Softify hard crate boundary rules (PLAN.md Section 3.3) via `cargo metadata`."""

import json
import subprocess
import sys

CORE_CRATES = {
    "sfy-domain",
    "sfy-ports",
    "sfy-quality",
    "sfy-dsp",
    "sfy-lyrics",
    "sfy-library",
    "sfy-audio",
    "sfy-import",
    "sfy-app",
}

FORBIDDEN_PREFIXES = ("sfy-prov-", "sfy-imp-", "sfy-plat-")
FORBIDDEN_EXACT = {"sfy-store", "sfy-ffi"}


def main() -> int:
    raw = subprocess.check_output(
        ["cargo", "metadata", "--format-version", "1", "--no-deps"],
        text=True,
    )
    meta = json.loads(raw)
    violations = []

    for pkg in meta["packages"]:
        name = pkg["name"]
        deps = {d["name"] for d in pkg["dependencies"]}

        if name in CORE_CRATES:
            for dep in sorted(deps):
                if dep in FORBIDDEN_EXACT or dep.startswith(FORBIDDEN_PREFIXES):
                    violations.append(f"{name} -> {dep} (core crate must not depend on concrete provider/store/platform/ffi)")

        if name.startswith("sfy-plat-android"):
            for dep in sorted(deps):
                if dep.startswith("sfy-plat-linux"):
                    violations.append(f"{name} -> {dep} (Android crate must not depend on Linux crate)")

        if name.startswith("sfy-plat-linux"):
            for dep in sorted(deps):
                if dep.startswith("sfy-plat-android"):
                    violations.append(f"{name} -> {dep} (Linux crate must not depend on Android crate)")

    if violations:
        print("BOUNDARY VIOLATIONS DETECTED:", file=sys.stderr)
        for v in violations:
            print(f"  - {v}", file=sys.stderr)
        return 1

    print(f"Boundary check passed ({len(meta['packages'])} workspace crates checked).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
