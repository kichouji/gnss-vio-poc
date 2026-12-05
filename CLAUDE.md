# CLAUDE.md

このリポジトリで作業する AI エージェント向けの指示です。概要は [README.md](README.md)、環境構築は [docs/SETUP.md](docs/SETUP.md)、データ形式は [docs/MQTT.md](docs/MQTT.md) を参照してください。

## プロジェクト

GNSS・VIO（ARCore）・カメラ画像を Android（POCO X7 Pro）で取得し、MQTT で PC に送って表示・保存する PoC です。
送信先は、LAN の Mosquitto（STEP 2）と AWS IoT Core（STEP 3）の 2 つ。ユーザーとのやりとりと資料は **日本語** で書きます。

## 構成

- `android/` — Kotlin / Jetpack Compose / ARCore / Eclipse Paho mqttv3。パッケージは `jp.poc.gnssvio`
  - センサー → `data/Telemetry.kt`（StateFlow の掲示板）→ UI（`ui/`）と送信（`net/MqttLink.kt`）。この一方向の流れを崩さない
  - ARCore の更新と描画は GL スレッド（`ar/ArRenderer.kt`）。UI は Telemetry を読むだけにする
- `subscriber/` — Python（aiohttp + paho-mqtt）。`server.py` が受信・保存・ダッシュボード配信、`static/` は外部ライブラリを使わない（オフラインで動かすため）
- `broker/` — Mosquitto の Docker Compose（WSL2 の Docker で動かす）
- `infra/aws/` — `setup.ps1` / `teardown.ps1`（AWS CLI、プロファイル `gnssvio`、リージョン `ap-northeast-1`）
- `docs/` — 手順書・仕様書・アプリ解説（`app-guide.html`）。**GitHub Pages の公開元**

## コマンド

Android のビルド（Bash から実行する場合。TEMP が 8.3 短縮パスだと Gradle が起動しないため、TEMP を差し替える）:

```bash
cd android
JAVA_HOME='C:\Program Files\Android\Android Studio\jbr' TEMP="$USERPROFILE/.gradle/tmp" TMP="$USERPROFILE/.gradle/tmp" ./gradlew.bat assembleDebug
```

- 端末へのインストール: `adb install -r app/build/outputs/apk/debug/app-debug.apk`（adb は `%LOCALAPPDATA%\Android\Sdk\platform-tools`）。Xiaomi はインストールのたびに端末側で確認ダイアログが出るので、ユーザーに許可を頼む
- 端末の画面確認: `adb exec-out screencap -p`。画面ロック中は真っ黒になるので、ユーザーに解除を頼む
- PC 側: `.venv\Scripts\python.exe subscriber\server.py [--aws]` → http://localhost:8080/
- 端末なしの確認: `.venv\Scripts\python.exe subscriber\tools\fake_publisher.py [--aws] --seconds 30`
- Mosquitto: プロジェクト直下で `wsl -d Ubuntu-24.04 --cd "$PWD\broker" -- docker compose up -d`
- AWS: `aws sso login --profile gnssvio` が切れていたらユーザーに再ログインを頼む（認証情報の入力はしない）

## 守ること

- **秘密情報をコミットしない。** `secrets/`、`android/app/src/main/assets/aws/`（証明書・秘密鍵）、`data/`、`local.properties` は `.gitignore` 済み。コミット前に `git status` で確認する
- **個人情報を資料やコードに書かない。** PC のユーザー名、自宅 LAN の IP、AWS アカウント ID、IoT エンドポイント、Identity Center の URL、位置座標、端末のシリアル番号は伏せ字（`<PCのIP>` など）にする。リポジトリは Public で、`docs/` は GitHub Pages で公開されている
- AWS IoT Core では、CONNACK を受け取る前に PUBLISH しない（切断される）。keep-alive は 30 秒以上にする
- IoT ポリシーは最小権限を保つ（端末は自分のトピックへの Publish のみ、PC は Subscribe / Receive のみ）。KMS などの追加サービスは使わない方針
- MQTT のペイロードを変えたら `docs/MQTT.md` を、手順を変えたら `docs/SETUP.md` を更新する
- Kotlin の KDoc に `/*` を含む文字列（例: `gnssvio/<device>/*`）を書かない（コメントが入れ子になる）
- コミットとプッシュは、ユーザーに頼まれたときだけ行う
