# =============================================================================
# Việc 2 (kế hoạch 2 tuần): tài khoản chạy thử đủ vai trò SRS tại CLB chạy thử, trên Supabase.
#
#   Chạy:  bấm đúp 5_TAI_KHOAN_CHAY_THU.cmd   (SAU 4_V29_V33_SUPABASE.cmd — cần vai trò SRS)
#
# Tạo 7 tài khoản, mỗi tài khoản một nhân viên "Chạy thử — …", vai trò gắn đúng CLB chạy thử:
#   ct_quanly  Quản lý CLB (MANAGER)    ct_sale    Sale (SALE)          ct_letan  Lễ tân (RECEPTION)
#   ct_thungan Thu ngân (CASHIER)       ct_ketoan  Kế toán (ACCOUNTANT) ct_pt     PT (COACH)
#   ct_qlpt    Quản lý PT (PT_MANAGER)
# Mật khẩu chung do bạn gõ (ẩn) lúc chạy — không ghi vào file nào. Chạy lại = đặt lại mật khẩu.
# Ca làm của PT nhập trên màn Xếp ca (việc 32 "Dữ liệu chạy thử"), script này không tạo ca.
# Khi có tên nhân viên thật: sửa họ tên trên màn Nhân sự, hoặc tạo tài khoản thật thay thế.
# =============================================================================
param([int]$Tenant = 1, [string]$TienTo = 'ct')
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\_chung.ps1"
Mo-Log 'tai_khoan'
Kiem-Docker
if ($TienTo -notmatch '^[a-z][a-z0-9]{0,9}$') { Dung 'TienTo chỉ gồm chữ thường / số, tối đa 10 ký tự.' }

$kn = Lay-KetNoi
Xac-Nhan-Dich $kn | Out-Null

$clb = @(Hoi-Db $kn "SELECT code || '  ' || name FROM branches WHERE tenant_id = $Tenant AND is_active ORDER BY id")
Ghi ''
Ghi 'CLB:'
$clb | ForEach-Object { Ghi "  $_" }
$ma = (Read-Host 'Mã CLB chạy thử').Trim()
$khop = $clb | Where-Object { $_.Split(' ')[0] -ieq $ma } | Select-Object -First 1
if (-not $khop) { Dung "Không có CLB mã '$ma'." }
$ma = $khop.Split(' ')[0]

$s1 = Read-Host 'Mật khẩu chung cho 7 tài khoản (ít nhất 8 ký tự, gõ ẩn)' -AsSecureString
$s2 = Read-Host 'Gõ lại mật khẩu' -AsSecureString
$p1 = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s1))
$p2 = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s2))
if ($p1 -cne $p2) { Dung 'Hai lần gõ mật khẩu không khớp.' }
if ($p1.Length -lt 8) { Dung 'Mật khẩu phải có ít nhất 8 ký tự.' }

Bat-Buoc-Sao-Luu
Hoi-Xac-Nhan 'GHI' "Tạo / đặt lại 7 tài khoản $TienTo`_* tại CLB $ma?"

$log = Join-Path $LogDir 'tai_khoan_01_ghi.log'
$kq = Chay-Psql $kn (Join-Path $PSScriptRoot 'sql') @('-c', "SELECT set_config('crm.tenant_id', '$Tenant', false) AS tenant", '-v', "tenant=$Tenant", '-v', "clb=$ma", '-v', "tien_to=$TienTo", '-f', '/work/tai_khoan_chay_thu.sql') $log @{ CT_MAT_KHAU = $p1 }
$p1 = $null; $p2 = $null
Get-Content $log -Encoding utf8 | ForEach-Object { Ghi $_ }
if ($kq -ne 0) { Dung 'Tạo tài khoản lỗi — giao dịch đã ROLLBACK.' }

Ghi ''
Ghi "XONG việc 2. Thử đăng nhập từng tài khoản ($TienTo`_quanly, $TienTo`_sale…) và xem menu đúng vai trò."
Ghi "Báo lại cho Claude: ""đã tạo tài khoản"". Log ở $LogDir"
