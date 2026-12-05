# GNSS × VIO データ収集・遠隔通信システム（PoC）

Android 端末（Xiaomi POCO X7 Pro）で **GNSS による位置**、**VIO（Visual-Inertial Odometry）による相対位置と姿勢**、**カメラ画像**を取得し、MQTT で送って PC で表示・保存する技術検証です。
最終的には、docomo のモバイル回線から **AWS IoT Core** を経由して、自宅 PC で受信できるところまで動作を確認しています。

📖 **入門者向けのアプリ解説（GitHub Pages）: https://kichouji.github.io/gnss-vio-poc/**

```
POCO X7 Pro ──(Wi-Fi / docomo LTE, MQTT)──▶ Mosquitto（LAN） または AWS IoT Core ──▶ PC Subscriber（表示・保存）
  GNSS / VIO(ARCore) / カメラ
```

## できること

| STEP | 内容 | 状態 |
|---|---|---|
| 1 | Android 単体で GNSS・VIO・カメラ画像を取得し、端末の画面に表示 | ✅ |
| 2 | 自宅 Wi-Fi 経由で PC の Mosquitto に送信し、PC で表示・保存 | ✅ |
| 3 | モバイル回線から AWS IoT Core 経由で PC に送信 | ✅ |

- **Android アプリ**（Kotlin / Jetpack Compose / ARCore）
  - GNSS: 緯度経度・精度・TTFF、天空図、C/N0、衛星システム別・L1/L5 別の使用状況
  - VIO: 位置（x, y, z）・姿勢（クォータニオン、yaw/pitch/roll）・上から見た軌跡・特徴点の描画
  - カメラ: ARCore のフレームから 1 秒ごとに JPEG を取得
  - LINK: LAN（Mosquitto）と AWS IoT（X.509 証明書 + TLS）を切り替えて MQTT で送信
- **PC Subscriber**（Python / aiohttp / paho-mqtt）
  - 受信データを `data/<日時>/` に JSONL と JPEG で保存
  - ブラウザで見るダッシュボード（オフラインで動作。GNSS 軌跡、VIO 軌跡、姿勢、カメラ、天空図、推移グラフ、生データ表示）

## ドキュメント

| 資料 | 内容 |
|---|---|
| [アプリ解説（GitHub Pages）](https://kichouji.github.io/gnss-vio-poc/) | 仕組みを入門者向けに解説（衛星測位、VIO、YUV と JPEG、画面描画、MQTT、TLS と証明書、開発中の事件簿） |
| [docs/SETUP.md](docs/SETUP.md) | 開発環境をゼロから再現する手順（PC・スマホ・AWS）と、トラブルシューティング |
| [docs/MQTT.md](docs/MQTT.md) | MQTT のトピック・ペイロード仕様と、PC 側の保存形式 |
| [requirements.md](requirements.md) | 要求定義書 |

## クイックスタート

詳しい手順は [docs/SETUP.md](docs/SETUP.md) を参照してください。ここでは概要だけを示します。

```powershell
# PC 側の Python 環境
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt

# STEP 2: LAN の Mosquitto（WSL2 の Docker）を起動し、Subscriber を起動
wsl -d Ubuntu-24.04 --cd "$PWD\broker" -- docker compose up -d
.\.venv\Scripts\python.exe subscriber\server.py          # → http://localhost:8080/

# STEP 3: AWS IoT Core のリソースを作成し（要 AWS CLI + SSO プロファイル gnssvio）、AWS 経由で受信
pwsh -File infra\aws\setup.ps1
.\.venv\Scripts\python.exe subscriber\server.py --aws

# Android アプリのビルドとインストール（USB デバッグを有効にした端末を接続）
cd android
.\gradlew.bat installDebug
```

端末がなくても、疑似データで PC 側の動作を確認できます。

```powershell
.\.venv\Scripts\python.exe subscriber\tools\fake_publisher.py --seconds 60
```

## ディレクトリ構成

```
android/          Android アプリ（Kotlin / Compose / ARCore / Paho MQTT）
broker/           Mosquitto の Docker Compose 設定（STEP 2 用、LAN 内専用）
subscriber/       PC 側 Subscriber（受信・保存・ダッシュボード）と疑似 Publisher
infra/aws/        AWS IoT Core の構築・削除スクリプト（PowerShell + AWS CLI）
docs/             手順書・仕様書・アプリ解説（docs/ が GitHub Pages の公開元）
requirements.md   要求定義書
```

次のものは Git の対象外です。

- `secrets/`、`android/app/src/main/assets/aws/`: AWS IoT の証明書と秘密鍵（`infra/aws/setup.ps1` が生成）
- `data/`: 受信データ
- `.venv/`、`android/local.properties`: 各 PC の環境

## 動作確認環境

- 端末: Xiaomi POCO X7 Pro 日本版（Android 16 / HyperOS 3.0、ARCore 1.57）
- PC: Windows 11、WSL2（Ubuntu 24.04）+ Docker、Python 3.13、Android Studio 2026.2
- クラウド: AWS IoT Core（東京リージョン）。認証には IAM Identity Center（SSO）を使用

## 注意

- これは技術検証（PoC）です。独自の測位アルゴリズムの開発や、GNSS と VIO の高度なセンサーフュージョンは対象外です。
- STEP 2 の Mosquitto は、**認証なし・平文**の設定です。家庭内 LAN 以外には公開しないでください。
- STEP 3 では、手軽さを優先して証明書をアプリに同梱しています。製品にする場合は、端末ごとに証明書を発行する仕組みが必要です。
- AWS IoT Core はメッセージ数で課金されます。使わないときは、アプリの LINK タブで送信を停止してください。
