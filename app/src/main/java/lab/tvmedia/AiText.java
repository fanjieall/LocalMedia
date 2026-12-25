package lab.tvmedia;

import java.util.ArrayList;
import java.util.List;

/**
 * Minimal JSON request building and tolerant response parsing for the
 * OpenAI-compatible chat endpoint. Kept free of Android/org.json so it can be
 * unit-tested on the JVM.
 */
public final class AiText {

    private AiText() { }

    /**
     * Builds an OpenAI-compatible chat.completions request body carrying a text
     * prompt plus zero or more base64 JPEG images as data URLs.
     */
    public static String buildChatRequest(String model, String prompt, List<String> base64Jpegs) {
        StringBuilder content = new StringBuilder();
        content.append("{\"type\":\"text\",\"text\":").append(quote(prompt)).append('}');
        if (base64Jpegs != null) {
            for (String image : base64Jpegs) {
                if (image == null || image.isEmpty()) continue;
                content.append(",{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/jpeg;base64,")
                        .append(image).append("\"}}");
            }
        }
        return "{\"model\":" + quote(model)
                + ",\"temperature\":0.4,\"max_tokens\":800"
                + ",\"messages\":[{\"role\":\"user\",\"content\":[" + content + "]}]}";
    }

    /** Prompt asking the model to pick the best photos for a wall and return JSON. */
    public static String pickPrompt(int photoCount, int maxPicks) {
        return "你是电视照片墙策展助手。下面按顺序给你 " + photoCount + " 张照片，编号从 0 到 "
                + (photoCount - 1) + "。请从中挑选最多 " + maxPicks
                + " 张最适合做成照片墙的照片，并只输出一个 JSON 对象，不要输出任何解释文字，格式为："
                + "{\"title\":\"给这组照片墙的一个简短中文标题\",\"picks\":[选中照片的编号],"
                + "\"captions\":[\"每张照片对应的一句不超过12字的中文描述\"]}。"
                + "picks 与 captions 数量必须一致且顺序对应。";
    }

    /**
     * Parses a model plan out of a possibly noisy response: strips code fences,
     * locates the outermost object, and extracts title/picks/captions tolerantly.
     * Returns null when no usable plan (at least one pick) is found.
     */
    public static Plan parsePlan(String content) {
        String json = extractJson(content);
        if (json == null) return null;
        String title = findString(json, "title");
        List<Integer> picks = findIntList(json, "picks");
        List<String> captions = findStringList(json, "captions");
        if (picks.isEmpty()) return null;
        return new Plan(title == null ? "" : title, picks, captions);
    }

    /** Strips code fences and returns the outermost {...} block, or null. */
    public static String extractJson(String content) {
        if (content == null) return null;
        String text = content.replace("```json", "```");
        int fence = text.indexOf("```");
        if (fence >= 0) {
            int end = text.indexOf("```", fence + 3);
            if (end > fence) text = text.substring(fence + 3, end);
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        return text.substring(start, end + 1);
    }

    public static String findString(String json, String key) {
        String match = search("\"" + key + "\"\\s*:\\s*\"", json);
        if (match == null) return null;
        int from = json.indexOf(match) + match.length();
        StringBuilder value = new StringBuilder();
        for (int i = from; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '\\' && i + 1 < json.length()) {
                char next = json.charAt(++i);
                switch (next) {
                    case 'n': value.append('\n'); break;
                    case 't': value.append('\t'); break;
                    case 'r': value.append('\r'); break;
                    case 'u':
                        if (i + 4 < json.length()) {
                            value.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                            i += 4;
                        }
                        break;
                    default: value.append(next);
                }
            } else if (c == '"') {
                return value.toString();
            } else {
                value.append(c);
            }
        }
        return null;
    }

    private static List<Integer> findIntList(String json, String key) {
        List<Integer> values = new ArrayList<>();
        String body = arrayBody(json, key);
        if (body == null) return values;
        StringBuilder number = new StringBuilder();
        for (int i = 0; i <= body.length(); i++) {
            char c = i < body.length() ? body.charAt(i) : ',';
            if (c == '-' || (c >= '0' && c <= '9')) {
                number.append(c);
            } else if (number.length() > 0) {
                try {
                    values.add(Integer.parseInt(number.toString()));
                } catch (NumberFormatException ignored) {
                    // skip malformed token
                }
                number.setLength(0);
            }
        }
        return values;
    }

    private static List<String> findStringList(String json, String key) {
        List<String> values = new ArrayList<>();
        String body = arrayBody(json, key);
        if (body == null) return values;
        boolean inString = false;
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (inString) {
                if (c == '\\' && i + 1 < body.length()) {
                    char next = body.charAt(++i);
                    if (next == 'n') value.append('\n');
                    else if (next == 't') value.append('\t');
                    else if (next == 'u' && i + 4 < body.length()) {
                        value.append((char) Integer.parseInt(body.substring(i + 1, i + 5), 16));
                        i += 4;
                    } else value.append(next);
                } else if (c == '"') {
                    inString = false;
                    values.add(value.toString());
                    value.setLength(0);
                } else {
                    value.append(c);
                }
            } else if (c == '"') {
                inString = true;
            }
        }
        return values;
    }

    private static String arrayBody(String json, String key) {
        String match = search("\"" + key + "\"\\s*:\\s*\\[", json);
        if (match == null) return null;
        int from = json.indexOf(match) + match.length();
        int depth = 1;
        for (int i = from; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '[') depth++;
            else if (c == ']') {
                depth--;
                if (depth == 0) return json.substring(from, i);
            }
        }
        return json.substring(from);
    }

    private static String search(String regex, String text) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(regex).matcher(text);
        return matcher.find() ? matcher.group() : null;
    }

    /** JSON-escapes a string and wraps it in double quotes. */
    public static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        if (value != null) {
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                switch (c) {
                    case '"': out.append("\\\""); break;
                    case '\\': out.append("\\\\"); break;
                    case '\n': out.append("\\n"); break;
                    case '\r': out.append("\\r"); break;
                    case '\t': out.append("\\t"); break;
                    default:
                        if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                        else out.append(c);
                }
            }
        }
        return out.append('"').toString();
    }

    /** A parsed curation plan from the model. */
    public static final class Plan {
        public final String title;
        public final List<Integer> picks;
        public final List<String> captions;

        Plan(String title, List<Integer> picks, List<String> captions) {
            this.title = title;
            this.picks = picks;
            this.captions = captions;
        }
    }
}
