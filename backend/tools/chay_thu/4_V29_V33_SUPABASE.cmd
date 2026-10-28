@echo off
chcp 65001 >nul
rem Viec 7 (16/10): Supabase V28 -> V33 + quyen SRS + luat Lich PT QD12. Go MIGRATE moi ghi.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0chay_v29_v33_supabase.ps1" %*
echo.
echo === XONG. Ket qua o thu muc log\v29_v33_00_tom_tat.txt ===
pause
