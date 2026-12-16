#!/bin/sh
# RUN INSIDE A GITHUB CODESPACE (12-hour session). ZERO CREDENTIALS NEEDED.
#   sh provision-ephemeral.sh
# What it does, unattended:
#   1. installs opencode (official installer) and cloudflared (latest release)
#   2. starts `opencode serve` on port 4096 with a random local password
#   3. starts a Cloudflare QUICK tunnel (no account, no token, no DNS)
#   4. prints the session URL + phone settings
# Limits: URL dies with the codespace (max 12 h, idle timeout applies),
# and the password appears in YOUR terminal output only (never in chat).
set -eu
PORT="${PORT:-4096}"
WORK="${HOME}/.sannu7-opencode"
mkdir -p "$WORK"; cd "$WORK"
export PATH="$WORK:$PATH"

if ! command -v opencode >/dev/null 2>&1; then
  echo "Installing opencode…"
  curl -fsSL https://opencode.ai/install | bash
fi

if ! command -v cloudflared >/dev/null 2>&1 && [ ! -x "$WORK/cloudflared" ]; then
  echo "Installing cloudflared…"
  VER=$(python3 -c "import json,urllib.request;print(json.load(urllib.request.urlopen('https://api.github.com/repos/cloudflare/cloudflared/releases/latest'))['tag_name'])")
  curl -fsSL -o "$WORK/cloudflared" \
    "https://github.com/cloudflare/cloudflared/releases/download/${VER}/cloudflared-linux-amd64"
  chmod +x "$WORK/cloudflared"
fi
CLOUDFLARED=$(command -v cloudflared || echo "$WORK/cloudflared")

PASS=$(openssl rand -base64 24)
export OPENCODE_SERVER_PASSWORD="$PASS"
export OPENCODE_SERVER_USERNAME="${OPENCODE_SERVER_USERNAME:-opencode}"

echo "Starting opencode serve on :${PORT}…"
nohup opencode serve --hostname 0.0.0.0 --port "$PORT" > server.log 2>&1 &
ok=0
for i in $(seq 1 30); do
  if curl -fsS "http://127.0.0.1:${PORT}/doc" >/dev/null 2>&1; then ok=1; break; fi
  sleep 2
done
[ "$ok" = 1 ] || { echo "Server failed to start:"; tail -n 50 server.log; exit 1; }

echo "Opening Cloudflare quick tunnel (no account needed)…"
nohup "$CLOUDFLARED" tunnel --no-autoupdate --url "http://localhost:${PORT}" > tunnel.log 2>&1 &
URL=""
for i in $(seq 1 30); do
  URL=$(grep -o 'https://[a-z0-9-]*\.trycloudflare\.com' tunnel.log | head -1 || true)
  [ -n "$URL" ] && break
  sleep 2
done
[ -n "$URL" ] || { echo "Tunnel failed:"; tail -n 30 tunnel.log; exit 1; }

cat <<EOF

================ SANNU7 / OPENCODE — READY (session only) ================
Server URL (OpenCode Mobile):  $URL
Username:                      opencode
Password:                      $PASS   (in YOUR terminal only)
Permanent repo URL:            https://github.com/donald-trumpet/sannu7-cloud
Notes:
 - This URL is valid only while this codespace runs (max 12 h; idle timeout
   may stop it earlier — keep the terminal active or set idle timeout to 4 h).
 - No Cloudflare account, no API token, no DNS, nothing permanent.
 - Sannu7 chat uses its built-in no-key Pollinations model by default.
 - When the session ends, re-run this script for a new URL.
EOF
