@echo off
rem ---------------------------------------------------------------------------
rem  ONLYOFFICE Docs Community (Document Server) - Windows install helper
rem  Run from an ADMINISTRATOR command prompt.
rem
rem  Usage:
rem    install_onlyoffice.cmd [installer-folder] [port]
rem      installer-folder  default C:\dev\_dl\onlyoffice
rem      port              default 8701
rem
rem  Steps: admin check -> file + signature check -> port preflight
rem         -> prerequisites /SILENT -> documentserver /SILENT /DS_PORT=port
rem         -> service start type = auto -> service state
rem
rem  No secret is passed or stored here. The JWT secret is set afterwards by
rem  configure_onlyoffice.ps1 (see README.md). ASCII only on purpose (cp949).
rem ---------------------------------------------------------------------------
setlocal EnableExtensions EnableDelayedExpansion

set "DLDIR=%~1"
if "%DLDIR%"=="" set "DLDIR=C:\dev\_dl\onlyoffice"
set "DSPORT=%~2"
if "%DSPORT%"=="" set "DSPORT=8701"

set "PRE=%DLDIR%\onlyoffice-documentserver-prerequisites.exe"
set "DS=%DLDIR%\onlyoffice-documentserver.exe"
set "DSHOME=%ProgramFiles%\ONLYOFFICE\DocumentServer"

echo === [1/7] administrator check
net session >nul 2>&1
if errorlevel 1 (
  echo [STOP] Not elevated. Open "cmd" with "Run as administrator" and run again.
  exit /b 1
)
echo ok

echo === [2/7] installer files
if not exist "%PRE%" ( echo [STOP] missing: %PRE% & exit /b 2 )
if not exist "%DS%"  ( echo [STOP] missing: %DS%  & exit /b 2 )
for %%F in ("%PRE%" "%DS%") do echo %%~nxF  %%~zF bytes
echo --- SHA256 (compare with README.md)
certutil -hashfile "%PRE%" SHA256 | findstr /v /i "hash CertUtil"
certutil -hashfile "%DS%"  SHA256 | findstr /v /i "hash CertUtil"

echo === [3/7] Authenticode signature
set "SIGOK=1"
for %%F in ("%PRE%" "%DS%") do (
  rem Status only goes through cmd (a single word). The signer subject has
  rem | , = characters, so PowerShell prints it itself and cmd never parses it.
  set "SIGST="
  for /f "usebackq delims=" %%S in (`powershell -NoProfile -Command "(Get-AuthenticodeSignature -LiteralPath '%%~fF').Status"`) do set "SIGST=%%S"
  echo %%~nxF : status=!SIGST!
  powershell -NoProfile -Command "Write-Host ('    signer: ' + (Get-AuthenticodeSignature -LiteralPath '%%~fF').SignerCertificate.Subject)"
  if /i not "!SIGST!"=="Valid" set "SIGOK=0"
)
if "%SIGOK%"=="0" (
  if /i not "%ONLYOFFICE_ALLOW_UNVERIFIED%"=="1" (
    echo [STOP] Signature is not "Valid". On a closed network the revocation
    echo        lookup can fail ^(UnknownError^). Check the signer by hand
    echo        ^(file Properties - Digital Signatures, signer "Ascensio System SIA"^)
    echo        and the SHA256 above, then rerun after:
    echo          set ONLYOFFICE_ALLOW_UNVERIFIED=1
    exit /b 3
  )
  echo [WARN] continuing with ONLYOFFICE_ALLOW_UNVERIFIED=1
)

echo === [4/7] port preflight (%DSPORT% proxy, 8000 docservice, 5432 postgres, 5672/25672/4369 rabbitmq)
set "BUSY=0"
for %%P in (%DSPORT% 8000 5432 5672 25672 4369) do (
  netstat -ano | findstr /r /c:":%%P .*LISTENING" >nul && ( echo [BUSY] port %%P is already in use & set "BUSY=1" )
)
if "%BUSY%"=="1" (
  if exist "%DSHOME%\config\default.json" (
    echo [INFO] Document Server seems to be installed already - ports in use are expected.
  ) else (
    echo [STOP] Free the ports above first ^(netstat -ano ^| findstr LISTENING^).
    exit /b 4
  )
) else ( echo ok )

echo === [5/7] prerequisites (Erlang, RabbitMQ, PostgreSQL ... ; takes several minutes)
start /wait "" "%PRE%" /SILENT /NORESTART
echo prerequisites exit code: !errorlevel!
if not "!errorlevel!"=="0" (
  echo [STOP] prerequisites installer failed. See %%TEMP%%\Setup Log *.txt and README.md ^(Troubleshooting^).
  exit /b 5
)

echo === [6/7] document server on port %DSPORT% (takes several minutes; font cache build)
start /wait "" "%DS%" /SILENT /NORESTART /DS_PORT=%DSPORT% /LOG="%DLDIR%\install-documentserver.log"
echo documentserver exit code: !errorlevel!
if not "!errorlevel!"=="0" (
  echo [STOP] documentserver installer failed. Log: %DLDIR%\install-documentserver.log
  exit /b 6
)

echo === [7/7] services: start type auto + state
for %%S in (DsConverterSvc DsDocServiceSvc DsProxySvc) do (
  sc config %%S start= auto >nul 2>&1
  if errorlevel 1 ( echo [WARN] service %%S not found ) else (
    sc start %%S >nul 2>&1
    for /f "tokens=3,4" %%A in ('sc qc %%S ^| findstr START_TYPE') do echo %%S  start=%%B
    for /f "tokens=3,4" %%A in ('sc query %%S ^| findstr STATE') do echo %%S  state=%%B
  )
)
echo --- dependencies (names differ by version; all should be AUTO_START / RUNNING)
powershell -NoProfile -Command "Get-Service | Where-Object { $_.Name -match 'RabbitMQ|postgres|redis' } | Format-Table Name,Status,StartType -AutoSize"

echo.
echo Done. Next:
echo   1^) powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0configure_onlyoffice.ps1"
echo   2^) "%~dp0check_onlyoffice.cmd" %DSPORT%
endlocal
exit /b 0
