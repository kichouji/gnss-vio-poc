# 開発環境 構築手順（STEP 1 完了時点）

GNSS＋VIO データ収集・遠隔通信システム（[要求定義書](../requirements.md)）の開発環境を、ゼロから再現するための手順です。
STEP 1（Android 端末単体での動作）と、STEP 2 で使う MQTT Broker の起動までを対象とします。

- 作成日: 2026-12-05
- 担当の凡例: 👤 = 人の操作が必要（管理者権限・ライセンス同意・スマホ操作）／ 🤖 = コマンドで自動化可能

---

## 0. 構成と前提

```
Android (POCO X7 Pro)  ──Wi-Fi──▶  Windows PC :1883  ──portproxy──▶  WSL2 (Ubuntu) / Docker / Mosquitto
  Publisher                         Subscriber (Python)
```

### 動作確認済み環境

| 区分 | 項目 | バージョン |
|---|---|---|
| PC | OS | Windows 11 Home (10.0.26300) |
| PC | WSL | 2.6.3.0 / Ubuntu-24.04 |
| PC | Docker (WSL 内) | 29.10.0 / Compose v5.8.0 |
| PC | Python | 3.13.3 |
| PC | Android Studio | 2026.2.2 (同梱 JBR: OpenJDK 25.0.4) |
| PC | Android SDK | Platform 37.0 / 37.1、Platform-Tools (adb) 37.0.3 |
| 端末 | 機種 | Xiaomi POCO X7 Pro 日本版（型番 2412DPC0AG / rodin） |
| 端末 | OS | Android 16 (API 36) / Xiaomi HyperOS 3.0 |
| 端末 | ARCore | Google Play Services for AR 1.57 |

### ビルド構成（`android/`）

| 項目 | バージョン |
|---|---|
| Gradle (Wrapper) | 9.9.3 |
| Android Gradle Plugin | 9.5.3 |
| Kotlin / Compose Compiler | 2.5.0 |
| Compose BOM | 2026.12.00 |
| ARCore SDK | 1.57.0 |
| compileSdk / targetSdk / minSdk | 37.1 / 36 / 30 |

---

## 1. PC 側の準備

### 1-1. 既存ツールの確認 🤖

以下がインストール済みであることが前提です（今回の PC には既にあったもの）。

| ツール | 用途 | 確認コマンド |
|---|---|---|
| Python 3.13 | PC 側 Subscriber | `python --version` |
| Git | ソース管理 | `git --version` |
| WSL2 + Ubuntu-24.04 | Mosquitto 実行環境 | `wsl -l -v` |
| Docker Engine（WSL 内） | Mosquitto コンテナ | `wsl -d Ubuntu-24.04 -- docker --version` |

> WSL 内の Docker は `sudo` なしで実行できる（ユーザーが `docker` グループ所属）状態を前提としています。

### 1-2. Android Studio のインストール 👤

```powershell
winget install Google.AndroidStudio
```

- 途中でライセンス同意（`Y`）と UAC（管理者権限）の確認が出ます。
- インストール後に **Android Studio を一度起動** し、セットアップウィザードを完了させます。
  1. 「Do not import settings」
  2. インストールタイプは **Standard**
  3. ライセンス画面で各項目を **Accept** → Finish（SDK の数 GB をダウンロード）
  4. 「Welcome to Android Studio」が出れば完了
- 結果として以下が入ります。
  - Android Studio: `C:\Program Files\Android\Android Studio`
  - JDK（JBR）: `C:\Program Files\Android\Android Studio\jbr`
  - Android SDK: `%LOCALAPPDATA%\Android\Sdk`

### 1-3. 環境変数の設定 🤖（ユーザー単位・管理者不要）

```powershell
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
[Environment]::SetEnvironmentVariable('ANDROID_HOME', $sdk, 'User')
[Environment]::SetEnvironmentVariable('JAVA_HOME', 'C:\Program Files\Android\Android Studio\jbr', 'User')
$p = [Environment]::GetEnvironmentVariable('Path','User')
if (($p -split ';') -notcontains "$sdk\platform-tools") {
  [Environment]::SetEnvironmentVariable('Path', ($p.TrimEnd(';') + ";$sdk\platform-tools"), 'User')
}
```

設定後は **ターミナル／Android Studio を開き直す** と反映されます。

### 1-4. Python 仮想環境 🤖

プロジェクト直下で実行します。

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install --upgrade pip
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
```

---

## 2. MQTT Broker（Mosquitto on WSL2 Docker）

### 2-1. コンテナの起動 🤖

設定ファイルはリポジトリに含まれています。

| ファイル | 内容 |
|---|---|
| [broker/docker-compose.yml](../broker/docker-compose.yml) | `eclipse-mosquitto:2.0.20`、ポート 1883 / 9001、`restart: unless-stopped` |
| [broker/config/mosquitto.conf](../broker/config/mosquitto.conf) | 1883（MQTT）、9001（WebSocket）、匿名接続許可（LAN 検証用） |

```powershell
wsl -d Ubuntu-24.04 --cd "$PWD\broker" -- docker compose up -d
```

停止する場合:

```powershell
wsl -d Ubuntu-24.04 --cd "$PWD\broker" -- docker compose down
```

> 認証なし・平文の設定です。家庭内 LAN 以外には公開しないでください（STEP 3 は AWS IoT Core を使用）。

### 2-2. LAN からの接続を許可 👤（管理者 PowerShell）

WSL2 は NAT モードのため、LAN 上のスマホからの接続はそのままでは WSL に届きません。
Windows の portproxy で `0.0.0.0:1883 → 127.0.0.1:1883`（WSL の localhost 転送）に中継します。
転送先を WSL の IP ではなく `127.0.0.1` にしているので、WSL 再起動で IP が変わっても設定し直す必要はありません。

**管理者として開いた PowerShell** で 1 回だけ実行します。

```powershell
netsh interface portproxy add v4tov4 listenaddress=0.0.0.0 listenport=1883 connectaddress=127.0.0.1 connectport=1883; Set-NetConnectionProfile -InterfaceAlias "イーサネット" -NetworkCategory Private; New-NetFirewallRule -DisplayName "MQTT 1883 (WSL Mosquitto)" -Direction Inbound -Protocol TCP -LocalPort 1883 -Action Allow -Profile Private
```

| 設定 | 内容 |
|---|---|
| portproxy | 0.0.0.0:1883 → 127.0.0.1:1883（IP Helper サービスが自動起動であること） |
| ネットワーク プロファイル | 「イーサネット」を Public → **Private** |
| ファイアウォール | 受信 TCP 1883 を Private プロファイルで許可 |

> `-InterfaceAlias` は PC の LAN アダプター名に合わせてください（`Get-NetConnectionProfile` で確認）。

### 2-3. 動作確認 🤖

```powershell
netsh interface portproxy show v4tov4
Get-NetTCPConnection -LocalPort 1883 -State Listen
```

Python で送受信を確認します（`<PCのIP>` は PC の LAN IP。今回の環境では <PCのIP>）。

```python
import time, paho.mqtt.client as mqtt
HOST = "<PCのIP>"
got = []
sub = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2)
sub.on_message = lambda c, u, m: got.append(m.payload.decode())
sub.connect(HOST, 1883); sub.subscribe("test/ping"); sub.loop_start()
time.sleep(0.5)
pub = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2)
pub.connect(HOST, 1883); pub.loop_start()
pub.publish("test/ping", "hello", qos=1).wait_for_publish()
time.sleep(1); print("received:", got)   # → received: ['hello']
```

---

## 3. スマホ（POCO X7 Pro）の準備 👤

1. **開発者向けオプションを有効化**: 設定 → デバイス情報 → 「OS バージョン」を 7 回タップ
2. 設定 → 追加設定 → 開発者向けオプション で以下を **オン**
   - **USB デバッグ**
   - **USB 経由でインストール**（Mi アカウントへのログインと SIM の挿入が必要。警告は数秒待ってから同意）
3. PC と USB ケーブルで接続し、スマホに出る「USB デバッグを許可しますか？」で
   **「このコンピュータを常に許可する」にチェック → OK**
4. ARCore の確認: Play ストアで「Google Play Services for AR」がインストール済みであること

### 確認 🤖

```powershell
adb devices -l
```

`<シリアル>  device  product:rodin_global model:2412DPC0AG ...` と表示されれば OK です。

---

## 4. Android アプリのビルドとインストール

### 4-1. ソース構成

```
android/
├─ settings.gradle.kts / build.gradle.kts / gradle.properties
├─ gradlew, gradlew.bat, gradle/wrapper/      … Gradle 9.9.3 Wrapper
├─ local.properties                            … sdk.dir（各 PC で生成。Git 管理外）
└─ app/
   ├─ build.gradle.kts
   └─ src/main/
      ├─ AndroidManifest.xml                   … CAMERA / FINE_LOCATION / ARCore required
      └─ java/jp/poc/gnssvio/
         ├─ MainActivity.kt                    … 権限・ARCore セッション・ライフサイクル
         ├─ data/Telemetry.kt                  … センサー → UI の StateFlow
         ├─ gnss/GnssTracker.kt                … LocationManager + GnssStatus
         ├─ ar/ArRenderer.kt                   … ARCore 更新・VIO 姿勢・画像取得
         ├─ ar/BackgroundRenderer.kt           … カメラ映像描画（GLES2）
         ├─ ar/PointCloudRenderer.kt           … 特徴点描画
         ├─ util/YuvJpeg.kt                    … YUV_420_888 → NV21 → JPEG
         └─ ui/                                … Compose UI（GNSS / VIO / CAMERA タブ）
```

### 4-2. local.properties の作成 🤖（初回のみ）

Android Studio で `android/` を開くと自動生成されます。コマンドで作る場合は次のとおりです。

```powershell
"sdk.dir=" + ("$env:LOCALAPPDATA\Android\Sdk" -replace '\\','\\') | Set-Content android\local.properties -Encoding ascii
```

### 4-3. ビルド＆インストール

**方法 A: Android Studio** 👤
`android/` フォルダを開き、端末を選んで ▶（Run）を押します。

**方法 B: コマンドライン** 🤖

```powershell
cd android
.\gradlew.bat installDebug
adb shell am start -n jp.poc.gnssvio/.MainActivity
```

- 初回は Gradle 本体・AGP・依存ライブラリ・Android 37.1 SDK Platform をダウンロードするため数分かかります。
- **インストールのたびに、スマホ側に Xiaomi の確認ダイアログが出ます。** 放置すると自動で拒否されるので許可してください。

### 4-4. 動作確認

| タブ | 確認項目 | 確認時の実測（室内・窓際） |
|---|---|---|
| GNSS | 緯度経度・精度・天空図・C/N0 | TTFF 5.7 s、±3.6 m、使用 15〜18 / 受信 57 機、L5 使用あり |
| VIO | 軌跡・XYZ・Yaw/Pitch/Roll・特徴点 | 約 60 fps で TRACKING |
| CAMERA | サムネイル・解像度・取得枚数 | 640×480、1 秒間隔、JPEG 約 8 KB |

---

## 5. トラブルシューティング（今回実際に起きたもの）

| 症状 | 原因 | 対処 |
|---|---|---|
| `adb devices` が `unauthorized` | スマホ側でデバッグ許可をしていない／ダイアログを見逃した | 画面ロックを解除して許可。出ない場合は開発者向けオプション →「USB デバッグ認証を取り消す」→ USB デバッグを再度オン → ケーブルを抜き差し |
| `INSTALL_FAILED_USER_RESTRICTED` | Xiaomi のインストール確認ダイアログが拒否・タイムアウトした | 「USB 経由でインストール」をオンにし、インストール時の確認ダイアログを許可して再実行 |
| Gradle が `Unable to establish loopback connection` で起動しない | `TEMP` が 8.3 形式の短縮パス（`C:\Users\ABCDEF~1\...`）になっている環境で、JDK の内部通信に失敗する | ビルド前に `TEMP` / `TMP` を短縮名を含まないパスに変える（下記）。Android Studio からのビルドでは通常発生しない |
| `checkDebugAarMetadata` で「compile against version 37.1 or later」 | Compose BOM 2026.12.00 が Android 37.1 を要求 | `app/build.gradle.kts` に `compileSdkMinor = 1` を指定（設定済み） |
| スマホから 1883 に接続できない | WSL2 の NAT ／ファイアウォール／Public プロファイル | 2-2 の設定を確認。スマホと PC が同じサブネット（192.168.x.x）にいるか確認 |
| VIO が `PAUSED` で「暗すぎます」等が出る | カメラが塞がれている・暗い・特徴が少ない | 明るく模様のある方向に向け、端末をゆっくり動かす |

コマンドラインビルドで TEMP を回避する例:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$t = "$env:USERPROFILE\.gradle\tmp"; New-Item -ItemType Directory -Force $t | Out-Null
$env:TEMP = $t; $env:TMP = $t
cd android; .\gradlew.bat installDebug
```

---

## 6. 未着手・今後の作業

- [ ] Git リポジトリ化（`android/.gitignore` は作成済み。ルートの `.gitignore` で `.venv/` を除外すること）
- [ ] STEP 2: Android → Mosquitto への送信、PC 側 Subscriber（表示・保存）
- [ ] STEP 3: AWS アカウント・AWS CLI・IoT Core（証明書）の準備 👤、フォアグラウンドサービス化
