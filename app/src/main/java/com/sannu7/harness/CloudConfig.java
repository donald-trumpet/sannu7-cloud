package com.sannu7.harness;

import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;

/**
 * sannu7-cloud.json (THIS app's own file in its external-files dir —
 * NOT AndroidHarness's workspace harness.json, which is a different thing).
 * Defaults match the spec: phone is a thin client.
 */
public class CloudConfig {
    // fetch / search (Jina cloud)
    public String jinaKey = "";              // free key from jina.ai/reader -> 500 RPM. Empty = 20 RPM no-key.
    public String fetchProxy = "https://r.jina.ai/";
    public int fetchMaxTokens = 2000;
    public boolean gzip = true;

    // remote terminal (open-terminal on your VM). Empty = not configured.
    public String terminalEndpoint = "";     // e.g. https://YOUR-VM:8000
    public String terminalApiKey = "";

    // Chat LLM default: FREE + effectively UNLIMITED, no key at all —
    // Pollinations OpenAI-compatible endpoint (model openai-fast, served as
    // GPT-6 Luna classic; AA 28). Verified live: HTTP 200 with NO api key,
    // anonymous tier (~1 req/5s, no daily wall). Trade-off vs intelligence:
    // Gemini 4 Hydrogen free tier = AA 54 but DAILY quota (user hit the limit);
    // Muse Ember OpenRouter :free = AA 41 but 200 req/day. To switch back:
    // Gemini: https://generativelanguage.googleapis.com/v1beta/openai/chat/completions
    //   + gemini-4-hydrogen + free AI Studio key. Muse: https://openrouter.ai/api/v1/chat/completions
    //   + meta/muse-ember-1.1:free + OpenRouter key.
    public String llmEndpoint = "https://text.pollinations.ai/openai/chat/completions";
    public String llmApiKey = ""; // not needed for Pollinations anonymous tier
    public String llmModel = "openai-fast";
    // Speed parity with GPT: stream tokens as they arrive (first token in ~1-3s
    // instead of staring at a blank screen for the whole reply) and cap reply
    // length, so a slow/free model cannot ramble for 60s on one answer.
    public boolean llmStream = true;
    public int llmMaxTokens = 1024; // 0 = server default (slow on free models)

    // conversation
    public int slidingWindow = 4;            // messages kept for upload. No compaction loop.
    // CLOUD-ONLY, always: sh/cloudsh/fetch/search/chat run in the cloud.
    // local_termux in the JSON is deliberately IGNORED (kept only so old
    // config files still parse) — there is no on-phone shell or web cache.
    public boolean localTermux = false;

    public File file;

    public static CloudConfig load(File f) {
        CloudConfig c = new CloudConfig();
        c.file = f;
        try {
            if (f != null && f.exists()) {
                byte[] b = new byte[(int) f.length()];
                FileInputStream in = new FileInputStream(f);
                int n = in.read(b); in.close();
                JSONObject o = new JSONObject(new String(b, 0, Math.max(0, n), StandardCharsets.UTF_8));
                c.jinaKey = o.optString("jina_key", c.jinaKey);
                c.fetchProxy = o.optString("fetch_proxy", c.fetchProxy);
                c.fetchMaxTokens = o.optInt("fetch_max_tokens", c.fetchMaxTokens);
                c.gzip = o.optBoolean("gzip", c.gzip);
                c.terminalEndpoint = o.optString("terminal_endpoint", c.terminalEndpoint);
                c.terminalApiKey = o.optString("terminal_api_key", c.terminalApiKey);
                c.llmEndpoint = o.optString("llm_endpoint", c.llmEndpoint);
                c.llmApiKey = o.optString("llm_api_key", c.llmApiKey);
                c.llmModel = o.optString("llm_model", c.llmModel);
                c.llmStream = o.optBoolean("llm_stream", c.llmStream);
                c.llmMaxTokens = o.optInt("llm_max_tokens", c.llmMaxTokens);
                c.slidingWindow = Math.max(1, Math.min(20, o.optInt("sliding_window", c.slidingWindow)));
                c.localTermux = false; // cloud-only: ignore any local_termux:true
            }
        } catch (Throwable ignored) {
        }
        return c;
    }

    public String statusLine() {
        return "Jina: " + (jinaKey.trim().isEmpty() ? "no-key (20 RPM)" : "key set (500 RPM)")
                + " | Terminal: " + (terminalEndpoint.trim().isEmpty() ? "NOT SET" : terminalEndpoint.trim())
                + " | LLM: " + (llmEndpoint.trim().isEmpty() ? "NOT SET" : llmEndpoint.trim())
                + " | Window: " + slidingWindow + " msgs";
    }

    public static String defaultJson() {
        return "{\n"
                + "  \"jina_key\": \"\",\n"
                + "  \"fetch_proxy\": \"https://r.jina.ai/\",\n"
                + "  \"fetch_max_tokens\": 2000,\n"
                + "  \"gzip\": true,\n"
                + "  \"terminal_endpoint\": \"\",\n"
                + "  \"terminal_api_key\": \"my-secret\",\n"
                + "  \"llm_endpoint\": \"https://text.pollinations.ai/openai/chat/completions\",\n"
                + "  \"llm_api_key\": \"\",\n"
                + "  \"llm_model\": \"openai-fast\",\n"
                + "  \"llm_stream\": true,\n"
                + "  \"llm_max_tokens\": 1024,\n"
                + "  \"sliding_window\": 4,\n"
                + "  \"local_termux\": false\n"
                + "}\n";
    }

    public static String helpText() {
        return "CLOUD SETUP (edit sannu7-cloud.json in this app's folder, then tap Reload)\n"
                + "1) Jina key (free, no card): jina.ai/reader -> paste into jina_key."
                + "  Empty still works at 20 RPM for fetch (r.jina.ai)."
                + "  (In AndroidHarness Chat itself, providers are toggled in Settings > Search — this file is only for the Sannu7 app.)\n"
                + "  Search (s.jina.ai) NEEDS the key.\n"
                + "2) Cloud terminal VM (free): Oracle Cloud Always Free / Railway / Render, run:\n"
                + "     uvx open-terminal@latest run --host 0.0.0.0 --port 8000 --api-key my-secret\n"
                + "   Then set terminal_endpoint to that URL. Phone sends only the command text.\n"
                + "3) Chat LLM (optional): any OpenAI-compatible /v1/chat/completions URL + key.\n"
                + "   Built-in default = Pollinations openai-fast (GPT-6 Luna, AA 28): FREE, NO key, no daily wall (anonymous ~1 req/5s) — the unlimited option. Higher-intelligence limited options: Gemini 4 Hydrogen (AA 54, Google AI Studio free key, daily quota; endpoint generativelanguage.googleapis.com/v1beta/openai/chat/completions) or Muse Ember 1.1:free (AA 41, OpenRouter key, 200/day). Streaming shows tokens live either way.\n"
                + "4) CLOUD-ONLY always: 'sh' rules run on the VM, never on this phone (local_termux is ignored, localsh is disabled, and fetch/search keep no cache on phone storage).\n"
                + "5) Full coding agent: deploy opencode-server/ from the Sannu7 repo on the same VM (docker compose, Gemini 4 Hydrogen free model), then drive it from the OpenCode Mobile APK on the phone. See opencode-server/README.md.\n"
                + "Data: each action is ~1-10 KB on the phone. Pages are fetched on Jina servers.";
    }
}
