package fi.mika.raspberryautopilot;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

final class Api {
    private Api() {}

    static String normalizeBaseUrl(String raw) throws Exception {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) throw new IllegalArgumentException("Raspberry-osoite puuttuu");
        if (!value.contains("://")) value = "http://" + value;
        URI uri = new URI(value);
        String scheme = uri.getScheme();
        if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("Vain http/https on sallittu");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("Virheellinen Raspberry-osoite");
        }
        int port = uri.getPort();
        if (port < 0) port = 8781;
        return new URI(scheme.toLowerCase(), null, uri.getHost(), port, "", null, null)
                .toString().replaceAll("/$", "");
    }

    static JSONObject getStatus(String base, String token) throws Exception {
        return new JSONObject(request("GET", base + "/api/v1/status", token, null));
    }

    static void setAutopilot(String base, String token, boolean enabled) throws Exception {
        JSONObject body = new JSONObject().put("enabled", enabled);
        request("POST", base + "/api/v1/autopilot", token, body.toString());
    }

    static String createJob(String base, String token, String instruction, String source) throws Exception {
        JSONObject body = new JSONObject()
                .put("instruction", instruction)
                .put("source", source == null ? "android-chat" : source);
        JSONObject root = new JSONObject(request("POST", base + "/api/v1/jobs", token, body.toString()));
        String id = root.optString("job_id");
        if (id.isEmpty()) throw new IllegalStateException("Raspberry ei palauttanut työn tunnistetta");
        return id;
    }

    static JSONObject getJob(String base, String token, String id) throws Exception {
        String safeId = URLEncoder.encode(id, StandardCharsets.UTF_8);
        JSONObject root = new JSONObject(request("GET", base + "/api/v1/jobs/" + safeId, token, null));
        JSONObject job = root.optJSONObject("job");
        if (job == null) throw new IllegalStateException("Työtä ei löytynyt Raspberryltä");
        return job;
    }

    static JSONArray getJobs(String base, String token, int limit) throws Exception {
        int safeLimit = Math.max(1, Math.min(200, limit));
        JSONObject root = new JSONObject(request("GET", base + "/api/v1/jobs?limit=" + safeLimit, token, null));
        JSONArray jobs = root.optJSONArray("jobs");
        return jobs == null ? new JSONArray() : jobs;
    }

    static JSONArray getPendingApprovals(String base, String token) throws Exception {
        JSONObject root = new JSONObject(request("GET", base + "/api/v1/approvals?status=pending", token, null));
        return root.optJSONArray("approvals") == null ? new JSONArray() : root.getJSONArray("approvals");
    }

    static void decide(String base, String token, String id, String decision) throws Exception {
        JSONObject body = new JSONObject().put("decision", decision);
        String safeId = URLEncoder.encode(id, StandardCharsets.UTF_8);
        request("POST", base + "/api/v1/approvals/" + safeId, token, body.toString());
    }

    private static String request(String method, String url, String token, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Authorization", "Bearer " + token);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream out = c.getOutputStream()) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        InputStream in = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (in != null) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
        }
        c.disconnect();
        if (code < 200 || code >= 300) {
            String msg = sb.length() > 0 ? sb.toString() : ("HTTP " + code);
            try {
                JSONObject err = new JSONObject(msg);
                if (!err.optString("error").isEmpty()) msg = err.optString("error");
            } catch (Exception ignored) {}
            throw new IllegalStateException(msg);
        }
        return sb.toString();
    }
}
