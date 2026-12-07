# Deploying CampusFacilityBookingSystem (public access, free)

The site has two halves that must be deployed separately:

| Part | Tool | Cost | Current URL |
|---|---|---|---|
| Frontend (`frontend/`) | Netlify (static hosting) | Free | https://euphonious-praline-878db0.netlify.app |
| Backend (Java server) | Render (Docker web service) | Free | https://campusfacilitybookingsystem-90ad.onrender.com |

After both are deployed, set the backend URL once in `frontend/config.js`, redeploy the frontend, and the site works from **any network in the world** — the lecturer just opens the Netlify link.

> **Current deployment (Dec 2026)**: both services are live. The Netlify
> frontend is a Netlify Drop deploy owned by Chong Lun Jiea's account; the
> Render backend reads the AI service configuration from environment
> variables. See "AI configuration" below before redeploying the backend.

---

## Step 1 — Put the project on GitHub

1. Create a free account at github.com, then create a new **public** repository (e.g. `CampusFacilityBookingSystem`).
2. Push the project:

```bash
git init
git add "full backend" frontend netlify.toml
git commit -m "CampusFacilityBookingSystem"
git branch -M main
git remote add origin https://github.com/<YOUR-USERNAME>/CampusFacilityBookingSystem.git
git push -u origin main
```

(The `Dockerfile` in `full backend/` must be included — Render builds from it.)

⚠️ **Before pushing**: never commit `config.txt` (contains your AI API key).
It is git-ignored at both `full backend/config.txt` and
`full backend/src/main/java/config.txt`. The `data/` folder is also ignored;
the backend recreates/reseeds it on start.

## Step 2 — Deploy the Java backend on Render (free)

1. Create a free account at **render.com** (sign in with GitHub).
2. Dashboard → **New +** → **Web Service** → **Build and deploy from a Git repository** → connect your GitHub repo.
3. Settings:
   - **Language / runtime**: Docker (it auto-detects the `Dockerfile` inside `full backend/` — set **Root Directory** to `full backend`, exactly that name with the space)
   - **Instance Type**: Free
   - **Name**: e.g. `campus-facility-backend`
4. Click **Create Web Service** and wait ~5-10 minutes for the build.
5. You get a URL like `https://<name>.onrender.com`. Test it: open `https://<your-backend-url>/api/facilities` in a browser — you should see JSON.

> **Common failure**: "failed to read dockerfile: no such file or directory"
> means **Root Directory** is empty or misspelled. It must be exactly
> `full backend`. Note the service URL changes if you ever delete and
> recreate the service — update `frontend/config.js` when that happens.

### AI configuration (required for the AI chat)

The AI booking assistant (`POST /api/ai-chat`) needs an OpenAI-compatible
chat endpoint. The server reads configuration in this order:

1. **`config.txt`** in the server's working directory (used for local runs),
   with entries `API_KEY`, `API_URL`, `MODEL`.
2. **Environment variables** `API_KEY`, `API_URL`, `MODEL` (used on Render —
   you cannot upload a secret file there).

On Render: **Environment** tab → add the three variables → Save (this
triggers a redeploy). Any OpenAI-compatible provider works, e.g. Google
Gemini's OpenAI-compatible endpoint:

```
API_KEY=<your key>
API_URL=https://generativelanguage.googleapis.com/v1beta/openai/chat/completions
MODEL=gemini-3.5-flash-lite
```

If the key or connection is unavailable, `AIHelper` throws
`AIServiceException`, the endpoint returns a clear fallback reply, and every
prompt/reply is appended to `ai_log.txt`.

Free-tier notes (fine for a hackathon):
- The service **sleeps after ~15 min of inactivity**; the first request then takes ~50 s to wake. Your lecturer should just refresh the page once.
- The `data/` text files reset whenever Render redeploys the service. Data persists across sleep/wake, not across redeploy.
- The backend is currently open to anyone — anyone with the URL can call the API. Acceptable for an assignment demo.

## Step 3 — Deploy the frontend on Netlify (free)

Two ways, both work:

**Option A — Git-connected (auto-deploys on push)**

1. Netlify dashboard → **Add new site** → **Import an existing project** → GitHub.
2. If your repo doesn't appear: GitHub → Settings → Applications → Netlify → set **Repository access** to include it (a collaborator can do this for a repo owned by a teammate; otherwise fork the repo to your own account first).
3. Settings:
   - **Branch**: `main`
   - **Base directory**: `frontend`
   - **Build command**: leave empty (plain static site)
   - **Publish directory**: `frontend`
4. The `netlify.toml` at the repo root sets the same values and overrides the UI, so either way the deploy is correct.

**Option B — Netlify Drop (instant, no Git)**

1. Zip the contents of `frontend/` (not the folder itself).
2. Go to app.netlify.com/drop and drop the zip. The site deploys in seconds.
3. In the project's **Share/Change who can see it** dialog, choose **Public** — Drop sites are private by default.
4. Later changes require dropping the zip again (or linking Git via **Site configuration → Link repository**).

> When the frontend HTML changes (e.g. `styles.css`), bump the version query
> in `index.html` (`styles.css?v=2`) so visitors' browsers fetch the fresh
> file instead of a cached copy.

## Step 4 — Connect the two (one line)

1. Edit `frontend/config.js` in your repo:

```js
window.APP_CONFIG = { backendUrl: 'https://<your-backend>.onrender.com/api' };
```

(use your actual Render URL, keeping `/api` at the end; use `null` to make the frontend call `localhost:8080` during local development)

2. Commit and push. Netlify automatically redeploys if Git-connected; for a Drop deploy, re-drop the zip.
3. Open your Netlify URL — log in as `S001` (student) or `admin123` (admin) and use everything as normal.

## Sharing with the team / lecturer

Send them only the **Netlify link**. It works on any Wi-Fi, mobile hotspot, or overseas network. Teammates on Windows need nothing installed. Agree within the team which Netlify site is the official submission link — old sites may still point at retired backend URLs.

## Video/demo tip

For the hackathon video, you can also show the local run (`java -cp out api.BookingHttpServer` from `full backend/` + `frontend/index.html`) — the deployed site and local site are the same code. Mention that the backend enforces every business rule (credit thresholds, daily caps, penalties) in Java, and the GUI communicates with it over HTTP — this matches the lecturer's requirement that the frontend must use the Java backend for all processing.

Before a demo: open the site once and refresh — the Render free tier needs ~50 s to wake after 15 minutes idle.

## Updating code later

```bash
git add ... && git commit -m "..." && git push
```

Render auto-redeploys on push (and re-reads its environment variables).
Netlify auto-redeploys only if the site is Git-connected; a Drop deploy must
be re-dropped.
