# FamilyGuard — Child Safety Companion

Family-safe parental monitoring kit: an Android **child companion app** (Kotlin +
Jetpack Compose) that reports check-ins, app usage and location to a small
**Node.js backend**, with a **Telegram admin bot** for alerts, remote commands
and signed APK delivery.

## Layout

| Path | What it is |
| --- | --- |
| `child-app/` | Android child companion (check-ins, app usage, updates, kiosk-lite) |
| `parent-app/` | Android parent dashboard (alerts, location, screen time, remote) |
| `API.md` | Backend API contract (REST + WS) |
| `backend/` | Express server: REST API, JWT admin auth, Telegram bot, APK host |
| `.github/workflows/` | CI: builds the child debug APK on every push to `main` |
| `Dockerfile` / `nixpacks.toml` / `docker-compose.yml` | Deployment configs |

## Build (child app)

```bash
cd child-app
gradle assembleDebug        # JDK 17, AGP 8.x
```

CI does exactly this on every push — the APK lands in the workflow artifacts.

## Backend

```bash
cd backend
npm install
npm start                   # PORT=8080 by default
```

## Configuration (env only — nothing hardcoded)

| Var | Used by | Purpose |
| --- | --- | --- |
| `TELEGRAM_BOT_TOKEN` | backend | Telegram admin bot |
| `TELEGRAM_ADMIN_ID` | backend | Who may command the bot |
| `JWT_SECRET` | backend | Optional pin; else random, stored in `data/jwt.secret` |
| `MONGODB_URI` | backend | Optional; file-store fallback exists |
| `KS_PASS` | child-app (release) | Password for your own signing keystore |

## Signing note

The release keystore is **not** published. `child-app/app/build.gradle` signs
with `keystore/familyguard.keystore` when that file exists (drop your own next
to the repo, set `KS_PASS`), otherwise builds fall back to the default debug
keystore — CI builds work unchanged.

## Security

Private mirror of a personal deployment. Live bot tokens, admin IDs and the
signing key are intentionally excluded — configure them via environment.
