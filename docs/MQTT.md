# MQTT トピック・ペイロード仕様（schema v1）

Android アプリ（Publisher）から送信するメッセージの仕様です。実装は
[Payloads.kt](../android/app/src/main/java/jp/poc/gnssvio/net/Payloads.kt) と
[MqttLink.kt](../android/app/src/main/java/jp/poc/gnssvio/net/MqttLink.kt)。

## トピック

| トピック | 頻度 | QoS | retain | 内容 |
|---|---|---|---|---|
| `gnssvio/<device>/gnss` | 1 Hz | 0 | – | 測位結果と全衛星の観測情報 |
| `gnssvio/<device>/vio` | 10 Hz（TRACKING 中のみ） | 0 | – | VIO の位置・姿勢 |
| `gnssvio/<device>/image` | 撮影ごと（1 秒間隔） | 0 | – | JPEG（base64） |
| `gnssvio/<device>/status` | 接続時・切断時 | 1 | ✔ | online / offline。異常切断時は LWT で offline |

`<device>` はアプリの LINK タブで設定する端末 ID（既定 `poco-x7pro`）。
Subscriber は `gnssvio/+/#` を購読します。

| 接続先 | URL | 認証 | クライアント ID |
|---|---|---|---|
| STEP 2：LAN の Mosquitto | `tcp://<PC の IP>:1883` | なし | `gnssvio-<device>` |
| STEP 3：AWS IoT Core | `ssl://<endpoint>:8883`（または 443 + ALPN `x-amzn-mqtt-ca`） | X.509 クライアント証明書 | `gnssvio-poco-x7pro`（IoT ポリシーで固定。端末 ID も `poco-x7pro` 固定） |

AWS IoT Core では、keep-alive は 30 秒以上にし、CONNACK を受け取るまで PUBLISH を送らないこと（送ると切断される）。

### 順番と欠落

- **AWS IoT Core はメッセージの順番を保証しない。** 屋外テスト（18.5 分）では、VIO の 10,293 件のうち約 180 件が前後して届いた
- 受信側は `seq`（トピック・端末ごとの連番）で並べ替える、または古い番号を捨てること。ダッシュボードは、それまでに受け取った最大の番号以下のものを「遅れて届いたもの」として表示から除外している（生データ一覧と保存ファイルには残る）
- `seq` はアプリを起動するたびに 1 から始まる。番号が大きく戻った場合や、`online: true` の status を受け取った場合は、アプリが再起動したものとして扱う
- QoS 0 のため、通信が切れている間などに欠けることがある（同テストで 0.6〜3.5%）。欠けた番号は `seq` の飛びでわかる

## 共通フィールド

| キー | 型 | 説明 |
|---|---|---|
| `v` | int | スキーマ版（現在 1） |
| `type` | string | `gnss` / `vio` / `image` / `status` |
| `device` | string | 端末 ID |
| `seq` | int | トピックごとの連番（アプリ起動ごとに 1 から） |
| `t` | int | 送信時刻（端末の UNIX 時刻 ms） |

## gnss

```json
{
  "v": 1, "type": "gnss", "device": "poco-x7pro", "seq": 12, "t": 1796449000000,
  "fix": {
    "lat": 35.0, "lon": 139.0, "alt": 47.5,
    "hacc": 1.5, "vacc": 2.1, "speed": 0.0, "bearing": null, "time": 1796448999000
  },
  "ttff_ms": 3800,
  "sats": [
    { "c": "GPS", "svid": 5, "band": "L1", "cn0": 38.2, "used": true, "az": 123.0, "el": 45.0 },
    { "c": "GPS", "svid": 5, "band": "L5", "cn0": 33.1, "used": true, "az": 123.0, "el": 45.0 }
  ]
}
```

| キー | 説明 |
|---|---|
| `fix` | 未測位なら `null`。`lat`/`lon`(度, WGS84)、`alt`(m, 楕円体高)、`hacc`/`vacc`(m, 68%)、`speed`(m/s)、`bearing`(度)、`time`(測位時刻 ms) |
| `ttff_ms` | 初回測位までの時間（未取得なら `null`） |
| `sats[]` | 衛星×周波数ごと。`c`=衛星システム（GPS/QZSS/Galileo/BeiDou/GLONASS/NavIC/SBAS）、`band`=L1/L5/OTHER、`cn0`=dB-Hz、`used`=測位に使用、`az`/`el`=方位角/仰角(度) |

## vio

```json
{
  "v": 1, "type": "vio", "device": "poco-x7pro", "seq": 120, "t": 1796449000100,
  "ts_ns": 123456789000, "tracking": "TRACKING", "failure": null,
  "pos": [-0.52, 0.02, -0.47], "quat": [0.01, 0.70, 0.02, 0.71], "ypr": [118.0, -90.0, -34.0],
  "dist": 0.85, "features": 42, "fps": 59.0
}
```

| キー | 説明 |
|---|---|
| `ts_ns` | ARCore フレームのタイムスタンプ（ns、端末の起動からの時間） |
| `tracking` / `failure` | ARCore の TrackingState / TrackingFailureReason |
| `pos` | 原点（アプリ起動時、または原点リセット時の位置）からの位置 [x, y, z] (m)。ARCore ワールド座標：y が上、-z が開始時の正面方向 |
| `quat` | 画面の向きに合わせたカメラ姿勢 [qx, qy, qz, qw]（`displayOrientedPose`） |
| `ypr` | yaw / pitch / roll（度）。yaw は開始時の正面を 0 として右回りが正 |
| `dist` | 原点からの累積移動距離 (m) |
| `features` | 描画した特徴点の数 |
| `fps` | ARCore の更新レート |

## image

```json
{
  "v": 1, "type": "image", "device": "poco-x7pro", "seq": 45, "t": 1796449000200,
  "captured_t": 1796449000150, "w": 640, "h": 480, "rot": 90, "format": "jpeg",
  "jpeg_b64": "/9j/4AAQ..."
}
```

| キー | 説明 |
|---|---|
| `w` / `h` | JPEG の解像度（センサーの向きのまま。横長） |
| `rot` | 正しい向きで表示するための時計回りの回転角（度） |
| `jpeg_b64` | JPEG（品質 80）の base64。1 枚およそ 8〜11 KB（base64 後） |

## status（retain）

```json
{ "v": 1, "type": "status", "device": "poco-x7pro", "t": 1796449000000,
  "online": true, "app": "0.2.0", "model": "Xiaomi 2412DPC0AG", "android": "16" }
```

## PC 側の保存形式

Subscriber は起動ごとに `data/<YYYYmmdd-HHMMSS>/` を作成します。

| ファイル | 内容 |
|---|---|
| `gnss.jsonl` / `vio.jsonl` / `status.jsonl` | 1 行 1 メッセージ。`{"recv_t": PC受信時刻(秒), "topic": ..., "payload": 受信ペイロードそのまま}` |
| `images.jsonl` | 画像メッセージから `jpeg_b64` を除き、`file`（保存先）と `jpeg_bytes` を追加したもの |
| `images/<device>_<seq>.jpg` | 受信した JPEG（センサーの向きのまま。`rot` で回転して表示） |
| `other.jsonl` | 上記以外のトピック |
