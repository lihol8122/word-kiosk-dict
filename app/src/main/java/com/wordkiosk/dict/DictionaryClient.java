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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class DictionaryClient {

    public static class KoreanGroup {
        public String partOfSpeech;
        public List<String> terms = new ArrayList<>();
    }

    public static class EnglishDefinition {
        public String definition;
        public String example;
    }

    public static class EnglishMeaning {
        public String partOfSpeech;
        public List<EnglishDefinition> definitions = new ArrayList<>();
        public List<String> synonyms = new ArrayList<>();
    }

    public static class WordResult {
        public String word;
        public String phonetic = "";
        public String audioUrl = "";
        public String koreanPrimary = "";
        public List<KoreanGroup> koreanGroups = new ArrayList<>();
        public List<EnglishMeaning> englishMeanings = new ArrayList<>();
        public boolean fromCache = false;
        public boolean hasAnyData() {
            return !koreanPrimary.isEmpty() || !koreanGroups.isEmpty() || !englishMeanings.isEmpty();
        }
    }

    private static final String CACHE_PREFS = "word_dict_cache";
    private static final int TIMEOUT_MS = 8000;
    private final SharedPreferences cachePrefs;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);

    public DictionaryClient(Context context) {
        this.cachePrefs = context.getApplicationContext()
                .getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE);
    }

    public WordResult lookup(String rawQuery) throws Exception {
        final String query = rawQuery.trim();
        final String cacheKey = query.toLowerCase(Locale.US);

        Future<String> koFuture = executor.submit(new Callable<String>() {
            @Override
            public String call() {
                try {
                    String encoded = URLEncoder.encode(query, "UTF-8");
                    String url = "https://translate.googleapis.com/translate_a/single"
                            + "?client=gtx&sl=en&tl=ko&dt=t&dt=bd&q=" + encoded;
                    return httpGet(url);
                } catch (Exception e) {
                    return null;
                }
            }
        });

        Future<String> enFuture = executor.submit(new Callable<String>() {
            @Override
            public String call() {
                try {
                    String encoded = URLEncoder.encode(query.toLowerCase(Locale.US), "UTF-8")
                            .replace("+", "%20");
                    String url = "https://api.dictionaryapi.dev/api/v2/entries/en/" + encoded;
                    return httpGet(url);
                } catch (Exception e) {
                    return null;
                }
            }
        });

        String koJson = null;
        String enJson = null;
        try {
            koJson = koFuture.get();
        } catch (Exception ignored) {
        }
        try {
            enJson = enFuture.get();
        } catch (Exception ignored) {
        }

        if (koJson == null && enJson == null) {
            // Try local cache if network failed
            WordResult cached = loadFromCache(cacheKey);
            if (cached != null) {
                cached.fromCache = true;
                return cached;
            }
            throw new NetworkUnavailableException("네트워크 연결을 확인해 주세요.");
        }

        WordResult result = parseCombined(query, koJson, enJson);
        if (result.hasAnyData()) {
            saveToCache(cacheKey, koJson, enJson);
        }
        return result;
    }

    private WordResult parseCombined(String query, String koJson, String enJson) {
        WordResult result = new WordResult();
        result.word = query;

        // 1. Parse English dictionary (dictionaryapi.dev)
        if (enJson != null && enJson.trim().startsWith("[")) {
            try {
                JSONArray root = new JSONArray(enJson);
                if (root.length() > 0) {
                    JSONObject first = root.getJSONObject(0);
                    String w = first.optString("word", "");
                    if (!w.isEmpty()) {
                        result.word = w;
                    }
                    result.phonetic = first.optString("phonetic", "");

                    // Extract phonetic text & audio URL (prefer US audio if available)
                    JSONArray phonetics = first.optJSONArray("phonetics");
                    if (phonetics != null) {
                        String fallbackAudio = "";
                        for (int i = 0; i < phonetics.length(); i++) {
                            JSONObject p = phonetics.optJSONObject(i);
                            if (p == null) continue;
                            String text = p.optString("text", "");
                            if (result.phonetic.isEmpty() && !text.isEmpty()) {
                                result.phonetic = text;
                            }
                            String audio = p.optString("audio", "");
                            if (!audio.isEmpty()) {
                                if (audio.startsWith("//")) {
                                    audio = "https:" + audio;
                                }
                                if (audio.toLowerCase(Locale.US).contains("-us")) {
                                    result.audioUrl = audio;
                                } else if (fallbackAudio.isEmpty()) {
                                    fallbackAudio = audio;
                                }
                            }
                        }
                        if (result.audioUrl.isEmpty()) {
                            result.audioUrl = fallbackAudio;
                        }
                    }

                    // Merge meanings across all returned entries
                    for (int eIdx = 0; eIdx < Math.min(root.length(), 3); eIdx++) {
                        JSONObject entry = root.optJSONObject(eIdx);
                        if (entry == null) continue;
                        JSONArray meanings = entry.optJSONArray("meanings");
                        if (meanings == null) continue;

                        for (int mIdx = 0; mIdx < meanings.length(); mIdx++) {
                            JSONObject m = meanings.optJSONObject(mIdx);
                            if (m == null) continue;

                            EnglishMeaning em = new EnglishMeaning();
                            em.partOfSpeech = m.optString("partOfSpeech", "");

                            JSONArray defs = m.optJSONArray("definitions");
                            if (defs != null) {
                                int maxDefs = Math.min(defs.length(), 4);
                                for (int dIdx = 0; dIdx < maxDefs; dIdx++) {
                                    JSONObject d = defs.optJSONObject(dIdx);
                                    if (d == null) continue;
                                    String defText = d.optString("definition", "").trim();
                                    if (!defText.isEmpty()) {
                                        EnglishDefinition ed = new EnglishDefinition();
                                        ed.definition = defText;
                                        ed.example = d.optString("example", "").trim();
                                        em.definitions.add(ed);
                                    }
                                }
                            }

                            Set<String> synSet = new LinkedHashSet<>();
                            JSONArray syns = m.optJSONArray("synonyms");
                            if (syns != null) {
                                for (int sIdx = 0; sIdx < Math.min(syns.length(), 6); sIdx++) {
                                    String s = syns.optString(sIdx, "").trim();
                                    if (!s.isEmpty() && !s.equalsIgnoreCase(result.word)) {
                                        synSet.add(s);
                                    }
                                }
                            }
                            em.synonyms.addAll(synSet);

                            if (!em.definitions.isEmpty()) {
                                result.englishMeanings.add(em);
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }

        // 2. Parse Korean translation & dictionary entries (translate.googleapis.com)
        if (koJson != null && koJson.trim().startsWith("[")) {
            try {
                JSONArray root = new JSONArray(koJson);

                // Primary translation from root[0]
                JSONArray transArr = root.optJSONArray(0);
                if (transArr != null) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < transArr.length(); i++) {
                        JSONArray seg = transArr.optJSONArray(i);
                        if (seg != null && seg.length() > 0) {
                            String part = seg.optString(0, "");
                            if (!part.isEmpty()) {
                                sb.append(part);
                            }
                        }
                    }
                    String primary = sb.toString().trim();
                    // Ignore if Google just echoed back the identical English word when there are no dict groups
                    if (!primary.isEmpty()) {
                        result.koreanPrimary = primary;
                    }
                }

                // Dictionary entries by part of speech from root[1]
                JSONArray dictArr = root.optJSONArray(1);
                if (dictArr != null) {
                    for (int i = 0; i < dictArr.length(); i++) {
                        JSONArray posBlock = dictArr.optJSONArray(i);
                        if (posBlock == null || posBlock.length() < 2) continue;
                        String pos = posBlock.optString(0, "").trim();
                        JSONArray terms = posBlock.optJSONArray(1);
                        if (terms == null || terms.length() == 0) continue;

                        KoreanGroup group = new KoreanGroup();
                        group.partOfSpeech = pos;
                        int limit = Math.min(terms.length(), 8);
                        for (int t = 0; t < limit; t++) {
                            String term = terms.optString(t, "").trim();
                            if (!term.isEmpty()) {
                                group.terms.add(term);
                            }
                        }
                        if (!group.terms.isEmpty()) {
                            result.koreanGroups.add(group);
                        }
                    }
                }

                // If neither dictionaryapi nor Korean dict found anything and translation just echoed the query
                if (result.englishMeanings.isEmpty()
                        && result.koreanGroups.isEmpty()
                        && result.koreanPrimary.equalsIgnoreCase(query)) {
                    result.koreanPrimary = "";
                }
            } catch (Exception ignored) {
            }
        }

        return result;
    }

    private void saveToCache(String key, String koJson, String enJson) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("ko", koJson == null ? "" : koJson);
            obj.put("en", enJson == null ? "" : enJson);
            cachePrefs.edit().putString(key, obj.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private WordResult loadFromCache(String key) {
        String raw = cachePrefs.getString(key, null);
        if (raw == null) return null;
        try {
            JSONObject obj = new JSONObject(raw);
            String ko = obj.optString("ko", "");
            String en = obj.optString("en", "");
            return parseCombined(key, ko.isEmpty() ? null : ko, en.isEmpty() ? null : en);
        } catch (Exception e) {
            return null;
        }
    }

    private String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");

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
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    public static String translatePos(String pos) {
        if (pos == null) return "";
        switch (pos.toLowerCase(Locale.US)) {
            case "noun": return "명사";
            case "verb": return "동사";
            case "adjective": return "형용사";
            case "adverb": return "부사";
            case "pronoun": return "대명사";
            case "preposition": return "전치사";
            case "conjunction": return "접속사";
            case "interjection":
            case "exclamation": return "감탄사";
            case "abbreviation": return "약어";
            case "prefix": return "접두사";
            case "suffix": return "접미사";
            default: return pos;
        }
    }

    public static class NetworkUnavailableException extends Exception {
        public NetworkUnavailableException(String message) {
            super(message);
        }
    }
}
