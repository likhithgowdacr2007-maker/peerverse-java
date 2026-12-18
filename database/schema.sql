-- PeerVerse Relational Database Schema (MySQL 8 / H2 compatible)
CREATE DATABASE IF NOT EXISTS peerlearn_db;
USE peerlearn_db;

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
);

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
);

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
);

CREATE TABLE IF NOT EXISTS session_bookings (
    id INT AUTO_INCREMENT PRIMARY KEY,
    session_id INT NOT NULL,
    student_id INT NOT NULL,
    slot_number INT NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (session_id, student_id)
);

CREATE TABLE IF NOT EXISTS doubts (
    id INT AUTO_INCREMENT PRIMARY KEY,
    author_id INT NOT NULL,
    subject VARCHAR(80) NOT NULL,
    title VARCHAR(200) NOT NULL,
    body VARCHAR(2000) NOT NULL,
    reference_url VARCHAR(400) DEFAULT '',
    status VARCHAR(20) DEFAULT 'open',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS doubt_replies (
    id INT AUTO_INCREMENT PRIMARY KEY,
    doubt_id INT NOT NULL,
    author_id INT NOT NULL,
    body VARCHAR(2000) NOT NULL,
    reference_url VARCHAR(400) DEFAULT '',
    reference_label VARCHAR(100) DEFAULT '',
    is_accepted BOOLEAN DEFAULT FALSE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS community_messages (
    id INT AUTO_INCREMENT PRIMARY KEY,
    sender_id INT NOT NULL,
    text VARCHAR(1200) NOT NULL,
    reference_url VARCHAR(400) DEFAULT '',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS connections (
    id INT AUTO_INCREMENT PRIMARY KEY,
    requester_id INT NOT NULL,
    recipient_id INT NOT NULL,
    topic VARCHAR(160) NOT NULL,
    status VARCHAR(20) DEFAULT 'pending',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS direct_messages (
    id INT AUTO_INCREMENT PRIMARY KEY,
    connection_id INT NOT NULL,
    sender_id INT NOT NULL,
    text VARCHAR(1200) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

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
);
