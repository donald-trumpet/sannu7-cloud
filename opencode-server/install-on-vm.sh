#!/bin/sh
# One-shot OpenCode server deploy ON THE VM. Run from this folder:
#   sh install-on-vm.sh
# Idempotent: safe to re-run. It never prints your keys/password.
set -eu
cd "$(dirname "$0")"

if ! command -v docker >/dev/null 2>&1; then
  echo "Docker missing. Install it first (see DEPLOY.md step 2), then re-run."
  exit 1
fi
docker compose version >/dev/null 2>&1 || { echo "docker compose plugin missing (see DEPLOY.md step 2)."; exit 1; }

if [ ! -f .env ]; then
  cp .env.example .env
  echo "Created .env from .env.example — put your FREE Google AI Studio key in"
  echo "GOOGLE_GENERATIVE_AI_API_KEY=... (aistudio.google.com -> Get API key, no card),"
  echo "then run this script again."
  exit 1
fi

if ! grep -q '^GOOGLE_GENERATIVE_AI_API_KEY=.\+' .env; then
  echo "GOOGLE_GENERATIVE_AI_API_KEY is empty in .env."
  echo "Paste your free AI Studio key there (aistudio.google.com -> Get API key, no card), then re-run."
  exit 1
fi

if ! grep -q '^OPENCODE_SERVER_PASSWORD=.\+' .env; then
  PASS=$(openssl rand -base64 32)
  # base64 alphabet is safe with | as delimiter (no &, | in output)
  sed -i "s|^OPENCODE_SERVER_PASSWORD=.*|OPENCODE_SERVER_PASSWORD=$PASS|" .env
  echo "Generated OPENCODE_SERVER_PASSWORD in .env (shown only inside your phone app config later; not printed here)."
fi

mkdir -p workspace
docker compose pull
docker compose up -d

PASS=$(grep '^OPENCODE_SERVER_PASSWORD=' .env | cut -d= -f2-)
USER_NAME=$(grep '^OPENCODE_SERVER_USERNAME=' .env | cut -d= -f2-)
[ -n "$USER_NAME" ] || USER_NAME=opencode

i=0
while [ $i -lt 15 ]; do
  if curl -fsS -u "$USER_NAME:$PASS" http://127.0.0.1:4096/doc >/dev/null 2>&1; then
    echo "OK: opencode serve is up on http://127.0.0.1:4096/doc (loopback)."
    echo "Next: expose it privately with Tailscale (DEPLOY.md step 6), then in OpenCode Mobile use that https URL + username '$USER_NAME' + the password from .env."
    exit 0
  fi
  i=$((i + 1)); sleep 2
done
echo "Server container started but /doc did not answer yet. Debug:"
echo "  docker compose logs --tail=50"
exit 1
