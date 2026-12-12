"""Thin metered proxy for SovereignStoryWeaver (WO-006).

Zero keys in the Android APK: all premium TTS/Q&A entitlement decisions live
here. Privacy invariant: logs carry only uid_hash, char_count, voice_tier,
ttfb_ms and cache_hit — never book text, titles, or Q&A transcripts.
"""

import hashlib
import json
import logging
import math
import os
import re
import struct
import time
from collections import OrderedDict
from pathlib import Path
from typing import Iterator, Protocol

from fastapi import Depends, FastAPI, HTTPException, Request
from fastapi.responses import JSONResponse, StreamingResponse
from pydantic import BaseModel, Field

from .auth import (
    AuthError,
    AuthenticatedUser,
    GoogleIdTokenVerifier,
    GoogleRtdnVerifier,
    bearer_token,
)
from .billing import BillingError, GooglePlayBillingVerifier
from .db import EntitlementRepository, build_repository
from .entitlements import (
    QUOTA_EXCEEDED,
    TIER_FREE,
    EntitlementStore,
    quota_state,
    uid_hash,
)
from .tts_google import voice_tier_for

logger = logging.getLogger("storyweaver.proxy")

REFUSAL_TEXT = "That hasn't come up yet in what we've read so far."
MAX_EXCERPT_CHARS = 10_000  # ~2,500 tokens at ~4 chars/token
SAMPLE_RATE = 24_000
# m-07: the narration cache is bounded by count AND total bytes (LRU eviction).
# Each entry is already capped at ~2 min of audio on store (~6 MB); these caps
# bound how many such entries one process can hold.
MAX_NARRATION_CACHE_ENTRIES = 128
MAX_NARRATION_CACHE_BYTES = 64 * 1024 * 1024


def log_event(event: str, uid: str, **fields) -> None:
    """Redacted structured log line: only allow-listed, non-content fields."""
    allowed = {"char_count", "voice_tier", "ttfb_ms", "cache_hit", "quota_state", "tier"}
    safe = {k: v for k, v in fields.items() if k in allowed}
    rendered = " ".join(f"{k}={v}" for k, v in sorted(safe.items()))
    logger.info("%s uid_hash=%s %s", event, uid_hash(uid), rendered)


# ---------------------------------------------------------------------------
# Voice profiles (provider-agnostic ids; concrete vendor ids never leave here)
# ---------------------------------------------------------------------------

_FALLBACK_VOICES = {
    "narrator_warm_baritone",
    "narrator_clear_alto",
    "cast_expressive_tenor",
    "cast_crisp_soprano",
}


def load_voice_profile_ids(explicit_path: str | None = None) -> set[str]:
    candidates = []
    if explicit_path:
        candidates.append(Path(explicit_path))
    env_path = os.environ.get("STORYWEAVER_VOICE_PROFILES")
    if env_path:
        candidates.append(Path(env_path))
    repo_root = Path(__file__).resolve().parents[2]
    candidates.append(repo_root / "manifests" / "voice_profiles.json")
    candidates.append(Path("manifests") / "voice_profiles.json")
    for candidate in candidates:
        try:
            data = json.loads(candidate.read_text(encoding="utf-8"))
            ids = {
                p["voice_profile_id"]
                for p in data.get("profiles", [])
                if isinstance(p, dict) and p.get("voice_profile_id")
            }
            if ids:
                return ids
        except Exception:
            continue
    return set(_FALLBACK_VOICES)


# ---------------------------------------------------------------------------
# Swappable upstream TTS adapters
# ---------------------------------------------------------------------------


class UpstreamTtsAdapter(Protocol):
    def stream_pcm(
        self, text: str, voice_profile_id: str, style: str, tier: str = "STANDARD"
    ) -> Iterator[bytes]:
        """Yield 24 kHz mono PCM16LE chunks for one narration sentence."""
        ...


class LocalMockTtsAdapter:
    """Deterministic zero-key speech-envelope PCM (mirrors the Android
    FakeSineNarrationEngine envelope) for CI/local development."""

    def stream_pcm(
        self, text: str, voice_profile_id: str, style: str, tier: str = "STANDARD"
    ) -> Iterator[bytes]:
        words = max(1, len(text.split()))
        total_ms = int(words * 380)
        total_samples = max(1, total_ms * SAMPLE_RATE // 1000)
        block = bytearray()
        for i in range(total_samples):
            t = i / SAMPLE_RATE
            progress = i / total_samples
            syllable = abs(math.sin(2 * math.pi * 2.2 * t)) ** 0.7
            fade = min(1.0, progress / 0.04, (1.0 - progress) / 0.06)
            fade = max(0.0, min(1.0, fade))
            carrier = (
                math.sin(2 * math.pi * 150 * t) * 0.62
                + math.sin(2 * math.pi * 300 * t + 0.7) * 0.22
                + math.sin(2 * math.pi * 450 * t + 1.9) * 0.08
            )
            value = carrier * syllable * fade * 0.85
            block += struct.pack("<h", int(max(-1.0, min(1.0, value)) * 32767))
            if len(block) >= 8192:
                yield bytes(block)
                block = bytearray()
        if block:
            yield bytes(block)


def build_tts_adapter(explicit=None) -> UpstreamTtsAdapter:
    """TTS_PROVIDER=google -> Google Cloud TTS; anything else (default mock)
    keeps LocalMockTtsAdapter for dev/CI (zero keys, zero network)."""
    if explicit is not None:
        return explicit
    if os.environ.get("TTS_PROVIDER", "mock").lower() == "google":
        from .tts_google import GoogleCloudTtsAdapter

        return GoogleCloudTtsAdapter()
    return LocalMockTtsAdapter()


# ---------------------------------------------------------------------------
# Request schemas
# ---------------------------------------------------------------------------


class NarratePreviewRequest(BaseModel):
    voice_profile_id: str = Field(..., max_length=64)
    style: str = Field(default="CALM", max_length=32)
    text: str = Field(..., min_length=1, max_length=600)


class NarrateStreamRequest(BaseModel):
    uid: str = Field(..., min_length=1, max_length=128)
    text: str = Field(..., min_length=1, max_length=2000)
    voice_profile_id: str = Field(..., min_length=1, max_length=64)
    style: str = Field(default="CALM", max_length=32)


class QaExcerpt(BaseModel):
    text: str = Field(..., min_length=1, max_length=4000)
    start_order: int = Field(..., ge=0)
    end_order: int = Field(..., ge=0)


class QaRequest(BaseModel):
    uid: str = Field(..., min_length=1, max_length=128)
    question: str = Field(..., min_length=1, max_length=500)
    excerpts: list[QaExcerpt] = Field(default_factory=list, max_length=40)
    cursor_order: int = Field(default=0, ge=0)


class RtdnWebhook(BaseModel):
    message_id: str = Field(..., min_length=1, max_length=256)
    uid: str = Field(..., min_length=1, max_length=128)
    event: str = Field(..., min_length=1, max_length=64)


class BillingVerifyRequest(BaseModel):
    purchase_token: str = Field(..., min_length=8, max_length=8192)
    product_id: str = Field(..., min_length=1, max_length=128)


def _extractive_answer(question: str, excerpts: list[QaExcerpt]) -> tuple[str, list[int]]:
    """Closed-world mock QA: answer only from client-supplied excerpts."""
    q_words = {w for w in re.findall(r"[a-z0-9']+", question.lower()) if len(w) > 3}
    best_score = 0
    best_sentence = None
    best_order = None
    for excerpt in excerpts:
        for sentence in re.split(r"(?<=[.!?])\s+", excerpt.text):
            lowered = sentence.lower()
            score = sum(1 for w in q_words if w in lowered)
            if score > best_score:
                best_score = score
                best_sentence = sentence.strip()
                best_order = excerpt.end_order
    if best_sentence is None or best_score == 0:
        return REFUSAL_TEXT, []
    return best_sentence, [best_order]


# ---------------------------------------------------------------------------
# App factory
# ---------------------------------------------------------------------------


def create_app(
    clock=None,
    narration_cap_s: float = 3600.0,
    qa_cap: int = 25,
    tts_adapter=None,
    voice_profiles_path: str | None = None,
    auth_verifier=None,
    rtdn_verifier=None,
    repository: EntitlementRepository | None = None,
    billing_verifier=None,
) -> FastAPI:
    repo = repository or build_repository()
    store = EntitlementStore(
        clock=clock,
        narration_cap_s=narration_cap_s,
        qa_cap=qa_cap,
        repository=repo,
    )
    adapter = build_tts_adapter(tts_adapter)
    voice_ids = load_voice_profile_ids(voice_profiles_path)
    narration_cache: OrderedDict[str, bytes] = OrderedDict()

    app = FastAPI(title="SovereignStoryWeaver Proxy", version="0.3.0")
    app.state.entitlements = store
    app.state.tts_adapter = adapter
    # DI seam (M-02): production verifiers talk to Google; pytest injects
    # deterministic fakes so the suite makes zero network calls.
    app.state.auth_verifier = auth_verifier or GoogleIdTokenVerifier()
    app.state.rtdn_verifier = rtdn_verifier or GoogleRtdnVerifier()
    app.state.billing_verifier = billing_verifier or GooglePlayBillingVerifier()

    def current_user(request: Request) -> AuthenticatedUser:
        try:
            token = bearer_token(request.headers.get("authorization"))
            return request.app.state.auth_verifier.verify(token)
        except AuthError as exc:
            raise HTTPException(status_code=401, detail={"error": "unauthorized"}) from exc

    def require_rtdn_auth(request: Request) -> None:
        try:
            token = bearer_token(request.headers.get("authorization"))
            request.app.state.rtdn_verifier.verify(token)
        except AuthError as exc:
            raise HTTPException(status_code=401, detail={"error": "unauthorized"}) from exc

    @app.get("/v1/health")
    async def health() -> dict:
        return {"status": "ok", "service": "storyweaver-proxy"}

    @app.post("/v1/narrate/preview-check")
    async def narrate_preview_check(req: NarratePreviewRequest) -> dict:
        # Privacy invariant: never log req.text (hash + length only).
        text_hash = hashlib.sha256(req.text.encode("utf-8")).hexdigest()[:12]
        logger.info("narrate_check char_count=%d hash=%s", len(req.text), text_hash)
        if not req.voice_profile_id:
            raise HTTPException(status_code=400, detail="Missing voice_profile_id")
        # m-14: validate against the same allowlist /v1/narrate/stream uses.
        if req.voice_profile_id not in voice_ids:
            raise HTTPException(status_code=400, detail={"error": "unknown_voice"})
        return {"accepted": True, "char_count": len(req.text), "voice_profile_id": req.voice_profile_id}

    @app.get("/v1/entitlement")
    async def entitlement(user: AuthenticatedUser = Depends(current_user)) -> dict:
        # m-15: uid is the durable Google `sub`, never ANDROID_ID.
        snap = store.snapshot(user.uid)
        log_event("entitlement", user.uid, tier=snap["tier"])
        return snap

    @app.post("/v1/narrate/stream")
    async def narrate_stream(
        req: NarrateStreamRequest, user: AuthenticatedUser = Depends(current_user)
    ):
        if req.voice_profile_id not in voice_ids:
            log_event("narrate_reject_unknown_voice", user.uid, char_count=len(req.text))
            raise HTTPException(status_code=400, detail={"error": "unknown_voice"})
        tier = store.effective_tier(user.uid)
        if tier == TIER_FREE:
            log_event("narrate_reject_free", user.uid, char_count=len(req.text), tier=tier)
            raise HTTPException(status_code=403, detail={"error": "tier_free", "tier": tier})
        # m-08: reserve the estimated seconds atomically under the lock BEFORE
        # generation. The old check-then-charge let parallel requests each see
        # quota OK and all charge afterwards, overshooting the daily cap.
        # Charging stays estimate-based (as before); only the race is closed.
        est_seconds = max(1.0, len(req.text) / 15.0)
        reserved = store.try_charge_narration(user.uid, est_seconds)
        if reserved is None:
            log_event("narrate_reject_quota", user.uid, char_count=len(req.text), tier=tier, quota_state=QUOTA_EXCEEDED)
            return JSONResponse(
                status_code=429,
                content={"error": "quota_exceeded", "quota_state": QUOTA_EXCEEDED, "tier": tier},
            )

        cache_key = hashlib.sha256(
            f"{req.voice_profile_id}|{req.style}|{req.text}".encode("utf-8")
        ).hexdigest()
        started = time.monotonic()
        cache_hit = cache_key in narration_cache
        if cache_hit:
            narration_cache.move_to_end(cache_key)
            pcm = narration_cache[cache_key]
        else:
            try:
                pcm = b"".join(adapter.stream_pcm(req.text, req.voice_profile_id, req.style, voice_tier_for(tier)))
            except RuntimeError:
                # Upstream failed after reservation: refund, so a 503 costs nothing.
                store.refund_narration(user.uid, est_seconds)
                log_event("narrate_upstream_error", user.uid, char_count=len(req.text), tier=tier)
                raise HTTPException(status_code=503, detail={"error": "upstream_unavailable"})
            if len(pcm) <= 6_000_000:  # bound cache growth (~2 min of audio)
                narration_cache[cache_key] = pcm
                # m-07: LRU eviction by count and total bytes.
                while (
                    len(narration_cache) > MAX_NARRATION_CACHE_ENTRIES
                    or sum(len(v) for v in narration_cache.values()) > MAX_NARRATION_CACHE_BYTES
                ):
                    narration_cache.popitem(last=False)
        ttfb_ms = int((time.monotonic() - started) * 1000)

        after = store.snapshot(user.uid)
        log_event(
            "narrate",
            user.uid,
            char_count=len(req.text),
            voice_tier=tier,
            ttfb_ms=ttfb_ms,
            cache_hit=str(cache_hit).lower(),
            quota_state=after["narration_quota_state"],
        )

        def chunks() -> Iterator[bytes]:
            for offset in range(0, len(pcm), 8192):
                yield pcm[offset : offset + 8192]

        return StreamingResponse(
            chunks(),
            media_type="audio/L16",
            headers={
                "X-Audio-Rate": str(SAMPLE_RATE),
                "X-Cache-Hit": str(cache_hit).lower(),
                "X-Voice-Tier": tier,
                "X-Quota-State": after["narration_quota_state"],
            },
        )

    @app.post("/v1/qa")
    async def qa(
        req: QaRequest, user: AuthenticatedUser = Depends(current_user)
    ):
        total_chars = sum(len(e.text) for e in req.excerpts)
        if total_chars > MAX_EXCERPT_CHARS:
            log_event("qa_reject_excerpt_cap", user.uid, char_count=len(req.question))
            raise HTTPException(status_code=413, detail={"error": "excerpts_too_large"})
        # M-06: the proxy is the trust boundary — verify every excerpt against
        # the cursor BEFORE charging quota. The client already gates excerpts
        # in SQL, but a buggy/tampered/future client must not be able to make
        # the (real, one-day) upstream answer from text past the cursor.
        for excerpt in req.excerpts:
            if excerpt.start_order > excerpt.end_order:
                log_event("qa_reject_excerpt_range", user.uid, char_count=len(req.question))
                raise HTTPException(status_code=400, detail={"error": "invalid_excerpt_range"})
            if excerpt.end_order > req.cursor_order:
                log_event("qa_reject_excerpt_beyond_cursor", user.uid, char_count=len(req.question))
                raise HTTPException(status_code=400, detail={"error": "excerpt_beyond_cursor"})
        tier = store.effective_tier(user.uid)
        if tier == TIER_FREE:
            log_event("qa_reject_free", user.uid, char_count=len(req.question), tier=tier)
            raise HTTPException(status_code=403, detail={"error": "tier_free", "tier": tier})
        started = time.monotonic()
        spoken_text, cited_orders = _extractive_answer(req.question, req.excerpts)
        # m-09: a refusal costs no turn. Charge only when the mock actually
        # answers; the old order charged before computing the answer.
        if spoken_text == REFUSAL_TEXT:
            snap = store.snapshot(user.uid)
            log_event(
                "qa",
                user.uid,
                char_count=len(req.question),
                voice_tier=tier,
                ttfb_ms=int((time.monotonic() - started) * 1000),
                cache_hit="false",
                quota_state=snap["qa_quota_state"],
            )
            return {
                "spoken_text": spoken_text,
                "cited_orders": cited_orders,
                "tier": tier,
                "qa_quota_state": snap["qa_quota_state"],
            }
        charged = store.try_charge_qa(user.uid)
        if charged is None:
            log_event("qa_reject_quota", user.uid, char_count=len(req.question), tier=tier, quota_state=QUOTA_EXCEEDED)
            return JSONResponse(
                status_code=429,
                content={"error": "quota_exceeded", "quota_state": QUOTA_EXCEEDED, "tier": tier},
            )
        ttfb_ms = int((time.monotonic() - started) * 1000)
        log_event(
            "qa",
            user.uid,
            char_count=len(req.question),
            voice_tier=tier,
            ttfb_ms=ttfb_ms,
            cache_hit="false",
            quota_state=charged["qa_quota_state"],
        )
        return {
            "spoken_text": spoken_text,
            "cited_orders": cited_orders,
            "tier": tier,
            "qa_quota_state": charged["qa_quota_state"],
        }

    @app.post("/v1/billing/verify")
    async def billing_verify(
        req: BillingVerifyRequest, user: AuthenticatedUser = Depends(current_user)
    ) -> dict:
        # The proxy verifies the purchase token with ITS Play credentials;
        # the client never grants entitlement itself.
        try:
            verified = app.state.billing_verifier.verify(req.purchase_token, req.product_id)
        except BillingError:
            log_event("billing_reject", user.uid)
            raise HTTPException(status_code=400, detail={"error": "invalid_purchase"})
        if not verified.grants_access:
            log_event("billing_reject_inactive", user.uid)
            raise HTTPException(
                status_code=402, detail={"error": "subscription_not_active"}
            )
        store.snapshot(user.uid)  # ensure the account row exists (FK)
        token_hash = hashlib.sha256(req.purchase_token.encode("utf-8")).hexdigest()
        if not repo.bind_purchase_token(uid_hash(user.uid), token_hash, req.product_id):
            # Replayed token from another account: never transfer entitlement.
            log_event("billing_reject_conflict", user.uid)
            raise HTTPException(
                status_code=409,
                detail={"error": "purchase_bound_to_another_account"},
            )
        snap = store.set_subscription(
            user.uid,
            in_grace=verified.in_grace,
            grace_until=verified.expiry_time_ms / 1000.0,
        )
        log_event("billing_verified", user.uid, tier=snap["tier"])
        return snap

    @app.post("/v1/webhooks/play-rtdn")
    async def play_rtdn(
        req: RtdnWebhook, request: Request, _: None = Depends(require_rtdn_auth)
    ):
        applied, snap = store.apply_rtdn(req.uid, req.message_id, req.event)
        log_event(
            "rtdn",
            req.uid,
            tier=snap["tier"],
            quota_state="duplicate" if not applied else "applied",
        )
        return {"applied": applied, "duplicate": not applied, "tier": snap["tier"]}

    return app


app = create_app()
