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
psql "$DATABASE_URL" -f proxy/migrations/002_billing.sql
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

**Play Billing verification (`/v1/billing/verify`)** additionally needs the
same service account to reach the Play Developer API:
- Grant it API access in Play Console -> Setup -> API access.
- Optionally set `PLAY_PACKAGE_NAME` (defaults to `com.sovereign.storyweaver`).
- Client product ids are build-time configuration
  (`STORYWEAVER_BILLING_PRODUCT_STANDARD` / `_ULTRA`); empty hides the upgrade
  UI entirely. The client never grants entitlement - the proxy verifies the
  purchase token and binds it to the signed-in Google `sub`.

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
- Verify auth is actually enforced:
  `curl -i https://SERVICE/v1/entitlement` -> `401` (unsigned),
  `curl -i -X POST https://SERVICE/v1/webhooks/play-rtdn -d '{}'` -> `401`
  (unsigned RTDN).

## 6. Common deploy-script mistakes (checked against the code)

- **Env var name:** the RTDN verifier reads exactly
  `RTDN_SERVICE_ACCOUNT_EMAIL` (`proxy/app/auth.py`). A script that sets
  `RTDN_PUBSUB_SERVICE_ACCOUNT` (or any other spelling) leaves the push
  identity unconfigured, so every RTDN push is rejected 401.
- **Build context:** `proxy/Dockerfile` must be built from the **repository
  root** (`gcloud builds submit --file proxy/Dockerfile .`), because it
  copies `proxy/app` and `manifests/voice_profiles.json`. `gcloud run deploy
  --source proxy/` builds with the wrong context and fails.
- **Migration:** run `proxy/migrations/001_entitlements.sql` against the
  database *before* the first request; a commented-out migration leaves the
  service running against an empty schema (500s on the first metered call).
- **Idempotency:** `gcloud iam service-accounts create` / `gcloud secrets
  create` fail on re-run; check-then-create (or `|| true` plus
  `gcloud secrets versions add`) for repeatable deploys.
