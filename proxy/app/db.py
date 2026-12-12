"""Durable entitlement & quota storage (WO-010: M-03).

One repository interface, three engines:

- ``InMemoryEntitlementRepository`` - default for dev/CI and the unit tests
  that do not need durability.
- ``SqliteEntitlementRepository`` - the pytest proof that entitlement, quota
  and RTDN-dedupe state survive a process restart (stdlib sqlite3, no extra
  dependency).
- ``PostgresEntitlementRepository`` - production on Cloud Run, configured by
  ``DATABASE_URL`` (see proxy/migrations/001_entitlements.sql and
  proxy/DEPLOY_CLOUD_RUN.md). psycopg is imported lazily so dev/CI never
  needs a database driver.

All SQL is parameterized. Records are keyed by ``sha256(uid)[:16]`` - raw
uids are never stored. Quota increments are atomic in the SQL engines (row
lock / single writer), so two concurrent requests cannot overshoot the cap.
"""

from __future__ import annotations

import os
import sqlite3
import threading
from dataclasses import dataclass, field
from typing import Protocol


@dataclass
class EntitlementRecord:
    """One user's durable entitlement + per-day quota counters."""

    stored_tier: str = "TRIAL_ACTIVE"
    trial_started_at: float = 0.0
    grace_until: float = 0.0
    narration_seconds_by_day: dict = field(default_factory=dict)
    qa_turns_by_day: dict = field(default_factory=dict)
    seen_message_ids: set = field(default_factory=set)


def _copy(record: EntitlementRecord) -> EntitlementRecord:
    return EntitlementRecord(
        stored_tier=record.stored_tier,
        trial_started_at=record.trial_started_at,
        grace_until=record.grace_until,
        narration_seconds_by_day=dict(record.narration_seconds_by_day),
        qa_turns_by_day=dict(record.qa_turns_by_day),
        seen_message_ids=set(record.seen_message_ids),
    )


class EntitlementRepository(Protocol):
    def get_or_create(self, key: str, now: float) -> EntitlementRecord: ...
    def save(self, key: str, record: EntitlementRecord) -> None: ...
    def try_add_narration(self, key: str, day: str, seconds: float, cap: float) -> bool: ...
    def refund_narration(self, key: str, day: str, seconds: float) -> None: ...
    def try_add_qa(self, key: str, day: str, cap: int) -> bool: ...
    def mark_rtdn_seen(self, key: str, message_id: str) -> bool: ...

    def bind_purchase_token(self, uid_hash: str, token_hash: str, product_id: str) -> bool:
        """Bind a Play purchase token hash to one account.

        Returns True when the token is (now) bound to [uid_hash], False when
        it is already bound to a DIFFERENT account (a replayed token must
        never transfer entitlement). Atomic via the token primary key.
        """
        ...


# ---------------------------------------------------------------------------
# In-memory (dev/CI default - same semantics, no durability)
# ---------------------------------------------------------------------------


class InMemoryEntitlementRepository:
    def __init__(self):
        self._records: dict[str, EntitlementRecord] = {}
        self._purchase_tokens: dict[str, str] = {}
        self._lock = threading.Lock()

    def get_or_create(self, key: str, now: float) -> EntitlementRecord:
        with self._lock:
            rec = self._records.get(key)
            if rec is None:
                rec = EntitlementRecord(stored_tier="TRIAL_ACTIVE", trial_started_at=now)
                self._records[key] = rec
            return _copy(rec)

    def save(self, key: str, record: EntitlementRecord) -> None:
        with self._lock:
            self._records[key] = _copy(record)

    def try_add_narration(self, key: str, day: str, seconds: float, cap: float) -> bool:
        with self._lock:
            rec = self._records.setdefault(key, EntitlementRecord())
            used = float(rec.narration_seconds_by_day.get(day, 0.0))
            if used + float(seconds) > cap:
                return False
            rec.narration_seconds_by_day[day] = used + float(seconds)
            return True

    def refund_narration(self, key: str, day: str, seconds: float) -> None:
        with self._lock:
            rec = self._records.setdefault(key, EntitlementRecord())
            used = float(rec.narration_seconds_by_day.get(day, 0.0))
            rec.narration_seconds_by_day[day] = max(0.0, used - float(seconds))

    def try_add_qa(self, key: str, day: str, cap: int) -> bool:
        with self._lock:
            rec = self._records.setdefault(key, EntitlementRecord())
            used = int(rec.qa_turns_by_day.get(day, 0))
            if used >= cap:
                return False
            rec.qa_turns_by_day[day] = used + 1
            return True

    def mark_rtdn_seen(self, key: str, message_id: str) -> bool:
        with self._lock:
            rec = self._records.setdefault(key, EntitlementRecord())
            if message_id in rec.seen_message_ids:
                return False
            rec.seen_message_ids.add(message_id)
            return True

    def bind_purchase_token(self, uid_hash: str, token_hash: str, product_id: str) -> bool:
        with self._lock:
            bound = self._purchase_tokens.setdefault(token_hash, uid_hash)
            return bound == uid_hash


# ---------------------------------------------------------------------------
# SQLite (pytest durability proof across restart)
# ---------------------------------------------------------------------------

_SQLITE_SCHEMA = """
CREATE TABLE IF NOT EXISTS user_entitlements (
    uid_hash TEXT PRIMARY KEY,
    stored_tier TEXT NOT NULL,
    trial_started_at REAL NOT NULL,
    grace_until REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS daily_usage (
    uid_hash TEXT NOT NULL,
    day TEXT NOT NULL,
    narration_seconds REAL NOT NULL DEFAULT 0,
    qa_turns INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (uid_hash, day)
);
CREATE TABLE IF NOT EXISTS rtdn_seen_messages (
    uid_hash TEXT NOT NULL,
    message_id TEXT NOT NULL,
    seen_at_epoch_ms INTEGER NOT NULL,
    PRIMARY KEY (uid_hash, message_id)
);
CREATE TABLE IF NOT EXISTS purchase_tokens (
    token_hash TEXT PRIMARY KEY,
    uid_hash TEXT NOT NULL,
    product_id TEXT NOT NULL,
    verified_at_epoch_ms INTEGER NOT NULL
);
"""


class SqliteEntitlementRepository:
    """Durable repository for tests and single-node deployments.

    Pass ``path=":memory:"`` for a throwaway store, or a file path to prove
    state survives closing and reopening the database (restart simulation).
    """

    def __init__(self, path: str = ":memory:"):
        self._conn = sqlite3.connect(path, check_same_thread=False)
        self._lock = threading.Lock()
        with self._lock:
            self._conn.executescript(_SQLITE_SCHEMA)
            self._conn.commit()

    def close(self) -> None:
        with self._lock:
            self._conn.close()

    def get_or_create(self, key: str, now: float) -> EntitlementRecord:
        with self._lock:
            self._conn.execute(
                "INSERT INTO user_entitlements (uid_hash, stored_tier, trial_started_at, grace_until) "
                "VALUES (?, ?, ?, ?) ON CONFLICT(uid_hash) DO NOTHING",
                (key, "TRIAL_ACTIVE", now, 0.0),
            )
            self._conn.commit()
            row = self._conn.execute(
                "SELECT stored_tier, trial_started_at, grace_until FROM user_entitlements WHERE uid_hash = ?",
                (key,),
            ).fetchone()
            rec = EntitlementRecord(
                stored_tier=row[0], trial_started_at=row[1], grace_until=row[2]
            )
            for day, narration, qa in self._conn.execute(
                "SELECT day, narration_seconds, qa_turns FROM daily_usage WHERE uid_hash = ?",
                (key,),
            ):
                rec.narration_seconds_by_day[day] = float(narration)
                rec.qa_turns_by_day[day] = int(qa)
            return rec

    def save(self, key: str, record: EntitlementRecord) -> None:
        with self._lock:
            self._conn.execute(
                "UPDATE user_entitlements SET stored_tier = ?, trial_started_at = ?, grace_until = ? "
                "WHERE uid_hash = ?",
                (record.stored_tier, record.trial_started_at, record.grace_until, key),
            )
            self._conn.commit()

    def try_add_narration(self, key: str, day: str, seconds: float, cap: float) -> bool:
        if seconds > cap:
            return False
        with self._lock:
            row = self._conn.execute(
                "SELECT narration_seconds FROM daily_usage WHERE uid_hash = ? AND day = ?",
                (key, day),
            ).fetchone()
            used = float(row[0]) if row else 0.0
            if used + float(seconds) > cap:
                return False
            self._conn.execute(
                "INSERT INTO daily_usage (uid_hash, day, narration_seconds) VALUES (?, ?, ?) "
                "ON CONFLICT(uid_hash, day) DO UPDATE SET narration_seconds = excluded.narration_seconds",
                (key, day, used + float(seconds)),
            )
            self._conn.commit()
            return True

    def refund_narration(self, key: str, day: str, seconds: float) -> None:
        with self._lock:
            self._conn.execute(
                "UPDATE daily_usage SET narration_seconds = max(0, narration_seconds - ?) "
                "WHERE uid_hash = ? AND day = ?",
                (float(seconds), key, day),
            )
            self._conn.commit()

    def try_add_qa(self, key: str, day: str, cap: int) -> bool:
        with self._lock:
            row = self._conn.execute(
                "SELECT qa_turns FROM daily_usage WHERE uid_hash = ? AND day = ?",
                (key, day),
            ).fetchone()
            used = int(row[0]) if row else 0
            if used >= cap:
                return False
            self._conn.execute(
                "INSERT INTO daily_usage (uid_hash, day, qa_turns) VALUES (?, ?, ?) "
                "ON CONFLICT(uid_hash, day) DO UPDATE SET qa_turns = excluded.qa_turns",
                (key, day, used + 1),
            )
            self._conn.commit()
            return True

    def mark_rtdn_seen(self, key: str, message_id: str) -> bool:
        with self._lock:
            cur = self._conn.execute(
                "INSERT INTO rtdn_seen_messages (uid_hash, message_id, seen_at_epoch_ms) "
                "VALUES (?, ?, ?) ON CONFLICT(uid_hash, message_id) DO NOTHING",
                (key, message_id, 0),
            )
            self._conn.commit()
            return cur.rowcount > 0

    def bind_purchase_token(self, uid_hash: str, token_hash: str, product_id: str) -> bool:
        with self._lock:
            self._conn.execute(
                "INSERT INTO purchase_tokens (token_hash, uid_hash, product_id, verified_at_epoch_ms) "
                "VALUES (?, ?, ?, ?) ON CONFLICT(token_hash) DO NOTHING",
                (token_hash, uid_hash, product_id, 0),
            )
            self._conn.commit()
            row = self._conn.execute(
                "SELECT uid_hash FROM purchase_tokens WHERE token_hash = ?", (token_hash,)
            ).fetchone()
            return row is not None and row[0] == uid_hash


# ---------------------------------------------------------------------------
# PostgreSQL (production on Cloud Run)
# ---------------------------------------------------------------------------


class PostgresEntitlementRepository:
    """Production repository. ``DATABASE_URL`` (or an explicit dsn) is a
    standard libpq URL; psycopg is imported lazily so dev/CI without a
    database never needs the driver. Run the migration first:
    proxy/migrations/001_entitlements.sql."""

    def __init__(self, dsn: str | None = None):
        self.dsn = dsn or os.environ.get("DATABASE_URL", "")
        if not self.dsn:
            raise ValueError("DATABASE_URL is required for the Postgres entitlement store")

    def _connect(self):
        import psycopg  # lazy: only the production engine needs it
        return psycopg.connect(self.dsn)

    def get_or_create(self, key: str, now: float) -> EntitlementRecord:
        with self._connect() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    "INSERT INTO user_entitlements (uid_hash, stored_tier, trial_started_at, grace_until) "
                    "VALUES (%s, %s, %s, %s) ON CONFLICT (uid_hash) DO NOTHING",
                    (key, "TRIAL_ACTIVE", now, 0.0),
                )
                cur.execute(
                    "SELECT stored_tier, trial_started_at, grace_until FROM user_entitlements WHERE uid_hash = %s",
                    (key,),
                )
                tier, started, grace = cur.fetchone()
                rec = EntitlementRecord(
                    stored_tier=tier, trial_started_at=started, grace_until=grace
                )
                cur.execute(
                    "SELECT day, narration_seconds, qa_turns FROM daily_usage WHERE uid_hash = %s",
                    (key,),
                )
                for day, narration, qa in cur.fetchall():
                    rec.narration_seconds_by_day[day] = float(narration)
                    rec.qa_turns_by_day[day] = int(qa)
                return rec

    def save(self, key: str, record: EntitlementRecord) -> None:
        with self._connect() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    "UPDATE user_entitlements SET stored_tier = %s, trial_started_at = %s, grace_until = %s "
                    "WHERE uid_hash = %s",
                    (record.stored_tier, record.trial_started_at, record.grace_until, key),
                )

    def try_add_narration(self, key: str, day: str, seconds: float, cap: float) -> bool:
        if seconds > cap:
            return False
        with self._connect() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    "INSERT INTO daily_usage (uid_hash, day) VALUES (%s, %s) "
                    "ON CONFLICT (uid_hash, day) DO NOTHING",
                    (key, day),
                )
                cur.execute(
                    "SELECT narration_seconds FROM daily_usage WHERE uid_hash = %s AND day = %s FOR UPDATE",
                    (key, day),
                )
                used = float(cur.fetchone()[0])
                if used + float(seconds) > cap:
                    conn.rollback()
                    return False
                cur.execute(
                    "UPDATE daily_usage SET narration_seconds = narration_seconds + %s "
                    "WHERE uid_hash = %s AND day = %s",
                    (float(seconds), key, day),
                )
                return True

    def refund_narration(self, key: str, day: str, seconds: float) -> None:
        with self._connect() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    "UPDATE daily_usage SET narration_seconds = GREATEST(0, narration_seconds - %s) "
                    "WHERE uid_hash = %s AND day = %s",
                    (float(seconds), key, day),
                )

    def try_add_qa(self, key: str, day: str, cap: int) -> bool:
        with self._connect() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    "INSERT INTO daily_usage (uid_hash, day) VALUES (%s, %s) "
                    "ON CONFLICT (uid_hash, day) DO NOTHING",
                    (key, day),
                )
                cur.execute(
                    "SELECT qa_turns FROM daily_usage WHERE uid_hash = %s AND day = %s FOR UPDATE",
                    (key, day),
                )
                used = int(cur.fetchone()[0])
                if used >= cap:
                    conn.rollback()
                    return False
                cur.execute(
                    "UPDATE daily_usage SET qa_turns = qa_turns + 1 WHERE uid_hash = %s AND day = %s",
                    (key, day),
                )
                return True

    def mark_rtdn_seen(self, key: str, message_id: str) -> bool:
        with self._connect() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    "INSERT INTO rtdn_seen_messages (uid_hash, message_id, seen_at_epoch_ms) "
                    "VALUES (%s, %s, %s) ON CONFLICT (uid_hash, message_id) DO NOTHING",
                    (key, message_id, 0),
                )
                return cur.rowcount > 0

    def bind_purchase_token(self, uid_hash: str, token_hash: str, product_id: str) -> bool:
        with self._connect() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    "INSERT INTO purchase_tokens (token_hash, uid_hash, product_id, verified_at_epoch_ms) "
                    "VALUES (%s, %s, %s, %s) ON CONFLICT (token_hash) DO NOTHING",
                    (token_hash, uid_hash, product_id, 0),
                )
                cur.execute(
                    "SELECT uid_hash FROM purchase_tokens WHERE token_hash = %s",
                    (token_hash,),
                )
                row = cur.fetchone()
                return row is not None and row[0] == uid_hash


def build_repository() -> EntitlementRepository:
    """DATABASE_URL -> Postgres, otherwise in-memory (dev/CI)."""
    dsn = os.environ.get("DATABASE_URL", "")
    if dsn:
        return PostgresEntitlementRepository(dsn)
    return InMemoryEntitlementRepository()
