#!/bin/bash
# Laedt das Muon3D-Release (OrcaSlicer als WebAssembly) und prueft die festgeschriebenen Pruefsummen.
set -euo pipefail; D=${1:-engine-dl}; mkdir -p "$D/x/engine" "$D/x/profiles" "$D/x/protocol"; cd "$D"
B=https://github.com/Muon-3D/muon3d-slicer-engine/releases/download/v0.6.1
cat > pinned.sha256 <<'S'
1c6b676e0405c387fb9742568f7b142b5cb2ac3942f05022ceb9769d87cac573  muon3d-slicer-engine-0.6.1.tgz
8c349e2fd4f2318ce373e7a657de22047e303b900ed51a3a0ed3ba6fc6ee9f56  muon3d-slicer-profiles-0.6.1.tgz
d576c0847bc0222c62a789f7a4cf242fe2a6bc77fdd94b4c5369de901b27f0c1  muon3d-slicer-engine-protocol-2.4.0.tgz
S
for f in $(awk '{print $2}' pinned.sha256); do [ -f "$f" ] || curl -fsSL --retry 3 -o "$f" "$B/$f"; done
sha256sum -c pinned.sha256
tar xzf muon3d-slicer-engine-0.6.1.tgz -C x/engine; tar xzf muon3d-slicer-profiles-0.6.1.tgz -C x/profiles; tar xzf muon3d-slicer-engine-protocol-2.4.0.tgz -C x/protocol
