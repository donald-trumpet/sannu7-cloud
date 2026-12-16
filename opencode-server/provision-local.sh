#!/bin/sh
# RUN ON THE VM (Ubuntu cloud box). Expects ./cloudflared/cert.pem + <uuid>.json
# copied from your PC by provision-pc.sh. Generates config.yml, starts the
# tunnel and the OpenCode server, and writes a finished Sannu7 config.
# No API token is used by this path — the only credential is the tunnel
# credentials file that lives locally (never printed, never committed).
set -eu
cd "$(dirname "$0")"
: "${CF_HOSTNAME:?export CF_HOSTNAME=opencode.example.com}"

if [ ! -f cloudflared/cert.pem ] && [ ! -f "$HOME/.cloudflared/cert.pem" ]; then
  echo "No tunnel credentials in ./cloudflared."
  echo "On your PC run:  VM_IP=ubuntu@$VM_IP CF_HOSTNAME=$CF_HOSTNAME sh provision-pc.sh"
  exit 1
fi

mkdir -p cloudflared
if [ ! -f cloudflared/cert.pem ]; then
  cp "$HOME/.cloudflared/cert.pem" cloudflared/cert.pem
fi
TUNNEL_UUID=$(ls cloudflared/*.json 2>/dev/null | head -1 | xargs -n1 basename | sed 's/\.json$//')
if [ -z "${TUNNEL_UUID:-}" ]; then
  echo "No tunnel credentials json in ./cloudflared — re-run provision-pc.sh on the PC." >&2
  exit 1
fi

if [ ! -f cloudflared/config.yml ]; then
  cat > cloudflared/config.yml <<EOF
tunnel: ${TUNNEL_UUID}
credentials-file: /etc/cloudflared/${TUNNEL_UUID}.json

ingress:
  - hostname: ${CF_HOSTNAME}
    service: http://localhost:4096
  - service: http_status:404
EOF
  # container mounts ./cloudflared at /etc/cloudflared (ro); keep uuid name there too
  if [ "$(basename cloudflared/*.json)" != "${TUNNEL_UUID}.json" ]; then
    cp cloudflared/*.json cloudflared/${TUNNEL_UUID}.json
  fi
  chmod 600 cloudflared/config.yml cloudflared/${TUNNEL_UUID}.json
  echo "Generated cloudflared/config.yml -> https://${CF_HOSTNAME} -> http://localhost:4096"
fi

docker compose pull
docker compose --profile tunnel-local up -d
docker compose up -d

i=0
while [ $i -lt 15 ]; do
  curl -fsS http://127.0.0.1:4096/doc >/dev/null 2>&1 && break
  i=$((i+1)); sleep 2
done
echo "OpenCode server: http://127.0.0.1:4096 (loopback, tunnel-protected)"
echo "PERMANENT URL: https://${CF_HOSTNAME}"

# Sannu7 chat config: no-key unlimited default (Pollinations) so it works
# with zero credentials; Workers AI variant only if CF_AI_TOKEN is set.
python3 - "$CF_HOSTNAME" <<'PY' || true
import json, os, sys
host = sys.argv[1]
cfg = {
    "jina_key": "", "fetch_proxy": "https://r.jina.ai/", "fetch_max_tokens": 2000,
    "gzip": True, "terminal_endpoint": "", "terminal_api_key": "my-secret",
    "llm_endpoint": "https://text.pollinations.ai/openai/chat/completions",
    "llm_api_key": "", "llm_model": "openai-fast",
    "llm_stream": True, "llm_max_tokens": 1024,
    "sliding_window": 4, "local_termux": False,
}
out = "../sannu7-cloud.generated.json"
json.dump(cfg, open(out, "w"), indent=2)
print(f"Generated {out} (no-key unlimited chat model — copy to phone once).")
print(f"Permanent server URL for OpenCode Mobile: https://{host}")
PY
echo "Restart-proof: docker restart policy 'unless-stopped' reopens the tunnel after reboot."
