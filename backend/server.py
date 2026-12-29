from pathlib import Path
from typing import List, Optional

from fastapi import FastAPI, HTTPException, Response
from fastapi.responses import FileResponse
from pydantic import BaseModel, Field

from tts_service import TTSService

BASE_DIR = Path(__file__).resolve().parent
service = TTSService(BASE_DIR / "config.json")

app = FastAPI(title="Myanmar TTS Backend", version="0.2.0")


class TtsRequest(BaseModel):
    text: str = Field(..., min_length=1)
    voice_id: Optional[str] = None
    speaking_rate: float = Field(default=1.0, ge=0.5, le=1.8)
    seed: int = Field(default=42)


class FlagItem(BaseModel):
    cache_key: str
    raw_text: str
    normalized_text: Optional[str] = None
    voice_id: Optional[str] = None
    note: str = ""
    device: Optional[str] = None
    ts: Optional[int] = None


class FlagBatchRequest(BaseModel):
    flags: List[FlagItem]


@app.get("/health")
def health():
    return {
        "status": "ok",
        "model_version": service.config["model_version"],
        "device": service.engine.device,
    }


@app.post("/tts")
def synthesize_tts(req: TtsRequest, response: Response):
    try:
        res = service.synthesize(
            text=req.text,
            voice_id=req.voice_id,
            speaking_rate=req.speaking_rate,
            seed=int(req.seed),
        )
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as e:
        raise HTTPException(status_code=500, detail=f"Synthesis failed: {e}")

    headers = {
        "X-Cache-Hit": str(res.cache_hit).lower(),
        "X-Cache-Key": res.cache_key,
        "X-Latency-Ms": str(res.latency_ms),
        "X-Chunks-Count": str(res.chunks_count),
    }

    if res.mp3_path and res.mp3_path.exists():
        return FileResponse(
            path=res.mp3_path,
            media_type="audio/mpeg",
            filename=res.mp3_path.name,
            headers=headers,
        )

    return FileResponse(
        path=res.wav_path,
        media_type="audio/wav",
        filename=res.wav_path.name,
        headers={**headers, "X-Audio-Fallback": "wav"},
    )


@app.post("/flag")
def flag_single(item: FlagItem):
    norm_text = item.normalized_text or service.normalizer.normalize(item.raw_text)
    vid = item.voice_id or service.config["default_voice_id"]
    log_path = service.flag_bad_audio(
        cache_key=item.cache_key,
        raw_text=item.raw_text,
        normalized_text=norm_text,
        voice_id=vid,
        note=item.note,
    )
    return {"status": "saved", "log_file": str(log_path)}


@app.post("/flag/batch")
def flag_batch(batch: FlagBatchRequest):
    saved = 0
    log_path = None
    for item in batch.flags:
        norm_text = item.normalized_text or service.normalizer.normalize(item.raw_text)
        vid = item.voice_id or service.config["default_voice_id"]
        log_path = service.flag_bad_audio(
            cache_key=item.cache_key,
            raw_text=item.raw_text,
            normalized_text=norm_text,
            voice_id=vid,
            note=item.note,
        )
        saved += 1
    return {"status": "saved", "count": saved, "log_file": str(log_path) if log_path else None}
