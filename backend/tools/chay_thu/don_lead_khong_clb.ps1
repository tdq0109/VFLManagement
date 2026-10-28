# =============================================================================
# Việc 3 (kế hoạch 2 tuần): dọn các lead chưa gắn CLB trên Supabase.
#
#   Chạy:  bấm đúp 3_DON_LEAD_KHONG_CLB.cmd
#
#   1. Hiện danh sách CLB và các lead chưa gắn CLB (SĐT che giữa).
#   2. Hỏi từng lead: gõ MÃ CLB để gắn vào CLB đó · gõ D để đóng "Không thành công" ·
#      Enter để bỏ qua (để nguyên).
#   3. Hiện lại kế hoạch, hỏi xác nhận (gõ GHI), rồi ghi trong MỘT giao dịch:
#        gắn CLB  -> leads.branch_id + customer_branches + audit_logs (LEAD_GAN_CLB)
#        đóng     -> stage = lost, lý do, lead_stage_history + audit_logs (LEAD_DONG)
#      Sai một dòng (lead đã đổi, mã CLB không có…) thì không ghi dòng nào.
#
# Cần: bản sao lưu Supabase trong 24 giờ (2_SAO_LUU_SUPABASE.cmd).
# Người làm (ghi vào lịch sử) mặc định là tài khoản gd; đổi bằng -NguoiLam <login>.
# =============================================================================
param([int]$Tenant = 1, [string]$NguoiLam = 'gd')
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\_chung.ps1"
Mo-Log 'don_lead'
Kiem-Docker

$kn = Lay-KetNoi
Xac-Nhan-Dich $kn | Out-Null
$sqlDir = Join-Path $PSScriptRoot 'sql'

# ---- 1. Xem ------------------------------------------------------------------
$logXem = Join-Path $LogDir 'don_lead_01_xem.log'
$ma = Chay-Psql $kn $sqlDir @('-v', "tenant=$Tenant", '-f', '/work/don_lead_xem.sql') $logXem $null
Get-Content $logXem -Encoding utf8 | ForEach-Object { Ghi $_ }
if ($ma -ne 0) { Dung 'Không đọc được danh sách lead.' }

$clb = @(Hoi-Db $kn "SELECT code FROM branches WHERE tenant_id = $Tenant AND is_active ORDER BY id")
$leads = @(Hoi-Db $kn "SELECT id || '|' || stage FROM leads WHERE tenant_id = $Tenant AND branch_id IS NULL AND stage NOT IN ('won','lost') ORDER BY id")
$leads = @($leads | Where-Object { $_ })
if ($leads.Count -eq 0) { Ghi ''; Ghi 'Không còn lead đang mở nào chưa gắn CLB. XONG việc 3.'; exit 0 }

# ---- 2. Hỏi từng lead --------------------------------------------------------
Ghi ''
Ghi "Mã CLB: $($clb -join ', ')"
Ghi 'Với mỗi lead: gõ MÃ CLB để gắn · D để đóng Không thành công · Enter để bỏ qua.'
$keHoach = New-Object System.Collections.ArrayList
foreach ($dong in $leads) {
    $id = $dong.Split('|')[0]; $gd = $dong.Split('|')[1]
    while ($true) {
        $tl = (Read-Host "  Lead $id ($gd)").Trim()
        if ($tl -eq '') { break }
        if ($tl -match '^[dD]$') { [void]$keHoach.Add([pscustomobject]@{ lead_id = $id; viec = 'dong'; clb = '' }); break }
        $khop = $clb | Where-Object { $_ -ieq $tl } | Select-Object -First 1
        if ($khop) { [void]$keHoach.Add([pscustomobject]@{ lead_id = $id; viec = 'gan'; clb = $khop }); break }
        Write-Host "    '$tl' không phải mã CLB. Gõ lại."
    }
}
if ($keHoach.Count -eq 0) { Ghi 'Không chọn lead nào. Chưa ghi gì.'; exit 0 }

$lyDo = Read-Host 'Lý do ghi vào lịch sử [Dọn dữ liệu trước chạy thử: lead chưa gắn CLB]'
if (-not $lyDo) { $lyDo = 'Dọn dữ liệu trước chạy thử (15/10/2026): lead chưa gắn CLB' }
$lyDo = ($lyDo -replace '"', '').Trim()

Ghi ''
Ghi '=== Kế hoạch'
$keHoach | ForEach-Object { if ($_.viec -eq 'gan') { Ghi "  Lead $($_.lead_id) -> gắn CLB $($_.clb)" } else { Ghi "  Lead $($_.lead_id) -> đóng Không thành công" } }
Ghi "  Lý do: $lyDo · người làm: $NguoiLam"

Bat-Buoc-Sao-Luu
Hoi-Xac-Nhan 'GHI' "Ghi $($keHoach.Count) thay đổi lên Supabase?"

# ---- 3. Ghi ------------------------------------------------------------------
$csv = Join-Path $sqlDir 'ke_hoach.csv'
$dongCsv = @('lead_id,viec,clb') + @($keHoach | ForEach-Object { "$($_.lead_id),$($_.viec),$($_.clb)" })
[System.IO.File]::WriteAllLines($csv, [string[]]$dongCsv)
$logGhi = Join-Path $LogDir 'don_lead_02_ghi.log'
$ma = Chay-Psql $kn $sqlDir @('-c', "SELECT set_config('crm.tenant_id', '$Tenant', false) AS tenant", '-v', "tenant=$Tenant", '-v', "nguoi_lam=$NguoiLam", '-v', "ly_do=$lyDo", '-f', '/work/don_lead_ghi.sql') $logGhi $null
Get-Content $logGhi -Encoding utf8 | ForEach-Object { Ghi $_ }
Copy-Item $csv (Join-Path $LogDir "don_lead_ke_hoach_$(Get-Date -Format 'yyyyMMdd_HHmmss').csv")
Remove-Item $csv -ErrorAction SilentlyContinue
if ($ma -ne 0) { Dung 'Ghi lỗi — giao dịch đã ROLLBACK, Supabase không đổi gì.' }

Ghi ''
Ghi 'XONG việc 3.'
Ghi "Báo lại cho Claude: ""đã dọn lead"". Log ở $LogDir"
