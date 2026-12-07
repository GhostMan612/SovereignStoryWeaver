# SovereignStoryWeaver Thin Metered Proxy

Stateless FastAPI proxy keeping all third-party TTS, LLM Director, SFX, and Voice Q&A API keys off the Android client.

- Enforces Google Play Billing RTDN entitlements and server-side 10-day free trial clocks.
- Never persists or logs user book text, titles, or voice Q&A transcripts (RAM-only transit).
