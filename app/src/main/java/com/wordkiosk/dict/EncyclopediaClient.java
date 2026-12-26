package com.wordkiosk.dict;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

public class EncyclopediaClient {

    public static class EncyclopediaResult {
        public String title = "";
        public String language = "ko";
        public String extract = "";
        public List<String> relatedTitles = new ArrayList<>();
        public boolean fromCache = false;

        public boolean hasData() {
            return !title.isEmpty() && !extract.isEmpty();
        }
    }

    private static final String CACHE_PREFS = "word_kiosk_wiki_cache";
    private static final int TIMEOUT_MS = 9000;
    private static final String USER_AGENT = "WordKioskStudyApp/1.0 (Android Dedicated Dictionary)";

    private final SharedPreferences cachePrefs;

    public EncyclopediaClient(Context context) {
        this.cachePrefs = context.getApplicationContext()
                .getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE);
    }

    public EncyclopediaResult lookup(String rawQuery) throws Exception {
        String query = rawQuery.trim();
        String cacheKey = query.toLowerCase(Locale.US);

        try {
            // 1. Search Korean Wikipedia first
            EncyclopediaResult koResult = searchAndFetch("ko", query);
            if (koResult != null && koResult.hasData()) {
                saveToCache(cacheKey, koResult);
                return koResult;
            }

            // 2. If query has no Hangul, fallback to English Wikipedia
            if (!containsHangul(query)) {
                EncyclopediaResult enResult = searchAndFetch("en", query);
                if (enResult != null && enResult.hasData()) {
                    saveToCache(cacheKey, enResult);
                    return enResult;
                }
            }

            return new EncyclopediaResult();
        } catch (DictionaryClient.NetworkUnavailableException netEx) {
            EncyclopediaResult cached = loadFromCache(cacheKey);
            if (cached != null && cached.hasData()) {
                cached.fromCache = true;
                return cached;
            }
            throw netEx;
        }
    }

    private EncyclopediaResult searchAndFetch(String lang, String query) throws Exception {
        String encoded = URLEncoder.encode(query, "UTF-8");
        String searchUrl = "https://" + lang + ".wikipedia.org/w/api.php"
                + "?action=query&list=search&srsearch=" + encoded
                + "&srlimit=6&format=json&utf8=1";

        String searchJson = httpGet(searchUrl);
        if (searchJson == null) {
            throw new DictionaryClient.NetworkUnavailableException("네트워크 연결을 확인해 주세요.");
        }

        JSONObject root = new JSONObject(searchJson);
        JSONObject queryObj = root.optJSONObject("query");
        if (queryObj == null) return null;
        JSONArray searchArr = queryObj.optJSONArray("search");
        if (searchArr == null || searchArr.length() == 0) return null;

        List<String> titles = new ArrayList<>();
        for (int i = 0; i < searchArr.length(); i++) {
            JSONObject item = searchArr.optJSONObject(i);
            if (item == null) continue;
            String t = item.optString("title", "").trim();
            if (!t.isEmpty()) {
                titles.add(t);
            }
        }
        if (titles.isEmpty()) return null;

        // Prefer exact match if present among top results
        String bestTitle = titles.get(0);
        for (String t : titles) {
            if (t.equalsIgnoreCase(query)) {
                bestTitle = t;
                break;
            }
        }

        String encodedTitle = URLEncoder.encode(bestTitle, "UTF-8");
        String extractUrl = "https://" + lang + ".wikipedia.org/w/api.php"
                + "?action=query&prop=extracts&explaintext=1&exchars=4500&redirects=1"
                + "&titles=" + encodedTitle + "&format=json&utf8=1";

        String extractJson = httpGet(extractUrl);
        if (extractJson == null) {
            throw new DictionaryClient.NetworkUnavailableException("네트워크 연결을 확인해 주세요.");
        }

        JSONObject exRoot = new JSONObject(extractJson);
        JSONObject exQuery = exRoot.optJSONObject("query");
        if (exQuery == null) return null;
        JSONObject pages = exQuery.optJSONObject("pages");
        if (pages == null) return null;

        EncyclopediaResult result = new EncyclopediaResult();
        result.language = lang;

        Iterator<String> keys = pages.keys();
        while (keys.hasNext()) {
            String pageId = keys.next();
            if ("-1".equals(pageId)) continue;
            JSONObject page = pages.optJSONObject(pageId);
            if (page == null) continue;
            result.title = page.optString("title", bestTitle).trim();
            result.extract = page.optString("extract", "").trim();
            break;
        }

        for (String t : titles) {
            if (!t.equalsIgnoreCase(result.title)) {
                result.relatedTitles.add(t);
            }
        }

        return result;
    }

    private void saveToCache(String key, EncyclopediaResult res) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("title", res.title);
            obj.put("lang", res.language);
            obj.put("extract", res.extract);
            JSONArray rel = new JSONArray();
            for (String r : res.relatedTitles) {
                rel.put(r);
            }
            obj.put("related", rel);
            cachePrefs.edit().putString(key, obj.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private EncyclopediaResult loadFromCache(String key) {
        String raw = cachePrefs.getString(key, null);
        if (raw == null) return null;
        try {
            JSONObject obj = new JSONObject(raw);
            EncyclopediaResult res = new EncyclopediaResult();
            res.title = obj.optString("title", "");
            res.language = obj.optString("lang", "ko");
            res.extract = obj.optString("extract", "");
            JSONArray rel = obj.optJSONArray("related");
            if (rel != null) {
                for (int i = 0; i < rel.length(); i++) {
                    String s = rel.optString(i, "").trim();
                    if (!s.isEmpty()) res.relatedTitles.add(s);
                }
            }
            return res;
        } catch (Exception e) {
            return null;
        }
    }

    private String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);

            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                return null;
            }
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private boolean containsHangul(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= 0xAC00 && c <= 0xD7A3) || (c >= 0x3131 && c <= 0x318E)) {
                return true;
            }
        }
        return false;
    }
}
