@echo off
chcp 65001 >nul
rem Viec 6: sao luu Supabase (chi doc). File ra VLF_CRM_Backend\tools\dump.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0sao_luu_supabase.ps1" %*
echo.
echo === XONG. Ket qua o thu muc log\sao_luu_00_tom_tat.txt ===
pause
