"""Google ID-token auth for the metered proxy (WO-010: M-02, m-15).

Client requests carry a Google ID token (Credential Manager on Android).
The durable uid is the Google ``sub`` claim - it survives factory reset and
reinstall, unlike ANDROID_ID. Pub/Sub RTDN pushes carry their own OIDC JWT.

Verification is delegated to injectable verifier objects (the DI seam), so
pytest runs deterministically with zero network calls: the production
verifiers are the only ones that talk to Google.
"""

from __future__ import annotations

import os
from dataclasses import dataclass
from typing import Protocol


class AuthError(Exception):
    """Missing, malformed, expired or wrong-audience token -> HTTP 401."""


@dataclass(frozen=True)
class AuthenticatedUser:
    """The durable identity behind a verified Google ID token."""

    uid: str  # Google `sub`
    email: str | None = None


class IdTokenVerifier(Protocol):
    def verify(self, token: str) -> AuthenticatedUser: ...


class RtdnVerifier(Protocol):
    def verify(self, token: str) -> None: ...


def bearer_token(header: str | None) -> str:
    """Extract the bearer token from an Authorization header (401 on any shape error)."""
    if not header:
        raise AuthError("missing authorization header")
    scheme, _, token = header.partition(" ")
    if scheme.lower() != "bearer" or not token.strip():
        raise AuthError("malformed authorization header")
    return token.strip()


class GoogleIdTokenVerifier:
    """Production verifier: google-auth against GOOGLE_OAUTH_CLIENT_ID.

    ``id_token.verify_oauth2_token`` checks signature, issuer, expiry and
    audience, so a missing/malformed/expired token raises -> AuthError.
    """

    def __init__(self, client_id: str | None = None, request=None):
        self.client_id = client_id or os.environ.get("GOOGLE_OAUTH_CLIENT_ID", "")
        self._request = request

    def verify(self, token: str) -> AuthenticatedUser:
        if not self.client_id:
            raise AuthError("GOOGLE_OAUTH_CLIENT_ID is not configured")
        from google.auth.transport import requests as google_requests
        from google.oauth2 import id_token

        request = self._request or google_requests.Request()
        try:
            claims = id_token.verify_oauth2_token(token, request, self.client_id)
        except Exception as exc:  # noqa: BLE001 - every failure is a 401
            raise AuthError("invalid Google ID token") from exc
        sub = claims.get("sub")
        if not sub:
            raise AuthError("Google ID token has no subject")
        return AuthenticatedUser(uid=str(sub), email=claims.get("email"))


class GoogleRtdnVerifier:
    """Production verifier for Pub/Sub push OIDC JWTs on the RTDN webhook.

    The push subscription is configured with an OIDC token whose audience is
    RTDN_PUBSUB_AUDIENCE and whose identity is the RTDN service account.
    """

    def __init__(
        self,
        audience: str | None = None,
        service_account_email: str | None = None,
        request=None,
    ):
        self.audience = audience or os.environ.get("RTDN_PUBSUB_AUDIENCE", "")
        self.service_account_email = (
            service_account_email or os.environ.get("RTDN_SERVICE_ACCOUNT_EMAIL", "")
        )
        self._request = request

    def verify(self, token: str) -> None:
        if not self.audience or not self.service_account_email:
            raise AuthError("RTDN OIDC audience/service account is not configured")
        from google.auth.transport import requests as google_requests
        from google.oauth2 import id_token

        request = self._request or google_requests.Request()
        try:
            claims = id_token.verify_oauth2_token(token, request, self.audience)
        except Exception as exc:  # noqa: BLE001 - every failure is a 401
            raise AuthError("invalid RTDN OIDC token") from exc
        if claims.get("email") != self.service_account_email or not claims.get("email_verified"):
            raise AuthError("RTDN token is not from the configured service account")
