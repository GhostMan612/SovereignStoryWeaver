"""Server-side entitlement & 10-day trial state machine (WO-006, durability WO-010).

Authoritative tiers: FREE_READER / TRIAL_ACTIVE / PREMIUM_ACTIVE / GRACE_PERIOD.
Trial: 10 days from first sight of a uid, then FREE_READER. Daily caps:
60 min narration and 25 Q&A turns, surfaced as OK / WARN_80 / EXCEEDED.
Google Play RTDN events are idempotent, deduplicated by message_id.

Privacy: records are keyed by sha256(uid)[:16]; raw uids are never stored.

Durability (WO-010, M-03): state lives behind an [EntitlementRepository]
(see db.py). The default is in-memory for dev/CI; production uses PostgreSQL
(DATABASE_URL) so trial windows, quota counters and RTDN dedupe survive
restarts and replicas. Quota increments are atomic in the SQL engines.
"""

import hashlib
import math
import threading
import time

from .db import (
    EntitlementRecord,
    EntitlementRepository,
    InMemoryEntitlementRepository,
)

TIER_FREE = "FREE_READER"
TIER_TRIAL = "TRIAL_ACTIVE"
TIER_PREMIUM = "PREMIUM_ACTIVE"
TIER_GRACE = "GRACE_PERIOD"

QUOTA_OK = "OK"
QUOTA_WARN_80 = "WARN_80"
QUOTA_EXCEEDED = "EXCEEDED"

TRIAL_DAYS = 10
GRACE_DAYS = 3
DEFAULT_NARRATION_CAP_S = 3600.0  # 60 min/day
DEFAULT_QA_CAP = 25

SECONDS_PER_DAY = 86400


def uid_hash(uid: str) -> str:
    return hashlib.sha256(uid.encode("utf-8")).hexdigest()[:16]


def quota_state(used: float, cap: float) -> str:
    if cap <= 0:
        return QUOTA_EXCEEDED
    if used >= cap:
        return QUOTA_EXCEEDED
    if used >= 0.8 * cap:
        return QUOTA_WARN_80
    return QUOTA_OK


class EntitlementStore:
    def __init__(
        self,
        clock=None,
        narration_cap_s: float = DEFAULT_NARRATION_CAP_S,
        qa_cap: int = DEFAULT_QA_CAP,
        repository: EntitlementRepository | None = None,
    ):
        self._clock = clock or time.time
        self.narration_cap_s = float(narration_cap_s)
        self.qa_cap = int(qa_cap)
        self._repo = repository or InMemoryEntitlementRepository()
        self._lock = threading.Lock()

    # -- internals ------------------------------------------------------
    def _today(self, now: float) -> str:
        return time.strftime("%Y-%m-%d", time.gmtime(now))

    def _record(self, uid: str) -> tuple[str, EntitlementRecord]:
        key = uid_hash(uid)
        return key, self._repo.get_or_create(key, self._clock())

    def _effective_tier(self, rec: EntitlementRecord, now: float) -> str:
        if rec.stored_tier == TIER_PREMIUM:
            return TIER_PREMIUM
        if rec.stored_tier == TIER_GRACE:
            return TIER_GRACE if now < rec.grace_until else TIER_FREE
        if rec.stored_tier == TIER_FREE:
            return TIER_FREE
        # Stored TRIAL: live until the 10-day window closes.
        if now < rec.trial_started_at + TRIAL_DAYS * SECONDS_PER_DAY:
            return TIER_TRIAL
        return TIER_FREE

    def _trial_days_remaining(self, rec: EntitlementRecord, now: float) -> int:
        if rec.stored_tier != TIER_TRIAL:
            return 0
        remaining_s = rec.trial_started_at + TRIAL_DAYS * SECONDS_PER_DAY - now
        if remaining_s <= 0:
            return 0
        return min(TRIAL_DAYS, math.ceil(remaining_s / SECONDS_PER_DAY))

    def _snapshot_locked(self, key: str, rec: EntitlementRecord) -> dict:
        now = self._clock()
        today = self._today(now)
        narration_used = float(rec.narration_seconds_by_day.get(today, 0.0))
        qa_used = int(rec.qa_turns_by_day.get(today, 0))
        return {
            "uid_hash": key,
            "tier": self._effective_tier(rec, now),
            "trial_days_remaining": self._trial_days_remaining(rec, now),
            "trial_days_total": TRIAL_DAYS,
            "narration_seconds_used_today": narration_used,
            "narration_cap_s": self.narration_cap_s,
            "narration_quota_state": quota_state(narration_used, self.narration_cap_s),
            "qa_turns_used_today": qa_used,
            "qa_cap": self.qa_cap,
            "qa_quota_state": quota_state(float(qa_used), float(self.qa_cap)),
            "quota_state": quota_state(narration_used, self.narration_cap_s),
        }

    # -- public API -----------------------------------------------------
    def snapshot(self, uid: str) -> dict:
        with self._lock:
            key, rec = self._record(uid)
            return self._snapshot_locked(key, rec)

    def effective_tier(self, uid: str) -> str:
        with self._lock:
            _, rec = self._record(uid)
            return self._effective_tier(rec, self._clock())

    def charge_narration(self, uid: str, seconds: float) -> dict:
        """Charge narration seconds without a cap check (legacy caller)."""
        with self._lock:
            key, _ = self._record(uid)
            self._repo.try_add_narration(
                key, self._today(self._clock()), float(seconds), float("inf")
            )
            rec = self._repo.get_or_create(key, self._clock())
            return self._snapshot_locked(key, rec)

    def try_charge_narration(self, uid: str, seconds: float) -> dict | None:
        """Atomically reserve narration seconds if the reservation stays under
        the daily cap; None when it would exceed the cap (m-08: the old
        check-then-charge let parallel requests overshoot). Atomicity now
        spans processes in the SQL repositories (row lock / single writer)."""
        with self._lock:
            key, _ = self._record(uid)
            day = self._today(self._clock())
            if not self._repo.try_add_narration(key, day, float(seconds), self.narration_cap_s):
                return None
            rec = self._repo.get_or_create(key, self._clock())
            return self._snapshot_locked(key, rec)

    def refund_narration(self, uid: str, seconds: float) -> dict:
        """Return previously reserved narration seconds (e.g. the upstream
        failed after reservation, so no audio was delivered). Floors at zero."""
        with self._lock:
            key, _ = self._record(uid)
            self._repo.refund_narration(key, self._today(self._clock()), float(seconds))
            rec = self._repo.get_or_create(key, self._clock())
            return self._snapshot_locked(key, rec)

    def try_charge_qa(self, uid: str) -> dict | None:
        """Charge one Q&A turn if under cap; None when the cap is exhausted."""
        with self._lock:
            key, _ = self._record(uid)
            day = self._today(self._clock())
            if not self._repo.try_add_qa(key, day, self.qa_cap):
                return None
            rec = self._repo.get_or_create(key, self._clock())
            return self._snapshot_locked(key, rec)

    def set_subscription(
        self, uid: str, in_grace: bool, grace_until: float = 0.0
    ) -> dict:
        """Verified Play subscription: grant premium (or grace until expiry)."""
        with self._lock:
            key, _ = self._record(uid)
            rec = self._repo.get_or_create(key, self._clock())
            if in_grace:
                rec.stored_tier = TIER_GRACE
                rec.grace_until = float(grace_until)
            else:
                rec.stored_tier = TIER_PREMIUM
            self._repo.save(key, rec)
            return self._snapshot_locked(key, rec)

    def apply_rtdn(self, uid: str, message_id: str, event: str) -> tuple[bool, dict]:
        """Idempotent RTDN application. Returns (applied, snapshot)."""
        with self._lock:
            key, _ = self._record(uid)
            # The unique (uid_hash, message_id) row is the dedupe authority;
            # SQL repositories resolve retries atomically on insert conflict.
            if not self._repo.mark_rtdn_seen(key, message_id):
                rec = self._repo.get_or_create(key, self._clock())
                return False, self._snapshot_locked(key, rec)
            rec = self._repo.get_or_create(key, self._clock())
            now = self._clock()
            normalized = event.upper()
            if normalized in ("SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIBED", "RENEWED", "ACTIVE"):
                rec.stored_tier = TIER_PREMIUM
            elif normalized in ("CANCELED", "CANCELLED", "SUBSCRIPTION_STATE_CANCELED"):
                rec.stored_tier = TIER_GRACE
                rec.grace_until = now + GRACE_DAYS * SECONDS_PER_DAY
            elif normalized in ("ON_HOLD", "PAUSED"):
                rec.stored_tier = TIER_GRACE
                rec.grace_until = now + GRACE_DAYS * SECONDS_PER_DAY
            elif normalized in ("EXPIRED", "REVOKED", "SUBSCRIPTION_STATE_EXPIRED"):
                rec.stored_tier = TIER_FREE
            self._repo.save(key, rec)
            return True, self._snapshot_locked(key, rec)
