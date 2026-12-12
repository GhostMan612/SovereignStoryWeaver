"""WO-006 proxy gates: trial lifecycle, quota states, RTDN idempotency,
redacted logging, and /v1/narrate/stream + /v1/qa mock contracts."""

import logging

import pytest
from fastapi.testclient import TestClient

from app.auth import AuthError, AuthenticatedUser
from app.db import SqliteEntitlementRepository
from app.entitlements import EntitlementStore
from app.main import create_app

DAY = 86400

# WO-010: every metered endpoint now requires a Google ID token and the RTDN
# webhook requires a Pub/Sub OIDC token. Tests inject deterministic verifiers
# (zero network) and send one valid bearer token through this wrapper.
AUTH = {"Authorization": "Bearer test-token"}


class FakeIdTokenVerifier:
    TOKENS = {"test-token": "user-1", "other-token": "user-2"}

    def verify(self, token):
        uid = self.TOKENS.get(token)
        if uid is None:
            raise AuthError("bad token")
        return AuthenticatedUser(uid=uid)


class FakeRtdnVerifier:
    def verify(self, token):
        if token != "test-token":
            raise AuthError("bad RTDN token")


def make_app(**kwargs):
    kwargs.setdefault("auth_verifier", FakeIdTokenVerifier())
    kwargs.setdefault("rtdn_verifier", FakeRtdnVerifier())
    return create_app(**kwargs)


class AuthedClient:
    """TestClient that attaches the bearer token unless a test overrides it."""

    def __init__(self, client):
        self._client = client

    def get(self, *args, **kwargs):
        kwargs.setdefault("headers", AUTH)
        return self._client.get(*args, **kwargs)

    def post(self, *args, **kwargs):
        kwargs.setdefault("headers", AUTH)
        return self._client.post(*args, **kwargs)


class FakeClock:
    def __init__(self, start=1_700_000_000.0):
        self.now = start

    def __call__(self):
        return self.now

    def advance_days(self, days):
        self.now += days * DAY


@pytest.fixture()
def clock():
    return FakeClock()


@pytest.fixture()
def client(clock):
    return AuthedClient(TestClient(make_app(clock=clock)))


def entitlement(client, uid="user-1"):
    r = client.get("/v1/entitlement", params={"uid": uid})
    assert r.status_code == 200
    return r.json()


def test_trial_starts_on_first_contact(client):
    snap = entitlement(client)
    assert snap["tier"] == "TRIAL_ACTIVE"
    assert snap["trial_days_remaining"] == 10
    assert snap["narration_quota_state"] == "OK"
    assert snap["qa_quota_state"] == "OK"
    assert snap["uid_hash"] and "user-1" not in str(snap)


def test_trial_counts_down_and_expires(clock, client):
    assert entitlement(client)["trial_days_remaining"] == 10
    clock.advance_days(9)
    snap = entitlement(client)
    assert snap["tier"] == "TRIAL_ACTIVE"
    assert snap["trial_days_remaining"] == 1
    clock.advance_days(1)
    snap = entitlement(client)
    assert snap["tier"] == "FREE_READER"
    assert snap["trial_days_remaining"] == 0


def test_quota_transitions_ok_warn_exceeded(clock):
    # Tiny cap (10 s of narration) so a few short utterances cross thresholds.
    client = AuthedClient(TestClient(make_app(clock=clock, narration_cap_s=10.0)))
    entitlement(client)  # start trial

    def narrate(text):
        return client.post(
            "/v1/narrate/stream",
            json={"uid": "user-1", "text": text, "voice_profile_id": "narrator_warm_baritone"},
        )

    # ~75 chars ≈ 5 s → 50% used → still OK.
    r = narrate("x" * 75)
    assert r.status_code == 200
    assert entitlement(client)["narration_quota_state"] == "OK"

    # Another ~75 chars → ~100% (10 s) → next request EXCEEDED.
    r = narrate("y" * 75)
    assert r.status_code == 200
    snap = entitlement(client)
    assert snap["narration_quota_state"] == "EXCEEDED"

    r = narrate("z" * 30)
    assert r.status_code == 429
    assert r.json()["quota_state"] == "EXCEEDED"


@pytest.mark.parametrize("days,expected", [(8, "WARN_80"), (9, "OK")])
def test_quota_warn_band(days, expected, clock):
    # WARN_80 begins at >=80% of cap; verify via direct charge sizes instead:
    client = AuthedClient(TestClient(make_app(clock=clock, narration_cap_s=10.0)))
    entitlement(client)
    # 60 chars ≈ 4 s (40%) then 45 chars ≈ 3 s (70%) then 30 chars ≈ 2 s (90%)
    for text in ("a" * 60, "b" * 45):
        assert client.post(
            "/v1/narrate/stream",
            json={"uid": "u", "text": text, "voice_profile_id": "narrator_warm_baritone"},
        ).status_code == 200
    state = entitlement(client, uid="u")["narration_quota_state"]
    # 7 s of 10 s used = 70% → OK; one more pushes into WARN_80.
    if expected == "WARN_80":
        assert client.post(
            "/v1/narrate/stream",
            json={"uid": "u", "text": "c" * 30, "voice_profile_id": "narrator_warm_baritone"},
        ).status_code == 200
        assert entitlement(client, uid="u")["narration_quota_state"] == "WARN_80"
    else:
        assert state == "OK"


def test_rtdn_idempotent_by_message_id(client):
    def post(msg_id, event):
        return client.post(
            "/v1/webhooks/play-rtdn",
            json={"message_id": msg_id, "uid": "user-1", "event": event},
        ).json()

    body = post("msg-1", "SUBSCRIBED")
    assert body["applied"] is True
    assert body["tier"] == "PREMIUM_ACTIVE"

    # Same message_id with a DIFFERENT event must be ignored (dedupe).
    body = post("msg-1", "CANCELED")
    assert body["applied"] is False
    assert body["duplicate"] is True
    assert entitlement(client)["tier"] == "PREMIUM_ACTIVE"

    body = post("msg-2", "CANCELED")
    assert body["applied"] is True
    assert body["tier"] == "GRACE_PERIOD"


def test_narrate_stream_contract_and_unknown_voice(client):
    entitlement(client)
    r = client.post(
        "/v1/narrate/stream",
        json={
            "uid": "user-1",
            "text": "The lighthouse keeper lit the lamp at dusk.",
            "voice_profile_id": "narrator_warm_baritone",
            "style": "CALM",
        },
    )
    assert r.status_code == 200
    assert r.headers["X-Audio-Rate"] == "24000"
    assert r.headers["X-Cache-Hit"] == "false"
    assert len(r.content) > 0 and len(r.content) % 2 == 0  # PCM16 samples

    r2 = client.post(
        "/v1/narrate/stream",
        json={"uid": "user-1", "text": "Again please now.", "voice_profile_id": "narrator_warm_baritone"},
    )
    # Different text → still a miss; repeat of first text → hit.
    r3 = client.post(
        "/v1/narrate/stream",
        json={
            "uid": "user-1",
            "text": "The lighthouse keeper lit the lamp at dusk.",
            "voice_profile_id": "narrator_warm_baritone",
            "style": "CALM",
        },
    )
    assert r3.headers["X-Cache-Hit"] == "true"
    assert r3.content == r.content

    bad = client.post(
        "/v1/narrate/stream",
        json={"uid": "user-1", "text": "Hello.", "voice_profile_id": "nope_voice"},
    )
    assert bad.status_code == 400


def test_free_reader_cannot_narrate_or_ask(clock, client):
    entitlement(client)
    clock.advance_days(11)  # trial expired
    r = client.post(
        "/v1/narrate/stream",
        json={"uid": "user-1", "text": "Hello there friend.", "voice_profile_id": "narrator_warm_baritone"},
    )
    assert r.status_code == 403
    r = client.post(
        "/v1/qa",
        json={"uid": "user-1", "question": "Who lit the lamp?", "excerpts": [], "cursor_order": 5},
    )
    assert r.status_code == 403


def test_qa_closed_world_grounded_and_refusal(client):
    entitlement(client)
    excerpts = [
        {
            "text": "Elena Voss arrived at the lighthouse archive. She lit the desk lamp before touching a book.",
            "start_order": 0,
            "end_order": 3,
        },
        {
            "text": "Bram Hale had kept the archive since the harbour fire.",
            "start_order": 4,
            "end_order": 6,
        },
    ]
    r = client.post(
        "/v1/qa",
        json={"uid": "user-1", "question": "Who lit the desk lamp?", "excerpts": excerpts, "cursor_order": 6},
    )
    assert r.status_code == 200
    body = r.json()
    assert "lamp" in body["spoken_text"].lower()
    assert body["cited_orders"] == [3]

    # No overlap with excerpts → closed-world refusal with no citations.
    r = client.post(
        "/v1/qa",
        json={
            "uid": "user-1",
            "question": "What is the emberglass key?",
            "excerpts": excerpts,
            "cursor_order": 6,
        },
    )
    body = r.json()
    assert body["spoken_text"] == "That hasn't come up yet in what we've read so far."
    assert body["cited_orders"] == []


def test_qa_excerpt_cap_rejected(client):
    entitlement(client)
    big = [{"text": "x" * 4000, "start_order": 0, "end_order": 1}] * 3  # 12000 chars
    r = client.post(
        "/v1/qa",
        json={"uid": "user-1", "question": "Anything?", "excerpts": big, "cursor_order": 1},
    )
    assert r.status_code == 413


def test_qa_excerpt_beyond_cursor_rejected_without_charge(client):
    # M-06: the server must verify excerpts against cursor_order — an excerpt
    # ending past the cursor is a 400 and must not cost a Q&A turn.
    entitlement(client)
    payload = {
        "uid": "user-1",
        "question": "Who lit the lamp?",
        "excerpts": [{"text": "Elena lit the lamp.", "start_order": 0, "end_order": 99}],
        "cursor_order": 6,
    }
    r = client.post("/v1/qa", json=payload)
    assert r.status_code == 400
    assert r.json()["detail"]["error"] == "excerpt_beyond_cursor"
    assert entitlement(client)["qa_turns_used_today"] == 0


def test_qa_excerpt_reversed_range_rejected_without_charge(client):
    entitlement(client)
    payload = {
        "uid": "user-1",
        "question": "Who lit the lamp?",
        "excerpts": [{"text": "Elena lit the lamp.", "start_order": 5, "end_order": 2}],
        "cursor_order": 6,
    }
    r = client.post("/v1/qa", json=payload)
    assert r.status_code == 400
    assert r.json()["detail"]["error"] == "invalid_excerpt_range"
    assert entitlement(client)["qa_turns_used_today"] == 0


def test_qa_excerpt_exactly_at_cursor_accepted(client):
    entitlement(client)
    r = client.post(
        "/v1/qa",
        json={
            "uid": "user-1",
            "question": "Who lit the lamp?",
            "excerpts": [{"text": "Elena lit the lamp.", "start_order": 0, "end_order": 6}],
            "cursor_order": 6,
        },
    )
    assert r.status_code == 200
    assert r.json()["cited_orders"] == [6]


def test_logs_are_redacted(caplog, client):
    secret_question = "What did EMBERSECRET42 do at the lighthouse?"
    secret_text = "The EMBERSECRET42 manuscript sentence is here."
    entitlement(client)
    with caplog.at_level(logging.INFO, logger="storyweaver.proxy"):
        client.post(
            "/v1/qa",
            json={
                "uid": "user-1",
                "question": secret_question,
                "excerpts": [{"text": secret_text, "start_order": 0, "end_order": 1}],
                "cursor_order": 1,
            },
        )
        client.post(
            "/v1/narrate/stream",
            json={"uid": "user-1", "text": secret_text, "voice_profile_id": "narrator_warm_baritone"},
        )
    assert "EMBERSECRET42" not in caplog.text
    assert "uid_hash=" in caplog.text
    assert "char_count=" in caplog.text


def test_qa_daily_cap(clock):
    client = AuthedClient(TestClient(make_app(clock=clock, qa_cap=2)))
    entitlement(client)
    payload = {
        "uid": "user-1",
        "question": "Who lit the lamp?",
        "excerpts": [{"text": "Elena lit the lamp.", "start_order": 0, "end_order": 1}],
        "cursor_order": 1,
    }
    assert client.post("/v1/qa", json=payload).status_code == 200
    assert client.post("/v1/qa", json=payload).status_code == 200
    r = client.post("/v1/qa", json=payload)
    assert r.status_code == 429
    assert r.json()["quota_state"] == "EXCEEDED"


def test_qa_refusal_costs_no_turn(client):
    # m-09: the mock refused, so no Q&A turn is spent.
    entitlement(client)
    refused = client.post(
        "/v1/qa",
        json={
            "uid": "user-1",
            "question": "What is the emberglass key?",
            "excerpts": [{"text": "Elena lit the lamp.", "start_order": 0, "end_order": 1}],
            "cursor_order": 1,
        },
    )
    assert refused.status_code == 200
    assert refused.json()["spoken_text"] == "That hasn't come up yet in what we've read so far."
    assert entitlement(client)["qa_turns_used_today"] == 0
    # A real answer still costs exactly one turn.
    answered = client.post(
        "/v1/qa",
        json={
            "uid": "user-1",
            "question": "Who lit the lamp?",
            "excerpts": [{"text": "Elena lit the lamp.", "start_order": 0, "end_order": 1}],
            "cursor_order": 1,
        },
    )
    assert answered.status_code == 200
    assert entitlement(client)["qa_turns_used_today"] == 1


def test_preview_check_validates_voice_allowlist(client):
    # m-14: preview-check must apply the same voice allowlist as stream.
    bad = client.post(
        "/v1/narrate/preview-check",
        json={"voice_profile_id": "nope_voice", "text": "Hello."},
    )
    assert bad.status_code == 400
    assert bad.json()["detail"]["error"] == "unknown_voice"
    good = client.post(
        "/v1/narrate/preview-check",
        json={"voice_profile_id": "narrator_warm_baritone", "text": "Hello."},
    )
    assert good.status_code == 200
    assert good.json()["accepted"] is True


def test_narration_reservation_never_overshoots_cap(clock):
    # m-08: atomic reservation — concurrent requests can never push usage
    # past the cap. Ten threads each reserving 2 s against a 10 s cap:
    # at most five succeed and total usage stays <= 10 s.
    import threading

    from app.entitlements import EntitlementStore

    store = EntitlementStore(clock=clock, narration_cap_s=10.0)
    results = []

    def reserve():
        results.append(store.try_charge_narration("user-1", 2.0) is not None)

    threads = [threading.Thread(target=reserve) for _ in range(10)]
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    assert sum(results) == 5
    assert store.snapshot("user-1")["narration_seconds_used_today"] == 10.0
    assert store.try_charge_narration("user-1", 0.5) is None


def test_narration_cache_evicts_lru(clock):
    # m-07: the cache is bounded (128 entries) — after 130 distinct texts
    # the earliest entry is evicted while the latest is still a hit.
    big_cap = AuthedClient(TestClient(make_app(clock=clock, narration_cap_s=100_000.0)))
    entitlement(big_cap)

    def narrate(i):
        # One-word texts: the mock generates ~0.38 s of audio per word, so
        # single-word probes keep this test fast while still filling the cache.
        return big_cap.post(
            "/v1/narrate/stream",
            json={
                "uid": "user-1",
                "text": f"probe{i}",
                "voice_profile_id": "narrator_warm_baritone",
            },
        )

    for i in range(130):
        assert narrate(i).status_code == 200
    # Earliest entry evicted (miss); latest entry still cached (hit).
    assert narrate(0).headers["X-Cache-Hit"] == "false"
    assert narrate(129).headers["X-Cache-Hit"] == "true"

# ---------------------------------------------------------------------------
# WO-010: Google auth, durable store, Google TTS adapter
# ---------------------------------------------------------------------------


def test_metered_endpoints_require_google_id_token(clock):
    raw = TestClient(make_app(clock=clock))
    # Missing header -> 401.
    assert raw.get("/v1/entitlement").status_code == 401
    # Malformed header -> 401.
    assert raw.get(
        "/v1/entitlement", headers={"Authorization": "Basic abc"}
    ).status_code == 401
    # Present but unverifiable token -> 401 (verifier rejects).
    assert raw.get(
        "/v1/entitlement", headers={"Authorization": "Bearer nope"}
    ).status_code == 401
    # Verified token -> 200, and the uid comes from the token, not the query.
    ok = raw.get("/v1/entitlement", headers=AUTH)
    assert ok.status_code == 200
    assert ok.json()["tier"] == "TRIAL_ACTIVE"


def test_rtdn_requires_oidc_token(clock):
    raw = TestClient(make_app(clock=clock))
    body = {"message_id": "msg-rtdn", "uid": "user-1", "event": "SUBSCRIBED"}
    assert raw.post("/v1/webhooks/play-rtdn", json=body).status_code == 401
    assert raw.post(
        "/v1/webhooks/play-rtdn", json=body,
        headers={"Authorization": "Bearer forged"},
    ).status_code == 401
    assert raw.post(
        "/v1/webhooks/play-rtdn", json=body, headers=AUTH
    ).status_code == 200


def test_entitlement_state_survives_restart(tmp_path, clock):
    path = str(tmp_path / "entitlements.sqlite")
    repo1 = SqliteEntitlementRepository(path)
    store1 = EntitlementStore(clock=clock, repository=repo1)
    store1.snapshot("user-1")  # starts the 10-day trial
    assert store1.try_charge_narration("user-1", 30.0) is not None
    store1.snapshot("user-2")
    store1.apply_rtdn("user-2", "msg-9", "SUBSCRIBED")
    repo1.close()

    # "Restart": a new repository + store over the same database file.
    repo2 = SqliteEntitlementRepository(path)
    store2 = EntitlementStore(clock=clock, repository=repo2)
    snap = store2.snapshot("user-1")
    assert snap["trial_days_remaining"] == 10  # trial window survived
    assert snap["narration_seconds_used_today"] == 30.0  # quota survived
    assert store2.snapshot("user-2")["tier"] == "PREMIUM_ACTIVE"  # RTDN tier survived
    applied, _ = store2.apply_rtdn("user-2", "msg-9", "SUBSCRIBED")
    assert applied is False  # RTDN dedupe survived
    repo2.close()


def test_google_tts_maps_voice_and_requests_24k_linear16():
    from app.tts_google import GoogleCloudTtsAdapter

    calls = {}

    class FakeClient:
        def synthesize_speech(self, input, voice, audio_config):
            calls["input"] = input
            calls["voice"] = voice
            calls["audio"] = audio_config

            class Response:
                audio_content = b"\x01\x00" * 100

            return Response()

    adapter = GoogleCloudTtsAdapter(client=FakeClient())
    pcm = b"".join(
        adapter.stream_pcm("Hello there.", "narrator_warm_baritone", "CALM", "STANDARD")
    )
    assert pcm == b"\x01\x00" * 100
    assert calls["input"].text == "Hello there."
    assert calls["voice"].language_code == "en-US"
    assert calls["voice"].name == "en-US-Neural2-D"
    assert calls["audio"].sample_rate_hertz == 24000
    # ULTRA entitlement unlocks the expressive voice for the same profile.
    ultra = GoogleCloudTtsAdapter(client=FakeClient())
    assert ultra.voice_for("narrator_warm_baritone", "ULTRA") == (
        "en-US", "en-US-Chirp3-HD-Charon"
    )


def test_free_tier_never_calls_tts_upstream(clock):
    # FREE_READER means zero network: the tier gate must run before any
    # upstream adapter call (no cloud TTS spend for expired trials).
    calls = []

    class ExplodingAdapter:
        def stream_pcm(self, text, voice_profile_id, style, tier="STANDARD"):
            calls.append(text)
            raise AssertionError("FREE_READER must never reach the TTS upstream")

    client = AuthedClient(TestClient(make_app(clock=clock, tts_adapter=ExplodingAdapter())))
    client.get("/v1/entitlement")
    clock.advance_days(11)  # trial expired -> FREE_READER
    r = client.post(
        "/v1/narrate/stream",
        json={
            "uid": "ignored",
            "text": "Hello there friend.",
            "voice_profile_id": "narrator_warm_baritone",
        },
    )
    assert r.status_code == 403
    assert calls == []


def test_auth_tokens_never_reach_logs(caplog, client):
    import logging

    with caplog.at_level(logging.INFO, logger="storyweaver.proxy"):
        client.get("/v1/entitlement")
    assert "test-token" not in caplog.text
    assert "Bearer" not in caplog.text

# ---------------------------------------------------------------------------
# Billing verification (proxy confirms the Play purchase, client never grants)
# ---------------------------------------------------------------------------


from app.billing import BillingError, VerifiedPurchase  # noqa: E402


class FakeBillingVerifier:
    def __init__(self, purchase=None, error=False):
        self.purchase = purchase
        self.error = error

    def verify(self, purchase_token, product_id):
        if self.error:
            raise BillingError("bad token")
        return self.purchase or VerifiedPurchase(
            product_id=product_id,
            subscription_state="SUBSCRIPTION_STATE_ACTIVE",
            expiry_time_ms=1_800_000_000_000,
            auto_renewing=True,
        )


def billing_app(verifier):
    return AuthedClient(TestClient(make_app(billing_verifier=verifier)))


BILLING_BODY = {"purchase_token": "play-purchase-token-1", "product_id": "premium_standard"}


def test_billing_requires_google_id_token(clock):
    raw = TestClient(make_app(clock=clock, billing_verifier=FakeBillingVerifier()))
    assert raw.post("/v1/billing/verify", json=BILLING_BODY).status_code == 401


def test_billing_verifies_and_grants_premium(clock):
    client = billing_app(FakeBillingVerifier())
    r = client.post("/v1/billing/verify", json=BILLING_BODY)
    assert r.status_code == 200
    assert r.json()["tier"] == "PREMIUM_ACTIVE"
    # The entitlement endpoint agrees.
    assert client.get("/v1/entitlement").json()["tier"] == "PREMIUM_ACTIVE"


def test_billing_grace_state_maps_to_grace(clock):
    client = billing_app(
        FakeBillingVerifier(
            VerifiedPurchase(
                product_id="premium_standard",
                subscription_state="SUBSCRIPTION_STATE_IN_GRACE_PERIOD",
                expiry_time_ms=1_800_000_000_000,
                auto_renewing=True,
            )
        )
    )
    r = client.post("/v1/billing/verify", json=BILLING_BODY)
    assert r.status_code == 200
    assert r.json()["tier"] == "GRACE_PERIOD"


def test_billing_rejects_invalid_and_inactive(clock):
    assert billing_app(FakeBillingVerifier(error=True)).post(
        "/v1/billing/verify", json=BILLING_BODY
    ).status_code == 400
    inactive = FakeBillingVerifier(
        VerifiedPurchase(
            product_id="premium_standard",
            subscription_state="SUBSCRIPTION_STATE_EXPIRED",
            expiry_time_ms=0,
            auto_renewing=False,
        )
    )
    assert billing_app(inactive).post(
        "/v1/billing/verify", json=BILLING_BODY
    ).status_code == 402


def test_billing_token_cannot_transfer_between_accounts(clock):
    client = billing_app(FakeBillingVerifier())
    assert client.post("/v1/billing/verify", json=BILLING_BODY).status_code == 200
    # Same purchase token, different signed-in account -> 409, no transfer.
    r = client.post(
        "/v1/billing/verify",
        json=BILLING_BODY,
        headers={"Authorization": "Bearer other-token"},
    )
    assert r.status_code == 409
    assert r.json()["detail"]["error"] == "purchase_bound_to_another_account"


def test_play_billing_verifier_parses_subscriptionv2():
    from app.billing import GooglePlayBillingVerifier

    seen = {}

    class Creds:
        token = "fake-access-token"

    def http_get(url, headers):
        seen["url"] = url
        seen["auth"] = headers["Authorization"]

        class Response:
            status_code = 200

            def json(self):
                return {
                    "subscriptionState": "SUBSCRIPTION_STATE_ACTIVE",
                    "autoRenewing": True,
                    "lineItems": [
                        {"productId": "premium_standard", "expiryTime": "2026-12-18T12:00:00Z"}
                    ],
                }

        return Response()

    verifier = GooglePlayBillingVerifier(
        package_name="com.sovereign.storyweaver", credentials=Creds(), http_get=http_get
    )
    purchase = verifier.verify("tok/en", "premium_standard")
    assert purchase.grants_access and purchase.grants_premium
    assert purchase.expiry_time_ms > 0
    assert "subscriptionsv2/tokens/tok%2Fen" in seen["url"]
    assert "com.sovereign.storyweaver" in seen["url"]
    assert seen["auth"] == "Bearer fake-access-token"

    def mismatch_get(url, headers):
        class Response:
            status_code = 200

            def json(self):
                return {
                    "subscriptionState": "SUBSCRIPTION_STATE_ACTIVE",
                    "lineItems": [{"productId": "premium_ultra", "expiryTime": "2026-12-18T12:00:00Z"}],
                }

        return Response()

    with pytest.raises(BillingError):
        GooglePlayBillingVerifier(
            credentials=Creds(), http_get=mismatch_get
        ).verify("tok", "premium_standard")
