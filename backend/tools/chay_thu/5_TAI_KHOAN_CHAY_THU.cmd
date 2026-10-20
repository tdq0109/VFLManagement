@echo off
chcp 65001 >nul
rem Viec 2: 7 tai khoan chay thu du vai tro SRS tai CLB chay thu (sau buoc 4). Go GHI moi ghi.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0tai_khoan_chay_thu.ps1" %*
echo.
echo === XONG. Ket qua o thu muc log\tai_khoan_00_tom_tat.txt ===
pause
