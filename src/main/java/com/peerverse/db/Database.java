package com.peerverse.db;

import com.peerverse.model.Member;
import com.peerverse.model.MemberFactory;
import com.peerverse.util.JsonUtil;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.mindrot.jbcrypt.BCrypt;

// JDBC database helper (H2 locally by default, or MySQL when DB_URL is set)
public class Database {
    private final String jdbcUrl;
    private final String dbUser;
    private final String dbPassword;

    public static final String ADMIN_EMAIL = "likhithgowdacr2007@gmail.com";

    public Database() {
        String envUrl = System.getenv("DB_URL");
        if (envUrl != null && !envUrl.isBlank()) {
            this.jdbcUrl = envUrl.trim();
            this.dbUser = envOrDefault("DB_USER", "root");
            this.dbPassword = envOrDefault("DB_PASSWORD", "");
        } else {
            File dataDir = new File("data");
            if (!dataDir.exists()) {
                dataDir.mkdirs();
            }
            this.jdbcUrl = "jdbc:h2:file:./data/peerverse;MODE=MySQL;AUTO_SERVER=TRUE";
            this.dbUser = "sa";
            this.dbPassword = "";
        }
    }

    private static String envOrDefault(String key, String def) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? def : val.trim();
    }

    private Connection getConnection() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, dbUser, dbPassword);
    }

    public void init() throws SQLException {
        try (Connection conn = getConnection(); Statement st = conn.createStatement()) {
            st.execute("""
                CREATE TABLE IF NOT EXISTS users (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    name VARCHAR(100) NOT NULL,
                    email VARCHAR(160) NOT NULL UNIQUE,
                    password_hash VARCHAR(200) NOT NULL,
                    role VARCHAR(20) NOT NULL,
                    branch VARCHAR(100) DEFAULT 'Computer Science',
                    year_label VARCHAR(50) DEFAULT '2nd Year',
                    bio VARCHAR(500) DEFAULT '',
                    skills_teach VARCHAR(300) DEFAULT '',
                    skills_learn VARCHAR(300) DEFAULT '',
                    linkedin_url VARCHAR(300) DEFAULT '',
                    github_url VARCHAR(300) DEFAULT '',
                    portfolio_url VARCHAR(300) DEFAULT '',
                    verified_mentor BOOLEAN DEFAULT FALSE,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

            st.execute("""
                CREATE TABLE IF NOT EXISTS skill_requests (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    author_id INT NOT NULL,
                    request_type VARCHAR(10) NOT NULL,
                    skill VARCHAR(80) NOT NULL,
                    title VARCHAR(160) NOT NULL,
                    description VARCHAR(1000) NOT NULL,
                    resource_url VARCHAR(350) DEFAULT '',
                    status VARCHAR(20) DEFAULT 'open',
                    matched_with_id INT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

            st.execute("""
                CREATE TABLE IF NOT EXISTS sessions (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    host_id INT NOT NULL,
                    title VARCHAR(160) NOT NULL,
                    topic VARCHAR(100) NOT NULL,
                    scheduled_date VARCHAR(25) NOT NULL,
                    start_time VARCHAR(25) NOT NULL,
                    max_seats INT DEFAULT 20,
                    booked_count INT DEFAULT 0,
                    meeting_url VARCHAR(400) DEFAULT '',
                    description VARCHAR(800) DEFAULT '',
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

            st.execute("""
                CREATE TABLE IF NOT EXISTS session_bookings (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    session_id INT NOT NULL,
                    student_id INT NOT NULL,
                    slot_number INT NOT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    UNIQUE (session_id, student_id)
                )
                """);

            st.execute("""
                CREATE TABLE IF NOT EXISTS doubts (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    author_id INT NOT NULL,
                    subject VARCHAR(80) NOT NULL,
                    title VARCHAR(200) NOT NULL,
                    body VARCHAR(2000) NOT NULL,
                    reference_url VARCHAR(400) DEFAULT '',
                    status VARCHAR(20) DEFAULT 'open',
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

            st.execute("""
                CREATE TABLE IF NOT EXISTS doubt_replies (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    doubt_id INT NOT NULL,
                    author_id INT NOT NULL,
                    body VARCHAR(2000) NOT NULL,
                    reference_url VARCHAR(400) DEFAULT '',
                    reference_label VARCHAR(100) DEFAULT '',
                    is_accepted BOOLEAN DEFAULT FALSE,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

            st.execute("""
                CREATE TABLE IF NOT EXISTS community_messages (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    sender_id INT NOT NULL,
                    text VARCHAR(1200) NOT NULL,
                    reference_url VARCHAR(400) DEFAULT '',
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

            st.execute("""
                CREATE TABLE IF NOT EXISTS connections (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    requester_id INT NOT NULL,
                    recipient_id INT NOT NULL,
                    topic VARCHAR(160) NOT NULL,
                    status VARCHAR(20) DEFAULT 'pending',
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

            st.execute("""
                CREATE TABLE IF NOT EXISTS direct_messages (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    connection_id INT NOT NULL,
                    sender_id INT NOT NULL,
                    text VARCHAR(1200) NOT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

            st.execute("""
                CREATE TABLE IF NOT EXISTS webrtc_signals (
                    session_id INT PRIMARY KEY,
                    caller_id INT NOT NULL,
                    caller_name VARCHAR(100) NOT NULL,
                    callee_id INT NULL,
                    callee_name VARCHAR(100) DEFAULT '',
                    offer_sdp TEXT,
                    answer_sdp TEXT,
                    caller_candidates TEXT,
                    callee_candidates TEXT,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

            st.execute("""
                CREATE TABLE IF NOT EXISTS auth_sessions (
                    token VARCHAR(100) PRIMARY KEY,
                    user_id INT NOT NULL,
                    fb_uid VARCHAR(140) DEFAULT '',
                    fb_id_token TEXT,
                    fb_refresh_token TEXT,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

            try { st.execute("ALTER TABLE auth_sessions ADD COLUMN IF NOT EXISTS fb_uid VARCHAR(140) DEFAULT ''"); } catch (SQLException ignored) {}
            try { st.execute("ALTER TABLE auth_sessions ADD COLUMN IF NOT EXISTS fb_id_token TEXT"); } catch (SQLException ignored) {}
            try { st.execute("ALTER TABLE auth_sessions ADD COLUMN IF NOT EXISTS fb_refresh_token TEXT"); } catch (SQLException ignored) {}

            st.execute("""
                CREATE TABLE IF NOT EXISTS sync_keys (
                    sync_key VARCHAR(220) PRIMARY KEY,
                    local_id INT DEFAULT 0,
                    synced_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);
        }

        seedDefaultAdmin();
    }

    private void seedDefaultAdmin() throws SQLException {
        String envAdminPass = System.getenv("ADMIN_PASSWORD");
        String adminPass = (envAdminPass != null && !envAdminPass.isBlank()) ? envAdminPass.trim() : "Admin@123";
        String checkSql = "SELECT id FROM users WHERE LOWER(email) = LOWER(?)";
        Integer existingId = null;
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(checkSql)) {
            ps.setString(1, ADMIN_EMAIL);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) existingId = rs.getInt("id");
            }
        }
        if (existingId != null) {
            if (envAdminPass != null && !envAdminPass.isBlank()) {
                String hash = BCrypt.hashpw(adminPass, BCrypt.gensalt(12));
                try (Connection conn = getConnection();
                     PreparedStatement ps = conn.prepareStatement("UPDATE users SET password_hash = ? WHERE id = ?")) {
                    ps.setString(1, hash);
                    ps.setInt(2, existingId);
                    ps.executeUpdate();
                }
            }
            return;
        }
        String hash = BCrypt.hashpw(adminPass, BCrypt.gensalt(12));
        String insertSql = """
            INSERT INTO users (name, email, password_hash, role, branch, year_label, bio, verified_mentor)
            VALUES (?, ?, ?, 'admin', 'Administration', 'Platform Admin', 'Single PeerVerse Administrator', TRUE)
            """;
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(insertSql)) {
            ps.setString(1, "PeerVerse Admin");
            ps.setString(2, ADMIN_EMAIL);
            ps.setString(3, hash);
            ps.executeUpdate();
        }
    }

    // --- Persistent Login Sessions ---
    public record SessionInfo(int userId, String fbUid, String fbIdToken, String fbRefreshToken) {}

    public String createSessionToken(int userId) throws SQLException {
        return createSessionToken(userId, "", "", "");
    }

    public String createSessionToken(int userId, String fbUid, String fbIdToken, String fbRefreshToken) throws SQLException {
        String token = UUID.randomUUID().toString();
        String sql = "INSERT INTO auth_sessions (token, user_id, fb_uid, fb_id_token, fb_refresh_token) VALUES (?, ?, ?, ?, ?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, token);
            ps.setInt(2, userId);
            ps.setString(3, safe(fbUid));
            ps.setString(4, fbIdToken == null ? "" : fbIdToken);
            ps.setString(5, fbRefreshToken == null ? "" : fbRefreshToken);
            ps.executeUpdate();
        }
        return token;
    }

    public void updateSessionTokens(String token, String fbIdToken, String fbRefreshToken) throws SQLException {
        if (token == null || token.isBlank()) return;
        String sql = "UPDATE auth_sessions SET fb_id_token = ?, fb_refresh_token = ? WHERE token = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, fbIdToken == null ? "" : fbIdToken);
            ps.setString(2, fbRefreshToken == null ? "" : fbRefreshToken);
            ps.setString(3, token.trim());
            ps.executeUpdate();
        }
    }

    public SessionInfo getSessionInfo(String token) throws SQLException {
        if (token == null || token.isBlank()) return null;
        String sql = "SELECT user_id, fb_uid, fb_id_token, fb_refresh_token FROM auth_sessions WHERE token = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, token.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return new SessionInfo(
                        rs.getInt("user_id"),
                        safe(rs.getString("fb_uid")),
                        rs.getString("fb_id_token") == null ? "" : rs.getString("fb_id_token"),
                        rs.getString("fb_refresh_token") == null ? "" : rs.getString("fb_refresh_token")
                );
            }
        }
    }

    public Integer getUserIdByToken(String token) throws SQLException {
        SessionInfo info = getSessionInfo(token);
        return info == null ? null : info.userId();
    }

    public void deleteSessionToken(String token) throws SQLException {
        if (token == null || token.isBlank()) return;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM auth_sessions WHERE token = ?")) {
            ps.setString(1, token.trim());
            ps.executeUpdate();
        }
    }

    private Member mapMember(ResultSet rs) throws SQLException {
        return MemberFactory.create(
                rs.getInt("id"),
                rs.getString("name"),
                rs.getString("email"),
                rs.getString("role"),
                rs.getString("branch"),
                rs.getString("year_label"),
                rs.getString("bio"),
                rs.getString("skills_teach"),
                rs.getString("skills_learn"),
                rs.getString("linkedin_url"),
                rs.getString("github_url"),
                rs.getString("portfolio_url"),
                rs.getBoolean("verified_mentor")
        );
    }

    public boolean userExists(String email) throws SQLException {
        String sql = "SELECT id FROM users WHERE LOWER(email) = LOWER(?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, safe(email).toLowerCase());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public Member getMemberByEmail(String email) throws SQLException {
        String sql = "SELECT * FROM users WHERE LOWER(email) = LOWER(?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, safe(email).toLowerCase());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapMember(rs) : null;
            }
        }
    }

    public Member authenticate(String email, String password) throws SQLException {
        String cleanEmail = safe(email).toLowerCase();
        String sql = "SELECT * FROM users WHERE LOWER(email) = LOWER(?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, cleanEmail);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                String hash = rs.getString("password_hash");
                if (!BCrypt.checkpw(password, hash)) return null;
                return mapMember(rs);
            }
        }
    }

    public Member upsertGoogleMember(String name, String email) throws SQLException {
        String cleanEmail = safe(email).toLowerCase();
        Member existing = getMemberByEmail(cleanEmail);
        if (existing != null) {
            return existing;
        }
        String cleanName = safe(name).isEmpty() ? cleanEmail.split("@")[0] : safe(name);
        String role = ADMIN_EMAIL.equalsIgnoreCase(cleanEmail) ? "admin" : "junior";
        String randomHash = BCrypt.hashpw(UUID.randomUUID().toString(), BCrypt.gensalt(10));
        String sql = """
            INSERT INTO users (name, email, password_hash, role, branch, year_label, bio, verified_mentor)
            VALUES (?, ?, ?, ?, 'Computer Science', 'Student', '', ?)
            """;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, cleanName);
            ps.setString(2, cleanEmail);
            ps.setString(3, randomHash);
            ps.setString(4, role);
            ps.setBoolean(5, "admin".equals(role));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return getMemberById(keys.getInt(1));
                }
            }
        }
        return getMemberByEmail(cleanEmail);
    }

    public Member registerMember(
            String name, String email, String password, String role,
            String branch, String yearLabel, String bio,
            String skillsTeach, String skillsLearn,
            String linkedinUrl, String githubUrl, String portfolioUrl) throws SQLException {
        String cleanEmail = safe(email).toLowerCase();
        String cleanRole = "senior".equalsIgnoreCase(role) || "lecturer".equalsIgnoreCase(role)
                ? role.toLowerCase()
                : "junior";
        if (ADMIN_EMAIL.equalsIgnoreCase(cleanEmail)) {
            throw new SQLException("This email is the Administrator account. Please use Sign In or Continue with Google.");
        }
        if (userExists(cleanEmail)) {
            throw new SQLException("This email is already registered. Please click Sign In instead.");
        }
        String hash = BCrypt.hashpw(password, BCrypt.gensalt(12));
        String sql = """
            INSERT INTO users (name, email, password_hash, role, branch, year_label, bio,
                skills_teach, skills_learn, linkedin_url, github_url, portfolio_url, verified_mentor)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, FALSE)
            """;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, safe(name));
            ps.setString(2, cleanEmail);
            ps.setString(3, hash);
            ps.setString(4, cleanRole);
            ps.setString(5, safe(branch));
            ps.setString(6, safe(yearLabel));
            ps.setString(7, safe(bio));
            ps.setString(8, safe(skillsTeach));
            ps.setString(9, safe(skillsLearn));
            ps.setString(10, sanitizeUrl(linkedinUrl));
            ps.setString(11, sanitizeUrl(githubUrl));
            ps.setString(12, sanitizeUrl(portfolioUrl));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return getMemberById(keys.getInt(1));
                }
            }
        }
        return null;
    }

    // --- Firebase Firestore Sync Import Helpers (Idempotent via sync_keys) ---
    public int lookupLocalId(String syncKey) throws SQLException {
        return lookupSyncId(syncKey);
    }

    public String lookupFirebaseId(String prefix, int localId) throws SQLException {
        if (localId <= 0) return null;
        String sql = "SELECT sync_key FROM sync_keys WHERE sync_key LIKE ? AND local_id = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, prefix + "%");
            ps.setInt(2, localId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                String full = rs.getString("sync_key");
                return full != null && full.startsWith(prefix) ? full.substring(prefix.length()) : full;
            }
        }
    }

    private int lookupSyncId(String syncKey) throws SQLException {
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT local_id FROM sync_keys WHERE sync_key = ?")) {
            ps.setString(1, syncKey);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt("local_id") : -1;
            }
        }
    }

    public void recordSyncKey(String syncKey, int localId) throws SQLException {
        try (Connection conn = getConnection()) {
            try (PreparedStatement upd = conn.prepareStatement(
                    "UPDATE sync_keys SET local_id = ?, synced_at = CURRENT_TIMESTAMP WHERE sync_key = ?")) {
                upd.setInt(1, localId);
                upd.setString(2, syncKey);
                if (upd.executeUpdate() > 0) return;
            }
            try (PreparedStatement ins = conn.prepareStatement(
                    "INSERT INTO sync_keys (sync_key, local_id) VALUES (?, ?)")) {
                ins.setString(1, syncKey);
                ins.setInt(2, localId);
                ins.executeUpdate();
            }
        }
    }

    public boolean upsertSyncedUser(String firebaseUid, String name, String email, String role) throws SQLException {
        String cleanEmail = safe(email).toLowerCase();
        if (cleanEmail.isEmpty()) return false;
        Member existing = getMemberByEmail(cleanEmail);
        if (existing != null) {
            recordSyncKey("usr:" + firebaseUid, existing.getId());
            return false;
        }
        String cleanRole = ADMIN_EMAIL.equalsIgnoreCase(cleanEmail)
                ? "admin"
                : ("senior".equalsIgnoreCase(role) || "lecturer".equalsIgnoreCase(role) ? role.toLowerCase() : "junior");
        String hash = BCrypt.hashpw(UUID.randomUUID().toString(), BCrypt.gensalt(10));
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO users (name, email, password_hash, role, verified_mentor) VALUES (?, ?, ?, ?, ?)",
                     Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, safe(name).isEmpty() ? cleanEmail : safe(name));
            ps.setString(2, cleanEmail);
            ps.setString(3, hash);
            ps.setString(4, cleanRole);
            ps.setBoolean(5, "admin".equals(cleanRole));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    recordSyncKey("usr:" + firebaseUid, keys.getInt(1));
                }
            }
        }
        return true;
    }

    public boolean upsertSyncedProfile(
            String firebaseUid, String name, String fallbackEmail, String role,
            String branch, String yearLabel, String bio, String skillsTeach, String skillsLearn,
            String linkedinUrl, String githubUrl, String portfolioUrl, boolean verifiedMentor) throws SQLException {
        String cleanRole = "senior".equalsIgnoreCase(role) || "lecturer".equalsIgnoreCase(role)
                ? role.toLowerCase()
                : "junior";
        int existingId = lookupSyncId("usr:" + firebaseUid);
        if (existingId < 0) {
            Member byEmail = getMemberByEmail(fallbackEmail);
            if (byEmail != null) existingId = byEmail.getId();
        }
        if (existingId > 0) {
            try (Connection conn = getConnection();
                 PreparedStatement ps = conn.prepareStatement("""
                     UPDATE users SET name = ?, branch = ?, year_label = ?, bio = ?,
                         skills_teach = ?, skills_learn = ?, linkedin_url = ?, github_url = ?,
                         portfolio_url = ?, verified_mentor = ?
                     WHERE id = ? AND role <> 'admin'
                     """)) {
                ps.setString(1, safe(name));
                ps.setString(2, safe(branch));
                ps.setString(3, safe(yearLabel));
                ps.setString(4, safe(bio));
                ps.setString(5, safe(skillsTeach));
                ps.setString(6, safe(skillsLearn));
                ps.setString(7, sanitizeUrl(linkedinUrl));
                ps.setString(8, sanitizeUrl(githubUrl));
                ps.setString(9, sanitizeUrl(portfolioUrl));
                ps.setBoolean(10, verifiedMentor);
                ps.setInt(11, existingId);
                ps.executeUpdate();
            }
            recordSyncKey("usr:" + firebaseUid, existingId);
            return false;
        }
        String hash = BCrypt.hashpw(UUID.randomUUID().toString(), BCrypt.gensalt(10));
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("""
                 INSERT INTO users (name, email, password_hash, role, branch, year_label, bio,
                     skills_teach, skills_learn, linkedin_url, github_url, portfolio_url, verified_mentor)
                 VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                 """, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, safe(name));
            ps.setString(2, safe(fallbackEmail).toLowerCase());
            ps.setString(3, hash);
            ps.setString(4, cleanRole);
            ps.setString(5, safe(branch));
            ps.setString(6, safe(yearLabel));
            ps.setString(7, safe(bio));
            ps.setString(8, safe(skillsTeach));
            ps.setString(9, safe(skillsLearn));
            ps.setString(10, sanitizeUrl(linkedinUrl));
            ps.setString(11, sanitizeUrl(githubUrl));
            ps.setString(12, sanitizeUrl(portfolioUrl));
            ps.setBoolean(13, verifiedMentor);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    recordSyncKey("usr:" + firebaseUid, keys.getInt(1));
                }
            }
        }
        return true;
    }

    private int resolveAuthorId(String firebaseUid, String name, String role) throws SQLException {
        if (firebaseUid != null && !firebaseUid.isBlank()) {
            int mapped = lookupSyncId("usr:" + firebaseUid);
            if (mapped > 0) return mapped;
            String email = firebaseUid + "@peerverse.member";
            upsertSyncedProfile(firebaseUid, safe(name).isEmpty() ? "PeerVerse Student" : name,
                    email, role, "Computer Science", "Student", "", "", "", "", "", "", false);
            mapped = lookupSyncId("usr:" + firebaseUid);
            if (mapped > 0) return mapped;
        }
        Member admin = getMemberByEmail(ADMIN_EMAIL);
        return admin != null ? admin.getId() : 1;
    }

    public boolean importSyncedSkillRequest(
            String syncKey, String authorUid, String authorName, String authorRole,
            String reqType, String skill, String title, String desc, String url, String status) throws SQLException {
        if (lookupSyncId(syncKey) >= 0) return false;
        int authorId = resolveAuthorId(authorUid, authorName, authorRole);
        String cleanType = "TEACH".equalsIgnoreCase(reqType) ? "TEACH" : "LEARN";
        String cleanStatus = "matched".equalsIgnoreCase(status) || "closed".equalsIgnoreCase(status) ? status.toLowerCase() : "open";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("""
                 INSERT INTO skill_requests (author_id, request_type, skill, title, description, resource_url, status)
                 VALUES (?, ?, ?, ?, ?, ?, ?)
                 """, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, authorId);
            ps.setString(2, cleanType);
            ps.setString(3, safe(skill));
            ps.setString(4, safe(title));
            ps.setString(5, safe(desc));
            ps.setString(6, sanitizeUrl(url));
            ps.setString(7, cleanStatus);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                recordSyncKey(syncKey, keys.next() ? keys.getInt(1) : 1);
            }
        }
        return true;
    }

    public boolean importSyncedSession(
            String syncKey, String hostUid, String hostName, String hostRole,
            String title, String topic, String date, String time,
            int maxSeats, int bookedCount, String meetingUrl, String desc) throws SQLException {
        if (lookupSyncId(syncKey) >= 0) return false;
        int hostId = resolveAuthorId(hostUid, hostName, hostRole);
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("""
                 INSERT INTO sessions (host_id, title, topic, scheduled_date, start_time, max_seats, booked_count, meeting_url, description)
                 VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                 """, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, hostId);
            ps.setString(2, safe(title));
            ps.setString(3, safe(topic));
            ps.setString(4, safe(date));
            ps.setString(5, safe(time));
            ps.setInt(6, Math.max(1, maxSeats));
            ps.setInt(7, Math.max(0, Math.min(maxSeats, bookedCount)));
            ps.setString(8, sanitizeUrl(meetingUrl));
            ps.setString(9, safe(desc));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                recordSyncKey(syncKey, keys.next() ? keys.getInt(1) : 1);
            }
        }
        return true;
    }

    public boolean importSyncedDoubt(
            String syncKey, String authorUid, String authorName, String authorRole,
            String subject, String title, String body, String refUrl, String status) throws SQLException {
        if (lookupSyncId(syncKey) >= 0) return false;
        int authorId = resolveAuthorId(authorUid, authorName, authorRole);
        String cleanStatus = "resolved".equalsIgnoreCase(status) ? "resolved" : "open";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("""
                 INSERT INTO doubts (author_id, subject, title, body, reference_url, status)
                 VALUES (?, ?, ?, ?, ?, ?)
                 """, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, authorId);
            ps.setString(2, safe(subject));
            ps.setString(3, safe(title));
            ps.setString(4, safe(body));
            ps.setString(5, sanitizeUrl(refUrl));
            ps.setString(6, cleanStatus);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                recordSyncKey(syncKey, keys.next() ? keys.getInt(1) : 1);
            }
        }
        return true;
    }

    public boolean importSyncedReply(
            String syncKey, int localDoubtId, String authorUid, String authorName, String authorRole,
            String body, String refUrl, String refLabel, boolean isAccepted) throws SQLException {
        if (lookupSyncId(syncKey) >= 0) return false;
        int authorId = resolveAuthorId(authorUid, authorName, authorRole);
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("""
                 INSERT INTO doubt_replies (doubt_id, author_id, body, reference_url, reference_label, is_accepted)
                 VALUES (?, ?, ?, ?, ?, ?)
                 """, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, localDoubtId);
            ps.setInt(2, authorId);
            ps.setString(3, safe(body));
            ps.setString(4, sanitizeUrl(refUrl));
            ps.setString(5, safe(refLabel));
            ps.setBoolean(6, isAccepted);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                recordSyncKey(syncKey, keys.next() ? keys.getInt(1) : 1);
            }
        }
        return true;
    }

    public boolean importSyncedCommunityMessage(
            String syncKey, String senderUid, String senderName, String senderRole,
            String text, String refUrl) throws SQLException {
        if (lookupSyncId(syncKey) >= 0) return false;
        int senderId = resolveAuthorId(senderUid, senderName, senderRole);
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("""
                 INSERT INTO community_messages (sender_id, text, reference_url)
                 VALUES (?, ?, ?)
                 """, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, senderId);
            ps.setString(2, safe(text));
            ps.setString(3, sanitizeUrl(refUrl));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                recordSyncKey(syncKey, keys.next() ? keys.getInt(1) : 1);
            }
        }
        return true;
    }

    public Member getMemberById(int id) throws SQLException {
        String sql = "SELECT * FROM users WHERE id = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapMember(rs) : null;
            }
        }
    }

    public void updateProfile(
            int userId, String name, String role, String branch, String yearLabel,
            String bio, String skillsTeach, String skillsLearn,
            String linkedinUrl, String githubUrl, String portfolioUrl) throws SQLException {
        String cleanRole = "senior".equalsIgnoreCase(role) || "lecturer".equalsIgnoreCase(role)
                ? role.toLowerCase()
                : "junior";
        String sql = """
            UPDATE users SET name = ?, role = ?, branch = ?, year_label = ?, bio = ?,
                skills_teach = ?, skills_learn = ?, linkedin_url = ?, github_url = ?, portfolio_url = ?
            WHERE id = ? AND role <> 'admin'
            """;
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name.trim());
            ps.setString(2, cleanRole);
            ps.setString(3, safe(branch));
            ps.setString(4, safe(yearLabel));
            ps.setString(5, safe(bio));
            ps.setString(6, safe(skillsTeach));
            ps.setString(7, safe(skillsLearn));
            ps.setString(8, sanitizeUrl(linkedinUrl));
            ps.setString(9, sanitizeUrl(githubUrl));
            ps.setString(10, sanitizeUrl(portfolioUrl));
            ps.setInt(11, userId);
            ps.executeUpdate();
        }
    }

    public String listMembersJson(boolean includePrivateEmail) throws SQLException {
        String sql = "SELECT * FROM users ORDER BY id DESC";
        List<String> rows = new ArrayList<>();
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Member m = mapMember(rs);
                if (!includePrivateEmail && m.isAdmin()) continue;
                rows.add(memberToJson(m, includePrivateEmail));
            }
        }
        return "[" + String.join(",", rows) + "]";
    }

    public String memberToJson(Member m, boolean includeEmail) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"id\":").append(m.getId());
        sb.append(",\"name\":").append(JsonUtil.str(m.getName()));
        if (includeEmail) {
            sb.append(",\"email\":").append(JsonUtil.str(m.getEmail()));
        }
        sb.append(",\"role\":").append(JsonUtil.str(m.getRole()));
        sb.append(",\"badge\":").append(JsonUtil.str(m.badge()));
        sb.append(",\"isAdmin\":").append(m.isAdmin());
        sb.append(",\"canCreate\":").append(m.canCreateRequestsAndMeetings());
        sb.append(",\"branch\":").append(JsonUtil.str(m.getBranch()));
        sb.append(",\"yearLabel\":").append(JsonUtil.str(m.getYearLabel()));
        sb.append(",\"bio\":").append(JsonUtil.str(m.getBio()));
        sb.append(",\"skillsTeach\":").append(JsonUtil.str(m.getSkillsTeach()));
        sb.append(",\"skillsLearn\":").append(JsonUtil.str(m.getSkillsLearn()));
        sb.append(",\"linkedinUrl\":").append(JsonUtil.str(m.getLinkedinUrl()));
        sb.append(",\"githubUrl\":").append(JsonUtil.str(m.getGithubUrl()));
        sb.append(",\"portfolioUrl\":").append(JsonUtil.str(m.getPortfolioUrl()));
        sb.append(",\"verifiedMentor\":").append(m.isVerifiedMentor());
        sb.append("}");
        return sb.toString();
    }

    public void toggleVerifyMentor(int memberId) throws SQLException {
        String sql = "UPDATE users SET verified_mentor = NOT verified_mentor WHERE id = ? AND role <> 'admin'";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, memberId);
            ps.executeUpdate();
        }
    }

    // --- Skill Requests ---
    public int createSkillRequest(int authorId, String type, String skill, String title, String desc, String resourceUrl) throws SQLException {
        String cleanType = "TEACH".equalsIgnoreCase(type) ? "TEACH" : "LEARN";
        String sql = """
            INSERT INTO skill_requests (author_id, request_type, skill, title, description, resource_url, status)
            VALUES (?, ?, ?, ?, ?, ?, 'open')
            """;
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, authorId);
            ps.setString(2, cleanType);
            ps.setString(3, safe(skill));
            ps.setString(4, safe(title));
            ps.setString(5, safe(desc));
            ps.setString(6, sanitizeUrl(resourceUrl));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : -1;
            }
        }
    }

    public String listSkillRequestsJson() throws SQLException {
        String sql = """
            SELECT r.*, u.name AS author_name, u.role AS author_role, m.name AS matched_name
            FROM skill_requests r
            JOIN users u ON r.author_id = u.id
            LEFT JOIN users m ON r.matched_with_id = m.id
            ORDER BY r.id DESC
            """;
        List<String> rows = new ArrayList<>();
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add("{"
                        + "\"id\":" + rs.getInt("id")
                        + ",\"authorId\":" + rs.getInt("author_id")
                        + ",\"authorName\":" + JsonUtil.str(rs.getString("author_name"))
                        + ",\"authorRole\":" + JsonUtil.str(rs.getString("author_role"))
                        + ",\"requestType\":" + JsonUtil.str(rs.getString("request_type"))
                        + ",\"skill\":" + JsonUtil.str(rs.getString("skill"))
                        + ",\"title\":" + JsonUtil.str(rs.getString("title"))
                        + ",\"description\":" + JsonUtil.str(rs.getString("description"))
                        + ",\"resourceUrl\":" + JsonUtil.str(rs.getString("resource_url"))
                        + ",\"status\":" + JsonUtil.str(rs.getString("status"))
                        + ",\"matchedWithName\":" + JsonUtil.str(rs.getString("matched_name"))
                        + "}");
            }
        }
        return "[" + String.join(",", rows) + "]";
    }

    public void acceptSkillRequest(int requestId, int matcherId) throws SQLException {
        String sql = "UPDATE skill_requests SET status = 'matched', matched_with_id = ? WHERE id = ? AND status = 'open' AND author_id <> ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, matcherId);
            ps.setInt(2, requestId);
            ps.setInt(3, matcherId);
            ps.executeUpdate();
        }
    }

    public void deleteSkillRequest(int requestId, int actorId, boolean isAdmin) throws SQLException {
        String sql = isAdmin
                ? "DELETE FROM skill_requests WHERE id = ?"
                : "DELETE FROM skill_requests WHERE id = ? AND author_id = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, requestId);
            if (!isAdmin) ps.setInt(2, actorId);
            ps.executeUpdate();
        }
    }

    // --- Video Sessions & Bookings ---
    public int createSession(int hostId, String title, String topic, String date, String time,
                             int maxSeats, String meetingUrl, String desc) throws SQLException {
        String sql = """
            INSERT INTO sessions (host_id, title, topic, scheduled_date, start_time, max_seats, booked_count, meeting_url, description)
            VALUES (?, ?, ?, ?, ?, ?, 0, ?, ?)
            """;
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, hostId);
            ps.setString(2, safe(title));
            ps.setString(3, safe(topic));
            ps.setString(4, safe(date));
            ps.setString(5, safe(time));
            ps.setInt(6, Math.max(1, Math.min(100, maxSeats)));
            ps.setString(7, sanitizeUrl(meetingUrl));
            ps.setString(8, safe(desc));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : -1;
            }
        }
    }

    public String listSessionsJson(int viewerId) throws SQLException {
        String sql = """
            SELECT s.*, u.name AS host_name, u.role AS host_role,
                   (SELECT b.slot_number FROM session_bookings b WHERE b.session_id = s.id AND b.student_id = ?) AS my_slot
            FROM sessions s
            JOIN users u ON s.host_id = u.id
            ORDER BY s.id DESC
            """;
        List<String> rows = new ArrayList<>();
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, viewerId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int mySlot = rs.getInt("my_slot");
                    rows.add("{"
                            + "\"id\":" + rs.getInt("id")
                            + ",\"hostId\":" + rs.getInt("host_id")
                            + ",\"hostName\":" + JsonUtil.str(rs.getString("host_name"))
                            + ",\"hostRole\":" + JsonUtil.str(rs.getString("host_role"))
                            + ",\"title\":" + JsonUtil.str(rs.getString("title"))
                            + ",\"topic\":" + JsonUtil.str(rs.getString("topic"))
                            + ",\"scheduledDate\":" + JsonUtil.str(rs.getString("scheduled_date"))
                            + ",\"startTime\":" + JsonUtil.str(rs.getString("start_time"))
                            + ",\"maxSeats\":" + rs.getInt("max_seats")
                            + ",\"bookedCount\":" + rs.getInt("booked_count")
                            + ",\"meetingUrl\":" + JsonUtil.str(rs.getString("meeting_url"))
                            + ",\"description\":" + JsonUtil.str(rs.getString("description"))
                            + ",\"mySlot\":" + mySlot
                            + "}");
                }
            }
        }
        return "[" + String.join(",", rows) + "]";
    }

    public synchronized int bookSeat(int sessionId, int studentId) throws SQLException {
        try (Connection conn = getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement check = conn.prepareStatement(
                        "SELECT slot_number FROM session_bookings WHERE session_id = ? AND student_id = ?")) {
                    check.setInt(1, sessionId);
                    check.setInt(2, studentId);
                    try (ResultSet rs = check.executeQuery()) {
                        if (rs.next()) {
                            conn.rollback();
                            return rs.getInt("slot_number");
                        }
                    }
                }
                int booked;
                int max;
                try (PreparedStatement sps = conn.prepareStatement(
                        "SELECT booked_count, max_seats FROM sessions WHERE id = ?")) {
                    sps.setInt(1, sessionId);
                    try (ResultSet rs = sps.executeQuery()) {
                        if (!rs.next()) {
                            conn.rollback();
                            return -1;
                        }
                        booked = rs.getInt("booked_count");
                        max = rs.getInt("max_seats");
                    }
                }
                if (booked >= max) {
                    conn.rollback();
                    return -1;
                }
                int nextSlot = booked + 1;
                try (PreparedStatement ins = conn.prepareStatement(
                        "INSERT INTO session_bookings (session_id, student_id, slot_number) VALUES (?, ?, ?)")) {
                    ins.setInt(1, sessionId);
                    ins.setInt(2, studentId);
                    ins.setInt(3, nextSlot);
                    ins.executeUpdate();
                }
                try (PreparedStatement upd = conn.prepareStatement(
                        "UPDATE sessions SET booked_count = ? WHERE id = ?")) {
                    upd.setInt(1, nextSlot);
                    upd.setInt(2, sessionId);
                    upd.executeUpdate();
                }
                conn.commit();
                return nextSlot;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    public void deleteSession(int sessionId, int actorId, boolean isAdmin) throws SQLException {
        String sql = isAdmin
                ? "DELETE FROM sessions WHERE id = ?"
                : "DELETE FROM sessions WHERE id = ? AND host_id = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, sessionId);
            if (!isAdmin) ps.setInt(2, actorId);
            ps.executeUpdate();
        }
    }

    // --- Doubts & Replies ---
    public int createDoubt(int authorId, String subject, String title, String body, String refUrl) throws SQLException {
        String sql = "INSERT INTO doubts (author_id, subject, title, body, reference_url, status) VALUES (?, ?, ?, ?, ?, 'open')";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, authorId);
            ps.setString(2, safe(subject));
            ps.setString(3, safe(title));
            ps.setString(4, safe(body));
            ps.setString(5, sanitizeUrl(refUrl));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : -1;
            }
        }
    }

    public String listDoubtsJson() throws SQLException {
        String sql = """
            SELECT d.*, u.name AS author_name, u.role AS author_role,
                   (SELECT COUNT(*) FROM doubt_replies r WHERE r.doubt_id = d.id) AS reply_count
            FROM doubts d
            JOIN users u ON d.author_id = u.id
            ORDER BY d.id DESC
            """;
        List<String> rows = new ArrayList<>();
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add("{"
                        + "\"id\":" + rs.getInt("id")
                        + ",\"authorId\":" + rs.getInt("author_id")
                        + ",\"authorName\":" + JsonUtil.str(rs.getString("author_name"))
                        + ",\"authorRole\":" + JsonUtil.str(rs.getString("author_role"))
                        + ",\"subject\":" + JsonUtil.str(rs.getString("subject"))
                        + ",\"title\":" + JsonUtil.str(rs.getString("title"))
                        + ",\"body\":" + JsonUtil.str(rs.getString("body"))
                        + ",\"referenceUrl\":" + JsonUtil.str(rs.getString("reference_url"))
                        + ",\"status\":" + JsonUtil.str(rs.getString("status"))
                        + ",\"replyCount\":" + rs.getInt("reply_count")
                        + "}");
            }
        }
        return "[" + String.join(",", rows) + "]";
    }

    public String listRepliesJson(int doubtId) throws SQLException {
        String sql = """
            SELECT r.*, u.name AS author_name, u.role AS author_role
            FROM doubt_replies r
            JOIN users u ON r.author_id = u.id
            WHERE r.doubt_id = ?
            ORDER BY r.is_accepted DESC, r.id ASC
            """;
        List<String> rows = new ArrayList<>();
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, doubtId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add("{"
                            + "\"id\":" + rs.getInt("id")
                            + ",\"doubtId\":" + rs.getInt("doubt_id")
                            + ",\"authorName\":" + JsonUtil.str(rs.getString("author_name"))
                            + ",\"authorRole\":" + JsonUtil.str(rs.getString("author_role"))
                            + ",\"body\":" + JsonUtil.str(rs.getString("body"))
                            + ",\"referenceUrl\":" + JsonUtil.str(rs.getString("reference_url"))
                            + ",\"referenceLabel\":" + JsonUtil.str(rs.getString("reference_label"))
                            + ",\"isAccepted\":" + rs.getBoolean("is_accepted")
                            + "}");
                }
            }
        }
        return "[" + String.join(",", rows) + "]";
    }

    public int addReply(int doubtId, int authorId, String body, String refUrl, String refLabel) throws SQLException {
        String sql = "INSERT INTO doubt_replies (doubt_id, author_id, body, reference_url, reference_label) VALUES (?, ?, ?, ?, ?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, doubtId);
            ps.setInt(2, authorId);
            ps.setString(3, safe(body));
            ps.setString(4, sanitizeUrl(refUrl));
            ps.setString(5, safe(refLabel));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : -1;
            }
        }
    }

    public void acceptReply(int doubtId, int replyId, int actorId, boolean isAdmin) throws SQLException {
        try (Connection conn = getConnection()) {
            if (!isAdmin) {
                try (PreparedStatement chk = conn.prepareStatement("SELECT author_id FROM doubts WHERE id = ?")) {
                    chk.setInt(1, doubtId);
                    try (ResultSet rs = chk.executeQuery()) {
                        if (!rs.next() || rs.getInt("author_id") != actorId) return;
                    }
                }
            }
            try (PreparedStatement p1 = conn.prepareStatement("UPDATE doubt_replies SET is_accepted = TRUE WHERE id = ? AND doubt_id = ?");
                 PreparedStatement p2 = conn.prepareStatement("UPDATE doubts SET status = 'resolved' WHERE id = ?")) {
                p1.setInt(1, replyId);
                p1.setInt(2, doubtId);
                p1.executeUpdate();
                p2.setInt(1, doubtId);
                p2.executeUpdate();
            }
        }
    }

    // --- All-Members Community Chat ---
    public int addCommunityMessage(int senderId, String text, String refUrl) throws SQLException {
        String sql = "INSERT INTO community_messages (sender_id, text, reference_url) VALUES (?, ?, ?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, senderId);
            ps.setString(2, safe(text));
            ps.setString(3, sanitizeUrl(refUrl));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : -1;
            }
        }
    }

    public String listCommunityMessagesJson() throws SQLException {
        String sql = """
            SELECT m.*, u.name AS sender_name, u.role AS sender_role
            FROM community_messages m
            JOIN users u ON m.sender_id = u.id
            ORDER BY m.id ASC
            LIMIT 100
            """;
        List<String> rows = new ArrayList<>();
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add("{"
                        + "\"id\":" + rs.getInt("id")
                        + ",\"senderId\":" + rs.getInt("sender_id")
                        + ",\"senderName\":" + JsonUtil.str(rs.getString("sender_name"))
                        + ",\"senderRole\":" + JsonUtil.str(rs.getString("sender_role"))
                        + ",\"text\":" + JsonUtil.str(rs.getString("text"))
                        + ",\"referenceUrl\":" + JsonUtil.str(rs.getString("reference_url"))
                        + "}");
            }
        }
        return "[" + String.join(",", rows) + "]";
    }

    // --- 1-on-1 Connections & Direct Messages ---
    public void createConnection(int requesterId, int recipientId, String topic) throws SQLException {
        if (requesterId == recipientId) return;
        String sql = "INSERT INTO connections (requester_id, recipient_id, topic, status) VALUES (?, ?, ?, 'pending')";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, requesterId);
            ps.setInt(2, recipientId);
            ps.setString(3, safe(topic));
            ps.executeUpdate();
        }
    }

    public void respondConnection(int connId, int recipientId, String status) throws SQLException {
        String clean = "accepted".equalsIgnoreCase(status) ? "accepted" : "declined";
        String sql = "UPDATE connections SET status = ? WHERE id = ? AND recipient_id = ? AND status = 'pending'";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, clean);
            ps.setInt(2, connId);
            ps.setInt(3, recipientId);
            ps.executeUpdate();
        }
    }

    public String listConnectionsJson(int userId) throws SQLException {
        String sql = """
            SELECT c.*, r.name AS req_name, p.name AS rec_name
            FROM connections c
            JOIN users r ON c.requester_id = r.id
            JOIN users p ON c.recipient_id = p.id
            WHERE c.requester_id = ? OR c.recipient_id = ?
            ORDER BY c.id DESC
            """;
        List<String> rows = new ArrayList<>();
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add("{"
                            + "\"id\":" + rs.getInt("id")
                            + ",\"requesterId\":" + rs.getInt("requester_id")
                            + ",\"recipientId\":" + rs.getInt("recipient_id")
                            + ",\"requesterName\":" + JsonUtil.str(rs.getString("req_name"))
                            + ",\"recipientName\":" + JsonUtil.str(rs.getString("rec_name"))
                            + ",\"topic\":" + JsonUtil.str(rs.getString("topic"))
                            + ",\"status\":" + JsonUtil.str(rs.getString("status"))
                            + "}");
                }
            }
        }
        return "[" + String.join(",", rows) + "]";
    }

    public void addDirectMessage(int connId, int senderId, String text) throws SQLException {
        String verifySql = "SELECT id FROM connections WHERE id = ? AND status = 'accepted' AND (requester_id = ? OR recipient_id = ?)";
        try (Connection conn = getConnection(); PreparedStatement vps = conn.prepareStatement(verifySql)) {
            vps.setInt(1, connId);
            vps.setInt(2, senderId);
            vps.setInt(3, senderId);
            try (ResultSet rs = vps.executeQuery()) {
                if (!rs.next()) return;
            }
        }
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("INSERT INTO direct_messages (connection_id, sender_id, text) VALUES (?, ?, ?)")) {
            ps.setInt(1, connId);
            ps.setInt(2, senderId);
            ps.setString(3, safe(text));
            ps.executeUpdate();
        }
    }

    public String listDirectMessagesJson(int connId, int userId) throws SQLException {
        String verifySql = "SELECT id FROM connections WHERE id = ? AND (requester_id = ? OR recipient_id = ?)";
        try (Connection conn = getConnection(); PreparedStatement vps = conn.prepareStatement(verifySql)) {
            vps.setInt(1, connId);
            vps.setInt(2, userId);
            vps.setInt(3, userId);
            try (ResultSet rs = vps.executeQuery()) {
                if (!rs.next()) return "[]";
            }
        }
        String sql = """
            SELECT m.*, u.name AS sender_name
            FROM direct_messages m
            JOIN users u ON m.sender_id = u.id
            WHERE m.connection_id = ?
            ORDER BY m.id ASC
            """;
        List<String> rows = new ArrayList<>();
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, connId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add("{"
                            + "\"id\":" + rs.getInt("id")
                            + ",\"senderId\":" + rs.getInt("sender_id")
                            + ",\"senderName\":" + JsonUtil.str(rs.getString("sender_name"))
                            + ",\"text\":" + JsonUtil.str(rs.getString("text"))
                            + "}");
                }
            }
        }
        return "[" + String.join(",", rows) + "]";
    }

    // --- Java WebRTC Signaling ---
    public synchronized String getSignalJson(int sessionId) throws SQLException {
        String sql = "SELECT * FROM webrtc_signals WHERE session_id = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, sessionId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return "{}";
                return "{"
                        + "\"sessionId\":" + rs.getInt("session_id")
                        + ",\"callerId\":" + rs.getInt("caller_id")
                        + ",\"callerName\":" + JsonUtil.str(rs.getString("caller_name"))
                        + ",\"calleeId\":" + rs.getInt("callee_id")
                        + ",\"calleeName\":" + JsonUtil.str(rs.getString("callee_name"))
                        + ",\"offerSdp\":" + JsonUtil.str(rs.getString("offer_sdp"))
                        + ",\"answerSdp\":" + JsonUtil.str(rs.getString("answer_sdp"))
                        + ",\"callerCandidates\":" + JsonUtil.str(rs.getString("caller_candidates"))
                        + ",\"calleeCandidates\":" + JsonUtil.str(rs.getString("callee_candidates"))
                        + "}";
            }
        }
    }

    public synchronized void saveOffer(int sessionId, int callerId, String callerName, String offerSdp) throws SQLException {
        try (Connection conn = getConnection()) {
            try (PreparedStatement del = conn.prepareStatement("DELETE FROM webrtc_signals WHERE session_id = ?")) {
                del.setInt(1, sessionId);
                del.executeUpdate();
            }
            try (PreparedStatement ins = conn.prepareStatement(
                    "INSERT INTO webrtc_signals (session_id, caller_id, caller_name, offer_sdp, answer_sdp, caller_candidates, callee_candidates) VALUES (?, ?, ?, ?, '', '', '')")) {
                ins.setInt(1, sessionId);
                ins.setInt(2, callerId);
                ins.setString(3, safe(callerName));
                ins.setString(4, safe(offerSdp));
                ins.executeUpdate();
            }
        }
    }

    public synchronized void saveAnswer(int sessionId, int calleeId, String calleeName, String answerSdp) throws SQLException {
        String sql = "UPDATE webrtc_signals SET callee_id = ?, callee_name = ?, answer_sdp = ?, updated_at = CURRENT_TIMESTAMP WHERE session_id = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, calleeId);
            ps.setString(2, safe(calleeName));
            ps.setString(3, safe(answerSdp));
            ps.setInt(4, sessionId);
            ps.executeUpdate();
        }
    }

    public synchronized void appendCandidate(int sessionId, boolean isCaller, String candidateLine) throws SQLException {
        String col = isCaller ? "caller_candidates" : "callee_candidates";
        String sel = "SELECT " + col + " FROM webrtc_signals WHERE session_id = ?";
        String existing = "";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sel)) {
            ps.setInt(1, sessionId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return;
                existing = safe(rs.getString(1));
            }
        }
        String updated = existing.isEmpty() ? candidateLine : existing + "\n" + candidateLine;
        try (Connection conn = getConnection();
             PreparedStatement ups = conn.prepareStatement("UPDATE webrtc_signals SET " + col + " = ? WHERE session_id = ?")) {
            ups.setString(1, updated);
            ups.setInt(2, sessionId);
            ups.executeUpdate();
        }
    }

    public synchronized void clearSignal(int sessionId) throws SQLException {
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM webrtc_signals WHERE session_id = ?")) {
            ps.setInt(1, sessionId);
            ps.executeUpdate();
        }
    }

    public String getStatsJson() throws SQLException {
        int members = countQuery("SELECT COUNT(*) FROM users WHERE role <> 'admin'");
        int requests = countQuery("SELECT COUNT(*) FROM skill_requests");
        int doubts = countQuery("SELECT COUNT(*) FROM doubts");
        int sessions = countQuery("SELECT COUNT(*) FROM sessions");
        return "{\"members\":" + members
                + ",\"requests\":" + requests
                + ",\"doubts\":" + doubts
                + ",\"sessions\":" + sessions + "}";
    }

    private int countQuery(String sql) throws SQLException {
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    private static String sanitizeUrl(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String t = raw.trim();
        if (t.startsWith("https://") || t.startsWith("http://")) return t;
        return "https://" + t;
    }
}
