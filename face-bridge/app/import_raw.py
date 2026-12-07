"""Nap lai su kien tu file JSONL tho (sniffer: data/raw/*.jsonl) vao DB. KHONG gui ACK.

Dung khi co ban ghi da duoc ACK nhung chua vao DB (vd luc chay sniffer khao sat).
An toan khi chay nhieu lan: ban ghi trung se bi bo qua (chong trung theo RecordID + gio may).

  docker compose exec face-bridge python -m app.import_raw /app/data/raw/2026-11-12.jsonl
"""
from __future__ import annotations

import json
import logging
import sys

from .db import make_engine
from .ingest import ingest_event

logging.basicConfig(level=logging.WARNING, format="%(levelname)s %(message)s")


def main(paths: list[str]) -> int:
    engine = make_engine()
    new = dup = skipped = 0
    for path in paths:
        for n, line in enumerate(open(path, encoding="utf-8"), 1):
            try:
                rec = json.loads(line)
                payload = rec.get("payload") or json.loads(rec["payload_text"])
            except Exception:
                skipped += 1
                continue
            op = str(payload.get("operator", ""))
            if not op.endswith("Push") or op == "PushAck":
                continue
            pic = (payload.get("info") or {}).get("pic", "")
            if isinstance(pic, str) and pic.startswith("<"):
                payload["info"]["pic"] = None  # mqtt-log da bo anh
            res = ingest_event(engine, rec["topic"], payload)
            if res.duplicate:
                dup += 1
            else:
                new += 1
                print(f"+ {path}:{n} {op} RecordID={res.ack_id} -> event #{res.event_id}")
    print(f"Xong: {new} moi, {dup} trung (bo qua), {skipped} dong loi")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
