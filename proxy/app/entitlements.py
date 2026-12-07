"""Server-side entitlement & 10-day trial state machine (WO-006).

Authoritative tiers: FREE_READER / TRIAL_ACTIVE / PREMIUM_ACTIVE / GRACE_PERIOD.
Trial: 10 days from first sight of a uid, then FREE_READER. Daily caps:
60 min narration and 25 Q&A turns, surfaced as OK / WARN_80 / EXCEEDED.
Google Play RTDN events are idempotent, deduplicated by message_id.

Privacy: records are keyed by sha256(uid)[:16]; raw uids are never stored.
This store is in-memory by design for the metered-proxy skeleton (single
replica dev/CI); the interface is the seam for a durable backing store.
"""

import hashlib
import math
import threading
import time
from dataclasses import dataclass, field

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


@dataclass
class EntitlementRecord:
    stored_tier: str = TIER_TRIAL
    trial_started_at: float = 0.0
    grace_until: float = 0.0
    narration_seconds_by_day: dict = field(default_factory=dict)
    qa_turns_by_day: dict = field(default_factory=dict)
    seen_message_ids: set = field(default_factory=set)


class EntitlementStore:
    def __init__(
        self,
        clock=None,
        narration_cap_s: float = DEFAULT_NARRATION_CAP_S,
        qa_cap: int = DEFAULT_QA_CAP,
    ):
        self._clock = clock or time.time
        self.narration_cap_s = float(narration_cap_s)
        self.qa_cap = int(qa_cap)
        self._records: dict[str, EntitlementRecord] = {}
        self._lock = threading.Lock()

    # -- internals ------------------------------------------------------
    def _today(self, now: float) -> str:
        return time.strftime("%Y-%m-%d", time.gmtime(now))

    def _record(self, uid: str) -> tuple[str, EntitlementRecord]:
        key = uid_hash(uid)
        rec = self._records.get(key)
        if rec is None:
            rec = EntitlementRecord(
                stored_tier=TIER_TRIAL,
                trial_started_at=self._clock(),
            )
            self._records[key] = rec
        return key, rec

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
        """Charge narration seconds; caller checks the cap before calling."""
        with self._lock:
            key, rec = self._record(uid)
            today = self._today(self._clock())
            rec.narration_seconds_by_day[today] = (
                float(rec.narration_seconds_by_day.get(today, 0.0)) + float(seconds)
            )
            return self._snapshot_locked(key, rec)

    def try_charge_narration(self, uid: str, seconds: float) -> dict | None:
        """Atomically reserve narration seconds if the reservation stays under
        the daily cap; None when it would exceed the cap (m-08: the old
        check-then-charge let parallel requests overshoot)."""
        with self._lock:
            key, rec = self._record(uid)
            today = self._today(self._clock())
            used = float(rec.narration_seconds_by_day.get(today, 0.0))
            if used + float(seconds) > self.narration_cap_s:
                return None
            rec.narration_seconds_by_day[today] = used + float(seconds)
            return self._snapshot_locked(key, rec)

    def refund_narration(self, uid: str, seconds: float) -> dict:
        """Return previously reserved narration seconds (e.g. the upstream
        failed after reservation, so no audio was delivered). Floors at zero."""
        with self._lock:
            key, rec = self._record(uid)
            today = self._today(self._clock())
            used = float(rec.narration_seconds_by_day.get(today, 0.0))
            rec.narration_seconds_by_day[today] = max(0.0, used - float(seconds))
            return self._snapshot_locked(key, rec)

    def try_charge_qa(self, uid: str) -> dict | None:
        """Charge one Q&A turn if under cap; None when the cap is exhausted."""
        with self._lock:
            key, rec = self._record(uid)
            today = self._today(self._clock())
            used = int(rec.qa_turns_by_day.get(today, 0))
            if used >= self.qa_cap:
                return None
            rec.qa_turns_by_day[today] = used + 1
            return self._snapshot_locked(key, rec)

    def apply_rtdn(self, uid: str, message_id: str, event: str) -> tuple[bool, dict]:
        """Idempotent RTDN application. Returns (applied, snapshot)."""
        with self._lock:
            key, rec = self._record(uid)
            if message_id in rec.seen_message_ids:
                return False, self._snapshot_locked(key, rec)
            rec.seen_message_ids.add(message_id)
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
            return True, self._snapshot_locked(key, rec)
