#!/bin/sh
# RUN ON YOUR PC/MAC (has a browser and cloudflared installed). No API token
# needed: `cloudflared tunnel login` authenticates YOU in the browser.
#   chmod +x provision-pc.sh && CF_HOSTNAME=opencode.example.com sh provision-pc.sh
set -eu
: "${CF_HOSTNAME:?export CF_HOSTNAME=opencode.example.com}"
TUNNEL_NAME="${CF_TUNNEL_NAME:-sannu7-opencode}"
VM="${VM_IP:?export VM_IP=ubuntu VM_IP=203.0.113.5 (user@ip)}"

command -v cloudflared >/dev/null 2>&1 || {
  echo "cloudflared missing. Install (macOS: brew install cloudflared; Linux: "
  echo "curl -fsSL https://pkg.cloudflare.com/cloudflare-main.gpg | sudo tee /etc/apt/keyrings/cloudflare-main.gpg >/dev/null)"
  echo "then add the repo per https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/installation/"
  exit 1; }

echo "1/3 Browser opens Cloudflare login — sign in YOURSELF (password/2FA never leave this machine)"
cloudflared tunnel login

echo "2/3 Creating tunnel + pointing ${CF_HOSTNAME} at it (Cloudflare creates the proxied DNS record)"
cloudflared tunnel create "$TUNNEL_NAME"
cloudflared tunnel route dns "$TUNNEL_NAME" "$CF_HOSTNAME"

echo "3/3 Copying tunnel credentials to the VM (scoped to sannu7-opencode)"
scp -r "$HOME/.cloudflared" "${VM%% *}:/opt/opencode/cloudflared"
echo
echo "Done on PC. Now on the VM (or run: ssh ubuntu@$VM_IP 'cd /opt/opencode/cloudflared && ..')"
echo "Next: docker compose --profile tunnel-local up -d  then http://127.0.0.1:4096 health check"
echo "PERMANENT URL: https://${CF_HOSTNAME}"
