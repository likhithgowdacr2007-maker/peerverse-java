package com.peerverse.util;

import com.peerverse.db.Database;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure Java 17 (JDK HttpClient) integration with Firebase Auth & Firestore REST APIs.
 * Verifies Google Sign-In ID tokens and imports existing PeerVerse records from Firestore
 * into the local JDBC database so old registered students, doubts, chats, and sessions are preserved.
 */
public final class FirebaseSyncService {
    public static final String FIREBASE_API_KEY = "AIzaSyCJIn2eMkC-YPHiB0LRtKO7AY52wQhayuw";
    public static final String PROJECT_ID = "composite-analog-t6t0w";
    public static final String DATABASE_ID = "ai-studio-73cfd56d-aa1f-46ba-a9db-fbcfcea48ea1";

    private static final String AUTH_LOOKUP_URL =
            "https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=" + FIREBASE_API_KEY;
    private static final String FIRESTORE_BASE =
            "https://firestore.googleapis.com/v1/projects/" + PROJECT_ID + "/databases/" + DATABASE_ID + "/documents/";

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private FirebaseSyncService() {}

    public record VerifiedFirebaseUser(String uid, String email, String displayName, boolean emailVerified) {}

    public record SyncResult(int members, int requests, int sessions, int doubts, int messages) {
        public String toJson() {
            return "{\"members\":" + members
                    + ",\"requests\":" + requests
                    + ",\"sessions\":" + sessions
                    + ",\"doubts\":" + doubts
                    + ",\"messages\":" + messages + "}";
        }
    }

    public static VerifiedFirebaseUser verifyIdToken(String idToken) throws IOException, InterruptedException {
        if (idToken == null || idToken.isBlank()) {
            return null;
        }
        String payload = "{\"idToken\":" + JsonUtil.str(idToken.trim()) + "}";
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(AUTH_LOOKUP_URL))
                .timeout(Duration.ofSeconds(12))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();

        HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            return null;
        }
        Object parsed = MiniJson.parse(resp.body());
        if (!(parsed instanceof Map<?, ?> root)) {
            return null;
        }
        Object usersObj = root.get("users");
        if (!(usersObj instanceof List<?> users) || users.isEmpty()) {
            return null;
        }
        Object first = users.get(0);
        if (!(first instanceof Map<?, ?> u)) {
            return null;
        }
        String uid = asString(u.get("localId"));
        String email = asString(u.get("email")).trim().toLowerCase();
        String displayName = asString(u.get("displayName")).trim();
        boolean verified = Boolean.TRUE.equals(u.get("emailVerified"));
        if (email.isEmpty()) {
            return null;
        }
        if (displayName.isEmpty()) {
            int at = email.indexOf('@');
            displayName = at > 0 ? email.substring(0, at) : "PeerVerse Member";
        }
        return new VerifiedFirebaseUser(uid, email, displayName, verified);
    }

    public static SyncResult syncFromFirestore(Database db, String idToken, boolean isAdmin)
            throws IOException, InterruptedException, SQLException {
        int members = 0;
        int requests = 0;
        int sessions = 0;
        int doubts = 0;
        int messages = 0;

        if (idToken == null || idToken.isBlank()) {
            return new SyncResult(0, 0, 0, 0, 0);
        }

        // 1. Private user emails (only allowed for Admin by Firestore rules)
        Map<String, String> emailByUid = new LinkedHashMap<>();
        if (isAdmin) {
            for (Map<String, Object> doc : listCollection("users", idToken)) {
                String uid = docId(doc);
                Map<String, Object> f = docFields(doc);
                String email = fieldString(f, "email").toLowerCase();
                String name = fieldString(f, "displayName");
                String role = fieldString(f, "academicRole");
                if (!uid.isEmpty() && !email.isEmpty()) {
                    emailByUid.put(uid, email);
                    if (db.upsertSyncedUser(uid, name, email, role)) {
                        members++;
                    }
                }
            }
        }

        // 2. Public profiles
        for (Map<String, Object> doc : listCollection("profiles", idToken)) {
            String uid = docId(doc);
            Map<String, Object> f = docFields(doc);
            String name = fieldString(f, "displayName");
            String role = fieldString(f, "academicRole");
            String branch = fieldString(f, "branch");
            String yearLabel = fieldString(f, "yearLabel");
            String bio = fieldString(f, "bio");
            String skillsTeach = fieldArrayAsCsv(f, "skillsTeach");
            String skillsLearn = fieldArrayAsCsv(f, "skillsLearn");
            String linkedin = fieldString(f, "linkedinUrl");
            String github = fieldString(f, "githubUrl");
            String portfolio = fieldString(f, "portfolioUrl");
            boolean verified = fieldBool(f, "isVerifiedMentor");
            String fallbackEmail = emailByUid.getOrDefault(uid, uid + "@peerverse.member");
            if (!uid.isEmpty() && !name.isEmpty()) {
                if (db.upsertSyncedProfile(uid, name, fallbackEmail, role, branch, yearLabel,
                        bio, skillsTeach, skillsLearn, linkedin, github, portfolio, verified)) {
                    members++;
                }
            }
        }

        // 3. Skill requests
        for (Map<String, Object> doc : listCollection("skillRequests", idToken)) {
            String id = docId(doc);
            Map<String, Object> f = docFields(doc);
            if (!id.isEmpty() && db.importSyncedSkillRequest(
                    "req:" + id,
                    fieldString(f, "authorId"),
                    fieldString(f, "authorName"),
                    fieldString(f, "authorRole"),
                    fieldString(f, "requestType"),
                    fieldString(f, "skill"),
                    fieldString(f, "title"),
                    fieldString(f, "description"),
                    fieldString(f, "resourceUrl"),
                    fieldString(f, "status"))) {
                requests++;
            }
        }

        // 4. Video sessions
        for (Map<String, Object> doc : listCollection("sessions", idToken)) {
            String id = docId(doc);
            Map<String, Object> f = docFields(doc);
            if (!id.isEmpty() && db.importSyncedSession(
                    "ses:" + id,
                    fieldString(f, "hostId"),
                    fieldString(f, "hostName"),
                    fieldString(f, "hostRole"),
                    fieldString(f, "title"),
                    fieldString(f, "topic"),
                    fieldString(f, "scheduledDate"),
                    fieldString(f, "startTime"),
                    fieldInt(f, "maxSeats", 20),
                    fieldInt(f, "bookedCount", 0),
                    fieldString(f, "meetingUrl"),
                    fieldString(f, "description"))) {
                sessions++;
            }
        }

        // 5. Doubts
        for (Map<String, Object> doc : listCollection("doubts", idToken)) {
            String id = docId(doc);
            Map<String, Object> f = docFields(doc);
            if (!id.isEmpty() && db.importSyncedDoubt(
                    "dbt:" + id,
                    fieldString(f, "authorId"),
                    fieldString(f, "authorName"),
                    fieldString(f, "authorRole"),
                    fieldString(f, "subject"),
                    fieldString(f, "title"),
                    fieldString(f, "body"),
                    fieldString(f, "referenceUrl"),
                    fieldString(f, "status"))) {
                doubts++;
            }
        }

        // 6. All-Members chat lounge messages
        for (Map<String, Object> doc : listCollection("communityMessages", idToken)) {
            String id = docId(doc);
            Map<String, Object> f = docFields(doc);
            if (!id.isEmpty() && db.importSyncedCommunityMessage(
                    "msg:" + id,
                    fieldString(f, "senderId"),
                    fieldString(f, "senderName"),
                    fieldString(f, "senderRole"),
                    fieldString(f, "text"),
                    fieldString(f, "referenceUrl"))) {
                messages++;
            }
        }

        return new SyncResult(members, requests, sessions, doubts, messages);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listCollection(String name, String idToken)
            throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(FIRESTORE_BASE + name + "?pageSize=100"))
                .timeout(Duration.ofSeconds(12))
                .header("Authorization", "Bearer " + idToken.trim())
                .GET()
                .build();
        HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            return Collections.emptyList();
        }
        Object parsed = MiniJson.parse(resp.body());
        if (!(parsed instanceof Map<?, ?> root)) {
            return Collections.emptyList();
        }
        Object docsObj = root.get("documents");
        if (!(docsObj instanceof List<?> docs)) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : docs) {
            if (item instanceof Map<?, ?> m) {
                result.add((Map<String, Object>) m);
            }
        }
        return result;
    }

    private static String docId(Map<String, Object> doc) {
        String full = asString(doc.get("name"));
        int slash = full.lastIndexOf('/');
        return slash >= 0 ? full.substring(slash + 1) : full;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> docFields(Map<String, Object> doc) {
        Object f = doc.get("fields");
        if (f instanceof Map<?, ?> m) {
            return (Map<String, Object>) m;
        }
        return Collections.emptyMap();
    }

    private static String fieldString(Map<String, Object> fields, String key) {
        Object raw = fields.get(key);
        if (raw instanceof Map<?, ?> m) {
            return asString(m.get("stringValue")).trim();
        }
        return "";
    }

    private static boolean fieldBool(Map<String, Object> fields, String key) {
        Object raw = fields.get(key);
        if (raw instanceof Map<?, ?> m) {
            return Boolean.TRUE.equals(m.get("booleanValue"));
        }
        return false;
    }

    private static int fieldInt(Map<String, Object> fields, String key, int def) {
        Object raw = fields.get(key);
        if (raw instanceof Map<?, ?> m) {
            Object iv = m.get("integerValue");
            if (iv != null) {
                try {
                    return Integer.parseInt(iv.toString().trim());
                } catch (NumberFormatException ignored) {}
            }
            Object dv = m.get("doubleValue");
            if (dv instanceof Number n) {
                return n.intValue();
            }
        }
        return def;
    }

    private static String fieldArrayAsCsv(Map<String, Object> fields, String key) {
        Object raw = fields.get(key);
        if (!(raw instanceof Map<?, ?> m)) return "";
        Object av = m.get("arrayValue");
        if (!(av instanceof Map<?, ?> avMap)) return "";
        Object vals = avMap.get("values");
        if (!(vals instanceof List<?> list)) return "";
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> im) {
                String s = asString(im.get("stringValue")).trim();
                if (!s.isEmpty()) out.add(s);
            }
        }
        return String.join(", ", out);
    }

    private static String asString(Object o) {
        return o == null ? "" : o.toString();
    }

    /** Zero-dependency recursive JSON parser for Firebase Auth & Firestore REST responses. */
    private static final class MiniJson {
        private final String s;
        private int i;

        private MiniJson(String s) {
            this.s = s == null ? "" : s;
        }

        static Object parse(String src) {
            MiniJson p = new MiniJson(src);
            p.skipWs();
            if (p.i >= p.s.length()) return null;
            return p.readValue();
        }

        private Object readValue() {
            skipWs();
            if (i >= s.length()) return null;
            char c = s.charAt(i);
            if (c == '{') return readObject();
            if (c == '[') return readArray();
            if (c == '"') return readString();
            if (c == 't' && s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
            if (c == 'f' && s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
            if (c == 'n' && s.startsWith("null", i)) { i += 4; return null; }
            return readNumber();
        }

        private Map<String, Object> readObject() {
            Map<String, Object> map = new LinkedHashMap<>();
            i++; // '{'
            while (i < s.length()) {
                skipWs();
                if (i >= s.length() || s.charAt(i) == '}') { i++; break; }
                if (s.charAt(i) == ',') { i++; continue; }
                if (s.charAt(i) != '"') break;
                String key = readString();
                skipWs();
                if (i < s.length() && s.charAt(i) == ':') i++;
                Object val = readValue();
                map.put(key, val);
            }
            return map;
        }

        private List<Object> readArray() {
            List<Object> list = new ArrayList<>();
            i++; // '['
            while (i < s.length()) {
                skipWs();
                if (i >= s.length() || s.charAt(i) == ']') { i++; break; }
                if (s.charAt(i) == ',') { i++; continue; }
                list.add(readValue());
            }
            return list;
        }

        private String readString() {
            i++; // '"'
            StringBuilder sb = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') break;
                if (c == '\\' && i < s.length()) {
                    char esc = s.charAt(i++);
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
                            if (i + 4 <= s.length()) {
                                try {
                                    sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                                } catch (NumberFormatException ignored) {}
                                i += 4;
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

        private Number readNumber() {
            int start = i;
            while (i < s.length()) {
                char c = s.charAt(i);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    i++;
                } else {
                    break;
                }
            }
            String num = s.substring(start, i);
            try {
                if (num.contains(".") || num.contains("e") || num.contains("E")) {
                    return Double.parseDouble(num);
                }
                return Long.parseLong(num);
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        private void skipWs() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
                i++;
            }
        }
    }
}
