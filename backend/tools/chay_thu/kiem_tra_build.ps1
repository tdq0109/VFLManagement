# =============================================================================
# Việc 5 (kế hoạch 2 tuần): build repo gốc sau khi đưa mã phân hệ lõi vào.
#
#   Chạy:  bấm đúp 1_BUILD_BE_FE.cmd   (tắt "npm run dev" / backend đang chạy của repo gốc trước)
#
#   1. In nhánh hiện tại + số file đang thay đổi (git status) của hai repo.
#   2. Backend:  mvnw.cmd -B -DskipTests package   (dịch cả main lẫn test, chưa chạy test)
#   3. Frontend: npm run kiem-tra                  (tsc --noEmit + eslint + next build)
#   Chỉ đọc mã nguồn, không commit, không đụng Supabase.
#   Build qua cả hai thì commit ngay trên nhánh đang dùng (lệnh in ở cuối).
# =============================================================================
param([switch]$ChiBE, [switch]$ChiFE)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\_chung.ps1"
Mo-Log 'build'

function Chay-Cmd([string]$thuMuc, [string]$lenh, [string]$log) {
    $eap = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    cmd /c "chcp 65001 >nul & cd /d `"$thuMuc`" && $lenh > `"$log`" 2>&1"
    $ma = $LASTEXITCODE
    $ErrorActionPreference = $eap
    return $ma
}

foreach ($r in @(@('BE', $BeGoc), @('FE', $FeGoc))) {
    $eap = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    $nhanh = (& git -C $r[1] rev-parse --abbrev-ref HEAD 2>$null) -join ''
    $soDoi = @(& git -C $r[1] status --porcelain 2>$null).Count
    $ErrorActionPreference = $eap
    Ghi "$($r[0]): nhánh $nhanh — $soDoi file đang thay đổi / mới"
}

$beOk = $true; $feOk = $true
if (-not $ChiFE) {
    Ghi ''
    Ghi '== Backend: mvnw.cmd -B -DskipTests package (vài phút)'
    $log = Join-Path $LogDir 'build_be.log'
    $ma = Chay-Cmd $BeGoc 'mvnw.cmd -B -DskipTests package' $log
    if ($ma -eq 0) { Ghi '   OK' } else {
        $beOk = $false
        Ghi "   LỖI (mã $ma). Các dòng lỗi:"
        Get-Content $log -Encoding utf8 | Where-Object { $_ -match '\[ERROR\]' } | Select-Object -First 40 | ForEach-Object { Ghi "   | $_" }
    }
}
if (-not $ChiBE) {
    Ghi ''
    Ghi '== Frontend: npm run kiem-tra (tsc + eslint + next build, vài phút)'
    $log = Join-Path $LogDir 'build_fe.log'
    $ma = Chay-Cmd $FeGoc 'npm run kiem-tra' $log
    if ($ma -eq 0) { Ghi '   OK' } else {
        $feOk = $false
        Ghi "   LỖI (mã $ma). 40 dòng cuối:"
        Get-Content $log -Tail 40 -Encoding utf8 | ForEach-Object { Ghi "   | $_" }
    }
}

Ghi ''
if ($beOk -and $feOk) {
    Ghi 'XONG việc 5: build sạch. Commit (trên nhánh đang dùng):'
    Ghi "   git -C `"$BeGoc`" add -A src tools/srs_vai_tro_quyen.sql tools/chay_thu"
    Ghi "   git -C `"$BeGoc`" commit -m `"Đưa phân hệ lõi vào repo gốc (đợt A0, 15/10/2026)`""
    Ghi "   git -C `"$FeGoc`" add -A src"
    Ghi "   git -C `"$FeGoc`" commit -m `"Đưa phân hệ lõi vào repo gốc (đợt A0, 15/10/2026)`""
} else {
    Ghi 'Build CHƯA qua — chưa commit.'
}
Ghi "Báo lại cho Claude: ""đã build"". Log ở $LogDir"
