"""
GNSS×VIO Subscriber（STEP 2）

MQTT Broker から gnssvio/+/# を購読し、
  - 受信データをセッションフォルダに保存（JSONL + JPEG）
  - ブラウザ向けに WebSocket で中継し、ダッシュボード（static/）を配信
する。

  python subscriber/server.py                 # STEP 2: LAN の Mosquitto
  python subscriber/server.py --aws           # STEP 3: AWS IoT Core（secrets/aws の証明書を使用）
"""
from __future__ import annotations

import argparse
import asyncio
import base64
import json
import logging
import time
from collections import deque
from datetime import datetime
from pathlib import Path

import paho.mqtt.client as mqtt
from aiohttp import WSMsgType, web

ROOT = Path(__file__).resolve().parent
STATIC = ROOT / "static"
log = logging.getLogger("subscriber")


# --------------------------------------------------------------------------- 保存
class Recorder:
    """セッション単位で受信データを保存する。

    data/<YYYYmmdd-HHMMSS>/
        gnss.jsonl    {"recv_t", "topic", "payload"}  … 受信したペイロードをそのまま
        vio.jsonl
        status.jsonl
        images.jsonl  ペイロードから jpeg_b64 を除き、保存ファイル名 "file" を追加
        images/<device>_<seq>.jpg
        other.jsonl   上記以外（JSON でないものは base64）
    """

    def __init__(self, data_root: Path):
        self.dir = data_root / datetime.now().strftime("%Y%m%d-%H%M%S")
        (self.dir / "images").mkdir(parents=True, exist_ok=True)
        self._files: dict[str, object] = {}
        self.bytes_written = 0

    def _write(self, name: str, obj: dict) -> None:
        f = self._files.get(name)
        if f is None:
            f = open(self.dir / f"{name}.jsonl", "a", encoding="utf-8", buffering=1)
            self._files[name] = f
        line = json.dumps(obj, ensure_ascii=False, separators=(",", ":"))
        f.write(line + "\n")
        self.bytes_written += len(line) + 1

    def record(self, kind: str, topic: str, recv_t: float, payload, raw: bytes) -> str | None:
        """保存し、画像なら保存した相対パスを返す。"""
        if kind == "image" and isinstance(payload, dict) and "jpeg_b64" in payload:
            jpeg = base64.b64decode(payload["jpeg_b64"])
            name = f"{payload.get('device', 'dev')}_{int(payload.get('seq', 0)):06d}.jpg"
            (self.dir / "images" / name).write_bytes(jpeg)
            self.bytes_written += len(jpeg)
            meta = {k: v for k, v in payload.items() if k != "jpeg_b64"}
            meta["file"] = f"images/{name}"
            meta["jpeg_bytes"] = len(jpeg)
            self._write("images", {"recv_t": recv_t, "topic": topic, "payload": meta})
            return f"images/{name}"
        if kind in ("gnss", "vio", "status"):
            self._write(kind, {"recv_t": recv_t, "topic": topic, "payload": payload})
        elif payload is not None:
            self._write("other", {"recv_t": recv_t, "topic": topic, "payload": payload})
        else:
            self._write("other", {"recv_t": recv_t, "topic": topic, "raw_b64": base64.b64encode(raw).decode()})
        return None

    def close(self) -> None:
        for f in self._files.values():
            f.close()


# --------------------------------------------------------------------------- 中継
class Hub:
    def __init__(self, loop: asyncio.AbstractEventLoop, recorder: Recorder, data_root: Path, broker: str):
        self.loop = loop
        self.rec = recorder
        self.data_root = data_root
        self.broker = broker
        self.clients: set[web.WebSocketResponse] = set()
        self.latest: dict[str, dict] = {}      # kind -> 最新イベント
        self.devices: dict[str, dict] = {}     # device -> status
        self.recent: deque[dict] = deque(maxlen=200)  # 生データ表示の初期表示用
        self.counts: dict[str, int] = {}
        self.bytes_in = 0
        self.mqtt_connected = False
        self._rate_window: deque[tuple[float, str, int]] = deque()
        self.started = time.time()

    # paho のスレッドから呼ばれる
    def on_mqtt(self, topic: str, raw: bytes) -> None:
        self.loop.call_soon_threadsafe(self._handle, topic, raw, time.time())

    def set_mqtt(self, ok: bool) -> None:
        self.loop.call_soon_threadsafe(self._set_mqtt, ok)

    def _set_mqtt(self, ok: bool) -> None:
        self.mqtt_connected = ok

    def _handle(self, topic: str, raw: bytes, recv_t: float) -> None:
        parts = topic.split("/")
        kind = parts[2] if len(parts) >= 3 else "other"
        try:
            payload = json.loads(raw)
        except (ValueError, UnicodeDecodeError):
            payload = None
        try:
            image_path = self.rec.record(kind, topic, recv_t, payload, raw)
        except Exception:  # 保存失敗でも表示は続ける
            log.exception("record failed: %s", topic)
            image_path = None

        self.counts[kind] = self.counts.get(kind, 0) + 1
        self.bytes_in += len(raw)
        self._rate_window.append((recv_t, kind, len(raw)))

        view = payload
        if isinstance(payload, dict) and "jpeg_b64" in payload:
            view = dict(payload)
            view["jpeg_b64"] = f"<base64 {len(payload['jpeg_b64'])} chars>"
        event = {
            "kind": kind, "topic": topic, "recv_t": recv_t, "size": len(raw),
            "payload": view if view is not None else f"<binary {len(raw)} bytes>",
        }
        if image_path:
            event["image_url"] = f"/data/{self.rec.dir.name}/{image_path}"
        if kind == "status" and isinstance(payload, dict):
            self.devices[payload.get("device", parts[1] if len(parts) > 1 else "?")] = payload
        self.latest[kind] = event
        self.recent.append(event)
        self._broadcast({"msg": "event", "event": event})

    def stats(self) -> dict:
        now = time.time()
        while self._rate_window and now - self._rate_window[0][0] > 5:
            self._rate_window.popleft()
        rates: dict[str, float] = {}
        bps = 0
        for _, k, n in self._rate_window:
            rates[k] = rates.get(k, 0) + 1 / 5
            bps += n
        return {
            "msg": "stats",
            "mqtt_connected": self.mqtt_connected,
            "broker": self.broker,
            "session": self.rec.dir.name,
            "session_path": str(self.rec.dir),
            "counts": self.counts,
            "rates": rates,
            "kbps_in": bps * 8 / 1000 / 5,
            "bytes_in": self.bytes_in,
            "bytes_saved": self.rec.bytes_written,
            "devices": self.devices,
            "uptime_s": now - self.started,
        }

    def _broadcast(self, obj: dict) -> None:
        if not self.clients:
            return
        text = json.dumps(obj, ensure_ascii=False)
        for ws in list(self.clients):
            if ws.closed:
                self.clients.discard(ws)
                continue
            asyncio.ensure_future(self._safe_send(ws, text))

    async def _safe_send(self, ws: web.WebSocketResponse, text: str) -> None:
        try:
            await ws.send_str(text)
        except Exception:
            self.clients.discard(ws)

    async def stats_loop(self) -> None:
        while True:
            await asyncio.sleep(1)
            self._broadcast(self.stats())


# --------------------------------------------------------------------------- MQTT
def start_mqtt(hub: Hub, host: str, port: int, topic: str, tls: dict | None = None) -> mqtt.Client:
    client_id = tls["client_id"] if tls else f"gnssvio-subscriber-{int(time.time())}"
    c = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id=client_id)
    if tls:
        c.tls_set(ca_certs=tls["ca"], certfile=tls["cert"], keyfile=tls["key"])

    def on_connect(client, userdata, flags, reason_code, properties):
        log.info("MQTT connected %s:%d (%s) → subscribe %s", host, port, reason_code, topic)
        client.subscribe(topic, qos=1)
        hub.set_mqtt(True)

    def on_disconnect(client, userdata, flags, reason_code, properties):
        log.warning("MQTT disconnected (%s)", reason_code)
        hub.set_mqtt(False)

    c.on_connect = on_connect
    c.on_disconnect = on_disconnect
    c.on_message = lambda client, userdata, m: hub.on_mqtt(m.topic, m.payload)
    c.reconnect_delay_set(1, 10)
    c.connect_async(host, port, keepalive=30)
    c.loop_start()
    return c


# --------------------------------------------------------------------------- HTTP
def build_app(hub: Hub) -> web.Application:
    app = web.Application()

    async def index(_):
        return web.FileResponse(STATIC / "index.html")

    async def ws_handler(request):
        ws = web.WebSocketResponse(heartbeat=20)
        await ws.prepare(request)
        hub.clients.add(ws)
        # 接続直後に現在の状態を送る
        await ws.send_str(json.dumps({"msg": "hello", "stats": hub.stats(),
                                      "latest": hub.latest, "recent": list(hub.recent)}, ensure_ascii=False))
        async for m in ws:
            if m.type == WSMsgType.ERROR:
                break
        hub.clients.discard(ws)
        return ws

    async def sessions(_):
        items = []
        for d in sorted(hub.data_root.iterdir(), reverse=True):
            if d.is_dir():
                files = {p.name: p.stat().st_size for p in d.glob("*.jsonl")}
                n_img = sum(1 for _ in (d / "images").glob("*.jpg")) if (d / "images").exists() else 0
                items.append({"name": d.name, "files": files, "images": n_img})
        return web.json_response(items)

    app.router.add_get("/", index)
    app.router.add_get("/ws", ws_handler)
    app.router.add_get("/api/sessions", sessions)
    app.router.add_static("/static", STATIC)
    app.router.add_static("/data", hub.data_root, show_index=True)
    return app


async def main(args) -> None:
    data_root = Path(args.data).resolve()
    data_root.mkdir(parents=True, exist_ok=True)
    rec = Recorder(data_root)
    tls = None
    if args.aws:
        sec = Path(args.aws_dir).resolve()
        args.broker = (sec / "endpoint.txt").read_text().strip()
        args.broker_port = 8883 if args.broker_port == 1883 else args.broker_port
        tls = {"ca": str(sec / "AmazonRootCA1.pem"), "cert": str(sec / args.aws_thing / "cert.pem"),
               "key": str(sec / args.aws_thing / "private.key"), "client_id": f"gnssvio-{args.aws_thing}"}
    label = f"AWS IoT ({args.broker.split('.')[0][:6]}…:{args.broker_port})" if args.aws else f"{args.broker}:{args.broker_port}"
    hub = Hub(asyncio.get_running_loop(), rec, data_root, label)
    client = start_mqtt(hub, args.broker, args.broker_port, args.topic, tls)

    runner = web.AppRunner(build_app(hub), access_log=None)
    await runner.setup()
    await web.TCPSite(runner, args.host, args.http_port).start()
    log.info("保存先: %s", rec.dir)
    log.info("ダッシュボード: http://%s:%d/", "localhost" if args.host in ("0.0.0.0", "127.0.0.1") else args.host, args.http_port)
    try:
        await hub.stats_loop()
    finally:
        client.loop_stop()
        client.disconnect()
        rec.close()
        await runner.cleanup()


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description="GNSS×VIO MQTT Subscriber")
    ap.add_argument("--broker", default="127.0.0.1", help="MQTT Broker のホスト")
    ap.add_argument("--broker-port", type=int, default=1883)
    ap.add_argument("--topic", default="gnssvio/+/#")
    ap.add_argument("--aws", action="store_true", help="AWS IoT Core に TLS(8883) で接続する")
    ap.add_argument("--aws-dir", default=str(ROOT.parent / "secrets" / "aws"), help="setup.ps1 の出力先")
    ap.add_argument("--aws-thing", default="pc-subscriber", help="使用する証明書の Thing 名")
    ap.add_argument("--data", default=str(ROOT.parent / "data"), help="保存先のルート")
    ap.add_argument("--host", default="127.0.0.1", help="ダッシュボードの待受アドレス")
    ap.add_argument("--http-port", type=int, default=8080)
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s", datefmt="%H:%M:%S")
    try:
        asyncio.run(main(ap.parse_args()))
    except KeyboardInterrupt:
        pass
