@echo off
chcp 65001 >nul
rem Viec 3: gan CLB / dong cac lead chua gan CLB tren Supabase. Hoi tung lead, go GHI moi ghi.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0don_lead_khong_clb.ps1" %*
echo.
echo === XONG. Ket qua o thu muc log\don_lead_00_tom_tat.txt ===
pause
