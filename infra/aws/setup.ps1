<#
.SYNOPSIS
  STEP 3 用の AWS IoT Core リソースを作成する（何度実行しても同じ状態になる）。

.DESCRIPTION
  作成するもの（KMS・S3 などは使わない）
    - Thing        : <Device>（スマホ）, pc-subscriber（PC）
    - IoT ポリシー : gnssvio-device-<Device>（送信のみ）, gnssvio-pc-subscriber（受信のみ）
    - 証明書       : Thing ごとに 1 枚（IoT Core が鍵ペアを生成。秘密鍵はローカルにのみ保存）
  出力先（Git 管理外）
    - secrets/aws/endpoint.txt, secrets/aws/AmazonRootCA1.pem
    - secrets/aws/<thing>/cert.pem, private.key, cert.arn
    - android/app/src/main/assets/aws/  … アプリ同梱用（PKCS#8 DER に変換した秘密鍵を含む）

.EXAMPLE
  powershell -File infra/aws/setup.ps1                # 既定: profile gnssvio / ap-northeast-1 / poco-x7pro
#>
param(
  [string]$Profile = "gnssvio",
  [string]$Region = "ap-northeast-1",
  [string]$Device = "poco-x7pro",
  [string]$Subscriber = "pc-subscriber"
)
$ErrorActionPreference = "Stop"
$Root = Resolve-Path (Join-Path $PSScriptRoot "..\..")
$Secrets = Join-Path $Root "secrets\aws"
$Assets = Join-Path $Root "android\app\src\main\assets\aws"
$OpenSsl = "C:\Program Files\Git\usr\bin\openssl.exe"
New-Item -ItemType Directory -Force $Secrets, $Assets | Out-Null

function Invoke-Aws { & aws.exe @args --profile $Profile --region $Region --output json; if ($LASTEXITCODE) { throw "aws $args failed" } }
function Test-Aws { & aws.exe @args --profile $Profile --region $Region --output json 2>$null; $LASTEXITCODE -eq 0 }

$Account = (Invoke-Aws sts get-caller-identity | ConvertFrom-Json).Account
$Endpoint = (Invoke-Aws iot describe-endpoint --endpoint-type iot:Data-ATS | ConvertFrom-Json).endpointAddress
Set-Content (Join-Path $Secrets "endpoint.txt") $Endpoint -NoNewline -Encoding ascii
Write-Host "Account : $Account"
Write-Host "Endpoint: $Endpoint"

# Amazon Root CA 1（サーバー証明書の検証用）
$Ca = Join-Path $Secrets "AmazonRootCA1.pem"
if (-not (Test-Path $Ca)) {
  Invoke-WebRequest https://www.amazontrust.com/repository/AmazonRootCA1.pem -OutFile $Ca -UseBasicParsing
}

$arn = "arn:aws:iot:${Region}:${Account}"

function Set-Policy([string]$Name, [object]$Doc) {
  $tmp = New-TemporaryFile
  ($Doc | ConvertTo-Json -Depth 6) | Set-Content $tmp -Encoding ascii
  if (Test-Aws iot get-policy --policy-name $Name) {
    # 既存ポリシーは新しい版を既定にし、古い非既定版を掃除する（版は最大 5）
    $vers = (Invoke-Aws iot list-policy-versions --policy-name $Name | ConvertFrom-Json).policyVersions
    $vers | Where-Object { -not $_.isDefaultVersion } | ForEach-Object { Invoke-Aws iot delete-policy-version --policy-name $Name --policy-version-id $_.versionId | Out-Null }
    Invoke-Aws iot create-policy-version --policy-name $Name --policy-document "file://$tmp" --set-as-default | Out-Null
    Write-Host "Policy  : $Name (updated)"
  } else {
    Invoke-Aws iot create-policy --policy-name $Name --policy-document "file://$tmp" | Out-Null
    Write-Host "Policy  : $Name (created)"
  }
  Remove-Item $tmp
}

function Set-Thing([string]$Thing, [string]$PolicyName) {
  if (-not (Test-Aws iot describe-thing --thing-name $Thing)) { Invoke-Aws iot create-thing --thing-name $Thing | Out-Null; Write-Host "Thing   : $Thing (created)" }
  else { Write-Host "Thing   : $Thing (exists)" }
  $dir = Join-Path $Secrets $Thing
  New-Item -ItemType Directory -Force $dir | Out-Null
  $arnFile = Join-Path $dir "cert.arn"
  if (-not (Test-Path $arnFile)) {
    $c = Invoke-Aws iot create-keys-and-certificate --set-as-active `
      --certificate-pem-outfile (Join-Path $dir "cert.pem") `
      --private-key-outfile (Join-Path $dir "private.key") `
      --public-key-outfile (Join-Path $dir "public.key") | ConvertFrom-Json
    Set-Content $arnFile $c.certificateArn -NoNewline -Encoding ascii
    Write-Host "Cert    : $($c.certificateId.Substring(0,12))... (created)"
  }
  $certArn = Get-Content $arnFile -Raw
  Invoke-Aws iot attach-policy --policy-name $PolicyName --target $certArn | Out-Null
  Invoke-Aws iot attach-thing-principal --thing-name $Thing --principal $certArn | Out-Null
  return $dir
}

# --- ポリシー -----------------------------------------------------------------
$devPolicy = "gnssvio-device-$Device"
Set-Policy $devPolicy @{
  Version = "2012-10-17"
  Statement = @(
    @{ Effect = "Allow"; Action = "iot:Connect"; Resource = "$arn`:client/gnssvio-$Device" },
    @{ Effect = "Allow"; Action = @("iot:Publish", "iot:RetainPublish"); Resource = "$arn`:topic/gnssvio/$Device/*" }
  )
}
$subPolicy = "gnssvio-$Subscriber"
Set-Policy $subPolicy @{
  Version = "2012-10-17"
  Statement = @(
    @{ Effect = "Allow"; Action = "iot:Connect"; Resource = "$arn`:client/gnssvio-$Subscriber" },
    @{ Effect = "Allow"; Action = "iot:Subscribe"; Resource = "$arn`:topicfilter/gnssvio/*" },
    @{ Effect = "Allow"; Action = "iot:Receive"; Resource = "$arn`:topic/gnssvio/*" }
  )
}

# --- Thing と証明書 -----------------------------------------------------------
$devDir = Set-Thing $Device $devPolicy
Set-Thing $Subscriber $subPolicy | Out-Null

# --- Android アプリ同梱用ファイル ---------------------------------------------
Copy-Item $Ca (Join-Path $Assets "AmazonRootCA1.pem") -Force
Copy-Item (Join-Path $devDir "cert.pem") (Join-Path $Assets "device-cert.pem") -Force
& $OpenSsl pkcs8 -topk8 -nocrypt -outform DER -in (Join-Path $devDir "private.key") -out (Join-Path $Assets "device-key.pk8")
if ($LASTEXITCODE) { throw "openssl failed" }
Set-Content (Join-Path $Assets "endpoint.txt") $Endpoint -NoNewline -Encoding ascii
Set-Content (Join-Path $Assets "client-id.txt") "gnssvio-$Device" -NoNewline -Encoding ascii
Write-Host "Assets  : $Assets"
Write-Host "完了"
