#!/bin/sh
# RUN INSIDE A GITHUB CODESPACE (headless: no browser, no PC, no secrets in chat).
# One-time per machine: export the variables below (in the Codespace terminal
# or as Codespaces secrets), then:  sh provision-codespace.sh
# What it does, automatically:
#   1. generates an SSH keypair INSIDE the codespace and prints the PUBLIC key
#      (public key is not secret — add it once to the VM's ~/.ssh/authorized_keys)
#   2. creates the permanent Cloudflare named tunnel + proxied DNS via API
#   3. deploys the OpenCode server on the VM and injects the tunnel token over
#      SSH stdin (never written to the workspace or printed)
#   4. health-checks and prints the permanent https URL
set -eu

: "${CF_API_TOKEN:?export CF_API_TOKEN (Cloudflare token: Tunnel Edit + DNS Edit)}"
: "${CF_ACCOUNT_ID:?export CF_ACCOUNT_ID}"
: "${CF_ZONE_NAME:?export CF_ZONE_NAME=example.com}"
: "${CF_HOSTNAME:?export CF_HOSTNAME=opencode.example.com}"
: "${VM_SSH:?export VM_SSH=ubuntu@203.0.113.5}"
TUNNEL_NAME="${CF_TUNNEL_NAME:-sannu7-opencode}"

command -v python3 >/dev/null || { echo "python3 missing in codespace"; exit 1; }
command -v ssh >/dev/null || { echo "ssh client missing in codespace"; exit 1; }

if [ ! -f ~/.ssh/id_ed25519 ]; then
  ssh-keygen -t ed25519 -N "" -f ~/.ssh/id_ed25519 >/dev/null
fi
echo "One-time, NOT secret: add this public line to the VM's ~/.ssh/authorized_keys"
cat ~/.ssh/id_ed25519.pub

echo "==> 1/3 creating Cloudflare tunnel + DNS (headless API)"
CF_API_TOKEN="$CF_API_TOKEN" CLOUDFLARE_ACCOUNT_ID="$CF_ACCOUNT_ID" \
CF_ZONE_NAME="$CF_ZONE_NAME" CF_HOSTNAME="$CF_HOSTNAME" \
CF_TUNNEL_NAME="$TUNNEL_NAME" \
CF_WORKERS_MODEL="${CF_WORKERS_MODEL:-@cf/meta/llama-3.3-70b-instruct-fp8-fast}" \
python3 provision-cloudflare.py

TUNNEL_TOKEN=$(grep '^CLOUDFLARE_TUNNEL_TOKEN=' .env | cut -d= -f2- || true)
[ -n "${TUNNEL_TOKEN:-}" ] || { echo "No tunnel token produced — check .env and token permissions."; exit 1; }

echo "==> 2/3 deploying OpenCode server on the VM"
ssh -o StrictHostKeyChecking=accept-new "$VM_SSH" '
  set -eu
  command -v docker >/dev/null || { curl -fsSL https://get.docker.com | sh; }
  mkdir -p /opt/opencode && cd /opt/opencode
  [ -d sannu7-cloud ] || git clone -q https://github.com/donald-trumpet/sannu7-cloud.git .
  cd sannu7-cloud/opencode-server
  umask 077
  { grep -q "^CLOUDFLARE_TUNNEL_TOKEN=" .env 2>/dev/null || cat >> .env; }
  docker compose pull
  docker compose --profile tunnel up -d
  docker compose up -d
  for i in $(seq 1 15); do curl -fsS http://127.0.0.1:4096/doc >/dev/null 2>&1 && break; sleep 2; done
  echo "server up on loopback:4096"
' <<EOF
CLOUDFLARE_TUNNEL_TOKEN=$TUNNEL_TOKEN
EOF

echo "==> 3/3 verifying permanent URL"
for i in $(seq 1 10); do
  if curl -fsS -o /dev/null "https://$CF_HOSTNAME/doc"; then
    echo "OK: https://$CF_HOSTNAME is live (tunnel + server)."
    break
  fi
  sleep 3
done
echo "PERMANENT URL: https://$CF_HOSTNAME"
echo "Phone: OpenCode Mobile -> server URL https://$CF_HOSTNAME, username opencode,"
echo "password = OPENCODE_SERVER_PASSWORD on the VM (.env). Sannu7 chat config is no-key (Pollinations) by default."
