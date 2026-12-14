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

    // chat LLM (any OpenAI-compatible /v1/chat/completions). Empty = not configured.
    public String llmEndpoint = "";          // e.g. https://api.openai.com/v1/chat/completions
    public String llmApiKey = "";
    public String llmModel = "gpt-4o-mini";

    // conversation
    public int slidingWindow = 4;            // messages kept for upload. No compaction loop.
    public boolean localTermux = false;      // false = sh always goes to cloud terminal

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
                c.slidingWindow = Math.max(1, Math.min(20, o.optInt("sliding_window", c.slidingWindow)));
                c.localTermux = o.optBoolean("local_termux", c.localTermux);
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
                + "  \"llm_endpoint\": \"\",\n"
                + "  \"llm_api_key\": \"\",\n"
                + "  \"llm_model\": \"gpt-4o-mini\",\n"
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
                + "4) local_termux stays false = 'sh' rules run on the VM, never on this phone.\n"
                + "Data: each action is ~1-10 KB on the phone. Pages are fetched on Jina servers.";
    }
}
