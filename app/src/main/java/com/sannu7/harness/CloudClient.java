package com.sannu7.harness;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * CloudClient — every heavy operation runs on a server.
 * Phone traffic per call: request bytes + a capped markdown/text reply.
 * No WebView scraping, no local curl, no page cache on disk.
 */
public class CloudClient {
    static final int MAX_READ = 48 * 1024; // hard cap on bytes pulled per call

    public final CloudConfig cfg;
    // session data meter (bytes actually moved over the radio, approx)
    public long sentBytes = 0;
    public long recvBytes = 0;
    // CLOUD-ONLY: no cacheDir / no web cache on phone storage. Every fetch,
    // search, chat and terminal call goes to the cloud; repeats re-fetch
    // in the cloud instead of reading/writing files on this phone.

    public CloudClient(CloudConfig cfg) { this.cfg = cfg; }

    public String meterLine() {
        return "this session: sent " + kb(sentBytes) + " KB, received " + kb(recvBytes)
                + " KB (total " + kb(sentBytes + recvBytes) + " KB)";
    }
    static String kb(long b) { return String.format(java.util.Locale.US, "%.1f", b / 1024.0); }

    /** One message in the sliding window. */
    public static class Msg {
        public final String role, content;
        public Msg(String r, String c) { role = r; content = c; }
    }

    /** Cloud-only fetch (name kept for callers). Nothing is stored on the phone. */
    public String fetchCached(String url) throws Exception {
        return fetch(url);
    }

    /** Cloud-only search. Nothing is stored on the phone. */
    public String searchCached(String query) throws Exception {
        return search(query);
    }

    /**
     * Research: search the cloud once, then read up to n result pages through
     * r.jina.ai at 600 tokens/page (~2.4 KB each on the phone).
     * n=100 ≈ 240 KB, n=500 ≈ 1.2 MB of data. Cloud-only: no phone-storage
     * cache, so a repeat run re-reads in the cloud.
     * Needs a Jina key for s.jina.ai; keyless r.jina.ai is capped at 20 RPM.
     */
    public String research(String query, int n, ConsumerLike progress) throws Exception {
        n = Math.max(1, Math.min(500, n));
        // Harvest URLs from several query angles until we have n unique sources
        // (one search alone returns only a handful). Cloud-only: no local cache.
        String[] suffixes = {"", " guide", " documentation", " examples", " tutorial",
                " review", " specification", " github", " forum", " 2026", " vs", " faq"};
        java.util.LinkedHashSet<String> urls = new java.util.LinkedHashSet<>();
        java.util.regex.Pattern urlPat = java.util.regex.Pattern.compile("https?://[^\\s\\)\\]\"<>]+");
        for (String suf : suffixes) {
            if (urls.size() >= n) break;
            String s = searchCached(query + suf);
            if (s.startsWith("SEARCH NEEDS")) return s + "\n(Research reads need the search step first — add the free Jina key in sannu7-cloud.json.)";
            java.util.regex.Matcher m = urlPat.matcher(s);
            while (m.find()) {
                String u = m.group().replaceAll("[.,;]+$", "");
                urls.add(u);
                if (urls.size() >= n) break;
            }
            if (progress != null) progress.accept("research harvest: " + urls.size() + "/" + n + " sources collected");
        }
        StringBuilder out = new StringBuilder();
        out.append("Research \"").append(query).append("\": ").append(urls.size()).append(" source(s) found to read (target ").append(n).append(")\n");
        if (cfg.jinaKey.trim().isEmpty()) out.append("Note: no Jina key = r.jina.ai limits to 20 reads/min; 100+ will be slow/throttled. Add the free key for 500 RPM.\n");
        // Read pages concurrently (4 at a time — enough to avoid serial timeouts
        // without hammering r.jina.ai's rate limit), results kept in source order.
        java.util.List<String> urlList = new ArrayList<>(urls);
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(4);
        java.util.concurrent.atomic.AtomicInteger doneCount = new java.util.concurrent.atomic.AtomicInteger(0);
        java.util.List<java.util.concurrent.Future<String>> futs = new ArrayList<>();
        for (String u : urlList) {
            futs.add(ex.submit(() -> {
                try {
                    return fetch(u, 600); // cloud-only: never phone storage
                } catch (Exception e) {
                    return null;
                } finally {
                    if (progress != null) progress.accept("research " + doneCount.incrementAndGet() + "/" + urlList.size() + " " + u);
                }
            }));
        }
        ex.shutdown();
        int i = 0, ok = 0;
        for (int idx = 0; idx < urlList.size(); idx++) {
            String u = urlList.get(idx);
            i++;
            String body;
            try {
                body = futs.get(idx).get();
            } catch (Exception e) {
                body = null;
            }
            if (body == null) {
                out.append("\n[").append(i).append("] ").append(u).append(" FAILED\n");
            } else {
                ok++;
                String excerpt = body.replace('\n', ' ').trim();
                if (excerpt.length() > 300) excerpt = excerpt.substring(0, 300);
                out.append("\n[").append(i).append("] ").append(u).append("\n").append(excerpt).append("\n");
            }
            if (out.length() > 45000) { out.append("\n...[output capped]"); break; }
        }
        out.append("\nRead ").append(ok).append("/").append(urls.size()).append(" sources. ").append(meterLine());
        return out.toString();
    }

    public interface ConsumerLike { void accept(String s); }

    // ---------- fetch: r.jina.ai ----------
    public String fetch(String url) throws Exception {
        return fetch(url, cfg.fetchMaxTokens);
    }

    public String fetch(String url, int maxTokens) throws Exception {
        if (url == null || url.trim().isEmpty()) return "fetch needs a URL: fetch https://example.com";
        String u = url.trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
        String proxy = cfg.fetchProxy.endsWith("/") ? cfg.fetchProxy : cfg.fetchProxy + "/";
        HttpURLConnection c = (HttpURLConnection) new URL(proxy + u).openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(20000); c.setReadTimeout(60000);
        c.setRequestProperty("Accept", "text/markdown, text/plain, */*");
        c.setRequestProperty("x-respond-with", "markdown");
        c.setRequestProperty("x-engine", "direct");
        c.setRequestProperty("x-max-tokens", String.valueOf(maxTokens));
        c.setRequestProperty("x-target-selector", "article, main");
        if (!cfg.jinaKey.trim().isEmpty()) c.setRequestProperty("Authorization", "Bearer " + cfg.jinaKey.trim());
        if (cfg.gzip) c.setRequestProperty("Accept-Encoding", "gzip");
        sentBytes += u.length() + 400;
        String body = readCapped(c);
        return body;
    }

    // ---------- search: s.jina.ai (needs free key) ----------
    public String search(String query) throws Exception {
        if (query == null || query.trim().isEmpty()) return "search needs words: search androidharness cloud";
        if (cfg.jinaKey.trim().isEmpty()) {
            return "SEARCH NEEDS A FREE JINA KEY (s.jina.ai requires it).\n"
                    + "Get one in 30s, no card: jina.ai/reader -> paste into this app's sannu7-cloud.json (jina_key).\n"
                    + "Until then use: fetch <url>  (r.jina.ai works keyless at 20 RPM).";
        }
        String q = URLEncoder.encode(query.trim(), "UTF-8");
        HttpURLConnection c = (HttpURLConnection) new URL("https://s.jina.ai/?q=" + q).openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(20000); c.setReadTimeout(60000);
        c.setRequestProperty("Accept", "text/plain, */*");
        c.setRequestProperty("Authorization", "Bearer " + cfg.jinaKey.trim());
        if (cfg.gzip) c.setRequestProperty("Accept-Encoding", "gzip");
        sentBytes += q.length() + 300;
        return readCapped(c);
    }

    // ---------- terminal: remote open-terminal ----------
    public String execRemote(String command) throws Exception {
        if (cfg.terminalEndpoint.trim().isEmpty()) {
            return "CLOUD TERMINAL NOT SET — nothing ran on this phone (that's the point).\n"
                    + CloudConfig.helpText();
        }
        String base = cfg.terminalEndpoint.trim();
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        JSONObject body = new JSONObject();
        body.put("command", command);
        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
        sentBytes += payload.length + 300;
        HttpURLConnection c = (HttpURLConnection) new URL(base + "/execute").openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(20000); c.setReadTimeout(120000);
        c.setRequestProperty("Content-Type", "application/json");
        if (!cfg.terminalApiKey.trim().isEmpty())
            c.setRequestProperty("X-API-Key", cfg.terminalApiKey.trim());
        OutputStream os = c.getOutputStream();
        os.write(payload); os.close();
        String raw = readCapped(c);
        // open-terminal replies JSON {stdout, stderr, exit_code} — surface all three.
        // Plain-text replies are passed through untouched.
        try {
            JSONObject o = new JSONObject(raw);
            if (o.has("stdout") || o.has("stderr") || o.has("exit_code")) {
                StringBuilder sb = new StringBuilder();
                String so = o.optString("stdout", "");
                if (!so.isEmpty()) sb.append(so);
                String se = o.optString("stderr", "");
                if (!se.isEmpty()) sb.append(sb.length() > 0 ? "\n[stderr] " : "[stderr] ").append(se);
                if (o.has("exit_code")) sb.append("\n[exit ").append(o.optInt("exit_code", 0)).append("]");
                return sb.toString();
            }
            for (String k : new String[]{"output", "result", "text"}) {
                if (o.has(k)) return o.optString(k, raw);
            }
        } catch (Exception ignored) {
        }
        return raw;
    }

    // ---------- chat: OpenAI-compatible, sliding window only ----------
    /** Live delta callback for streaming chat (null = silent, blocking style). */
    public interface TokenSink { void onToken(String delta); }

    public String chat(List<Msg> window) throws Exception { return chat(window, null); }

    /**
     * Streaming-first chat. GPT only *felt* fast in Sannu7 because this used to
     * send stream:false and wait for the COMPLETE reply: perceived wait =
     * queue + every token. On gpt-4o-mini that is ~2s; on a free model
     * (shared queue, ~15-30 tok/s) it is 30-60s of blank screen. Streaming
     * makes perceived wait = queue + first token on any model, like the
     * GPT/AndroidHarness apps. max_tokens caps the tail, and OpenRouter
     * free models additionally get provider sort=throughput (fastest free
     * provider first, instead of whichever queued provider answers).
     * Falls back to one blocking call if a provider ignores stream:true.
     */
    public String chat(List<Msg> window, TokenSink sink) throws Exception {
        if (cfg.llmEndpoint.trim().isEmpty()) {
            return "CHAT LLM NOT SET — set llm_endpoint in sannu7-cloud.json to any OpenAI-compatible"
                    + " /v1/chat/completions URL (+ llm_api_key), then tap Reload.\n"
                    + "Fetch/Search/Terminal buttons already work without it.";
        }
        JSONArray msgs = new JSONArray();
        for (Msg m : window) {
            JSONObject o = new JSONObject();
            o.put("role", m.role); o.put("content", m.content);
            msgs.put(o);
        }
        JSONObject base = new JSONObject();
        base.put("model", cfg.llmModel);
        base.put("messages", msgs);
        if (cfg.llmMaxTokens > 0) base.put("max_tokens", cfg.llmMaxTokens);
        if (cfg.llmEndpoint.contains("openrouter.ai")) {
            JSONObject prov = new JSONObject();
            prov.put("sort", "throughput");
            base.put("provider", prov);
        }
        int probe = base.toString().getBytes(StandardCharsets.UTF_8).length;
        if (probe > 12 * 1024) return "window too large (" + probe
                + " B) — sliding window should prevent this. Start a New chat.";
        if (cfg.llmStream || sink != null) {
            try {
                String streamed = chatStreaming(base, sink);
                if (streamed != null && !streamed.trim().isEmpty()) return streamed;
            } catch (Exception ignored) {
                // Provider rejects SSE (or died mid-stream with nothing shown):
                // one blocking retry below, same as the old behaviour.
            }
        }
        return chatBlocking(base);
    }

    /** SSE streaming: parse `data: {choices:[{delta:{content}}]}` lines live. */
    private String chatStreaming(JSONObject base, TokenSink sink) throws Exception {
        JSONObject body = new JSONObject(base.toString());
        body.put("stream", true);
        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
        sentBytes += payload.length + 300;
        HttpURLConnection c = (HttpURLConnection) new URL(cfg.llmEndpoint.trim()).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(10000); c.setReadTimeout(60000);
        c.setRequestProperty("Content-Type", "application/json");
        if (!cfg.llmApiKey.trim().isEmpty())
            c.setRequestProperty("Authorization", "Bearer " + cfg.llmApiKey.trim());
        // No Accept-Encoding: gzip here — gzipped SSE is buffered by proxies
        // until a chunk fills up, which kills the live-token effect.
        c.setRequestProperty("Accept", "text/event-stream");
        c.setRequestProperty("Cache-Control", "no-cache");
        c.setRequestProperty("Connection", "keep-alive");
        OutputStream os = c.getOutputStream();
        os.write(payload); os.close();
        if (c.getResponseCode() >= 400) return readCapped(c);
        StringBuilder full = new StringBuilder();
        BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
        try {
            String line;
            while ((line = br.readLine()) != null) {
                recvBytes += line.length() + 1;
                String data = line.trim();
                if (data.isEmpty()) continue;
                if (data.startsWith("data:")) data = data.substring(5).trim();
                else if (!data.startsWith("{")) continue; // SSE event:/id:/comments
                if ("[DONE]".equals(data)) break;
                try {
                    JSONArray ch = new JSONObject(data).optJSONArray("choices");
                    if (ch == null || ch.length() == 0) continue;
                    JSONObject choice = ch.getJSONObject(0);
                    String content = "";
                    JSONObject delta = choice.optJSONObject("delta");
                    if (delta != null) content = textOf(delta.opt("content"));
                    if (content.isEmpty()) {
                        JSONObject message = choice.optJSONObject("message");
                        if (message != null) content = textOf(message.opt("content"));
                    }
                    if (content.isEmpty()) content = textOf(choice.opt("text"));
                    if (!content.isEmpty()) {
                        full.append(content);
                        if (sink != null) sink.onToken(content);
                        if (full.length() > MAX_READ * 4) break;
                    }
                } catch (Exception ignored) { /* keep-alive chunk / partial line */ }
            }
        } finally {
            try { br.close(); } catch (Exception ignored) { }
        }
        return full.toString();
    }

    /** Original whole-reply path: fallback, and llm_stream=false. */
    private String chatBlocking(JSONObject base) throws Exception {
        JSONObject body = new JSONObject(base.toString());
        body.put("stream", false);
        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
        sentBytes += payload.length + 300;
        HttpURLConnection c = (HttpURLConnection) new URL(cfg.llmEndpoint.trim()).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(10000); c.setReadTimeout(120000);
        c.setRequestProperty("Content-Type", "application/json");
        if (!cfg.llmApiKey.trim().isEmpty())
            c.setRequestProperty("Authorization", "Bearer " + cfg.llmApiKey.trim());
        if (cfg.gzip) c.setRequestProperty("Accept-Encoding", "gzip");
        OutputStream os = c.getOutputStream();
        os.write(payload); os.close();
        String raw = readCapped(c);
        try {
            JSONObject o = new JSONObject(raw);
            JSONArray ch = o.optJSONArray("choices");
            if (ch != null && ch.length() > 0) {
                JSONObject m = ch.getJSONObject(0).optJSONObject("message");
                if (m != null) return textOf(m.opt("content"));
                return textOf(ch.getJSONObject(0).opt("text"));
            }
            if (o.has("error")) return "LLM error: " + o.optString("error", raw);
        } catch (Exception ignored) {
        }
        return raw;
    }

    /** Content may be a plain string or content-parts [{type:text,text:..}]. */
    static String textOf(Object o) {
        if (o == null) return "";
        if (o instanceof String) return (String) o;
        if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < a.length(); i++) {
                JSONObject p = a.optJSONObject(i);
                if (p != null) sb.append(p.optString("text", p.optString("content", "")));
                else sb.append(textOf(a.opt(i)));
            }
            return sb.toString();
        }
        return String.valueOf(o);
    }

    /** Read at most MAX_READ bytes (gunzipping if needed). This cap is the data saver. */
    String readCapped(HttpURLConnection c) throws Exception {
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        if (in == null) return "[HTTP " + code + ", empty body]";
        if ("gzip".equalsIgnoreCase(c.getHeaderField("Content-Encoding"))) {
            in = new GZIPInputStream(in);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int total = 0, n;
        boolean truncated = false;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (out.size() + n > MAX_READ) {
                int keep = MAX_READ - out.size();
                if (keep > 0) out.write(buf, 0, keep);
                truncated = true;
                break;
            }
            out.write(buf, 0, n);
        }
        in.close();
        recvBytes += total;
        String s = new String(out.toByteArray(), StandardCharsets.UTF_8);
        if (code >= 400) s = "[HTTP " + code + "] " + s;
        if (truncated) s += "\n…[truncated at " + MAX_READ + " bytes — cloud cap. Ask for a narrower page.]";
        return s;
    }

    /** Sliding-window list: keep only the last N messages. No compaction, no re-upload of history. */
    public static class Window {
        public final int max;
        final List<Msg> list = new ArrayList<>();
        public Window(int max) { this.max = Math.max(1, max); }
        public void add(String role, String content) {
            list.add(new Msg(role, content));
            while (list.size() > max) list.remove(0);
        }
        public void clear() { list.clear(); }
        public List<Msg> msgs() { return new ArrayList<>(list); }
        public int size() { return list.size(); }
    }
}
