---
name: testing-car-rental-auth
description: How to run and end-to-end test the Luxe Rentals auth flow (Spring Boot backend + React/Vite frontend + MongoDB), including how to obtain password-reset tokens locally.
---

# Testing the Car Rental auth flow locally

## Services
1. MongoDB: `docker run -d --name mongo -p 27017:27017 mongo:7` (db `carrental`, created on first write).
2. Backend (repo `car-rental-backend`, Java 17):
   - `EXPOSE_RESET_TOKEN=true mvn spring-boot:run` (or `mvn -q -DskipTests package && EXPOSE_RESET_TOKEN=true java -jar target/car-rental-backend-1.0.0.jar`).
   - `src/main/resources/application.properties` is committed with env-var defaults (`MONGODB_URI`, `JWT_SECRET`, `CORS_ALLOWED_ORIGINS`, `FRONTEND_URL`, `EXPOSE_RESET_TOKEN`, `RESET_TOKEN_TTL_MINUTES`).
   - `jwt.secret` must be >= 32 chars or the app refuses to start (JwtConfig).
   - Port 8080; check for an already-running instance (`ss -ltnp | grep 8080`) before starting a second one.
3. Frontend (repo `car-rental-frontend`, node 20): `npm install && npm run dev` → http://127.0.0.1:5173, defaults to API `http://localhost:8080/api` (override with `VITE_API_URL`).

## Getting a password reset token (no mail server)
- With `EXPOSE_RESET_TOKEN=true`, `POST /api/auth/forgot-password` returns `resetToken` in JSON, and in DEV the frontend logs the full link to the browser console: `[dev] password reset link: .../reset-password?token=...`.
- The token is also always printed in the backend log; extract with:
  `grep -ao 'reset-password?token=[A-Za-z0-9_-]*' /tmp/backend.log | tail -1`
- Tokens are SHA-256 hashed, single-use, and expire (default 30 min).

## UI paths
- `/register`, `/login`, `/forgot-password`, `/reset-password?token=...`, protected `/dashboard` (redirects to `/login` when logged out).
- Session lives in `localStorage` (`token`, `user`); on load the app validates it with `GET /auth/me` and clears it if the server rejects it.

## Gotchas
- Typing long URLs into Chrome's omnibox with xdotool can drop characters and Chrome may inline-autocomplete a previous URL. Always zoom on the address bar to verify the URL before pressing Enter, and press `Delete` after typing to kill the autocompleted suffix.
- The register form's email input is `type="email"`, so browser-native validation blocks obviously invalid values; use something like `abc@abc` to exercise the app's own "Please enter a valid email" message.
- Expected DEV console noise: `[api] <METHOD> <url> failed: <status>` logs for intentional failures and React Router v7 future-flag warnings.

## Devin Secrets Needed
None — everything runs locally with default dev config.
