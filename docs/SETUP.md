# 開発環境 構築手順（STEP 3 完了時点）

GNSS＋VIO データ収集・遠隔通信システム（[要求定義書](../requirements.md)）の開発環境を、ゼロから再現するための手順です。
STEP 1（Android 端末単体での動作）、STEP 2（自宅 Wi-Fi 経由で PC に送信・表示・保存）、
STEP 3（モバイル回線から AWS IoT Core 経由で PC に送信）を対象とします。
MQTT のトピックとペイロードの仕様は [MQTT.md](MQTT.md) を参照してください。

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

プロジェクト直下で実行します（`$PWD` が今いるフォルダに置き換わります）。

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

Python で送受信を確認します（`<PCのIP>` は PC の LAN IP。`ipconfig` の IPv4 アドレスで確認できます）。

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
         ├─ net/MqttLink.kt                    … MQTT 接続・送信（Eclipse Paho mqttv3 1.2.5）
         ├─ net/Payloads.kt                    … 送信 JSON の組み立て
         └─ ui/                                … Compose UI（GNSS / VIO / CAMERA / LINK タブ）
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

## 5. STEP 2：スマホ → PC への送信・表示・保存

### 5-1. PC 側 Subscriber の起動 🤖

Mosquitto（2-1）が起動していることを確認してから、プロジェクト直下で実行します。

```powershell
.\.venv\Scripts\python.exe subscriber\server.py
```

| オプション | 既定値 | 説明 |
|---|---|---|
| `--broker` / `--broker-port` | `127.0.0.1` / `1883` | 接続する MQTT Broker |
| `--topic` | `gnssvio/+/#` | 購読するトピック |
| `--data` | `data` | 保存先のルート（起動ごとに `data/<日時>/` を作成） |
| `--host` / `--http-port` | `127.0.0.1` / `8080` | ダッシュボードの待受。他の PC から見る場合は `--host 0.0.0.0` |

ブラウザで **http://localhost:8080/** を開きます。外部ライブラリや地図は使っていないので、インターネットに接続していなくても動きます。

| 画面 | 内容 |
|---|---|
| ヘッダー | ダッシュボード / Broker / 端末の接続状態、受信速度、保存先 |
| GNSS Position | 緯度経度・精度などの数値と、初回測位点からの相対軌跡（精度円付き） |
| VIO Trajectory | 上から見た軌跡、XYZ、移動距離、特徴点数、yaw/pitch/roll ゲージ |
| Camera | 最新画像（`rot` で回転して表示）と直近 6 枚（クリックで拡大） |
| Sky Plot / Signals | 天空図、C/N0 棒グラフ、衛星システム別の使用数・L5 数・平均 C/N0 |
| Timeline | 直近 3 分の H.Acc・使用衛星数・VIO 速度・受信件数 |
| Raw Stream | 受信メッセージ一覧（種類で絞り込み、検索、一時停止）。選択すると JSON 全体と送受信の遅延を表示 |

### 5-2. スマホから送信 👤

1. スマホを **PC と同じ Wi-Fi**（PC と同じネットワーク。例: 192.168.1.x）に接続する（モバイル回線の ON/OFF は関係ない）
2. アプリの **LINK** タブで Host に PC の LAN IP を入力し（初期値は空）、Port・Device ID を確認して、**「送信を開始」** を押す
3. 状態が「送信中」になり、送信件数が増えれば OK。設定はアプリに保存され、次回起動時も引き継がれる

到達確認（スマホから PC の 1883 番に届くか）:

```powershell
adb shell "nc -z -w 3 <PCのIP> 1883 && echo PORT_OPEN || echo PORT_CLOSED"
```

### 5-3. 端末なしでの確認 🤖

疑似 Publisher（Android と同じ形式のデータを送る）で PC 側だけを確認できます。

```powershell
.\.venv\Scripts\python.exe subscriber\tools\fake_publisher.py --seconds 60
```

### 5-4. 動作確認の結果（自宅 Wi-Fi）

| 項目 | 実測 |
|---|---|
| 受信レート | GNSS 1.0 件/s、VIO 9.5 件/s、画像 1.0 件/s |
| 通信量 | 約 480 kbps（大半は画像） |
| 送信から受信までの遅延 | 中央値 約 0.6 s（端末と PC の時計のずれを含む） |
| 保存 | `data/<日時>/` に JSONL と JPEG が保存されることを確認 |

---

## 6. STEP 3：AWS IoT Core 経由（モバイル回線）

```
POCO X7 Pro ──(docomo LTE / MQTT over TLS :8883)──▶ AWS IoT Core（東京）◀──(TLS :8883)── 自宅 PC Subscriber
  Thing: poco-x7pro の証明書                                                         Thing: pc-subscriber の証明書
```

- KMS・S3・IoT Rules・Lambda は使わない。データの保存は STEP 2 と同じく PC 側で行う
- Terraform は使わない（証明書を作ると秘密鍵が tfstate に平文で残るため）。AWS CLI のスクリプトで構築する
- トピックとペイロードは STEP 2 と同じ（[MQTT.md](MQTT.md)）

### 6-1. AWS アカウント側の準備 👤（初回のみ・管理画面で操作）

| 手順 | 内容 |
|---|---|
| AWS Organizations | 組織を作成（既存アカウントが「管理アカウント」になる）。メンバーアカウントの追加は不要 |
| IAM Identity Center の有効化 | リージョンを **東京** にして有効化。インスタンスは **「単一リージョンインスタンス」**、保存時の暗号化は **AWS 所有キー**（既定の「マルチリージョン」はカスタマーマネージド KMS キーを使うので選ばない） |
| ユーザー | 作業用ユーザーを作成（ルートユーザーとは別）。招待メールからパスワードと MFA を設定 |
| 許可セット | カスタム許可セット `GnssVioIoT`。AWS 管理ポリシー **`AWSIoTFullAccess`** のみ、セッション 8 時間 |
| 割り当て | 「AWS アカウント」で管理アカウントに、上のユーザーと `GnssVioIoT` を割り当て |
| （任意）予算アラート | ルートユーザーで AWS Budgets に月 $5 などを設定 |

### 6-2. AWS CLI と SSO 👤

```powershell
winget install Amazon.AWSCLI
```

```powershell
aws configure sso
```

| 質問 | 入力 |
|---|---|
| SSO session name | `gnssvio` |
| SSO start URL | Identity Center の「AWS access portal URL」のうち **IPv4 専用**（`https://d-xxxxxxxxxx.awsapps.com/start`） |
| SSO region / Default client Region | `ap-northeast-1` |
| Profile name | `gnssvio` |

確認とログインのし直し:

```powershell
aws sts get-caller-identity --profile gnssvio
```

```powershell
aws sso login --profile gnssvio
```

### 6-3. IoT Core リソースの作成 🤖

```powershell
pwsh -File infra\aws\setup.ps1
```

何度実行しても同じ状態になります。作成されるもの:

| 種類 | 名前 | 権限・内容 |
|---|---|---|
| Thing + 証明書 | `poco-x7pro` | ポリシー `gnssvio-device-poco-x7pro`：クライアント ID `gnssvio-poco-x7pro` での接続、`gnssvio/poco-x7pro/*` への Publish / RetainPublish のみ |
| Thing + 証明書 | `pc-subscriber` | ポリシー `gnssvio-pc-subscriber`：クライアント ID `gnssvio-pc-subscriber` での接続、`gnssvio/*` の Subscribe / Receive のみ |

出力ファイル（**Git 管理外**。秘密鍵を含むので共有しない）:

| 場所 | 内容 |
|---|---|
| `secrets/aws/endpoint.txt`, `AmazonRootCA1.pem` | エンドポイント、サーバー証明書検証用のルート CA |
| `secrets/aws/<thing>/cert.pem`, `private.key`, `cert.arn` | 各 Thing の証明書・秘密鍵 |
| `android/app/src/main/assets/aws/` | アプリ同梱用（秘密鍵は Git 付属の OpenSSL で PKCS#8 DER に変換） |

> 証明書を作り直した場合は、アプリを再ビルドしてインストールし直してください（同梱ファイルが変わるため）。

削除する場合（証明書を無効化してから削除）:

```powershell
pwsh -File infra\aws\teardown.ps1
```

### 6-4. PC Subscriber を AWS 接続で起動 🤖

```powershell
.\.venv\Scripts\python.exe subscriber\server.py --aws
```

`secrets/aws` の `pc-subscriber` 証明書で `<endpoint>:8883` に接続します。ダッシュボード（http://localhost:8080/）と保存形式は STEP 2 と同じです。
端末なしで AWS 経路を確認する場合（スマホの証明書を使って疑似データを送信）:

```powershell
.\.venv\Scripts\python.exe subscriber\tools\fake_publisher.py --aws --seconds 30
```

### 6-5. スマホ側の設定 👤

1. 6-3 の後にアプリをビルドしてインストール（4-3）。証明書がアプリに同梱される
2. LINK タブで **「AWS IoT (STEP 3)」** を選び、エンドポイントと Thing 名が表示されることを確認
3. ポートは **8883**（docomo 回線で通ることを確認済み）。通らない回線では **443 ALPN** を選ぶ
4. 「送信を開始」（送信中なら「設定を反映」）

### 6-6. 動作確認の結果

| 経路 | 結果 |
|---|---|
| 自宅 Wi-Fi → AWS IoT Core → PC | 送信中、約 430 kbps |
| **docomo LTE（Wi-Fi オフ）→ AWS IoT Core → PC** | 15 秒間で GNSS 14 件・画像 15 枚・VIO 142 件を受信。遅延の中央値 約 0.7 s（端末と PC の時計のずれを含む） |

### 6-7. 費用の目安

IoT Core はメッセージ数（5 KB 単位）で課金され、送信と Subscriber への配信の両方が数えられます。
今の頻度（VIO 10 Hz・GNSS 1 Hz・画像 1 枚/秒）で 1 時間あたり約 10 万件。正確な単価は AWS の料金ページで確認してください。
使わないときはアプリの「送信を停止」を押すか、アプリを閉じてください。

---

## 7. トラブルシューティング（今回実際に起きたもの）

| 症状 | 原因 | 対処 |
|---|---|---|
| `adb devices` が `unauthorized` | スマホ側でデバッグ許可をしていない／ダイアログを見逃した | 画面ロックを解除して許可。出ない場合は開発者向けオプション →「USB デバッグ認証を取り消す」→ USB デバッグを再度オン → ケーブルを抜き差し |
| `INSTALL_FAILED_USER_RESTRICTED` | Xiaomi のインストール確認ダイアログが拒否・タイムアウトした | 「USB 経由でインストール」をオンにし、インストール時の確認ダイアログを許可して再実行 |
| Gradle が `Unable to establish loopback connection` で起動しない | `TEMP` が 8.3 形式の短縮パス（`C:\Users\ABCDEF~1\...`）になっている環境で、JDK の内部通信に失敗する | ビルド前に `TEMP` / `TMP` を短縮名を含まないパスに変える（下記）。Android Studio からのビルドでは通常発生しない |
| `checkDebugAarMetadata` で「compile against version 37.1 or later」 | Compose BOM 2026.12.00 が Android 37.1 を要求 | `app/build.gradle.kts` に `compileSdkMinor = 1` を指定（設定済み） |
| スマホから 1883 に接続できない | WSL2 の NAT ／ファイアウォール／Public プロファイル | 2-2 の設定を確認。スマホと PC が同じサブネット（PC と同じ 192.168.x.x など）にいるか確認 |
| AWS IoT Core に接続した直後に切断される（`Unspecified error`） | CONNACK を受け取る前に PUBLISH を送ると AWS IoT Core に切断される | 接続完了を待ってから送信する（アプリ・疑似 Publisher とも対応済み） |
| `setup.ps1` が何も出力せず止まる | 補助関数名 `Aws` が `aws` コマンドと同名で、自分自身を再帰呼び出ししていた | 関数名を `Invoke-Aws` に変更済み |
| SSO の認証切れ（`Token has expired` など） | SSO のセッションは許可セットのセッション時間（8 時間）で切れる | `aws sso login --profile gnssvio` |
| LINK タブが「接続失敗」、`ip route get` が `Network is unreachable` | スマホが Wi-Fi に未接続（Wi-Fi はオンだがどのネットワークにもつながっていない） | 設定 → Wi-Fi で自宅のネットワークに接続する。`adb shell "ip -4 addr show wlan0"` で PC と同じネットワークの IP が付いていることを確認 |
| VIO が `PAUSED` で「暗すぎます」等が出る | カメラが塞がれている・暗い・特徴が少ない | 明るく模様のある方向に向け、端末をゆっくり動かす |

コマンドラインビルドで TEMP を回避する例:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$t = "$env:USERPROFILE\.gradle\tmp"; New-Item -ItemType Directory -Force $t | Out-Null
$env:TEMP = $t; $env:TMP = $t
cd android; .\gradlew.bat installDebug
```

---

## 8. 未着手・今後の作業

- [x] Git リポジトリ化（ブランチ `main`。`.venv/`・ビルド成果物・`local.properties` は除外）
- [x] STEP 2: Android → Mosquitto への送信、PC 側 Subscriber（表示・保存）
- [x] STEP 3: AWS IoT Core 経由での送信（docomo LTE で確認）
- [ ] 屋外を移動しながらの長時間テスト（GNSS 軌跡・VIO のずれ・回線切り替え時の再接続の確認）
- メモ: ARCore はカメラを使うため画面表示中しか動かない。そのためフォアグラウンドサービス化は行わず、アプリ表示中は画面を消灯させない設計としている
