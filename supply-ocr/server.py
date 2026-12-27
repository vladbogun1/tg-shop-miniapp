"""HTTP front of the recognizer, inside the compose network only (no host port, no auth - like the cut-out).

  POST /v1/recognize  body = the image (<= 20 MB) -> 200 {version, width, height, tokens[{text, polygon, score}], elapsedMs}
                                                  -> 400 not an image, 413 too big, 503 busy
  GET  /health        -> 200 {version} once the models are loaded

One picture at a time and at most four waiting. The pictures are not stored and what was read on them is not logged.
"""
from __future__ import annotations

import json
import logging
import os
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from recognize import engines, recognize

VERSION = "ocr-1"
PORT = int(os.environ.get("OCR_PORT", "8091"))
MAX_BODY = 20 * 1024 * 1024
MAX_WAIT = 25.0  # the backend drops the call after 30 s

log = logging.getLogger("supply-ocr")
gate = threading.Semaphore(1)
queue = threading.BoundedSemaphore(5)
READERS = engines()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_GET(self):  # noqa: N802
        self._send(200, {"version": VERSION}) if self.path == "/health" else self._send(404, {"error": "not found"})

    def do_POST(self):  # noqa: N802
        length = int(self.headers.get("Content-Length") or 0)
        if self.path != "/v1/recognize" or not 0 < length <= MAX_BODY:
            self.close_connection = True  # the body is left unread
            self._send(404 if self.path != "/v1/recognize" else 413 if length > MAX_BODY else 400, {"error": "refused"})
            return
        data = self.rfile.read(length)
        if not queue.acquire(blocking=False):
            self._send(503, {"error": "busy"})
            return
        try:
            self._send(*self._recognize(data))
        finally:
            queue.release()

    def _recognize(self, data):
        if not gate.acquire(timeout=MAX_WAIT):
            return 503, {"error": "busy"}
        t = time.monotonic()
        try:
            result = recognize(READERS, data)
        except Exception as e:  # noqa: BLE001 - a broken file must not take the server down
            log.info("not recognized: %s", type(e).__name__)
            return 400, {"error": "not an image"}
        finally:
            gate.release()
        ms = round((time.monotonic() - t) * 1000)
        log.info("%dx%d: %d lines in %d ms", result["width"], result["height"], len(result["tokens"]), ms)
        return 200, {"version": VERSION, **result, "elapsedMs": ms}

    def _send(self, status, body):
        raw = json.dumps(body, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def log_message(self, fmt, *args):
        pass


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    log.info("models loaded, port %d", PORT)
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
