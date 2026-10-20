@echo off
chcp 65001 >nul
rem Supabase V33 -> V35 (dot B + dot C) + quyen SRS moi. Go MIGRATE moi ghi.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0chay_v34_v35_supabase.ps1" %*
echo.
echo === XONG. Ket qua o thu muc log\v34_v35_00_tom_tat.txt ===
pause
