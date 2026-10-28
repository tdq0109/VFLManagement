@echo off
chcp 65001 >nul
rem Viec 5: build BE (mvnw package) + FE (npm run kiem-tra) cua repo goc. Khong ghi gi.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0kiem_tra_build.ps1" %*
echo.
echo === XONG. Ket qua o thu muc log\build_00_tom_tat.txt ===
pause
