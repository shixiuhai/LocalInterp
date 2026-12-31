package com.shixiuhai.localinterp.asr;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Parser for the JSON events returned by tinyasr_session_push / finish. */
public final class AsrEvents {

    public static final class Word {
        public final String text;
        public final boolean join;
        public final float start;
        public final float end;

        Word(String text, boolean join, float start, float end) {
            this.text = text;
            this.join = join;
            this.start = start;
            this.end = end;
        }
    }

    public static final class Event {
        public final String type;
        public final List<Word> words;
        public final String text;
        public final float eouP;
        public final float eouAt;

        Event(String type, List<Word> words, String text, float eouP, float eouAt) {
            this.type = type;
            this.words = words;
            this.text = text;
            this.eouP = eouP;
            this.eouAt = eouAt;
        }
    }

    private AsrEvents() {
    }

    public static List<Event> parse(String json) {
        List<Event> out = new ArrayList<>();
        if (json == null || json.length() < 2) return out;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String type = o.optString("type", "");
                if ("commit".equals(type) || "replace".equals(type)) {
                    List<Word> words = parseWords(o.optJSONArray("words"));
                    out.add(new Event(type, words, join(words), -1f, -1f));
                } else if ("partial".equals(type)) {
                    List<Word> open = parseWords(o.optJSONArray("open"));
                    List<Word> tail = parseWords(o.optJSONArray("tail"));
                    List<Word> all = new ArrayList<>(open);
                    all.addAll(tail);
                    out.add(new Event(type, all, join(all), -1f, -1f));
                } else if ("eou".equals(type)) {
                    out.add(new Event(type, null, "", (float) o.optDouble("p", 0.0),
                            (float) o.optDouble("at", 0.0)));
                }
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    private static List<Word> parseWords(JSONArray arr) {
        List<Word> list = new ArrayList<>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            list.add(new Word(o.optString("text", ""), o.optBoolean("join", false),
                    (float) o.optDouble("start", 0.0), (float) o.optDouble("end", 0.0)));
        }
        return list;
    }

    public static String join(List<Word> words) {
        if (words == null || words.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < words.size(); i++) {
            Word w = words.get(i);
            if (i > 0 && !w.join) sb.append(' ');
            sb.append(w.text);
        }
        return sb.toString().trim();
    }
}
