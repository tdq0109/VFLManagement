# =============================================================================
# Việc 6 (kế hoạch 2 tuần): SAO LƯU Supabase trước khi đổi bất cứ thứ gì.
#
#   Chạy:  bấm đúp 2_SAO_LUU_SUPABASE.cmd
#
# CHỈ ĐỌC — pg_dump không sửa gì trên Supabase.
# Lấy schema public (toàn bộ bảng của ERP), định dạng custom của pg_dump, cộng một file
# danh sách đối tượng để kiểm. File ra: VLF_CRM_Backend\tools\dump\supabase-<giờ>.dump
# (thư mục tools\dump đã nằm trong .gitignore của repo gốc — dữ liệu khách KHÔNG vào git).
#
# Các script ghi lên Supabase (3_, 4_, 5_) đều đòi một bản sao lưu trong 24 giờ qua.
#
# Khôi phục (chỉ khi cần, có người giám sát):
#   docker run --rm -i -e PGPASSWORD -v "<thư mục dump>:/d" postgres:17 \
#     pg_restore -h <host> -p 5432 -U <user> -d postgres --clean --if-exists --no-owner --no-acl /d/<file>.dump
# =============================================================================
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\_chung.ps1"
Mo-Log 'sao_luu'
Kiem-Docker

$kn = Lay-KetNoi
Xac-Nhan-Dich $kn | Out-Null

$dumpDir = Join-Path $BeGoc 'tools\dump'
New-Item -ItemType Directory -Force -Path $dumpDir | Out-Null
$ten = "supabase-$(Get-Date -Format 'yyyyMMdd-HHmm').dump"
Ghi ''
Ghi "Sao lưu schema public -> $dumpDir\$ten"

$eap = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
$env:PGPASSWORD = $kn.Pass
$log = Join-Path $LogDir 'sao_luu_pg_dump.log'
& docker run --rm -e PGPASSWORD -e PGSSLMODE=require -v "$($dumpDir):/out" postgres:17 `
    pg_dump -h $kn.Host -p $kn.Port -U $kn.User -d $kn.Db -n public --no-owner --no-acl `
    --format=custom --file="/out/$ten" 2>&1 | ForEach-Object { $_.ToString() } | Out-File -Encoding utf8 $log
$ma = $LASTEXITCODE
if ($ma -eq 0) {
    & docker run --rm -v "$($dumpDir):/out" postgres:17 pg_restore --list "/out/$ten" 2>&1 |
        ForEach-Object { $_.ToString() } | Out-File -Encoding utf8 (Join-Path $dumpDir ($ten -replace '\.dump$', '.list.txt'))
}
Remove-Item env:PGPASSWORD -ErrorAction SilentlyContinue
$ErrorActionPreference = $eap

$f = Join-Path $dumpDir $ten
if ($ma -ne 0 -or -not (Test-Path $f)) {
    Get-Content $log -Encoding utf8 | ForEach-Object { Ghi "   | $_" }
    Dung "pg_dump lỗi (mã $ma)."
}
$kb = [Math]::Round((Get-Item $f).Length / 1KB, 1)
$soBang = (Select-String -Path (Join-Path $dumpDir ($ten -replace '\.dump$', '.list.txt')) -Pattern ' TABLE DATA public ' -SimpleMatch | Measure-Object).Count
Ghi "   OK: $ten — $kb KB, dữ liệu của $soBang bảng"
if ($kb -lt 10) { Dung 'File sao lưu nhỏ bất thường — kiểm lại kết nối.' }

Ghi ''
Ghi 'XONG việc 6 (phần sao lưu). Nhớ: đổi mật khẩu DB ở Supabase Dashboard (xem 00_DOC_TRUOC.md mục 2).'
Ghi "Báo lại cho Claude: ""đã sao lưu"". Log ở $LogDir"
