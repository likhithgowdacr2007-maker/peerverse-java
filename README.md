# PeerVerse

PeerVerse is a campus peer-learning web application built with Java 17, Maven, and JDBC. Students and faculty can exchange skills, clarify doubts with reference links, chat in real time, and join live video study sessions with QR code links.

## Features
- Student registration, sign-in, and Google Sign-In
- Skill exchange board (`LEARN` / `TEACH`) with LinkedIn and GitHub profile links
- Doubts Q&A with reference links, accepted solutions, and live community / 1-on-1 chat
- Video study sessions with seat booking, built-in video calling, external meeting links, and QR code sharing
- Registered students directory for mentor verification and moderation

## Live App
Open the deployed web service on Render: [https://peerverse-java.onrender.com](https://peerverse-java.onrender.com)

## Run Locally
Requires JDK 17 and Apache Maven:

```bash
mvn compile exec:java
```

Then open `http://localhost:8080` in your browser (or set `PORT=8090` if port `8080` is busy).
