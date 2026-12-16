#!/usr/bin/env python3
"""Permanent Cloudflare setup for Sannu7 + OpenCode — run ONCE on the VM.

Creates (idempotently): named tunnel "sannu7-opencode", ingress
opencode.<your-domain> -> http://localhost:4096, proxied DNS CNAME.
Writes the tunnel token into .env (never printed) and generates
../sannu7-cloud.generated.json — a finished Sannu7 config for Workers AI
(URL + key + model already filled). Copy that ONE file to the phone's
Sannu7 config location; nothing is ever typed into the app again.
Survives reboots: docker compose --profile tunnel restarts the connector.

Required in ./.env (see .env.example):
  CLOUDFLARE_API_TOKEN  (Account: Cloudflare Tunnel Edit + Zone: DNS Edit)
  CLOUDFLARE_ACCOUNT_ID
  CF_ZONE_NAME          (e.g. example.com — domain already on Cloudflare)
  CF_HOSTNAME           (e.g. opencode.example.com — YOUR permanent URL)
Optional:
  CF_TUNNEL_NAME        (default sannu7-opencode)
  CF_WORKERS_MODEL      (default @cf/meta/llama-3.3-70b-instruct-fp8-fast)
  CF_AI_TOKEN           (token for Workers AI calls; defaults to CLOUDFLARE_API_TOKEN)
"""
import base64
import json
import os
import secrets
import sys
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ENV_PATH = os.path.join(HERE, ".env")
API = "https://api.cloudflare.com/client/v4"


def load_env(path):
    env = {}
    if os.path.exists(path):
        for line in open(path):
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                env[k.strip()] = v.strip()
    return env


def save_env(path, env):
    lines = []
    seen = set()
    if os.path.exists(path):
        for line in open(path):
            s = line.strip()
            if "=" in s and not s.startswith("#"):
                k = s.split("=", 1)[0].strip()
                if k in env:
                    line = f"{k}={env[k]}\n"
                    seen.add(k)
            lines.append(line)
    for k, v in env.items():
        if k not in seen:
            lines.append(f"{k}={v}\n")
    open(path, "w").writelines(lines)


def api(token, method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(API + path, data=data, method=method, headers={
        "Authorization": f"Bearer {token}",
        "Content-Type": "application/json",
    })
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return json.load(r)
    except urllib.error.HTTPError as e:
        detail = e.read().decode()[:500]
        sys.exit(f"Cloudflare API {method} {path} failed HTTP {e.code}: {detail}")
    except Exception as e:  # noqa: BLE001
        sys.exit(f"Cloudflare API {method} {path} failed: {e!r}")


def need(env, key):
    v = env.get(key, "")
    if not v or v.startswith("PASTE_"):
        sys.exit(f"{key} missing in .env — see .env.example / DEPLOY.md (permanent Cloudflare setup).")
    return v


def main():
    env = load_env(ENV_PATH)
    token = need(env, "CLOUDFLARE_API_TOKEN")
    account = need(env, "CLOUDFLARE_ACCOUNT_ID")
    zone_name = need(env, "CF_ZONE_NAME")
    hostname = need(env, "CF_HOSTNAME")
    tunnel_name = env.get("CF_TUNNEL_NAME") or "sannu7-opencode"
    model = env.get("CF_WORKERS_MODEL") or "@cf/meta/llama-3.3-70b-instruct-fp8-fast"
    ai_token = env.get("CF_AI_TOKEN") or token

    zones = api(token, "GET", f"/zones?name={zone_name}").get("result") or []
    if not zones:
        sys.exit(f"Zone {zone_name} not found — add the domain to Cloudflare first (nameservers at Cloudflare).")
    zone_id = zones[0]["id"]

    tunnels = api(token, "GET", f"/accounts/{account}/cfd_tunnel?name={tunnel_name}").get("result") or []
    if tunnels:
        tunnel = tunnels[0]
        print(f"Tunnel exists: {tunnel['name']} ({tunnel['id']})")
    else:
        created = api(token, "POST", f"/accounts/{account}/cfd_tunnel", {
            "name": tunnel_name,
            "config_src": "cloudflare",
            "tunnel_secret": base64.b64encode(secrets.token_bytes(32)).decode(),
        })
        tunnel = created.get("result") or {}
        print(f"Tunnel created: {tunnel_name} ({tunnel.get('id')})")
    tid = tunnel["id"]

    tunnel_token = (api(token, "GET", f"/accounts/{account}/cfd_tunnel/{tid}/token").get("result") or {}).get("token", "")
    if not tunnel_token:
        sys.exit("Could not read tunnel token from API (check token permissions: Cloudflare Tunnel Edit).")

    api(token, "PUT", f"/accounts/{account}/cfd_tunnel/{tid}/configurations", {
        "config": {"ingress": [
            {"hostname": hostname, "service": "http://localhost:4096"},
            {"service": "http_status:404"},
        ]},
    })
    print(f"Ingress set: https://{hostname} -> http://localhost:4096")

    records = api(token, "GET", f"/zones/{zone_id}/dns_records?type=CNAME&name={hostname}").get("result") or []
    want = f"{tid}.cfargotunnel.com"
    if records:
        print(f"DNS exists: {hostname} -> {records[0].get('content')}")
    else:
        api(token, "POST", f"/zones/{zone_id}/dns_records", {
            "type": "CNAME", "proxied": True, "name": hostname, "content": want,
        })
        print(f"DNS created: {hostname} -> {want} (proxied)")

    env["CLOUDFLARE_TUNNEL_TOKEN"] = tunnel_token
    save_env(ENV_PATH, env)
    print("Tunnel token written to .env (not printed).")

    sannu_config = {
        "jina_key": "",
        "fetch_proxy": "https://r.jina.ai/",
        "fetch_max_tokens": 2000,
        "gzip": True,
        "terminal_endpoint": "",
        "terminal_api_key": "my-secret",
        "llm_endpoint": f"https://api.cloudflare.com/client/v4/accounts/{account}/ai/v1/chat/completions",
        "llm_api_key": ai_token,
        "llm_model": model,
        "llm_stream": True,
        "llm_max_tokens": 1024,
        "sliding_window": 4,
        "local_termux": False,
    }
    out = os.path.join(HERE, "..", "sannu7-cloud.generated.json")
    with open(out, "w") as f:
        json.dump(sannu_config, f, indent=2)
    print(f"Generated {os.path.normpath(out)} (Sannu7 Workers AI config, URL+key+model filled).")
    print("NOTE: contains your API token — copy it to the phone's Sannu7 config file, never commit it.")

    with open(os.path.join(HERE, "generated-phone-config.txt"), "w") as f:
        f.write("# OpenCode Mobile (Android) server settings\n")
        f.write(f"URL: https://{hostname}\n")
        f.write("Username: opencode\n")
        f.write("# Password: OPENCODE_SERVER_PASSWORD from this VM's .env\n")
        f.write(f"# Agent model (opencode.json): google/gemini-4-hydrogen (AA 54, free tier)\n")
        f.write(f"# Sannu7 chat model (generated config): {model}\n")
    print(f"PERMANENT URL: https://{hostname}")
    print("Next on the VM:  docker compose --profile tunnel up -d   (connector auto-restarts on reboot)")


if __name__ == "__main__":
    main()
