package com.peerverse;

import com.peerverse.db.Database;
import com.peerverse.model.Member;
import com.peerverse.util.FirebaseSyncService;
import com.peerverse.util.JsonUtil;
import com.peerverse.util.QrService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Pure Java 17 HTTP Server & Application Entry Point for PeerVerse.
 */
public class WebApp {
    private static final Database DB = new Database();
    private static byte[] INDEX_HTML = new byte[0];

    public static void main(String[] args) throws Exception {
        DB.init();
        INDEX_HTML = loadStaticIndex();

        int port = 8080;
        String envPort = System.getenv("PORT");
        boolean fixedPort = envPort != null && !envPort.isBlank();
        if (fixedPort) {
            port = Integer.parseInt(envPort.trim());
        }

        HttpServer server = null;
        int maxAttempts = fixedPort ? 1 : 20;
        for (int i = 0; i < maxAttempts; i++) {
            int candidate = port + i;
            try {
                server = HttpServer.create(new InetSocketAddress("0.0.0.0", candidate), 0);
                port = candidate;
                break;
            } catch (java.net.BindException busy) {
                if (i == maxAttempts - 1) {
                    throw busy;
                }
                System.out.println("Port " + candidate + " is busy, trying port " + (candidate + 1) + "...");
            }
        }

        server.setExecutor(Executors.newFixedThreadPool(16));

        server.createContext("/", WebApp::handleRoot);
        server.createContext("/api/me", WebApp::handleMe);
        server.createContext("/api/register", WebApp::handleRegister);
        server.createContext("/api/login", WebApp::handleLogin);
        server.createContext("/api/auth/google", WebApp::handleGoogleAuth);
        server.createContext("/api/firebase/sync", WebApp::handleFirebaseSync);
        server.createContext("/api/logout", WebApp::handleLogout);
        server.createContext("/api/profile", WebApp::handleProfile);
        server.createContext("/api/members", WebApp::handleMembers);
        server.createContext("/api/admin/verify", WebApp::handleAdminVerify);
        server.createContext("/api/requests", WebApp::handleRequests);
        server.createContext("/api/requests/accept", WebApp::handleAcceptRequest);
        server.createContext("/api/requests/delete", WebApp::handleDeleteRequest);
        server.createContext("/api/sessions", WebApp::handleSessions);
        server.createContext("/api/sessions/book", WebApp::handleBookSession);
        server.createContext("/api/sessions/delete", WebApp::handleDeleteSession);
        server.createContext("/api/doubts", WebApp::handleDoubts);
        server.createContext("/api/replies", WebApp::handleReplies);
        server.createContext("/api/replies/accept", WebApp::handleAcceptReply);
        server.createContext("/api/chat", WebApp::handleChat);
        server.createContext("/api/connections", WebApp::handleConnections);
        server.createContext("/api/connections/respond", WebApp::handleRespondConnection);
        server.createContext("/api/dm", WebApp::handleDirectMessages);
        server.createContext("/api/webrtc", WebApp::handleWebRtc);
        server.createContext("/api/qr", WebApp::handleQr);

        server.start();
        System.out.println("PeerVerse Java server running at http://localhost:" + port);
    }

    private static byte[] loadStaticIndex() throws IOException {
        try (InputStream is = WebApp.class.getResourceAsStream("/static/index.html")) {
            if (is == null) {
                return "<h1>PeerVerse index.html missing</h1>".getBytes(StandardCharsets.UTF_8);
            }
            return is.readAllBytes();
        }
    }

    private static void handleRoot(HttpExchange ex) throws IOException {
        sendBytes(ex, 200, "text/html; charset=utf-8", INDEX_HTML);
    }

    private static void handleMe(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendJson(ex, 200, "{\"user\":null}");
            } else {
                sendJson(ex, 200, "{\"user\":" + DB.memberToJson(user, true) + "}");
            }
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleRegister(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendError(ex, 405, "Method not allowed");
            return;
        }
        try {
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            String name = body.getOrDefault("name", "").trim();
            String email = body.getOrDefault("email", "").trim().toLowerCase();
            String password = body.getOrDefault("password", "");
            if (name.length() < 2) {
                sendError(ex, 400, "Please enter your full name (at least 2 letters).");
                return;
            }
            if (!email.contains("@") || !email.contains(".")) {
                sendError(ex, 400, "Please enter a valid email address.");
                return;
            }
            if (password.length() < 4) {
                sendError(ex, 400, "Password must be at least 4 characters.");
                return;
            }
            Member m = DB.registerMember(
                    name,
                    email,
                    password,
                    body.getOrDefault("role", "junior"),
                    body.getOrDefault("branch", "Computer Science"),
                    body.getOrDefault("yearLabel", "2nd Year"),
                    body.getOrDefault("bio", ""),
                    body.getOrDefault("skillsTeach", ""),
                    body.getOrDefault("skillsLearn", ""),
                    body.getOrDefault("linkedinUrl", ""),
                    body.getOrDefault("githubUrl", ""),
                    body.getOrDefault("portfolioUrl", "")
            );
            setSessionCookie(ex, DB.createSessionToken(m.getId()));
            sendJson(ex, 200, "{\"user\":" + DB.memberToJson(m, true) + "}");
        } catch (SQLException e) {
            sendError(ex, 400, e.getMessage());
        }
    }

    private static void handleLogin(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendError(ex, 405, "Method not allowed");
            return;
        }
        try {
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            String email = body.getOrDefault("email", "").trim().toLowerCase();
            String password = body.getOrDefault("password", "");
            if (email.isEmpty() || password.isEmpty()) {
                sendError(ex, 400, "Please enter both email and password.");
                return;
            }
            Member m = DB.authenticate(email, password);
            if (m == null) {
                if (!DB.userExists(email)) {
                    sendError(ex, 401, "No account found for this email. Click 'Register Student' or 'Continue with Google'.");
                } else {
                    sendError(ex, 401, "Incorrect password for this account.");
                }
                return;
            }
            setSessionCookie(ex, DB.createSessionToken(m.getId()));
            sendJson(ex, 200, "{\"user\":" + DB.memberToJson(m, true) + "}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleGoogleAuth(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendError(ex, 405, "Method not allowed");
            return;
        }
        try {
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            String idToken = body.getOrDefault("idToken", "").trim();
            FirebaseSyncService.VerifiedFirebaseUser fbUser = FirebaseSyncService.verifyIdToken(idToken);
            if (fbUser == null) {
                sendError(ex, 401, "Google sign-in token could not be verified.");
                return;
            }
            Member m = DB.upsertGoogleMember(fbUser.displayName(), fbUser.email());
            setSessionCookie(ex, DB.createSessionToken(m.getId()));

            String syncJson = "{\"members\":0,\"requests\":0,\"sessions\":0,\"doubts\":0,\"messages\":0}";
            try {
                FirebaseSyncService.SyncResult sr =
                        FirebaseSyncService.syncFromFirestore(DB, idToken, m.isAdmin());
                syncJson = sr.toJson();
            } catch (Exception ignored) {
                // Login still succeeds even if Firestore sync encounters a network issue
            }
            sendJson(ex, 200, "{\"user\":" + DB.memberToJson(m, true) + ",\"synced\":" + syncJson + "}");
        } catch (SQLException | InterruptedException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleFirebaseSync(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendError(ex, 405, "Method not allowed");
            return;
        }
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            String idToken = body.getOrDefault("idToken", "").trim();
            FirebaseSyncService.VerifiedFirebaseUser fbUser = FirebaseSyncService.verifyIdToken(idToken);
            if (fbUser == null) {
                sendError(ex, 401, "Please sign in with Google again to sync old records.");
                return;
            }
            FirebaseSyncService.SyncResult sr =
                    FirebaseSyncService.syncFromFirestore(DB, idToken, user.isAdmin());
            sendJson(ex, 200, "{\"synced\":" + sr.toJson() + "}");
        } catch (SQLException | InterruptedException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleLogout(HttpExchange ex) throws IOException {
        String token = extractCookie(ex, "pv_session");
        if (token != null) {
            try {
                DB.deleteSessionToken(token);
            } catch (SQLException ignored) {}
        }
        ex.getResponseHeaders().add("Set-Cookie", "pv_session=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax");
        sendJson(ex, 200, "{\"ok\":true}");
    }

    private static void handleProfile(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            if (user.isAdmin()) {
                sendError(ex, 403, "Admin profile is fixed.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            DB.updateProfile(
                    user.getId(),
                    body.getOrDefault("name", user.getName()),
                    body.getOrDefault("role", user.getRole()),
                    body.getOrDefault("branch", ""),
                    body.getOrDefault("yearLabel", ""),
                    body.getOrDefault("bio", ""),
                    body.getOrDefault("skillsTeach", ""),
                    body.getOrDefault("skillsLearn", ""),
                    body.getOrDefault("linkedinUrl", ""),
                    body.getOrDefault("githubUrl", ""),
                    body.getOrDefault("portfolioUrl", "")
            );
            Member updated = DB.getMemberById(user.getId());
            sendJson(ex, 200, "{\"user\":" + DB.memberToJson(updated, true) + "}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleMembers(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            sendJson(ex, 200, DB.listMembersJson(user.isAdmin()));
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleAdminVerify(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null || !user.isAdmin()) {
                sendError(ex, 403, "Administrator access required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int memberId = parseInt(body.get("memberId"), -1);
            if (memberId > 0) DB.toggleVerifyMentor(memberId);
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleRequests(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                sendJson(ex, 200, DB.listSkillRequestsJson());
                return;
            }
            if (!user.canCreateRequestsAndMeetings()) {
                sendError(ex, 403, "Only members create skill requests. Admin oversees all submissions.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            DB.createSkillRequest(
                    user.getId(),
                    body.getOrDefault("requestType", "LEARN"),
                    body.getOrDefault("skill", ""),
                    body.getOrDefault("title", ""),
                    body.getOrDefault("description", ""),
                    body.getOrDefault("resourceUrl", "")
            );
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleAcceptRequest(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null || !user.canCreateRequestsAndMeetings()) {
                sendError(ex, 403, "Member account required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int reqId = parseInt(body.get("id"), -1);
            if (reqId > 0) DB.acceptSkillRequest(reqId, user.getId());
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleDeleteRequest(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int reqId = parseInt(body.get("id"), -1);
            if (reqId > 0) DB.deleteSkillRequest(reqId, user.getId(), user.isAdmin());
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleSessions(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                sendJson(ex, 200, DB.listSessionsJson(user.getId()));
                return;
            }
            if (!user.canCreateRequestsAndMeetings()) {
                sendError(ex, 403, "Only members add video meetings. Admin oversees all meetings.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            DB.createSession(
                    user.getId(),
                    body.getOrDefault("title", ""),
                    body.getOrDefault("topic", ""),
                    body.getOrDefault("scheduledDate", ""),
                    body.getOrDefault("startTime", ""),
                    parseInt(body.get("maxSeats"), 20),
                    body.getOrDefault("meetingUrl", ""),
                    body.getOrDefault("description", "")
            );
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleBookSession(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int sessionId = parseInt(body.get("id"), -1);
            int slot = DB.bookSeat(sessionId, user.getId());
            if (slot < 0) {
                sendError(ex, 400, "Session is full or unavailable.");
                return;
            }
            sendJson(ex, 200, "{\"slotNumber\":" + slot + "}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleDeleteSession(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int sessionId = parseInt(body.get("id"), -1);
            if (sessionId > 0) DB.deleteSession(sessionId, user.getId(), user.isAdmin());
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleDoubts(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                sendJson(ex, 200, DB.listDoubtsJson());
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            DB.createDoubt(
                    user.getId(),
                    body.getOrDefault("subject", ""),
                    body.getOrDefault("title", ""),
                    body.getOrDefault("body", ""),
                    body.getOrDefault("referenceUrl", "")
            );
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleReplies(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                int doubtId = parseInt(parseQuery(ex).get("doubtId"), -1);
                sendJson(ex, 200, doubtId > 0 ? DB.listRepliesJson(doubtId) : "[]");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int doubtId = parseInt(body.get("doubtId"), -1);
            DB.addReply(
                    doubtId,
                    user.getId(),
                    body.getOrDefault("body", ""),
                    body.getOrDefault("referenceUrl", ""),
                    body.getOrDefault("referenceLabel", "External Reference")
            );
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleAcceptReply(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            DB.acceptReply(
                    parseInt(body.get("doubtId"), -1),
                    parseInt(body.get("replyId"), -1),
                    user.getId(),
                    user.isAdmin()
            );
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleChat(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                sendJson(ex, 200, DB.listCommunityMessagesJson());
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            String text = body.getOrDefault("text", "").trim();
            if (!text.isEmpty()) {
                DB.addCommunityMessage(user.getId(), text, body.getOrDefault("referenceUrl", ""));
            }
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleConnections(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                sendJson(ex, 200, DB.listConnectionsJson(user.getId()));
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            DB.createConnection(
                    user.getId(),
                    parseInt(body.get("recipientId"), -1),
                    body.getOrDefault("topic", "Peer Mentorship")
            );
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleRespondConnection(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            DB.respondConnection(
                    parseInt(body.get("id"), -1),
                    user.getId(),
                    body.getOrDefault("status", "accepted")
            );
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleDirectMessages(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                int connId = parseInt(parseQuery(ex).get("connId"), -1);
                sendJson(ex, 200, connId > 0 ? DB.listDirectMessagesJson(connId, user.getId()) : "[]");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            DB.addDirectMessage(
                    parseInt(body.get("connId"), -1),
                    user.getId(),
                    body.getOrDefault("text", "")
            );
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleWebRtc(HttpExchange ex) throws IOException {
        try {
            Member user = currentUser(ex);
            if (user == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                int sessionId = parseInt(parseQuery(ex).get("sessionId"), -1);
                sendJson(ex, 200, sessionId > 0 ? DB.getSignalJson(sessionId) : "{}");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int sessionId = parseInt(body.get("sessionId"), -1);
            String action = body.getOrDefault("action", "");
            switch (action) {
                case "offer" -> DB.saveOffer(sessionId, user.getId(), user.getName(), body.getOrDefault("sdp", ""));
                case "answer" -> DB.saveAnswer(sessionId, user.getId(), user.getName(), body.getOrDefault("sdp", ""));
                case "candidate" -> DB.appendCandidate(
                        sessionId,
                        "caller".equals(body.get("side")),
                        body.getOrDefault("candidate", "")
                );
                case "leave" -> DB.clearSignal(sessionId);
                default -> {}
            }
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleQr(HttpExchange ex) throws IOException {
        try {
            Map<String, String> q = parseQuery(ex);
            String text = q.getOrDefault("text", "http://localhost:8080");
            int size = parseInt(q.get("size"), 300);
            byte[] png = QrService.generatePng(text, size);
            sendBytes(ex, 200, "image/png", png);
        } catch (Exception e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void setSessionCookie(HttpExchange ex, String token) {
        String proto = ex.getRequestHeaders().getFirst("X-Forwarded-Proto");
        boolean isHttps = proto != null && proto.toLowerCase().contains("https");
        String cookie = "pv_session=" + token + "; Path=/; Max-Age=2592000; HttpOnly; SameSite=Lax"
                + (isHttps ? "; Secure" : "");
        ex.getResponseHeaders().add("Set-Cookie", cookie);
    }

    private static Member currentUser(HttpExchange ex) throws SQLException {
        String token = extractCookie(ex, "pv_session");
        if (token == null) return null;
        Integer uid = DB.getUserIdByToken(token);
        if (uid == null) return null;
        return DB.getMemberById(uid);
    }

    private static String extractCookie(HttpExchange ex, String name) {
        String header = ex.getRequestHeaders().getFirst("Cookie");
        if (header == null) return null;
        for (String part : header.split(";")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length == 2 && name.equals(kv[0].trim())) {
                return kv[1].trim();
            }
        }
        return null;
    }

    private static Map<String, String> parseQuery(HttpExchange ex) {
        Map<String, String> map = new HashMap<>();
        String q = ex.getRequestURI().getRawQuery();
        if (q == null || q.isEmpty()) return map;
        for (String pair : q.split("&")) {
            String[] kv = pair.split("=", 2);
            String k = URLDecoder.decode(kv[0], StandardCharsets.UTF_8);
            String v = kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "";
            map.put(k, v);
        }
        return map;
    }

    private static String readBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static int parseInt(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        sendBytes(ex, status, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendError(HttpExchange ex, int status, String msg) throws IOException {
        sendJson(ex, status, "{\"error\":" + JsonUtil.str(msg) + "}");
    }

    private static void sendBytes(HttpExchange ex, int status, String contentType, byte[] data) throws IOException {
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(status, data.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(data);
        }
    }
}
