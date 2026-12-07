"""WO-006 proxy gates: trial lifecycle, quota states, RTDN idempotency,
redacted logging, and /v1/narrate/stream + /v1/qa mock contracts."""

import logging

import pytest
from fastapi.testclient import TestClient

from app.main import create_app

DAY = 86400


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
    return TestClient(create_app(clock=clock))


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
    client = TestClient(create_app(clock=clock, narration_cap_s=10.0))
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
    client = TestClient(create_app(clock=clock, narration_cap_s=10.0))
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
    client = TestClient(create_app(clock=clock, qa_cap=2))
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
    big_cap = TestClient(create_app(clock=clock, narration_cap_s=100_000.0))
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
