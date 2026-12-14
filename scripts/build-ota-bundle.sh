#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="${1:-5.0.1}"
OUT_DIR="${ROOT}/target/ota"

mkdir -p "${OUT_DIR}"
(cd "${ROOT}/tauri-app" && npm run build)

TARBALL="${OUT_DIR}/softify-ui-${VERSION}.tar.gz"
tar -C "${ROOT}/tauri-app/dist" -czf "${TARBALL}" .
SHA256="$(sha256sum "${TARBALL}" | awk '{print $1}')"

cat > "${OUT_DIR}/ui-manifest.json" <<EOF
{
  "version": "${VERSION}",
  "min_core_version": "5.0.0",
  "url": "https://github.com/Sarthak-Cyb3r/softify/releases/download/ui-ota/softify-ui-${VERSION}.tar.gz",
  "sha256": "${SHA256}"
}
EOF

echo "Built OTA bundle: ${TARBALL}"
echo "Manifest:         ${OUT_DIR}/ui-manifest.json"
cat "${OUT_DIR}/ui-manifest.json"
