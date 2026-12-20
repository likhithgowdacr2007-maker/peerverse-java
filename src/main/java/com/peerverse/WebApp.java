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
        server.createContext("/api/stats", WebApp::handleStats);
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

    private static void handleStats(HttpExchange ex) throws IOException {
        try {
            sendJson(ex, 200, DB.getStatsJson());
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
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
            if (password.length() < 6) {
                sendError(ex, 400, "Password must be at least 6 characters.");
                return;
            }
            // Register in Firebase Auth so student accounts survive restarts
            FirebaseSyncService.AuthResult fbReg = FirebaseSyncService.signUpWithEmail(email, password, name);
            if (!fbReg.ok() && fbReg.errorMessage().contains("already registered")) {
                sendError(ex, 409, fbReg.errorMessage());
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
            String token = DB.createSessionToken(m.getId(), fbReg.uid(), fbReg.idToken(), fbReg.refreshToken());
            setSessionCookie(ex, token);
            if (fbReg.ok() && !fbReg.uid().isEmpty()) {
                DB.recordSyncKey("usr:" + fbReg.uid(), m.getId());
                try {
                    FirebaseSyncService.syncFromFirestore(DB, fbReg.idToken(), m.isAdmin());
                } catch (Exception ignored) {}
            }
            String emailWarn = (fbReg.ok() && !fbReg.emailVerified())
                    ? "Verification email sent. Verify your email or use Continue with Google so posts stay backed up in the cloud."
                    : "";
            sendJson(ex, 200, "{\"user\":" + DB.memberToJson(m, true) + ",\"notice\":" + JsonUtil.str(emailWarn) + "}");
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
            FirebaseSyncService.AuthResult fbLogin = FirebaseSyncService.signInWithEmail(email, password);
            if (m == null && fbLogin.ok()) {
                m = DB.upsertGoogleMember(fbLogin.displayName(), fbLogin.email());
            }
            if (m == null) {
                if (!DB.userExists(email)) {
                    sendError(ex, 401, "No account found for this email. Click 'Register Student' or 'Continue with Google'.");
                } else {
                    sendError(ex, 401, "Incorrect password for this account.");
                }
                return;
            }
            String fbUid = fbLogin.ok() ? fbLogin.uid() : "";
            String fbIdToken = fbLogin.ok() ? fbLogin.idToken() : "";
            String fbRefreshToken = fbLogin.ok() ? fbLogin.refreshToken() : "";
            setSessionCookie(ex, DB.createSessionToken(m.getId(), fbUid, fbIdToken, fbRefreshToken));
            String syncJson = "{\"members\":0,\"requests\":0,\"sessions\":0,\"doubts\":0,\"replies\":0,\"messages\":0}";
            if (fbLogin.ok() && !fbUid.isEmpty()) {
                DB.recordSyncKey("usr:" + fbUid, m.getId());
                if (fbLogin.emailVerified()) {
                    FirebaseSyncService.upsertUserDoc(fbIdToken, fbUid, m.getEmail(), m.getName(), m.getRole());
                    if (!m.isAdmin()) {
                        FirebaseSyncService.upsertProfileDoc(fbIdToken, fbUid, m.getName(), m.getRole(),
                                m.getBranch(), m.getYearLabel(), m.getBio(), m.getSkillsTeach(),
                                m.getSkillsLearn(), m.getLinkedinUrl(), m.getGithubUrl(), m.getPortfolioUrl());
                    }
                }
                try {
                    syncJson = FirebaseSyncService.syncFromFirestore(DB, fbIdToken, m.isAdmin()).toJson();
                } catch (Exception ignored) {}
            }
            sendJson(ex, 200, "{\"user\":" + DB.memberToJson(m, true) + ",\"synced\":" + syncJson + "}");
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
            String refreshToken = body.getOrDefault("refreshToken", "").trim();
            FirebaseSyncService.VerifiedFirebaseUser fbUser = FirebaseSyncService.verifyIdToken(idToken);
            if (fbUser == null) {
                sendError(ex, 401, "Google sign-in token could not be verified.");
                return;
            }
            Member m = DB.upsertGoogleMember(fbUser.displayName(), fbUser.email());
            DB.recordSyncKey("usr:" + fbUser.uid(), m.getId());
            setSessionCookie(ex, DB.createSessionToken(m.getId(), fbUser.uid(), idToken, refreshToken));

            if (fbUser.emailVerified()) {
                FirebaseSyncService.upsertUserDoc(idToken, fbUser.uid(), m.getEmail(), m.getName(), m.getRole());
                if (!m.isAdmin()) {
                    FirebaseSyncService.upsertProfileDoc(idToken, fbUser.uid(), m.getName(), m.getRole(),
                            m.getBranch(), m.getYearLabel(), m.getBio(), m.getSkillsTeach(),
                            m.getSkillsLearn(), m.getLinkedinUrl(), m.getGithubUrl(), m.getPortfolioUrl());
                }
            }

            String syncJson = "{\"members\":0,\"requests\":0,\"sessions\":0,\"doubts\":0,\"replies\":0,\"messages\":0}";
            try {
                FirebaseSyncService.SyncResult sr =
                        FirebaseSyncService.syncFromFirestore(DB, idToken, m.isAdmin());
                syncJson = sr.toJson();
            } catch (Exception ignored) {}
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
            SessionCtx ctx = currentSession(ex);
            if (ctx == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            String idToken = body.getOrDefault("idToken", "").trim();
            String refreshToken = body.getOrDefault("refreshToken", "").trim();
            if (idToken.isEmpty()) {
                idToken = ensureFreshIdToken(ctx);
            }
            FirebaseSyncService.VerifiedFirebaseUser fbUser = FirebaseSyncService.verifyIdToken(idToken);
            if (fbUser == null) {
                sendError(ex, 401, "Please sign in with Google again to sync saved records.");
                return;
            }
            DB.updateSessionTokens(ctx.cookieToken(), idToken, refreshToken.isEmpty() ? ctx.info().fbRefreshToken() : refreshToken);
            FirebaseSyncService.SyncResult sr =
                    FirebaseSyncService.syncFromFirestore(DB, idToken, ctx.user().isAdmin());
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
        String proto = ex.getRequestHeaders().getFirst("X-Forwarded-Proto");
        boolean isHttps = proto != null && proto.toLowerCase().contains("https");
        ex.getResponseHeaders().add("Set-Cookie", "pv_session=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax" + (isHttps ? "; Secure" : ""));
        sendJson(ex, 200, "{\"ok\":true}");
    }

    private static void handleProfile(HttpExchange ex) throws IOException {
        try {
            SessionCtx ctx = currentSession(ex);
            if (ctx == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Member user = ctx.user();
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
            String idToken = ensureFreshIdToken(ctx);
            if (!idToken.isEmpty() && !ctx.info().fbUid().isEmpty()) {
                FirebaseSyncService.upsertProfileDoc(idToken, ctx.info().fbUid(), updated.getName(), updated.getRole(),
                        updated.getBranch(), updated.getYearLabel(), updated.getBio(), updated.getSkillsTeach(),
                        updated.getSkillsLearn(), updated.getLinkedinUrl(), updated.getGithubUrl(), updated.getPortfolioUrl());
            }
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
            SessionCtx ctx = currentSession(ex);
            if (ctx == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Member user = ctx.user();
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                sendJson(ex, 200, DB.listSkillRequestsJson());
                return;
            }
            if (!user.canCreateRequestsAndMeetings()) {
                sendError(ex, 403, "Only members create skill requests. Admin oversees all submissions.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            String reqType = body.getOrDefault("requestType", "LEARN");
            String skill = body.getOrDefault("skill", "");
            String title = body.getOrDefault("title", "");
            String desc = body.getOrDefault("description", "");
            String resourceUrl = body.getOrDefault("resourceUrl", "");
            int localId = DB.createSkillRequest(user.getId(), reqType, skill, title, desc, resourceUrl);
            String idToken = ensureFreshIdToken(ctx);
            if (localId > 0 && !idToken.isEmpty() && !ctx.info().fbUid().isEmpty()) {
                String docId = FirebaseSyncService.createSkillRequestDoc(
                        idToken, ctx.info().fbUid(), user.getName(), user.getRole(), reqType, skill, title, desc, resourceUrl);
                if (docId != null) DB.recordSyncKey("req:" + docId, localId);
            }
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleAcceptRequest(HttpExchange ex) throws IOException {
        try {
            SessionCtx ctx = currentSession(ex);
            if (ctx == null || !ctx.user().canCreateRequestsAndMeetings()) {
                sendError(ex, 403, "Member account required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int reqId = parseInt(body.get("id"), -1);
            if (reqId > 0) {
                DB.acceptSkillRequest(reqId, ctx.user().getId());
                String docId = DB.lookupFirebaseId("req:", reqId);
                String idToken = ensureFreshIdToken(ctx);
                if (docId != null && !idToken.isEmpty() && !ctx.info().fbUid().isEmpty()) {
                    FirebaseSyncService.matchSkillRequestDoc(idToken, docId, ctx.info().fbUid(), ctx.user().getName());
                }
            }
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleDeleteRequest(HttpExchange ex) throws IOException {
        try {
            SessionCtx ctx = currentSession(ex);
            if (ctx == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int reqId = parseInt(body.get("id"), -1);
            if (reqId > 0) {
                String docId = DB.lookupFirebaseId("req:", reqId);
                DB.deleteSkillRequest(reqId, ctx.user().getId(), ctx.user().isAdmin());
                String idToken = ensureFreshIdToken(ctx);
                if (docId != null && !idToken.isEmpty()) {
                    FirebaseSyncService.deleteDoc(idToken, "skillRequests", docId);
                }
            }
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleSessions(HttpExchange ex) throws IOException {
        try {
            SessionCtx ctx = currentSession(ex);
            if (ctx == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Member user = ctx.user();
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                sendJson(ex, 200, DB.listSessionsJson(user.getId()));
                return;
            }
            if (!user.canCreateRequestsAndMeetings()) {
                sendError(ex, 403, "Only members add video meetings. Admin oversees all meetings.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            String title = body.getOrDefault("title", "");
            String topic = body.getOrDefault("topic", "");
            String date = body.getOrDefault("scheduledDate", "");
            String time = body.getOrDefault("startTime", "");
            int maxSeats = parseInt(body.get("maxSeats"), 20);
            String meetingUrl = body.getOrDefault("meetingUrl", "");
            String desc = body.getOrDefault("description", "");
            int localId = DB.createSession(user.getId(), title, topic, date, time, maxSeats, meetingUrl, desc);
            String idToken = ensureFreshIdToken(ctx);
            if (localId > 0 && !idToken.isEmpty() && !ctx.info().fbUid().isEmpty()) {
                String docId = FirebaseSyncService.createSessionDoc(
                        idToken, ctx.info().fbUid(), user.getName(), user.getRole(),
                        title, topic, date, time, maxSeats, meetingUrl, desc);
                if (docId != null) DB.recordSyncKey("ses:" + docId, localId);
            }
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleBookSession(HttpExchange ex) throws IOException {
        try {
            SessionCtx ctx = currentSession(ex);
            if (ctx == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int sessionId = parseInt(body.get("id"), -1);
            int slot = DB.bookSeat(sessionId, ctx.user().getId());
            if (slot < 0) {
                sendError(ex, 400, "Session is full or unavailable.");
                return;
            }
            String docId = DB.lookupFirebaseId("ses:", sessionId);
            String idToken = ensureFreshIdToken(ctx);
            if (docId != null && !idToken.isEmpty() && !ctx.info().fbUid().isEmpty()) {
                FirebaseSyncService.bookSeatDocAtomic(idToken, docId, ctx.info().fbUid(), ctx.user().getName(), slot);
            }
            sendJson(ex, 200, "{\"slotNumber\":" + slot + "}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleDeleteSession(HttpExchange ex) throws IOException {
        try {
            SessionCtx ctx = currentSession(ex);
            if (ctx == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int sessionId = parseInt(body.get("id"), -1);
            if (sessionId > 0) {
                String docId = DB.lookupFirebaseId("ses:", sessionId);
                DB.deleteSession(sessionId, ctx.user().getId(), ctx.user().isAdmin());
                String idToken = ensureFreshIdToken(ctx);
                if (docId != null && !idToken.isEmpty()) {
                    FirebaseSyncService.deleteDoc(idToken, "sessions", docId);
                }
            }
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleDoubts(HttpExchange ex) throws IOException {
        try {
            SessionCtx ctx = currentSession(ex);
            if (ctx == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Member user = ctx.user();
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                sendJson(ex, 200, DB.listDoubtsJson());
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            String subject = body.getOrDefault("subject", "");
            String title = body.getOrDefault("title", "");
            String details = body.getOrDefault("body", "");
            String refUrl = body.getOrDefault("referenceUrl", "");
            int localId = DB.createDoubt(user.getId(), subject, title, details, refUrl);
            String idToken = ensureFreshIdToken(ctx);
            if (localId > 0 && !idToken.isEmpty() && !ctx.info().fbUid().isEmpty()) {
                String docId = FirebaseSyncService.createDoubtDoc(
                        idToken, ctx.info().fbUid(), user.getName(), user.getRole(), subject, title, details, refUrl);
                if (docId != null) DB.recordSyncKey("dbt:" + docId, localId);
            }
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleReplies(HttpExchange ex) throws IOException {
        try {
            SessionCtx ctx = currentSession(ex);
            if (ctx == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Member user = ctx.user();
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                int doubtId = parseInt(parseQuery(ex).get("doubtId"), -1);
                sendJson(ex, 200, doubtId > 0 ? DB.listRepliesJson(doubtId) : "[]");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int doubtId = parseInt(body.get("doubtId"), -1);
            String repBody = body.getOrDefault("body", "");
            String refUrl = body.getOrDefault("referenceUrl", "");
            String refLabel = body.getOrDefault("referenceLabel", "External Reference");
            int localReplyId = DB.addReply(doubtId, user.getId(), repBody, refUrl, refLabel);
            String doubtDocId = DB.lookupFirebaseId("dbt:", doubtId);
            String idToken = ensureFreshIdToken(ctx);
            if (localReplyId > 0 && doubtDocId != null && !idToken.isEmpty() && !ctx.info().fbUid().isEmpty()) {
                String repDocId = FirebaseSyncService.createReplyDocAtomic(
                        idToken, doubtDocId, ctx.info().fbUid(), user.getName(), user.getRole(), repBody, refUrl, refLabel);
                if (repDocId != null) DB.recordSyncKey("rep:" + repDocId, localReplyId);
            }
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleAcceptReply(HttpExchange ex) throws IOException {
        try {
            SessionCtx ctx = currentSession(ex);
            if (ctx == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            int doubtId = parseInt(body.get("doubtId"), -1);
            int replyId = parseInt(body.get("replyId"), -1);
            DB.acceptReply(doubtId, replyId, ctx.user().getId(), ctx.user().isAdmin());
            String doubtDocId = DB.lookupFirebaseId("dbt:", doubtId);
            String replyDocId = DB.lookupFirebaseId("rep:", replyId);
            String idToken = ensureFreshIdToken(ctx);
            if (doubtDocId != null && replyDocId != null && !idToken.isEmpty()) {
                FirebaseSyncService.acceptReplyDocs(idToken, doubtDocId, replyDocId);
            }
            sendJson(ex, 200, "{\"ok\":true}");
        } catch (SQLException e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private static void handleChat(HttpExchange ex) throws IOException {
        try {
            SessionCtx ctx = currentSession(ex);
            if (ctx == null) {
                sendError(ex, 401, "Sign in required.");
                return;
            }
            Member user = ctx.user();
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) {
                sendJson(ex, 200, DB.listCommunityMessagesJson());
                return;
            }
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            String text = body.getOrDefault("text", "").trim();
            String refUrl = body.getOrDefault("referenceUrl", "");
            if (!text.isEmpty()) {
                int localId = DB.addCommunityMessage(user.getId(), text, refUrl);
                String idToken = ensureFreshIdToken(ctx);
                if (localId > 0 && !idToken.isEmpty() && !ctx.info().fbUid().isEmpty()) {
                    String docId = FirebaseSyncService.createCommunityMessageDoc(
                            idToken, ctx.info().fbUid(), user.getName(), user.getRole(), text, refUrl);
                    if (docId != null) DB.recordSyncKey("msg:" + docId, localId);
                }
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

    private record SessionCtx(String cookieToken, Database.SessionInfo info, Member user) {}

    private static SessionCtx currentSession(HttpExchange ex) throws SQLException {
        String token = extractCookie(ex, "pv_session");
        if (token == null) return null;
        Database.SessionInfo info = DB.getSessionInfo(token);
        if (info == null) return null;
        Member user = DB.getMemberById(info.userId());
        if (user == null) return null;
        return new SessionCtx(token, info, user);
    }

    private static String ensureFreshIdToken(SessionCtx ctx) {
        String current = ctx.info().fbIdToken();
        String refresh = ctx.info().fbRefreshToken();
        if (refresh != null && !refresh.isBlank()) {
            try {
                if (current == null || current.isBlank() || FirebaseSyncService.verifyIdToken(current) == null) {
                    String[] refreshed = FirebaseSyncService.refreshIdToken(refresh);
                    if (refreshed != null) {
                        DB.updateSessionTokens(ctx.cookieToken(), refreshed[0], refreshed[1]);
                        return refreshed[0];
                    }
                }
            } catch (Exception ignored) {}
        }
        return current == null ? "" : current;
    }

    private static Member currentUser(HttpExchange ex) throws SQLException {
        SessionCtx ctx = currentSession(ex);
        return ctx == null ? null : ctx.user();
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
