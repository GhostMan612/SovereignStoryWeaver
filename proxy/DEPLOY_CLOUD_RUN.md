# Deploying the proxy to Cloud Run (WO-010)

Stateless container (`proxy/Dockerfile`), PostgreSQL for entitlement/quota
state, Google Cloud TTS upstream, Google ID-token auth for clients and
Pub/Sub OIDC auth for RTDN. **Zero secrets in the image or the repo** -
everything below is injected at deploy time from Secret Manager.

## 1. Prerequisites

- A GCP project with Cloud Run, Cloud SQL (PostgreSQL), Text-to-Speech,
  Secret Manager, and Artifact Registry enabled.
- A Google OAuth **Android client** (for the APK) and the associated
  **web/server client ID** - the Android app sends an ID token whose
  audience is `GOOGLE_OAUTH_CLIENT_ID`.
- A Play Console RTDN **Pub/Sub topic** and a **push subscription** whose
  OIDC audience is the proxy URL (`RTDN_PUBSUB_AUDIENCE`) and whose service
  account is `RTDN_SERVICE_ACCOUNT_EMAIL`.

## 2. Database

```bash
psql "$DATABASE_URL" -f proxy/migrations/001_entitlements.sql
```

`DATABASE_URL` is a standard libpq URL (Cloud SQL Unix socket form works on
Cloud Run, e.g. `postgresql://user:pass@/db?host=/cloudsql/PROJECT:REGION:INSTANCE`).

## 3. Secrets (Secret Manager)

| Env var | Secret | Notes |
|---|---|---|
| `GOOGLE_OAUTH_CLIENT_ID` | OAuth client ID | Audience of client ID tokens |
| `RTDN_PUBSUB_AUDIENCE` | Proxy URL | Audience of the Pub/Sub push OIDC token |
| `RTDN_SERVICE_ACCOUNT_EMAIL` | Service account email | Identity that Pub/Sub signs pushes with |
| `DATABASE_URL` | Postgres DSN | Entitlement store |
| `TTS_PROVIDER` | `google` | `mock` keeps the zero-key local adapter |
| `STORYWEAVER_VOICE_PROFILES` | (optional) path | Defaults to the bundled manifest |

Text-to-Speech credentials come from the Cloud Run service account
(`roles/cloudtexttospeech.user`) via Application Default Credentials - no
key file ever.

## 4. Build & deploy

```bash
# from the repository root
gcloud builds submit --tag us-central1-docker.pkg.dev/PROJECT/REPO/storyweaver-proxy:latest \
  --file proxy/Dockerfile .

gcloud run deploy storyweaver-proxy \
  --image us-central1-docker.pkg.dev/PROJECT/REPO/storyweaver-proxy:latest \
  --region us-central1 \
  --allow-unauthenticated \
  --add-cloudsql-instances PROJECT:REGION:INSTANCE \
  --set-env-vars TTS_PROVIDER=google,RTDN_PUBSUB_AUDIENCE=https://SERVICE.run.app \
  --set-secrets GOOGLE_OAUTH_CLIENT_ID=GOOGLE_OAUTH_CLIENT_ID:latest,RTDN_SERVICE_ACCOUNT_EMAIL=RTDN_SA:latest,DATABASE_URL=DATABASE_URL:latest
```

`--allow-unauthenticated` is required because the app authenticates *inside*
the app (Google ID token), not with Cloud Run IAM. Every metered endpoint
still rejects requests without a valid ID token (401).

## 5. After deploy

- Point the APK release URL at the service: `STORYWEAVER_PROXY_URL` Gradle
  property / `local.properties` / env (release builds refuse non-HTTPS or
  `.invalid` values).
- Configure the Pub/Sub push subscription to the deployed
  `/v1/webhooks/play-rtdn` endpoint with the OIDC token above.
- Verify: `curl -s https://SERVICE/v1/health`.
