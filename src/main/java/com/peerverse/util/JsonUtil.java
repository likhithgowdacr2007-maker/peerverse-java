package com.peerverse.util;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lightweight zero-dependency JSON parser and serializer for PeerVerse REST APIs.
 */
public final class JsonUtil {
    private JsonUtil() {}

    public static String escape(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    public static String str(String value) {
        return "\"" + escape(value == null ? "" : value) + "\"";
    }

    public static Map<String, String> parseObject(String json) {
        Map<String, String> map = new LinkedHashMap<>();
        if (json == null) return map;
        String src = json.trim();
        if (!src.startsWith("{")) return map;

        int[] idx = {1};
        int len = src.length();
        while (idx[0] < len) {
            skipWhitespace(src, idx);
            if (idx[0] >= len || src.charAt(idx[0]) == '}') break;
            if (src.charAt(idx[0]) == ',') {
                idx[0]++;
                continue;
            }
            if (src.charAt(idx[0]) != '"') break;
            String key = readString(src, idx);
            skipWhitespace(src, idx);
            if (idx[0] >= len || src.charAt(idx[0]) != ':') break;
            idx[0]++;
            skipWhitespace(src, idx);
            if (idx[0] >= len) break;

            char c = src.charAt(idx[0]);
            String val;
            if (c == '"') {
                val = readString(src, idx);
            } else {
                int start = idx[0];
                while (idx[0] < len && src.charAt(idx[0]) != ',' && src.charAt(idx[0]) != '}') {
                    idx[0]++;
                }
                val = src.substring(start, idx[0]).trim();
                if ("null".equals(val)) val = "";
            }
            map.put(key, val);
        }
        return map;
    }

    private static void skipWhitespace(String src, int[] idx) {
        while (idx[0] < src.length() && Character.isWhitespace(src.charAt(idx[0]))) {
            idx[0]++;
        }
    }

    private static String readString(String src, int[] idx) {
        idx[0]++; // skip opening quote
        StringBuilder sb = new StringBuilder();
        while (idx[0] < src.length()) {
            char c = src.charAt(idx[0]++);
            if (c == '"') break;
            if (c == '\\' && idx[0] < src.length()) {
                char esc = src.charAt(idx[0]++);
                switch (esc) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        if (idx[0] + 4 <= src.length()) {
                            String hex = src.substring(idx[0], idx[0] + 4);
                            idx[0] += 4;
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                            } catch (NumberFormatException ignored) {
                                sb.append(' ');
                            }
                        }
                    }
                    default -> sb.append(esc);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
