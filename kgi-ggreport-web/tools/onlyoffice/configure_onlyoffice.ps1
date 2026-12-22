<#
  ONLYOFFICE Document Server - local.json merge (JWT secret + private IP access)
  Run from an ADMINISTRATOR PowerShell / cmd:

    powershell -NoProfile -ExecutionPolicy Bypass -File configure_onlyoffice.ps1

  The JWT secret is asked with a hidden prompt (recommended). It may also be
  given with -JwtSecret "<value>", but then it stays in the console history.
  The secret is written ONLY into the Document Server's own local.json (that is
  where the server reads it). It is never echoed, logged or stored in this repo.
  The same value goes into ggreport.onlyoffice.jwt-secret (config/application.properties).

  What is merged (everything else in local.json is kept):
    services.CoAuthoring.secret.inbox.string / outbox.string / session.string = <secret>
    services.CoAuthoring.token.enable.browser / request.inbox / request.outbox = true
    services.CoAuthoring.request-filtering-agent.allowPrivateIPAddress = true
    services.CoAuthoring.request-filtering-agent.allowMetaIPAddress    = true

  ASCII only on purpose (Windows PowerShell 5.1 reads BOM-less files as cp949).
#>
[CmdletBinding()]
param(
  [string]$JwtSecret,
  [string]$ConfigPath = (Join-Path $env:ProgramFiles 'ONLYOFFICE\DocumentServer\config\local.json'),
  [switch]$NoRestart
)

$ErrorActionPreference = 'Stop'

function Set-Prop($obj, [string]$name, $value) {
  if ($obj.PSObject.Properties[$name]) { $obj.$name = $value }
  else { $obj | Add-Member -NotePropertyName $name -NotePropertyValue $value }
}
function Get-Child($obj, [string]$name) {
  $p = $obj.PSObject.Properties[$name]
  if (-not $p -or $null -eq $p.Value -or $p.Value -isnot [pscustomobject]) {
    Set-Prop $obj $name ([pscustomobject]@{})
  }
  return $obj.$name
}

# --- admin check
$id = [Security.Principal.WindowsIdentity]::GetCurrent()
if (-not (New-Object Security.Principal.WindowsPrincipal($id)).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
  Write-Error 'Not elevated. Run from an administrator prompt.'; exit 1
}
if (-not (Test-Path -LiteralPath $ConfigPath)) {
  Write-Error "local.json not found: $ConfigPath (is Document Server installed?)"; exit 2
}

# --- secret (hidden prompt unless passed)
if ([string]::IsNullOrEmpty($JwtSecret)) {
  $s1 = Read-Host -AsSecureString 'JWT secret (hidden, 32+ chars recommended)'
  $s2 = Read-Host -AsSecureString 'JWT secret again'
  $toPlain = { param($s) $b = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)
               try { [Runtime.InteropServices.Marshal]::PtrToStringBSTR($b) }
               finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b) } }
  $JwtSecret = & $toPlain $s1
  if ($JwtSecret -cne (& $toPlain $s2)) { Write-Error 'The two entries differ.'; exit 3 }
}
if ($JwtSecret.Length -lt 16) { Write-Error 'Secret too short (min 16, 32+ recommended).'; exit 3 }
if ($JwtSecret -match '[^\x21-\x7E]') { Write-Error 'Use printable ASCII without spaces (same text must go into application.properties).'; exit 3 }

# --- backup (the backup may hold the previous secret: same folder, same ACL)
$stamp  = Get-Date -Format 'yyyyMMdd_HHmmss'
$backup = "$ConfigPath.bak_$stamp"
Copy-Item -LiteralPath $ConfigPath -Destination $backup
Write-Host "backup: $backup"

# --- merge
$raw  = [IO.File]::ReadAllText($ConfigPath)
$json = $raw | ConvertFrom-Json
if ($null -eq $json) { $json = [pscustomobject]@{} }

$co = Get-Child (Get-Child $json 'services') 'CoAuthoring'

$secret = Get-Child $co 'secret'
foreach ($k in 'inbox', 'outbox', 'session') { Set-Prop (Get-Child $secret $k) 'string' $JwtSecret }

$enable = Get-Child (Get-Child $co 'token') 'enable'
Set-Prop $enable 'browser' $true
$req = Get-Child $enable 'request'
Set-Prop $req 'inbox'  $true
Set-Prop $req 'outbox' $true

$rfa = Get-Child $co 'request-filtering-agent'
Set-Prop $rfa 'allowPrivateIPAddress' $true
Set-Prop $rfa 'allowMetaIPAddress'    $true

$out = $json | ConvertTo-Json -Depth 64
$null = $out | ConvertFrom-Json   # must still parse
[IO.File]::WriteAllText($ConfigPath, $out, (New-Object Text.UTF8Encoding($false)))
Write-Host "merged: $ConfigPath"
Write-Host ('  secret.inbox/outbox/session.string = <set, {0} chars>' -f $JwtSecret.Length)
Write-Host '  token.enable.browser/request.inbox/request.outbox = true'
Write-Host '  request-filtering-agent.allowPrivateIPAddress/allowMetaIPAddress = true'
$JwtSecret = $null

# --- restart
if ($NoRestart) { Write-Host 'NoRestart: restart DsConverterSvc, DsDocServiceSvc, DsProxySvc yourself.'; exit 0 }
foreach ($svc in 'DsConverterSvc', 'DsDocServiceSvc', 'DsProxySvc') {
  $s = Get-Service -Name $svc -ErrorAction SilentlyContinue
  if (-not $s) { Write-Warning "service not found: $svc"; continue }
  Restart-Service -Name $svc -Force
  Write-Host ("{0}: {1}" -f $svc, (Get-Service -Name $svc).Status)
}
Write-Host 'Done. Wait about 30 seconds, then run check_onlyoffice.cmd'
Write-Host "If the server does not come back, restore: Copy-Item -LiteralPath '$backup' -Destination '$ConfigPath' -Force"
