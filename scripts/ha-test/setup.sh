#!/usr/bin/env bash
# Prepares the HA config for the test setup: base configuration.yaml (reverse proxy) and the
# Homematic(IP) Local custom integration at a pinned tag. Idempotent; run once before `up`.
set -euo pipefail
cd "$(dirname "$0")"
HMIP_LOCAL_TAG="${HMIP_LOCAL_TAG:-2.13.0}"

mkdir -p data/config/custom_components data/caddy
if [ ! -f data/config/configuration.yaml ]; then
  cat > data/config/configuration.yaml <<'EOF'
default_config:

http:
  use_x_forwarded_for: true
  trusted_proxies:
    - 172.16.0.0/12
EOF
fi

if [ ! -d data/config/custom_components/homematicip_local ]; then
  tmp="$(mktemp -d)"
  curl -fsSL "https://github.com/SukramJ/homematicip_local/archive/refs/tags/${HMIP_LOCAL_TAG}.tar.gz" \
    | tar -xz -C "$tmp"
  cp -R "$tmp"/homematicip_local-*/custom_components/homematicip_local data/config/custom_components/
  rm -rf "$tmp"
fi
echo "ready: data/config (Homematic(IP) Local ${HMIP_LOCAL_TAG}) – next: docker compose up -d --build"
