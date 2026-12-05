"""端末なしで Subscriber を確認するための疑似 Publisher（Android と同じペイロード形式）。

  python subscriber/tools/fake_publisher.py --broker 127.0.0.1 --seconds 60
  python subscriber/tools/fake_publisher.py --aws --seconds 30   # AWS IoT Core へ（スマホの証明書を使用）
"""
import argparse
import base64
import io
import json
import math
import random
import time

import numpy as np
import paho.mqtt.client as mqtt
from pathlib import Path
from PIL import Image, ImageDraw

CONST = [("GPS", 12), ("QZSS", 4), ("Galileo", 9), ("BeiDou", 14), ("GLONASS", 8)]


def jpeg_frame(i: int) -> bytes:
    w, h = 640, 480
    x = np.linspace(0, 1, w)[None, :]
    y = np.linspace(0, 1, h)[:, None]
    r = (np.sin(x * 6 + i * 0.3) * 0.5 + 0.5) * 120
    g = (np.cos(y * 5 + i * 0.2) * 0.5 + 0.5) * 140
    b = np.full((h, w), 90.0)
    img = Image.fromarray(np.dstack([r + 0 * y, g + 0 * x, b]).astype("uint8"))
    d = ImageDraw.Draw(img)
    d.text((20, 20), f"FAKE FRAME #{i}", fill=(255, 255, 255))
    buf = io.BytesIO()
    img.save(buf, "JPEG", quality=70)
    return buf.getvalue()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--broker", default="127.0.0.1")
    ap.add_argument("--port", type=int, default=1883)
    ap.add_argument("--device", default="fake-device")
    ap.add_argument("--seconds", type=float, default=60)
    ap.add_argument("--aws", action="store_true", help="AWS IoT Core に接続（Thing poco-x7pro の証明書を使用）")
    a = ap.parse_args()

    client_id = f"fake-{a.device}"
    if a.aws:
        sec = Path(__file__).resolve().parents[2] / "secrets" / "aws"
        a.device = "poco-x7pro"            # IoT ポリシーで送信先が gnssvio/poco-x7pro/* に限定されている
        a.broker = (sec / "endpoint.txt").read_text().strip()
        a.port = 8883
        client_id = "gnssvio-poco-x7pro"
    topic = lambda t: f"gnssvio/{a.device}/{t}"
    c = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id=client_id)
    if a.aws:
        c.tls_set(ca_certs=str(sec / "AmazonRootCA1.pem"), certfile=str(sec / "poco-x7pro" / "cert.pem"),
                  keyfile=str(sec / "poco-x7pro" / "private.key"))
    c.will_set(topic("status"), json.dumps({"v": 1, "type": "status", "device": a.device, "online": False, "t": 0}), 1, True)
    c.on_disconnect = lambda *x: print(time.strftime("%X"), "disconnected:", x[3], flush=True)
    c.on_connect = lambda *x: print(time.strftime("%X"), "connected:", x[3], flush=True)
    c.connect(a.broker, a.port)
    c.loop_start()
    # CONNACK を受け取る前に送信すると AWS IoT Core に切断されるため、接続完了を待つ
    for _ in range(100):
        if c.is_connected():
            break
        time.sleep(0.05)
    now_ms = lambda: int(time.time() * 1000)
    c.publish(topic("status"), json.dumps({"v": 1, "type": "status", "device": a.device, "t": now_ms(),
                                            "online": True, "app": "fake", "model": "Simulator", "android": "-"}), 1, True)

    rnd = random.Random(1)
    sats = [(cn, s, rnd.uniform(0, 360), rnd.uniform(5, 85)) for cn, n in CONST for s in range(1, n + 1)]
    lat0, lon0 = 35.0, 139.0  # 疑似座標（実在の場所とは無関係）
    t0 = time.time()
    seq = {"gnss": 0, "vio": 0, "image": 0}
    next_gnss = next_img = t0
    while time.time() - t0 < a.seconds:
        t = time.time() - t0
        # VIO: 半径 3m の円を歩く
        ang = t * 0.25
        x, z = 3 * math.cos(ang) - 3, 3 * math.sin(ang)
        yaw = math.degrees(-ang) % 360 - 180
        seq["vio"] += 1
        c.publish(topic("vio"), json.dumps({
            "v": 1, "type": "vio", "device": a.device, "seq": seq["vio"], "t": now_ms(), "ts_ns": int(t * 1e9),
            "tracking": "TRACKING", "failure": None, "pos": [x, 0.05 * math.sin(t), z],
            "quat": [0, math.sin(ang / 2), 0, math.cos(ang / 2)], "ypr": [yaw, 5 * math.sin(t), 3 * math.cos(t * 0.7)],
            "dist": 3 * ang, "features": 120 + int(40 * math.sin(t)), "fps": 30.0}))
        if time.time() >= next_gnss:
            next_gnss += 1
            seq["gnss"] += 1
            s_list = []
            for cn, svid, az, el in sats:
                cn0 = max(0.0, 18 + el / 3 + rnd.gauss(0, 2))
                for band in (["L1", "L5"] if cn in ("GPS", "QZSS", "Galileo") and svid % 2 else ["L1"]):
                    s_list.append({"c": cn, "svid": svid, "band": band, "cn0": round(cn0 - (3 if band == "L5" else 0), 1),
                                   "used": el > 15 and cn0 > 25, "az": round((az + t * 0.05) % 360, 1), "el": round(el, 1)})
            c.publish(topic("gnss"), json.dumps({
                "v": 1, "type": "gnss", "device": a.device, "seq": seq["gnss"], "t": now_ms(),
                "fix": {"lat": lat0 + z / 111_000 + rnd.gauss(0, 1e-6), "lon": lon0 + x / 91_000 + rnd.gauss(0, 1e-6),
                        "alt": 40 + rnd.gauss(0, 0.5), "hacc": abs(rnd.gauss(3.5, 0.8)), "vacc": 5.0,
                        "speed": 0.75, "bearing": (math.degrees(ang) + 90) % 360, "time": now_ms()},
                "ttff_ms": 5700, "sats": s_list}))
        if time.time() >= next_img:
            next_img += 1
            seq["image"] += 1
            jp = jpeg_frame(seq["image"])
            c.publish(topic("image"), json.dumps({
                "v": 1, "type": "image", "device": a.device, "seq": seq["image"], "t": now_ms(), "captured_t": now_ms(),
                "w": 640, "h": 480, "rot": 0, "format": "jpeg", "jpeg_b64": base64.b64encode(jp).decode()}))
        time.sleep(0.1)

    c.publish(topic("status"), json.dumps({"v": 1, "type": "status", "device": a.device, "t": now_ms(), "online": False}), 1, True).wait_for_publish()
    c.loop_stop()
    c.disconnect()


if __name__ == "__main__":
    main()
