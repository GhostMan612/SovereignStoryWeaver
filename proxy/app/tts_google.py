"""Google Cloud Text-to-Speech adapter (WO-010: M-05).

Concrete vendor ids live only here, never in the APK. The mapping is from the
provider-agnostic profile ids in manifests/voice_profiles.json:

- STANDARD / 10-day trial tier -> Neural2 voices (covered by the 1M chars/mo
  free tier).
- ULTRA tier (PREMIUM_ACTIVE) -> Chirp 3 HD for narration, Studio for cast.

Output is 24 kHz mono LINEAR16 (raw PCM16LE, matching the Android
ThreeBusAudioMixer pipeline). The Google client is injectable so pytest can
assert the exact request payload with a fake transport and zero network.
"""

from __future__ import annotations

from typing import Iterator

SAMPLE_RATE = 24_000
CHUNK_BYTES = 8192

# voice_profile_id -> tier -> (language_code, Google voice name)
VOICE_MAP: dict[str, dict[str, tuple[str, str]]] = {
    "narrator_warm_baritone": {
        "STANDARD": ("en-US", "en-US-Neural2-D"),
        "ULTRA": ("en-US", "en-US-Chirp3-HD-Charon"),
    },
    "narrator_clear_alto": {
        "STANDARD": ("en-US", "en-US-Neural2-F"),
        "ULTRA": ("en-US", "en-US-Chirp3-HD-Kore"),
    },
    "cast_expressive_tenor": {
        "STANDARD": ("en-US", "en-US-Neural2-B"),
        "ULTRA": ("en-US", "en-US-Studio-O"),
    },
    "cast_crisp_soprano": {
        "STANDARD": ("en-US", "en-US-Neural2-C"),
        "ULTRA": ("en-US", "en-US-Studio-Q"),
    },
}

# Entitlement tiers (entitlements.py) -> voice tier. Premium is the only
# tier that unlocks the expressive Chirp/Studio voices; trial and standard
# stay on Neural2.
ULTRA_ENTITLEMENT_TIERS = {"PREMIUM_ACTIVE"}


def voice_tier_for(entitlement_tier: str) -> str:
    return "ULTRA" if entitlement_tier.upper() in ULTRA_ENTITLEMENT_TIERS else "STANDARD"


class GoogleCloudTtsAdapter:
    """UpstreamTtsAdapter backed by Google Cloud Text-to-Speech."""

    def __init__(self, client=None, voice_map: dict | None = None):
        self._client = client
        self._voice_map = voice_map or VOICE_MAP

    def _client_or_create(self):
        if self._client is None:
            from google.cloud import texttospeech  # lazy: production only

            self._client = texttospeech.TextToSpeechClient()
        return self._client

    def voice_for(self, voice_profile_id: str, tier: str) -> tuple[str, str]:
        by_tier = self._voice_map.get(voice_profile_id)
        if not by_tier:
            raise ValueError(f"unknown voice profile: {voice_profile_id}")
        key = "ULTRA" if tier.upper() == "ULTRA" else "STANDARD"
        return by_tier.get(key) or by_tier["STANDARD"]

    def stream_pcm(
        self,
        text: str,
        voice_profile_id: str,
        style: str,
        tier: str = "STANDARD",
    ) -> Iterator[bytes]:
        from google.cloud import texttospeech

        language_code, voice_name = self.voice_for(voice_profile_id, tier)
        response = self._client_or_create().synthesize_speech(
            input=texttospeech.SynthesisInput(text=text),
            voice=texttospeech.VoiceSelectionParams(
                language_code=language_code, name=voice_name
            ),
            audio_config=texttospeech.AudioConfig(
                audio_encoding=texttospeech.AudioEncoding.LINEAR16,
                sample_rate_hertz=SAMPLE_RATE,
            ),
        )
        audio = response.audio_content
        if not audio:
            raise RuntimeError("cloud TTS returned no audio")
        for offset in range(0, len(audio), CHUNK_BYTES):
            yield audio[offset : offset + CHUNK_BYTES]
