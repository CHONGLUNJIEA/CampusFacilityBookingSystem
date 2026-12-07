# Deploying CampusFacilityBookingSystem (public access, free)

The site has two halves that must be deployed separately:

| Part | Tool | Cost | URL you get |
|---|---|---|---|
| Frontend (`frontend/`) | Netlify (static hosting) | Free | `https://campus-facility-booking-system.netlify.app` |
| Backend (Java server) | Render (Docker web service) | Free | `https://your-backend.onrender.com` |

After both are deployed, set the backend URL once in `frontend/config.js`, redeploy the frontend, and the site works from **any network in the world** — the lecturer just opens the Netlify link.

---

## Step 1 — Put the project on GitHub

1. Create a free account at github.com, then create a new **public** repository (e.g. `CampusFacilityBookingSystem`).
2. Upload the project. From a terminal on the Mac:

```bash
cd "/Users/wqsor/Documents/WIX1002 Fundamentals of Programming/Group Project (Hackathon)/Hackathon-main"
git init
git add "full backend" frontend
git commit -m "CampusFacilityBookingSystem"
git branch -M main
git remote add origin https://github.com/<YOUR-USERNAME>/CampusFacilityBookingSystem.git
git push -u origin main
```

(You can also drag-and-drop the folders on github.com's web upload page — the `Dockerfile` in `full backend/` must be included.)

⚠️ **Before pushing**: remove `config.txt` (contains your AI API key) and the `data/` folder if you don't want your data public. The backend recreates/reseeds them on start.

## Step 2 — Deploy the Java backend on Render (free)

1. Create a free account at **render.com** (sign in with GitHub).
2. Dashboard → **New +** → **Web Service** → **Build and deploy from a Git repository** → connect your GitHub repo.
3. Settings:
   - **Language / runtime**: Docker (it auto-detects the `Dockerfile` inside `full backend/` — set **Root Directory** to `full backend`)
   - **Instance Type**: Free
   - **Name**: e.g. `campus-facility-backend`
4. Click **Create Web Service** and wait ~5-10 minutes for the build.
5. You get a URL like `https://campus-facility-backend.onrender.com`. Test it: open `https://<your-backend-url>/api/facilities` in a browser — you should see JSON.

Free-tier notes (fine for a hackathon):
- The service **sleeps after ~15 min of inactivity**; the first request then takes ~50 s to wake. Your lecturer should just refresh the page once.
- The `data/` text files reset whenever Render redeploys the service. Data persists across sleep/wake, not across redeploy.
- The backend is currently open to anyone — anyone with the URL can call the API. Acceptable for an assignment demo.

## Step 3 — Deploy the frontend on Netlify (free)

1. Create a free account at **netlify.com** (sign in with GitHub).
2. From the dashboard, drag-and-drop also works, but the cleaner way: **Add new site** → **Import an existing project** → pick your GitHub repo.
3. Settings:
   - **Base directory**: `frontend`
   - **Build command**: leave empty (plain static site)
   - **Publish directory**: `frontend`
4. Click **Deploy**. You get a URL like `https://campus-facility-booking-system.netlify.app`.

## Step 4 — Connect the two (one line)

1. Edit `frontend/config.js` in your repo:

```js
window.APP_CONFIG = { backendUrl: 'https://campus-facility-backend.onrender.com/api' };
```

(use your actual Render URL from Step 2, keeping `/api` at the end)

2. Commit and push. Netlify automatically redeploys.
3. Open your Netlify URL — log in as `S001` (student) or `admin123` (admin) and use everything as normal.

## Sharing with the team / lecturer

Send them only the **Netlify link**. It works on any Wi-Fi, mobile hotspot, or overseas network. Teammates on Windows need nothing installed.

## Video/demo tip

For the hackathon video, you can also show the local run (`java -cp classes api.BookingHttpServer` + `frontend/index.html`) — the deployed site and local site are the same code. Mention that the backend enforces every business rule (credit thresholds, daily caps, penalties) in Java, and the GUI communicates with it over HTTP — this matches the lecturer's requirement that the frontend must use the Java backend for all processing.

## Updating code later

```bash
git add ... && git commit -m "..." && git push
```
Render and Netlify both auto-redeploy on push.
