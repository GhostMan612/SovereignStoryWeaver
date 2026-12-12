"""Google Play subscription verification for the metered proxy.

The Android client sends the purchase token returned by Play Billing; the
proxy verifies it with the Play Developer API using its OWN service
credentials (never the client's) and binds the token to the signed-in Google
`sub`. The client never grants entitlement itself.

Zero secrets here: credentials come from Application Default Credentials
(`PLAY_BILLING_CREDENTIALS` deployment), and the HTTP call is injectable so
pytest can exercise the parsing with no network.
"""

from __future__ import annotations

import datetime as _dt
import os
from dataclasses import dataclass
from typing import Callable, Protocol
from urllib.parse import quote

ANDROIDPUBLISHER_SCOPE = "https://www.googleapis.com/auth/androidpublisher"
PLAY_API_HOST = "https://androidpublisher.googleapis.com/androidpublisher/v3"

# Play subscription states that still grant premium (active) or grace.
ACTIVE_STATES = {"SUBSCRIPTION_STATE_ACTIVE"}
GRACE_STATES = {"SUBSCRIPTION_STATE_IN_GRACE_PERIOD", "SUBSCRIPTION_STATE_ON_HOLD"}


class BillingError(Exception):
    """The purchase token could not be verified (invalid, wrong product, API error)."""


@dataclass(frozen=True)
class VerifiedPurchase:
    product_id: str
    subscription_state: str
    expiry_time_ms: int
    auto_renewing: bool

    @property
    def grants_premium(self) -> bool:
        return self.subscription_state in ACTIVE_STATES

    @property
    def in_grace(self) -> bool:
        return self.subscription_state in GRACE_STATES

    @property
    def grants_access(self) -> bool:
        return self.grants_premium or self.in_grace


class BillingVerifier(Protocol):
    def verify(self, purchase_token: str, product_id: str) -> VerifiedPurchase: ...


def parse_rfc3339_ms(value: str) -> int:
    """'2026-12-18T12:00:00Z' -> epoch milliseconds (0 when unparseable)."""
    if not value:
        return 0
    text = value.strip().replace("Z", "+00:00")
    try:
        parsed = _dt.datetime.fromisoformat(text)
    except ValueError:
        return 0
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=_dt.timezone.utc)
    return int(parsed.timestamp() * 1000)


def _httpx_get(url: str, headers: dict):
    import httpx

    return httpx.get(url, headers=headers, timeout=10.0)


class GooglePlayBillingVerifier:
    """Verifies subscription purchase tokens via purchases.subscriptionsv2.get.

    ``credentials`` (injectable) must expose a ``token`` attribute or a
    ``refresh(request)`` method; the default path uses google.auth.default.
    ``http_get`` is injectable for tests.
    """

    def __init__(
        self,
        package_name: str | None = None,
        credentials=None,
        http_get: Callable | None = None,
    ):
        self.package_name = (
            package_name
            or os.environ.get("PLAY_PACKAGE_NAME", "com.sovereign.storyweaver")
        )
        self._credentials = credentials
        self._http_get = http_get or _httpx_get

    def _access_token(self) -> str:
        creds = self._credentials
        if creds is None:
            import google.auth
            from google.auth.transport.requests import Request

            creds, _ = google.auth.default(scopes=[ANDROIDPUBLISHER_SCOPE])
            creds.refresh(Request())
        token = getattr(creds, "token", None)
        if token:
            return token
        raise BillingError("no access token for the Play Developer API")

    def verify(self, purchase_token: str, product_id: str) -> VerifiedPurchase:
        url = (
            f"{PLAY_API_HOST}/applications/{quote(self.package_name, safe='')}"
            f"/purchases/subscriptionsv2/tokens/{quote(purchase_token, safe='')}"
        )
        response = self._http_get(url, {"Authorization": f"Bearer {self._access_token()}"})
        status = getattr(response, "status_code", 0)
        if status in (401, 403):
            raise BillingError("Play Developer API rejected the proxy credentials")
        if status != 200:
            raise BillingError(f"purchase token not found (HTTP {status})")
        try:
            data = response.json()
        except Exception as exc:  # noqa: BLE001
            raise BillingError("malformed Play Developer API response") from exc
        line_items = data.get("lineItems") or []
        item = next(
            (li for li in line_items if li.get("productId") == product_id), None
        )
        if item is None:
            raise BillingError("purchase does not contain the requested product")
        state = str(data.get("subscriptionState", ""))
        return VerifiedPurchase(
            product_id=product_id,
            subscription_state=state,
            expiry_time_ms=parse_rfc3339_ms(str(item.get("expiryTime", ""))),
            auto_renewing=bool(data.get("autoRenewing", False)),
        )
