package com.peerverse.util;

import com.peerverse.db.Database;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Firebase Auth and Firestore REST integration using JDK 17 HttpClient.
public final class FirebaseSyncService {
    public static final String FIREBASE_API_KEY = "AIzaSyCJIn2eMkC-YPHiB0LRtKO7AY52wQhayuw";
    public static final String PROJECT_ID = "composite-analog-t6t0w";
    public static final String DATABASE_ID = "ai-studio-73cfd56d-aa1f-46ba-a9db-fbcfcea48ea1";

    private static final String AUTH_LOOKUP_URL =
            "https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=" + FIREBASE_API_KEY;
    private static final String AUTH_SIGNUP_URL =
            "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=" + FIREBASE_API_KEY;
    private static final String AUTH_SIGNIN_URL =
            "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + FIREBASE_API_KEY;
    private static final String AUTH_REFRESH_URL =
            "https://securetoken.googleapis.com/v1/token?key=" + FIREBASE_API_KEY;
    private static final String AUTH_OOB_URL =
            "https://identitytoolkit.googleapis.com/v1/accounts:sendOobCode?key=" + FIREBASE_API_KEY;

    private static final String DOC_PATH_PREFIX =
            "projects/" + PROJECT_ID + "/databases/" + DATABASE_ID + "/documents/";
    private static final String FIRESTORE_BASE =
            "https://firestore.googleapis.com/v1/" + DOC_PATH_PREFIX;
    private static final String FIRESTORE_COMMIT_URL = FIRESTORE_BASE.substring(0, FIRESTORE_BASE.length() - 1) + ":commit";
    private static final String FIRESTORE_QUERY_URL = FIRESTORE_BASE.substring(0, FIRESTORE_BASE.length() - 1) + ":runQuery";

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private FirebaseSyncService() {}

    public record VerifiedFirebaseUser(String uid, String email, String displayName, boolean emailVerified) {}

    public record AuthResult(
            boolean ok,
            String idToken,
            String refreshToken,
            String uid,
            String email,
            String displayName,
            boolean emailVerified,
            String errorMessage
    ) {}

    public record SyncResult(int members, int requests, int sessions, int doubts, int replies, int messages) {
        public String toJson() {
            return "{\"members\":" + members
                    + ",\"requests\":" + requests
                    + ",\"sessions\":" + sessions
                    + ",\"doubts\":" + doubts
                    + ",\"replies\":" + replies
                    + ",\"messages\":" + messages + "}";
        }
    }

    public static AuthResult signUpWithEmail(String email, String password, String displayName) {
        try {
            String cleanEmail = email.trim().toLowerCase();
            String cleanName = displayName.trim();
            String payload = "{\"email\":" + JsonUtil.str(cleanEmail)
                    + ",\"password\":" + JsonUtil.str(password)
                    + ",\"displayName\":" + JsonUtil.str(cleanName)
                    + ",\"returnSecureToken\":true}";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(AUTH_SIGNUP_URL))
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            Object parsed = MiniJson.parse(resp.body());
            if (resp.statusCode() == 200 && parsed instanceof Map<?, ?> m) {
                String idToken = asString(m.get("idToken"));
                String refreshToken = asString(m.get("refreshToken"));
                String uid = asString(m.get("localId"));
                sendVerificationEmail(idToken);
                return new AuthResult(true, idToken, refreshToken, uid, asString(m.get("email")).toLowerCase(), cleanName, false, "");
            }
            String errCode = extractFirebaseError(parsed);
            if ("EMAIL_EXISTS".equals(errCode)) {
                return new AuthResult(false, "", "", "", cleanEmail, cleanName, false,
                        "This email is already registered. Click Sign In or Continue with Google.");
            }
            if (errCode.startsWith("WEAK_PASSWORD")) {
                return new AuthResult(false, "", "", "", cleanEmail, cleanName, false,
                        "Password must be at least 6 characters.");
            }
            return new AuthResult(false, "", "", "", cleanEmail, cleanName, false, errCode);
        } catch (Exception e) {
            return new AuthResult(false, "", "", "", email, displayName, false, "");
        }
    }

    public static AuthResult signInWithEmail(String email, String password) {
        try {
            String cleanEmail = email.trim().toLowerCase();
            String payload = "{\"email\":" + JsonUtil.str(cleanEmail)
                    + ",\"password\":" + JsonUtil.str(password)
                    + ",\"returnSecureToken\":true}";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(AUTH_SIGNIN_URL))
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            Object parsed = MiniJson.parse(resp.body());
            if (resp.statusCode() == 200 && parsed instanceof Map<?, ?> m) {
                String idToken = asString(m.get("idToken"));
                String refreshToken = asString(m.get("refreshToken"));
                String uid = asString(m.get("localId"));
                String outEmail = asString(m.get("email")).toLowerCase();
                String name = asString(m.get("displayName")).trim();
                if (name.isEmpty()) {
                    int at = outEmail.indexOf('@');
                    name = at > 0 ? outEmail.substring(0, at) : "PeerVerse Student";
                }
                VerifiedFirebaseUser info = verifyIdToken(idToken);
                boolean verified = info != null && info.emailVerified();
                return new AuthResult(true, idToken, refreshToken, uid, outEmail, name, verified, "");
            }
            return new AuthResult(false, "", "", "", cleanEmail, "", false, extractFirebaseError(parsed));
        } catch (Exception e) {
            return new AuthResult(false, "", "", "", email, "", false, "");
        }
    }

    public static String[] refreshIdToken(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) return null;
        try {
            String form = "grant_type=refresh_token&refresh_token="
                    + URLEncoder.encode(refreshToken.trim(), StandardCharsets.UTF_8);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(AUTH_REFRESH_URL))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form))
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            Object parsed = MiniJson.parse(resp.body());
            if (resp.statusCode() == 200 && parsed instanceof Map<?, ?> m) {
                String idToken = asString(m.get("id_token"));
                String newRefresh = asString(m.get("refresh_token"));
                if (!idToken.isEmpty()) {
                    return new String[]{idToken, newRefresh.isEmpty() ? refreshToken : newRefresh};
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static void sendVerificationEmail(String idToken) {
        if (idToken == null || idToken.isBlank()) return;
        try {
            String payload = "{\"requestType\":\"VERIFY_EMAIL\",\"idToken\":" + JsonUtil.str(idToken) + "}";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(AUTH_OOB_URL))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
            HTTP.send(req, HttpResponse.BodyHandlers.ofString());
        } catch (Exception ignored) {}
    }

    private static String extractFirebaseError(Object parsed) {
        if (parsed instanceof Map<?, ?> root && root.get("error") instanceof Map<?, ?> err) {
            return asString(err.get("message"));
        }
        return "";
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

    // --- READ: Sync Firestore into local JDBC database ---
    public static SyncResult syncFromFirestore(Database db, String idToken, boolean isAdmin)
            throws IOException, InterruptedException, SQLException {
        int members = 0;
        int requests = 0;
        int sessions = 0;
        int doubts = 0;
        int replies = 0;
        int messages = 0;

        if (idToken == null || idToken.isBlank()) {
            return new SyncResult(0, 0, 0, 0, 0, 0);
        }

        // 1. Private user emails (Admin only by Firestore rules)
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
        List<Map<String, Object>> profileDocs = isAdmin
                ? listCollection("profiles", idToken)
                : queryCollectionBool("profiles", "isPublic", true, idToken);
        for (Map<String, Object> doc : profileDocs) {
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
        List<Map<String, Object>> reqDocs = isAdmin
                ? listCollection("skillRequests", idToken)
                : queryCollectionString("skillRequests", "status", "open", idToken);
        for (Map<String, Object> doc : reqDocs) {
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
        List<Map<String, Object>> sesDocs = isAdmin
                ? listCollection("sessions", idToken)
                : queryCollectionString("sessions", "visibility", "public", idToken);
        for (Map<String, Object> doc : sesDocs) {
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

        // 5. Doubts and their Q&A replies
        List<Map<String, Object>> doubtDocs = isAdmin
                ? listCollection("doubts", idToken)
                : queryCollectionString("doubts", "visibility", "public", idToken);
        for (Map<String, Object> doc : doubtDocs) {
            String id = docId(doc);
            Map<String, Object> f = docFields(doc);
            if (!id.isEmpty()) {
                if (db.importSyncedDoubt(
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
                int localDoubtId = db.lookupLocalId("dbt:" + id);
                if (localDoubtId > 0) {
                    for (Map<String, Object> rep : listCollection("doubts/" + id + "/replies", idToken)) {
                        String repId = docId(rep);
                        Map<String, Object> rf = docFields(rep);
                        if (!repId.isEmpty() && db.importSyncedReply(
                                "rep:" + repId,
                                localDoubtId,
                                fieldString(rf, "authorId"),
                                fieldString(rf, "authorName"),
                                fieldString(rf, "authorRole"),
                                fieldString(rf, "body"),
                                fieldString(rf, "referenceUrl"),
                                fieldString(rf, "referenceLabel"),
                                fieldBool(rf, "isAccepted"))) {
                            replies++;
                        }
                    }
                }
            }
        }

        // 6. All-Members chat lounge messages
        List<Map<String, Object>> msgDocs = isAdmin
                ? listCollection("communityMessages", idToken)
                : queryCollectionString("communityMessages", "channel", "community", idToken);
        for (Map<String, Object> doc : msgDocs) {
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

        return new SyncResult(members, requests, sessions, doubts, replies, messages);
    }

    // --- WRITE: Mirror new records to permanent Firestore ---
    public static boolean upsertUserDoc(String idToken, String uid, String email, String name, String role) {
        if (isBlank(idToken) || isBlank(uid) || isBlank(email)) return false;
        String docName = DOC_PATH_PREFIX + "users/" + uid;
        String cleanRole = validRoleWithAdmin(role);
        String fields = "{"
                + "\"uid\":" + strVal(uid)
                + ",\"email\":" + strVal(email.trim().toLowerCase())
                + ",\"displayName\":" + strVal(clamp(safeName(name, email), 2, 80))
                + ",\"academicRole\":" + strVal(cleanRole)
                + "}";
        List<String> transforms = List.of(
                requestTimeTransform("createdAt"),
                requestTimeTransform("updatedAt")
        );
        return commitSingleWrite(idToken, docName, fields, transforms, false);
    }

    public static boolean upsertProfileDoc(
            String idToken, String uid, String name, String role,
            String branch, String yearLabel, String bio,
            String skillsTeach, String skillsLearn,
            String linkedinUrl, String githubUrl, String portfolioUrl) {
        if (isBlank(idToken) || isBlank(uid) || "admin".equalsIgnoreCase(role)) return false;
        String docName = DOC_PATH_PREFIX + "profiles/" + uid;
        String fields = "{"
                + "\"uid\":" + strVal(uid)
                + ",\"displayName\":" + strVal(clamp(safeName(name, "Student"), 2, 80))
                + ",\"academicRole\":" + strVal(validMemberRole(role))
                + ",\"branch\":" + strVal(trimLen(branch, 80))
                + ",\"yearLabel\":" + strVal(trimLen(yearLabel, 40))
                + ",\"bio\":" + strVal(trimLen(bio, 500))
                + ",\"skillsTeach\":" + arrayVal(skillsTeach)
                + ",\"skillsLearn\":" + arrayVal(skillsLearn)
                + ",\"linkedinUrl\":" + strVal(httpsOnly(linkedinUrl))
                + ",\"githubUrl\":" + strVal(httpsOnly(githubUrl))
                + ",\"portfolioUrl\":" + strVal(httpsOnly(portfolioUrl))
                + ",\"isPublic\":{\"booleanValue\":true}"
                + "}";
        return commitSingleWrite(idToken, docName, fields, List.of(requestTimeTransform("updatedAt")), false);
    }

    public static String createSkillRequestDoc(
            String idToken, String uid, String authorName, String authorRole,
            String reqType, String skill, String title, String desc, String resourceUrl) {
        if (isBlank(idToken) || isBlank(uid) || "admin".equalsIgnoreCase(authorRole)) return null;
        String docId = newId();
        String docName = DOC_PATH_PREFIX + "skillRequests/" + docId;
        String cleanType = "TEACH".equalsIgnoreCase(reqType) ? "TEACH" : "LEARN";
        String fields = "{"
                + "\"authorId\":" + strVal(uid)
                + ",\"authorName\":" + strVal(clamp(safeName(authorName, "Student"), 2, 80))
                + ",\"authorRole\":" + strVal(validMemberRole(authorRole))
                + ",\"requestType\":" + strVal(cleanType)
                + ",\"skill\":" + strVal(clamp(skill, 1, 60))
                + ",\"title\":" + strVal(clamp(title, 3, 140))
                + ",\"description\":" + strVal(clamp(desc, 5, 800))
                + ",\"resourceUrl\":" + strVal(httpsOnly(resourceUrl))
                + ",\"status\":" + strVal("open")
                + "}";
        boolean ok = commitSingleWrite(idToken, docName, fields,
                List.of(requestTimeTransform("createdAt"), requestTimeTransform("updatedAt")), false);
        return ok ? docId : null;
    }

    public static String createSessionDoc(
            String idToken, String uid, String hostName, String hostRole,
            String title, String topic, String date, String time,
            int maxSeats, String meetingUrl, String desc) {
        if (isBlank(idToken) || isBlank(uid) || "admin".equalsIgnoreCase(hostRole)) return null;
        String docId = newId();
        String docName = DOC_PATH_PREFIX + "sessions/" + docId;
        String cleanUrl = httpsOnly(meetingUrl);
        String fields = "{"
                + "\"hostId\":" + strVal(uid)
                + ",\"hostName\":" + strVal(clamp(safeName(hostName, "Student"), 2, 80))
                + ",\"hostRole\":" + strVal(validMemberRole(hostRole))
                + ",\"title\":" + strVal(clamp(title, 3, 140))
                + ",\"topic\":" + strVal(clamp(topic, 2, 80))
                + ",\"scheduledDate\":" + strVal(clamp(date, 4, 20))
                + ",\"startTime\":" + strVal(clamp(time, 2, 20))
                + ",\"maxSeats\":{\"integerValue\":\"" + Math.max(1, Math.min(100, maxSeats)) + "\"}"
                + ",\"bookedCount\":{\"integerValue\":\"0\"}"
                + ",\"meetingUrl\":" + strVal(cleanUrl)
                + ",\"roomMode\":" + strVal(cleanUrl.isEmpty() ? "builtin" : "hybrid")
                + ",\"description\":" + strVal(trimLen(desc, 800))
                + ",\"visibility\":" + strVal("public")
                + ",\"status\":" + strVal("scheduled")
                + "}";
        boolean ok = commitSingleWrite(idToken, docName, fields,
                List.of(requestTimeTransform("createdAt"), requestTimeTransform("updatedAt")), false);
        return ok ? docId : null;
    }

    public static String createDoubtDoc(
            String idToken, String uid, String authorName, String authorRole,
            String subject, String title, String body, String refUrl) {
        if (isBlank(idToken) || isBlank(uid)) return null;
        String docId = newId();
        String docName = DOC_PATH_PREFIX + "doubts/" + docId;
        String fields = "{"
                + "\"authorId\":" + strVal(uid)
                + ",\"authorName\":" + strVal(clamp(safeName(authorName, "Student"), 2, 80))
                + ",\"authorRole\":" + strVal(validRoleWithAdmin(authorRole))
                + ",\"subject\":" + strVal(clamp(subject, 2, 60))
                + ",\"title\":" + strVal(clamp(title, 4, 160))
                + ",\"body\":" + strVal(clamp(body, 5, 2000))
                + ",\"referenceUrl\":" + strVal(httpsOnly(refUrl))
                + ",\"visibility\":" + strVal("public")
                + ",\"status\":" + strVal("open")
                + ",\"replyCount\":{\"integerValue\":\"0\"}"
                + "}";
        boolean ok = commitSingleWrite(idToken, docName, fields,
                List.of(requestTimeTransform("createdAt"), requestTimeTransform("updatedAt")), false);
        return ok ? docId : null;
    }

    public static String createReplyDocAtomic(
            String idToken, String doubtDocId, String uid, String authorName, String authorRole,
            String body, String refUrl, String refLabel) {
        if (isBlank(idToken) || isBlank(doubtDocId) || isBlank(uid)) return null;
        String replyId = newId();
        String doubtName = DOC_PATH_PREFIX + "doubts/" + doubtDocId;
        String replyName = doubtName + "/replies/" + replyId;
        String replyFields = "{"
                + "\"doubtId\":" + strVal(doubtDocId)
                + ",\"authorId\":" + strVal(uid)
                + ",\"authorName\":" + strVal(clamp(safeName(authorName, "Student"), 2, 80))
                + ",\"authorRole\":" + strVal(validRoleWithAdmin(authorRole))
                + ",\"body\":" + strVal(clamp(body, 2, 2000))
                + ",\"referenceUrl\":" + strVal(httpsOnly(refUrl))
                + ",\"referenceLabel\":" + strVal(trimLen(refLabel, 80))
                + ",\"isAccepted\":{\"booleanValue\":false}"
                + "}";
        String payload = "{\"writes\":["
                + "{\"update\":{\"name\":" + JsonUtil.str(replyName) + ",\"fields\":" + replyFields + "},"
                + "\"updateTransforms\":[" + requestTimeTransform("createdAt") + "]},"
                + "{\"transform\":{\"document\":" + JsonUtil.str(doubtName) + ","
                + "\"fieldTransforms\":["
                + "{\"fieldPath\":\"replyCount\",\"increment\":{\"integerValue\":\"1\"}},"
                + requestTimeTransform("updatedAt")
                + "]}}]}";
        return sendCommit(idToken, payload) ? replyId : null;
    }

    public static boolean acceptReplyDocs(String idToken, String doubtDocId, String replyDocId) {
        if (isBlank(idToken) || isBlank(doubtDocId) || isBlank(replyDocId)) return false;
        String doubtName = DOC_PATH_PREFIX + "doubts/" + doubtDocId;
        String replyName = doubtName + "/replies/" + replyDocId;
        String payload = "{\"writes\":["
                + "{\"update\":{\"name\":" + JsonUtil.str(replyName) + ",\"fields\":{\"isAccepted\":{\"booleanValue\":true}}},"
                + "\"updateMask\":{\"fieldPaths\":[\"isAccepted\"]}},"
                + "{\"update\":{\"name\":" + JsonUtil.str(doubtName) + ",\"fields\":{\"status\":" + strVal("resolved") + "}},"
                + "\"updateMask\":{\"fieldPaths\":[\"status\"]},"
                + "\"updateTransforms\":[" + requestTimeTransform("updatedAt") + "]}"
                + "]}";
        return sendCommit(idToken, payload);
    }

    public static boolean bookSeatDocAtomic(String idToken, String sessionDocId, String uid, String studentName, int slotNumber) {
        if (isBlank(idToken) || isBlank(sessionDocId) || isBlank(uid)) return false;
        String sessionName = DOC_PATH_PREFIX + "sessions/" + sessionDocId;
        String bookingName = sessionName + "/bookings/" + uid;
        String fields = "{"
                + "\"sessionId\":" + strVal(sessionDocId)
                + ",\"studentId\":" + strVal(uid)
                + ",\"studentName\":" + strVal(clamp(safeName(studentName, "Student"), 2, 80))
                + ",\"slotNumber\":{\"integerValue\":\"" + Math.max(1, Math.min(100, slotNumber)) + "\"}"
                + "}";
        String payload = "{\"writes\":["
                + "{\"update\":{\"name\":" + JsonUtil.str(bookingName) + ",\"fields\":" + fields + "},"
                + "\"updateTransforms\":[" + requestTimeTransform("createdAt") + "]},"
                + "{\"transform\":{\"document\":" + JsonUtil.str(sessionName) + ","
                + "\"fieldTransforms\":["
                + "{\"fieldPath\":\"bookedCount\",\"increment\":{\"integerValue\":\"1\"}},"
                + requestTimeTransform("updatedAt")
                + "]}}]}";
        return sendCommit(idToken, payload);
    }

    public static String createCommunityMessageDoc(
            String idToken, String uid, String senderName, String senderRole, String text, String refUrl) {
        if (isBlank(idToken) || isBlank(uid) || isBlank(text)) return null;
        String docId = newId();
        String docName = DOC_PATH_PREFIX + "communityMessages/" + docId;
        String fields = "{"
                + "\"channel\":" + strVal("community")
                + ",\"senderId\":" + strVal(uid)
                + ",\"senderName\":" + strVal(clamp(safeName(senderName, "Student"), 2, 80))
                + ",\"senderRole\":" + strVal(validRoleWithAdmin(senderRole))
                + ",\"text\":" + strVal(clamp(text, 1, 1200))
                + ",\"referenceUrl\":" + strVal(httpsOnly(refUrl))
                + "}";
        boolean ok = commitSingleWrite(idToken, docName, fields, List.of(requestTimeTransform("createdAt")), false);
        return ok ? docId : null;
    }

    public static boolean matchSkillRequestDoc(String idToken, String reqDocId, String uid, String matcherName) {
        if (isBlank(idToken) || isBlank(reqDocId) || isBlank(uid)) return false;
        String docName = DOC_PATH_PREFIX + "skillRequests/" + reqDocId;
        String fields = "{"
                + "\"status\":" + strVal("matched")
                + ",\"matchedWithId\":" + strVal(uid)
                + ",\"matchedWithName\":" + strVal(clamp(safeName(matcherName, "Student"), 2, 80))
                + "}";
        String payload = "{\"writes\":[{\"update\":{\"name\":" + JsonUtil.str(docName)
                + ",\"fields\":" + fields + "},"
                + "\"updateMask\":{\"fieldPaths\":[\"status\",\"matchedWithId\",\"matchedWithName\"]},"
                + "\"updateTransforms\":[" + requestTimeTransform("updatedAt") + "]}]}";
        return sendCommit(idToken, payload);
    }

    public static boolean deleteDoc(String idToken, String collection, String docId) {
        if (isBlank(idToken) || isBlank(collection) || isBlank(docId)) return false;
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(FIRESTORE_BASE + collection + "/" + docId))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer " + idToken.trim())
                    .DELETE()
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean commitSingleWrite(
            String idToken, String docName, String fieldsJson, List<String> transforms, boolean maskAll) {
        StringBuilder sb = new StringBuilder("{\"writes\":[{\"update\":{\"name\":");
        sb.append(JsonUtil.str(docName)).append(",\"fields\":").append(fieldsJson).append("}");
        if (!transforms.isEmpty()) {
            sb.append(",\"updateTransforms\":[").append(String.join(",", transforms)).append("]");
        }
        sb.append("}]}");
        return sendCommit(idToken, sb.toString());
    }

    private static boolean sendCommit(String idToken, String payload) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(FIRESTORE_COMMIT_URL))
                    .timeout(Duration.ofSeconds(12))
                    .header("Authorization", "Bearer " + idToken.trim())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() == 200;
        } catch (Exception e) {
            return false;
        }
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

    private static List<Map<String, Object>> queryCollectionString(
            String collection, String field, String value, String idToken)
            throws IOException, InterruptedException {
        String body = "{\"structuredQuery\":{"
                + "\"from\":[{\"collectionId\":" + JsonUtil.str(collection) + "}],"
                + "\"where\":{\"fieldFilter\":{\"field\":{\"fieldPath\":" + JsonUtil.str(field) + "},"
                + "\"op\":\"EQUAL\",\"value\":{\"stringValue\":" + JsonUtil.str(value) + "}}},"
                + "\"limit\":100}}";
        return runQuery(body, idToken);
    }

    private static List<Map<String, Object>> queryCollectionBool(
            String collection, String field, boolean value, String idToken)
            throws IOException, InterruptedException {
        String body = "{\"structuredQuery\":{"
                + "\"from\":[{\"collectionId\":" + JsonUtil.str(collection) + "}],"
                + "\"where\":{\"fieldFilter\":{\"field\":{\"fieldPath\":" + JsonUtil.str(field) + "},"
                + "\"op\":\"EQUAL\",\"value\":{\"booleanValue\":" + value + "}}},"
                + "\"limit\":100}}";
        return runQuery(body, idToken);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> runQuery(String body, String idToken)
            throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(FIRESTORE_QUERY_URL))
                .timeout(Duration.ofSeconds(12))
                .header("Authorization", "Bearer " + idToken.trim())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            return Collections.emptyList();
        }
        Object parsed = MiniJson.parse(resp.body());
        if (!(parsed instanceof List<?> rows)) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object row : rows) {
            if (row instanceof Map<?, ?> rm && rm.get("document") instanceof Map<?, ?> doc) {
                result.add((Map<String, Object>) doc);
            }
        }
        return result;
    }

    private static String requestTimeTransform(String fieldPath) {
        return "{\"fieldPath\":" + JsonUtil.str(fieldPath) + ",\"setToServerValue\":\"REQUEST_TIME\"}";
    }

    private static String strVal(String s) {
        return "{\"stringValue\":" + JsonUtil.str(s == null ? "" : s) + "}";
    }

    private static String arrayVal(String csv) {
        List<String> items = new ArrayList<>();
        if (csv != null && !csv.isBlank()) {
            for (String part : csv.split(",")) {
                String t = part.trim();
                if (!t.isEmpty() && items.size() < 12) {
                    items.add(strVal(trimLen(t, 60)));
                }
            }
        }
        return "{\"arrayValue\":{\"values\":[" + String.join(",", items) + "]}}";
    }

    private static String validMemberRole(String role) {
        if ("senior".equalsIgnoreCase(role)) return "senior";
        if ("lecturer".equalsIgnoreCase(role)) return "lecturer";
        return "junior";
    }

    private static String validRoleWithAdmin(String role) {
        if ("admin".equalsIgnoreCase(role)) return "admin";
        return validMemberRole(role);
    }

    private static String httpsOnly(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String t = raw.trim();
        if (t.startsWith("https://")) return trimLen(t, 400);
        if (t.startsWith("http://")) return trimLen("https://" + t.substring(7), 400);
        return trimLen("https://" + t, 400);
    }

    private static String safeName(String name, String fallback) {
        String s = name == null ? "" : name.trim();
        if (s.length() >= 2) return s;
        if (fallback != null && fallback.contains("@")) {
            s = fallback.substring(0, fallback.indexOf('@')).trim();
        }
        return s.length() >= 2 ? s : "PeerVerse Student";
    }

    private static String clamp(String raw, int minLen, int maxLen) {
        String s = raw == null ? "" : raw.trim();
        if (s.length() > maxLen) s = s.substring(0, maxLen);
        while (s.length() < minLen) s = s + ".";
        return s;
    }

    private static String trimLen(String raw, int maxLen) {
        String s = raw == null ? "" : raw.trim();
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String newId() {
        return UUID.randomUUID().toString();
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

    // Minimal recursive JSON parser for Firebase Auth and Firestore REST responses.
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
            i++;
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
            i++;
            while (i < s.length()) {
                skipWs();
                if (i >= s.length() || s.charAt(i) == ']') { i++; break; }
                if (s.charAt(i) == ',') { i++; continue; }
                list.add(readValue());
            }
            return list;
        }

        private String readString() {
            i++;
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
