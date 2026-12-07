"""Thin metered proxy skeleton for SovereignStoryWeaver (zero keys in Android APK)."""

import hashlib
import logging
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field

logger = logging.getLogger("storyweaver.proxy")
app = FastAPI(title="SovereignStoryWeaver Proxy", version="0.1.0")


class NarrateRequest(BaseModel):
    voice_profile_id: str = Field(..., max_length=64)
    style: str = Field(default="CALM", max_length=32)
    text: str = Field(..., min_length=1, max_length=600)


@app.get("/v1/health")
async def health() -> dict[str, str]:
    return {"status": "ok", "service": "storyweaver-proxy"}


@app.post("/v1/narrate/preview-check")
async def narrate_preview_check(req: NarrateRequest) -> dict[str, object]:
    # Privacy invariant: never log req.text
    text_hash = hashlib.sha256(req.text.encode("utf-8")).hexdigest()[:12]
    logger.info("narrate_check char_count=%d hash=%s", len(req.text), text_hash)
    if not req.voice_profile_id:
        raise HTTPException(status_code=400, detail="Missing voice_profile_id")
    return {"accepted": True, "char_count": len(req.text), "voice_profile_id": req.voice_profile_id}
