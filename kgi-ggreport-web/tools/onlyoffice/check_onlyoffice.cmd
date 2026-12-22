@echo off
rem ---------------------------------------------------------------------------
rem  ONLYOFFICE Document Server - health check (no admin needed, changes nothing)
rem  Usage: check_onlyoffice.cmd [port]      default 8701
rem  Prints no secret. ASCII only on purpose (cp949).
rem ---------------------------------------------------------------------------
setlocal EnableExtensions EnableDelayedExpansion
set "DSPORT=%~1"
if "%DSPORT%"=="" set "DSPORT=8701"
set "DSHOME=%ProgramFiles%\ONLYOFFICE\DocumentServer"
set "FAIL=0"

echo === 1. install folder
if exist "%DSHOME%\config\local.json" ( echo ok  %DSHOME% ) else ( echo [FAIL] not installed: %DSHOME% & set "FAIL=1" )

echo === 2. services (want RUNNING + AUTO_START)
for %%S in (DsConverterSvc DsDocServiceSvc DsProxySvc) do (
  set "ST=missing" & set "TY=?"
  for /f %%A in ('powershell -NoProfile -Command "try{(Get-Service -Name %%S -ErrorAction Stop).Status}catch{Write-Output missing}"') do set "ST=%%A"
  for /f "tokens=4" %%A in ('sc qc %%S 2^>nul ^| findstr START_TYPE') do set "TY=%%A"
  echo %%S  !ST!  !TY!
  if /i not "!ST!"=="RUNNING" set "FAIL=1"
)
powershell -NoProfile -Command "Get-Service | Where-Object { $_.Name -match 'RabbitMQ|postgres|redis' } | Format-Table Name,Status,StartType -AutoSize"

echo === 3. port %DSPORT% listening
netstat -ano | findstr /r /c:":%DSPORT% .*LISTENING"
if errorlevel 1 ( echo [FAIL] nothing listens on %DSPORT% & set "FAIL=1" )

echo === 4. http://localhost:%DSPORT%/healthcheck  (want: true)
set "HC="
for /f "usebackq delims=" %%R in (`curl -s --max-time 10 http://localhost:%DSPORT%/healthcheck 2^>nul`) do set "HC=%%R"
echo healthcheck = [!HC!]
if /i not "!HC!"=="true" (
  set "FAIL=1"
  echo [FAIL] not "true". Right after start/restart wait 30-60s and retry.
  echo        Logs: %DSHOME%\Log\docservice\out.log , \converter\out.log , \nginx.error.log
)

echo === 5. editor script (the browser loads this)
for /f "usebackq delims=" %%R in (`curl -s -o NUL -w "%%{http_code}" --max-time 10 http://localhost:%DSPORT%/web-apps/apps/api/documents/api.js 2^>nul`) do set "AP=%%R"
echo api.js http status = !AP!
if not "!AP!"=="200" set "FAIL=1"

echo === 6. local.json keys (values not shown)
if exist "%DSHOME%\config\local.json" powershell -NoProfile -Command "$j=Get-Content -Raw -LiteralPath (Join-Path $env:ProgramFiles 'ONLYOFFICE\DocumentServer\config\local.json') | ConvertFrom-Json; $c=$j.services.CoAuthoring; 'secret inbox/outbox/session set : {0}/{1}/{2}' -f [bool]$c.secret.inbox.string,[bool]$c.secret.outbox.string,[bool]$c.secret.session.string; 'three secrets identical         : {0}' -f (($c.secret.inbox.string -ceq $c.secret.outbox.string) -and ($c.secret.inbox.string -ceq $c.secret.session.string)); 'token browser/inbox/outbox      : {0}/{1}/{2}' -f $c.token.enable.browser,$c.token.enable.request.inbox,$c.token.enable.request.outbox; 'allowPrivateIP / allowMetaIP    : {0}/{1}' -f $c.'request-filtering-agent'.allowPrivateIPAddress,$c.'request-filtering-agent'.allowMetaIPAddress"

echo === 7. firewall (only needed when OTHER PCs open the editor)
netsh advfirewall firewall show rule name="ONLYOFFICE Docs %DSPORT%" >nul 2>&1
if errorlevel 1 (
  echo no inbound rule "ONLYOFFICE Docs %DSPORT%". Same-PC demo: not needed.
  echo To let other PCs in ^(administrator^):
  echo   netsh advfirewall firewall add rule name="ONLYOFFICE Docs %DSPORT%" dir=in action=allow protocol=TCP localport=%DSPORT% profile=domain,private
) else ( echo inbound rule "ONLYOFFICE Docs %DSPORT%" exists )

echo.
if "%FAIL%"=="0" ( echo RESULT: OK  - document server answers on http://localhost:%DSPORT% ) else ( echo RESULT: FAIL - see lines marked [FAIL] and README.md Troubleshooting )
endlocal & exit /b %FAIL%
