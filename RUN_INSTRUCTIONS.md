# How to run CampusFacilityBookingSystem

> Just want to run it locally? Follow THIS file. (DEPLOY.md in the repo root covers cloud deployment on Render/Netlify - optional reading for evaluators.)

## Live deployed site (no setup needed)

If anything below fails to run locally, the system is already deployed and
publicly accessible:

- **Website (frontend + AI chat):** https://euphonious-praline-878db0.netlify.app
- **Backend API (health check):** https://campusfacilitybookingsystem-90ad.onrender.com/api/facilities

Log in as student `S001` (any S001–S999 works) or admin password `admin123`.
Note: the free cloud backend sleeps after ~15 minutes idle — if the first
page load is slow, refresh once and wait ~50 seconds.

## Requirements (local run)
- JDK 21 or newer (developed and tested on JDK 25). No Maven/npm needed — the backend uses only JDK APIs.

## Run the backend (Java)
From the `full backend` folder in this repository:

Windows (PowerShell):
```powershell
$sources = Get-ChildItem .\src\main\java -Recurse -Filter *.java | ForEach-Object { $_.FullName }
javac --release 25 -d out $sources
java -cp out api.BookingHttpServer
```
Linux/macOS:
```bash
javac $(find src/main/java -name '*.java') -d out
java -cp out api.BookingHttpServer
```
The server listens on port 8080 and creates/uses `src/main/java/data/*.txt` for persistence.

Optional AI feature: create `config.txt` next to where you start the server with:
```
API_KEY=<your key>
API_URL=https://generativelanguage.googleapis.com/v1beta/openai/chat/completions
MODEL=gemini-3.5-flash-lite
```
Without it, everything still works — the AI assistant replies with a fallback message (AIServiceException is caught). AI prompts/replies are logged to ai_log.txt.

## Run the frontend (web)
Option A — open `frontend/index.html` directly in a browser (set `frontend/config.js` to `window.APP_CONFIG = { backendUrl: null }` so it calls http://localhost:8080).

Option B — serve the folder, e.g. `npx serve frontend`, then open the shown URL.

## Try it
1. Login as student `S001` (or any S001–S999) — password not needed; admin password is `admin123`.
2. Book a facility, check in, or click the 🤖 AI Assistant button and ask: "What facilities are available?"
3. Admin view: mark attendance, adjust credit scores, view AI insights.

