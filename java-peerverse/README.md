# PeerVerse — 100% Pure Java 17 Micro-Project

A complete Java 17 + Maven + JDBC + ZXing QR + WebRTC collaborative peer-learning web application.

## Run Locally (Windows / Mac / Linux)
```bash
mvn compile exec:java
```
Then open `http://localhost:8080`.

## Host Online for Free on Render (So It Works on Friends' Phones Without a Terminal)
1. Push the `java-peerverse` folder (with `pom.xml`, `Dockerfile`, and `src/`) to a GitHub repository.
2. On [render.com](https://render.com), click **New + → Web Service**, connect your GitHub repository, choose **Docker** runtime (it uses the included `Dockerfile`), and click **Create Web Service**.
3. Render gives you a live `https://your-app.onrender.com` link that works on every browser and phone!

## Default 1 Administrator Account
- **Email:** `likhithgowdacr2007@gmail.com`
- **Password:** `Admin@123`

## Java OOP Concepts Demonstrated
- **Abstraction:** `abstract class Member` (`com.peerverse.model.Member`)
- **Inheritance:** `Junior`, `Senior`, `Lecturer`, `Admin` extend `Member`
- **Polymorphism:** `badge()` and `canCreateRequestsAndMeetings()` overridden per role
- **Encapsulation:** Private fields + parameterized JDBC DAO methods inside `Database.java`
