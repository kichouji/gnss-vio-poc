<#
.SYNOPSIS
  setup.ps1 で作成した AWS IoT Core リソースを削除する（証明書は無効化してから削除）。
#>
param(
  [string]$Profile = "gnssvio",
  [string]$Region = "ap-northeast-1",
  [string]$Device = "poco-x7pro",
  [string]$Subscriber = "pc-subscriber"
)
$ErrorActionPreference = "Continue"
$Root = Resolve-Path (Join-Path $PSScriptRoot "..\..")
$Secrets = Join-Path $Root "secrets\aws"
function Invoke-Aws { & aws.exe @args --profile $Profile --region $Region --output json }

foreach ($pair in @(@($Device, "gnssvio-device-$Device"), @($Subscriber, "gnssvio-$Subscriber"))) {
  $thing, $policy = $pair
  $arnFile = Join-Path $Secrets "$thing\cert.arn"
  if (Test-Path $arnFile) {
    $certArn = Get-Content $arnFile -Raw
    $certId = $certArn.Split("/")[-1]
    Invoke-Aws iot detach-thing-principal --thing-name $thing --principal $certArn | Out-Null
    Invoke-Aws iot detach-policy --policy-name $policy --target $certArn | Out-Null
    Invoke-Aws iot update-certificate --certificate-id $certId --new-status INACTIVE | Out-Null
    Invoke-Aws iot delete-certificate --certificate-id $certId | Out-Null
    Write-Host "Cert deleted   : $thing"
  }
  Invoke-Aws iot delete-thing --thing-name $thing | Out-Null
  $vers = (Invoke-Aws iot list-policy-versions --policy-name $policy | ConvertFrom-Json).policyVersions
  $vers | Where-Object { -not $_.isDefaultVersion } | ForEach-Object { Invoke-Aws iot delete-policy-version --policy-name $policy --policy-version-id $_.versionId | Out-Null }
  Invoke-Aws iot delete-policy --policy-name $policy | Out-Null
  Write-Host "Thing/Policy deleted: $thing / $policy"
}
Write-Host "ローカルの secrets/aws と android/app/src/main/assets/aws は手動で削除してください。"
