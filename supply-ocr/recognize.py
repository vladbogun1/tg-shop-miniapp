"""PP-OCRv5 mobile through RapidOCR on the CPU: a picture in, the lines of text with their places out."""
from __future__ import annotations

import io
import os

import numpy as np
from PIL import Image, ImageOps
from rapidocr import EngineType, LangDet, LangRec, ModelType, OCRVersion, RapidOCR

Image.MAX_IMAGE_PIXELS = 40_000_000
MAX_SIDE = 3200
MODELS = os.environ.get("OCR_MODELS", "/models")
THREADS = int(os.environ.get("OCR_THREADS", "2"))


def engine(lang: LangRec, model: str) -> RapidOCR:
    common = {"engine_type": EngineType.ONNXRUNTIME, "ocr_version": OCRVersion.PPOCRV5, "model_type": ModelType.MOBILE}
    params = {f"{part}.{k}": v for part in ("Det", "Rec") for k, v in common.items()}
    params |= {
        "Global.use_cls": False,  # screenshots are upright, the pages come already turned
        "Global.text_score": 0.0,  # both readers must return the same lines; the backend weighs the score
        "Global.max_side_len": MAX_SIDE,
        "Global.log_level": "error",  # the texts of the invoices never reach the log
        "Det.lang_type": LangDet.CH, "Det.model_path": f"{MODELS}/det.onnx",
        "Det.limit_type": "max", "Det.limit_side_len": MAX_SIDE,
        "Rec.lang_type": lang, "Rec.model_path": f"{MODELS}/{model}.onnx",
        "Cls.model_path": f"{MODELS}/cls.onnx",
        "EngineConfig.onnxruntime.intra_op_num_threads": THREADS,
        "EngineConfig.onnxruntime.inter_op_num_threads": 1,
        "EngineConfig.onnxruntime.enable_cpu_mem_arena": False,
    }
    return RapidOCR(params=params)


def engines() -> list[RapidOCR]:
    """The Chinese reader first: it also knows Latin and digits. The second one knows Ukrainian and Russian."""
    return [engine(LangRec.CH, "rec"), engine(LangRec.CYRILLIC, "cyrillic")]


def recognize(readers: list[RapidOCR], data: bytes) -> dict:
    image = ImageOps.exif_transpose(Image.open(io.BytesIO(data))).convert("RGB")
    pixels = np.asarray(image)[:, :, ::-1]  # BGR, as OpenCV has it
    chinese, cyrillic = (lines(r(pixels)) for r in readers)
    tokens = []
    for place, first in chinese.items():
        text, score = better(first, cyrillic.get(place))
        if text.strip():
            tokens.append({"text": text, "polygon": [list(p) for p in place], "score": round(score, 4)})
    return {"width": image.width, "height": image.height, "tokens": tokens}


def lines(out) -> dict:
    """The place of a line -> (text, score); the detector is the same, so the places are too."""
    if out.boxes is None or out.txts is None:
        return {}
    return {tuple((round(float(x)), round(float(y))) for x, y in box): (text, float(score))
            for box, text, score in zip(out.boxes, out.txts, out.scores)}


def better(first, second):
    """The Cyrillic reading is taken only where it saw Cyrillic and was surer: digits and Latin belong to the first."""
    if second is None or second[1] <= first[1] or not any("\u0400" <= c <= "\u04ff" for c in second[0]):
        return first
    return second
