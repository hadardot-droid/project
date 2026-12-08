package com.lenslearn.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Calls the Anthropic Messages API. Run off the main thread. */
public final class Claude {
    /** Quick, cheap first look. */
    public static final String FAST = "claude-haiku-5-5";
    /** Second look when the first one is unsure. */
    public static final String STRONG = "claude-sonnet-5-5";

    public static final class ApiError extends Exception {
        public final int status;
        ApiError(int status, String msg) { super(msg); this.status = status; }
    }

    static String fields(Lang l) {
        return "Return ONLY a JSON object, no prose, no code fences:\n" +
            "{\"found\":true,\n" +
            " \"he\":\"the object's everyday Hebrew name, singular, without niqqud\",\n" +
            " \"target\":\"the word in " + l.en + " in its native script; include the article if learners normally learn nouns with one (el/la, der/die/das, le/la, il/la, o/a)\",\n" +
            " \"translit\":\"pronunciation for an Israeli reader in simple English letters, syllables split by hyphens, the stressed syllable in CAPITALS\",\n" +
            " \"roman\":\"standard romanization (pinyin with tone marks, Hepburn romaji, Revised Romanization, standard Arabic/Russian/Hindi transliteration); empty string if " + l.en + " uses Latin letters\",\n" +
            " \"heRead\":\"the pronunciation written in Hebrew letters\",\n" +
            " \"gender\":\"grammatical gender in Hebrew (זכר / נקבה / סתמי), or empty string if none\",\n" +
            " \"ex\":\"a very short, simple sentence in " + l.en + " using the word\",\n" +
            " \"exTr\":\"that sentence's pronunciation in simple English letters\",\n" +
            " \"exHe\":\"that sentence in Hebrew\",\n" +
            " \"confidence\":\"high only if you are sure of the exact object (not just its category), medium if it could be something similar, low if you are guessing\",\n" +
            " \"alts\":[{\"he\":\"another possible Hebrew name\",\"target\":\"its " + l.en + " word\"}]}\n" +
            "alts: 0 to 2 other likely identifications, only when unsure.";
    }

    public static JSONObject identify(String key, Lang l, String jpegBase64, String model) throws Exception {
        String prompt = "You help a Hebrew speaker learn " + l.en + " by naming things they photograph. " +
            "Identify the single most prominent everyday object in the photo (ignore the background; if the main subject is a person, " +
            "name a visible object or clothing item instead and never identify the person). " +
            "If nothing nameable is visible, return {\"found\":false,\"why\":\"short reason in Hebrew\"}.\n" + fields(l);
        JSONArray content = new JSONArray();
        content.put(new JSONObject().put("type", "image").put("source", new JSONObject()
            .put("type", "base64").put("media_type", "image/jpeg").put("data", jpegBase64)));
        content.put(new JSONObject().put("type", "text").put("text", prompt));
        return ask(key, content, model);
    }

    /** True when the quick answer should be checked by the stronger model. */
    public static boolean unsure(JSONObject r) {
        if (r == null || !r.optBoolean("found", true)) return true;
        if (!"high".equals(r.optString("confidence"))) return true;
        JSONArray a = r.optJSONArray("alts");
        if (a != null && a.length() > 0) return true;
        return r.optString("target").trim().isEmpty() || r.optString("he").trim().isEmpty();
    }

    public static JSONObject translate(String key, Lang l, String hebrew) throws Exception {
        String prompt = "A Hebrew speaker learning " + l.en + " photographed an object whose Hebrew name is \"" +
            hebrew.replace("\"", "") + "\". Trust this name (fix only obvious spelling) and give its " + l.en + " word.\n" + fields(l);
        JSONArray content = new JSONArray();
        content.put(new JSONObject().put("type", "text").put("text", prompt));
        return ask(key, content, FAST);
    }

    /** Judges a pronunciation attempt from what the phone's speech recogniser heard. */
    public static JSONObject judge(String key, Lang l, Word w, java.util.List<String> heard, float[] conf) throws Exception {
        StringBuilder cand = new StringBuilder();
        for (int i = 0; i < heard.size(); i++) {
            cand.append(i + 1).append(". \"").append(heard.get(i).replace("\"", "")).append('"');
            if (conf != null && i < conf.length && conf[i] >= 0) cand.append(String.format(java.util.Locale.ROOT, " (confidence %.2f)", conf[i]));
            cand.append('\n');
        }
        String prompt = "A Hebrew-speaking learner of " + l.en + " tried to say the word \"" + w.target.replace("\"", "") +
            "\" (Hebrew: " + w.he.replace("\"", "") + "; pronunciation guide: " + w.translit.replace("\"", "") + ").\n" +
            "The phone's speech recogniser, set to " + l.en + ", heard these candidates, best first:\n" + cand +
            "You cannot hear the audio, only these candidates. Judge whether the learner said the target word clearly enough for a native speaker to understand it. " +
            "The recogniser may write the right word differently (another script, kana instead of kanji, missing or different article, capital letters, missing accent marks, a plural): count that as correct. " +
            "If the best candidate is a different word, work out which sound, syllable, stress or tone most likely went wrong, comparing the two words.\n" +
            "Return ONLY a JSON object, no prose:\n" +
            "{\"verdict\":\"correct|close|wrong\",\n" +
            " \"score\":0-100,\n" +
            " \"heard\":\"the best candidate, as the recogniser wrote it\",\n" +
            " \"heardTr\":\"its pronunciation in simple English letters, or empty if it is the target word\",\n" +
            " \"feedback\":\"one or two short, warm sentences in Hebrew: if correct, brief praise; otherwise the likely mistake and exactly how to fix it, quoting the sound or syllable\"}\n" +
            "close = understandable but an obvious slip, or the right word appears only lower in the list.";
        JSONArray content = new JSONArray();
        content.put(new JSONObject().put("type", "text").put("text", prompt));
        return ask(key, content, FAST);
    }

    private static JSONObject ask(String key, JSONArray content, String model) throws Exception {
        JSONObject body = new JSONObject()
            .put("model", model)
            .put("max_tokens", 1024)
            .put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", content)));

        HttpURLConnection c = (HttpURLConnection) new URL("https://api.anthropic.com/v1/messages").openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setDoOutput(true);
        c.setRequestProperty("content-type", "application/json");
        c.setRequestProperty("x-api-key", key);
        c.setRequestProperty("anthropic-version", "2023-06-01");
        try (OutputStream out = c.getOutputStream()) {
            out.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        int status = c.getResponseCode();
        InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream();
        String txt = read(in);
        c.disconnect();
        if (status >= 400) {
            String msg = txt;
            try { msg = new JSONObject(txt).getJSONObject("error").optString("message", txt); } catch (Exception ignored) { }
            throw new ApiError(status, msg);
        }
        JSONArray parts = new JSONObject(txt).getJSONArray("content");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject p = parts.getJSONObject(i);
            if ("text".equals(p.optString("type"))) sb.append(p.optString("text"));
        }
        String t = sb.toString();
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b < a) throw new ApiError(0, "bad answer");
        return new JSONObject(t.substring(a, b + 1));
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return bo.toString("UTF-8");
    }
}
