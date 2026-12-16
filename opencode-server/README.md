# OpenCode cloud server — for Sannu7 + OpenCode Mobile

Full coding agent on your phone, the cloud way: **the phone is only a client.**
This folder deploys [`opencode serve`](https://opencode.ai/docs/server/) on a
cloud VM (same VM as `../docker-compose.terminal.yml`, e.g. Oracle Cloud Always
Free ARM). Your code, keys and agent sessions live on the VM; the phone app
just chats, streams sessions and approves tool calls. That is why it works on
this ARMv7 Android 11 phone where on-device agent apps (Horus, AndCode) can't
install — they are ARM64-only.

## Model: highest-AA free

Default in `opencode.json`: **`google/gemini-4-hydrogen`**
(Artificial Analysis Intelligence Index **54** — higher than Muse Ember 1.1
free, 41, which is the top OpenRouter `:free` model; the free GLM-5.3 is 32).

- Free key: [aistudio.google.com](https://aistudio.google.com) → Get API key.
  No card. Gemini 4 Hydrogen is on the free tier — **daily quota, not
  unlimited** (no hosted top model is truly unlimited-free; the paid #1s,
  Claude Fable 5.2 (65) and GPT-6.3 Astra (64), cost $6–27 per task).
- Swap model anytime in `opencode.json`, e.g. back to
  `openrouter/meta/muse-ember-1.1:free` (add `OPENROUTER_API_KEY` to `.env`),
  or any other provider OpenCode supports via `/connect`.

### Free tiers compared (all verified live, Dec 2026)

| Model | AA | Free how | Limit |
|---|---|---|---|
| Gemini 4 Hydrogen (default above) | 54 | AI Studio free key, no card | Daily quota — the wall users hit |
| Muse Ember 1.1 `:free` | 41 | OpenRouter free key | 20/min, 200/day |
| Pollinations `openai-fast` (GPT-6 Luna classic) | 28 | **No key at all**, OpenAI-compatible `https://text.pollinations.ai/openai` | Anonymous ~1 req/5s, no daily wall — the unlimited-ish option (chat-grade; tool-calling for coding loops is unverified, so keep Gemini/Muse as the agent models) |

Truly unlimited + hosted + AA > 41 does not exist today; unlimited beyond
that means self-hosting open weights on your own VM (smaller models, AA < 41
on a free-tier VM). Sannu7's built-in chat default is the Pollinations
no-key endpoint for exactly this reason.

## Deploy (on the VM, ~5 minutes)

Exact copy-paste commands: **[DEPLOY.md](DEPLOY.md)** (+ one-shot `install-on-vm.sh`).

Docker image is the official `ghcr.io/anomalyco/opencode` — **pin a 2.x tag**
(done: `2.5.1`); unversioned `latest` currently tracks OpenCode v1.

```bash
mkdir -p /opt/opencode && cd /opt/opencode
# copy docker-compose.yml, opencode.json, .env.example here (from sannu7-src/opencode-server/)
cp .env.example .env
# edit .env: GOOGLE_GENERATIVE_AI_API_KEY=<free AI Studio key>
#            OPENCODE_SERVER_PASSWORD=<openssl rand -base64 32>
docker compose up -d
curl -u opencode:<password> http://localhost:4096/doc    # OpenAPI docs = server is up
```

Clone your project into `./workspace/` (or `git clone` inside the container:
`docker exec -it opencode-server sh`) and work from there.

If the env key is not picked up, sign in once interactively — the credential
persists in the `opencode-home` volume:

```bash
docker exec -it opencode-server opencode auth login   # choose Google, paste the same free key
```

## Reach it from the phone (private path only)

`opencode serve` is **shell access to the VM** for whoever can connect.
Never expose port 4096 raw on the public internet — basic auth over plain HTTP
can be sniffed. The compose file binds loopback only; pick one tunnel:

1. **Tailscale (recommended):** install Tailscale on the VM and on the phone,
   then either `tailscale serve` the loopback port or address the VM by its
   tailnet name/IP on port 4096. No new public ports.
2. **SSH tunnel:** `ssh -L 4096:localhost:4096 vm` from a Termux/terminal app,
   then connect the phone client to `http://localhost:4096`.
3. **Cloudflare Tunnel:** `cloudflared tunnel --url http://localhost:4096`
   and connect the client to the `https://…` URL it prints.

## Connect in OpenCode Mobile (the Android client APK)

Staged APK: `../apk-download/opencode-mobile.apk` (v0.4.32, verified to contain
`armeabi-v7a` libs for this phone; package `cc.agentlabs.opencode`).

1. Install the APK (one tap — Android reserves installs to the owner).
2. Add server: URL = your tunnel/tailnet URL above, username `opencode`,
   password = `OPENCODE_SERVER_PASSWORD` from `.env`.
3. Open the project in `/workspace`, pick `gemini-4-hydrogen`, send a prompt,
   review diffs and approve tool calls from the phone.

Sannu7 itself already talks to this same VM through
`../docker-compose.terminal.yml` (`sh`/`cloudsh` rules) and its chat default
is the same free Gemini model — one VM, one free key, both phone apps.
