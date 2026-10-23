/* Mock backend .NET để chạy thử frontend khi chưa có backend thật.

   Chạy:  npm run mock      (cổng 5099, khớp DOTNET_API_URL trong .env.local)

   Chỉ dùng để phát triển và diễn tập. Dữ liệu nằm trong RAM và mất khi tắt;
   "token" là chuỗi tok:<email> không ký, không hạn — đừng bao giờ trỏ bản dựng
   thật vào đây.

   Mock tự kiểm các quy tắc quan trọng, để chứng minh frontend không phải nơi
   giữ luật:
     · chuyển trạng thái sai bảng           → 409
     · phát hành khi chưa thu đủ            → 409
     · người lập tự xác minh hợp đồng mình  → 403
     · bán dưới giá sàn                     → 400 kèm ProblemDetails.errors
     · thu quá số còn phải thu              → 400

   Ba tài khoản (mật khẩu bất kỳ) để thử phân quyền mà không cần nhiều tài khoản:
     sale@vfl.vn    → staff       (lập hợp đồng)
     ketoan@vfl.vn  → accountant  (xác minh & phát hành)
     gd@vfl.vn      → director    (toàn hệ thống, xem báo cáo)

   Phủ đủ endpoint của: auth, hội viên, sản phẩm và khuyến mãi, hợp
   đồng, tổng quan, bán vé ngày tại quầy, nhân viên (kèm ba chiều phân quyền),
   đặt lịch (kèm chống trùng lịch HLV). */

import { createServer } from 'node:http';

const PORT = Number(process.env.MOCK_PORT ?? 5099);

/* `taiKhoanNhanTien` đi kèm CLB — backend .NET thật cũng phải trả như vậy, xem
   `Location` trong `src/lib/api/types.ts`. HAI CLB CỐ Ý HAI TÀI KHOẢN KHÁC NHAU:
   chỉ khi khác nhau mới thử được luật "mã QR lấy theo CLB của hợp đồng, không
   theo CLB đang chọn trên thanh trên".

   Số tài khoản ở đây là số bịa để diễn tập, đừng chép sang bản thật. */
const LOCATIONS = [
  {
    id: 'wb',
    name: 'VFL West Bay',
    shortName: 'West Bay',
    taiKhoanNhanTien: {
      bin: '970436',
      soTaiKhoan: '0071000123456',
      tenChuTaiKhoan: 'CTY CP FITNESS VIET NAM',
    },
  },
  {
    id: 'lake',
    name: 'VFL Lake',
    shortName: 'Lake',
    taiKhoanNhanTien: {
      bin: '970407',
      soTaiKhoan: '19001234567890',
      tenChuTaiKhoan: 'CTY CP FITNESS VIET NAM CN LAKE',
    },
  },
  {
    id: 'rc',
    name: 'VFL Rừng Cọ',
    shortName: 'Rừng Cọ',
    taiKhoanNhanTien: {
      bin: '970418',
      soTaiKhoan: '21110002345678',
      tenChuTaiKhoan: 'CTY CP FITNESS VIET NAM CN RUNG CO',
    },
  },
];

const USERS = {
  'sale@vfl.vn': {
    id: 'u-sale',
    fullName: 'Trần Sales',
    email: 'sale@vfl.vn',
    role: 'staff',
    locations: [LOCATIONS[0]],
    allLocations: false,
  },
  'ketoan@vfl.vn': {
    id: 'u-ketoan',
    fullName: 'Lê Kế Toán',
    email: 'ketoan@vfl.vn',
    role: 'accountant',
    locations: LOCATIONS,
    allLocations: false,
  },
  'gd@vfl.vn': {
    id: 'u-gd',
    fullName: 'Phạm Giám Đốc',
    email: 'gd@vfl.vn',
    role: 'director',
    locations: LOCATIONS,
    allLocations: true,
  },
};

const HOI_VIEN = [
  { id: 'hv1', maHoiVien: 'HV0001', hoTen: 'Nguyễn Văn An', soDienThoai: '0901234567', locationId: 'wb', locationName: 'VFL West Bay', trangThai: 'dang-hoat-dong', ngayThamGia: '2025-03-04' },
  { id: 'hv2', maHoiVien: 'HV0002', hoTen: 'Trần Thị Bình', soDienThoai: '0912345678', locationId: 'wb', locationName: 'VFL West Bay', trangThai: 'dang-hoat-dong', ngayThamGia: '2026-01-20' },
  { id: 'hv3', maHoiVien: 'HV0003', hoTen: 'Lê Minh Cường', soDienThoai: '0987654321', locationId: 'lake', locationName: 'VFL Lake', trangThai: 'tam-dung', ngayThamGia: '2024-11-02' },
  { id: 'hv4', maHoiVien: 'HV0004', hoTen: 'Phạm Quốc Đạt', soDienThoai: '0905112233', locationId: 'wb', locationName: 'VFL West Bay', trangThai: 'dang-hoat-dong', ngayThamGia: '2026-05-12' },
  { id: 'hv5', maHoiVien: 'HV0005', hoTen: 'Vũ Thanh Hà', soDienThoai: '0906223344', locationId: 'lake', locationName: 'VFL Lake', trangThai: 'dang-hoat-dong', ngayThamGia: '2026-06-02' },
  { id: 'hv6', maHoiVien: 'HV0006', hoTen: 'Đinh Bảo Ngọc', soDienThoai: '0907334455', locationId: 'rc', locationName: 'VFL Rừng Cọ', trangThai: 'dang-hoat-dong', ngayThamGia: '2026-07-18' },
  { id: 'hv7', maHoiVien: 'HV0007', hoTen: 'Hoàng Trung Kiên', soDienThoai: '0908445566', locationId: 'rc', locationName: 'VFL Rừng Cọ', trangThai: 'dang-hoat-dong', ngayThamGia: '2026-08-01' },
  { id: 'hv8', maHoiVien: 'HV0008', hoTen: 'Ngô Khánh Linh', soDienThoai: '0909556677', locationId: 'lake', locationName: 'VFL Lake', trangThai: 'tam-dung', ngayThamGia: '2026-04-09' },
];

/* Nhân viên — thêm để diễn tập được màn Nhân viên (trước đó mock chưa phủ, nên
   cả màn chỉ ra lỗi tải). Ba người đầu TRÙNG id với ba tài khoản đăng nhập ở
   `USERS`: có vậy mới thử được luật "không tự đổi vai trò của chính mình". */
const NHAN_VIEN = [
  { id: 'u-sale', maNhanVien: 'NV0001', hoTen: 'Trần Sales', soDienThoai: '0903111222', email: 'sale@vfl.vn', vaiTro: 'staff', locationId: 'wb', locationName: 'VFL West Bay', allLocations: false, trangThai: 'dang-lam', ngayVaoLam: '2025-02-10' },
  { id: 'u-ketoan', maNhanVien: 'NV0002', hoTen: 'Lê Kế Toán', soDienThoai: '0903222333', email: 'ketoan@vfl.vn', vaiTro: 'accountant', locationId: 'wb', locationName: 'VFL West Bay', allLocations: false, trangThai: 'dang-lam', ngayVaoLam: '2024-06-01' },
  { id: 'u-gd', maNhanVien: 'NV0003', hoTen: 'Phạm Giám Đốc', soDienThoai: '0903333444', email: 'gd@vfl.vn', vaiTro: 'director', locationId: 'wb', locationName: 'VFL West Bay', allLocations: true, trangThai: 'dang-lam', ngayVaoLam: '2023-01-15' },
  { id: 'nv4', maNhanVien: 'NV0004', hoTen: 'Võ Huấn Luyện', soDienThoai: '0903444555', email: 'hlv@vfl.vn', vaiTro: 'coach', locationId: 'wb', locationName: 'VFL West Bay', allLocations: false, trangThai: 'nghi-phep', ngayVaoLam: '2025-09-01', ghiChu: 'Nghỉ phép tới hết tháng.' },
  { id: 'nv5', maNhanVien: 'NV0005', hoTen: 'Đỗ Trưởng Nhóm', soDienThoai: '0903555666', email: 'leader.q7@vfl.vn', vaiTro: 'leader', locationId: 'lake', locationName: 'VFL Lake', allLocations: false, trangThai: 'dang-lam', ngayVaoLam: '2025-04-20' },
  { id: 'nv6', maNhanVien: 'NV0006', hoTen: 'Bùi Cộng Tác', soDienThoai: '0903666777', email: 'ctv.q7@vfl.vn', vaiTro: 'ctv', locationId: 'lake', locationName: 'VFL Lake', allLocations: false, trangThai: 'da-nghi', ngayVaoLam: '2024-03-03' },
];

/* DANH MỤC SẢN PHẨM — chép từ BẢNG GIÁ CHUẨN đang dùng ở CLB (62 mã), cộng
   hai món ngừng bán giữ lại để tra hợp đồng cũ.

   Đọc theo ba khối: 36 thẻ hội viên (12 kỳ hạn × 3 loại hình Gym & Class /
   Class / Gym), 22 gói PT (1-1, 1-2, Smart, Start), 4 hàng bán lẻ.

   BA ĐIỀU DỄ SAI KHI SỬA BẢNG NÀY:

   1. `giaNiemYet` là giá CHƯA VAT, đúng như bảng giá chuẩn. Giá khách trả tính
      bằng giaNiemYet × 1.08 ở phía màn (`giaGomVat`), không lưu sẵn — lưu cả hai
      là sớm muộn có một cặp lệch nhau mà không ai biết cái nào đúng.
   2. `uuDaiToiDa` là TRẦN GIẢM THEO CHÍNH SÁCH (10/20/30/35% theo kỳ hạn), khác
      `giaSan` là ranh giới tài chính. Sale chạm cái nào trước thì dừng ở đó.
   3. Mã `PP.*` là thẻ dùng chung ba CLB nên đắt hơn — chúng có `locationIds` đủ
      ba CLB, còn thẻ thường bỏ trống nghĩa là CLB nào cũng bán (tập tại CLB
      đăng ký).

   Tình huống gài sẵn cho giao diện, đừng gỡ: PT Start và THERAPY 3SS chưa đặt
   giá sàn; thẻ 1 tháng biên mỏng vì không có ưu đãi; MBS24 và PT BX ngừng bán. */
const SAN_PHAM = [
  { id: 'sp1', maSanPham: 'MBS01', ten: 'Thẻ hội viên 1 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 1, giaNiemYet: 1_500_000, giaSan: 1_350_000, thueSuat: 0.08, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp2', maSanPham: 'MBS03', ten: 'Thẻ hội viên 3 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 3, giaNiemYet: 4_972_500, giaSan: 3_978_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp3', maSanPham: 'MBS06', ten: 'Thẻ hội viên 6 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 6, giaNiemYet: 8_190_000, giaSan: 5_733_000, thueSuat: 0.08, uuDaiToiDa: 0.2, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp4', maSanPham: 'MBS12', ten: 'Thẻ hội viên 12 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 12, giaNiemYet: 11_700_000, giaSan: 7_254_000, thueSuat: 0.08, uuDaiToiDa: 0.3, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp5', maSanPham: 'FML2-12', ten: 'Thẻ gia đình 2 người 12 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 12, giaNiemYet: 18_720_000, giaSan: 11_606_000, thueSuat: 0.08, uuDaiToiDa: 0.3, soNguoi: 2, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp6', maSanPham: 'FML3-12', ten: 'Thẻ gia đình 3 người 12 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 12, giaNiemYet: 28_080_000, giaSan: 16_286_000, thueSuat: 0.08, uuDaiToiDa: 0.35, soNguoi: 3, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp7', maSanPham: 'PP.MBS1', ten: 'Thẻ 3 CLB 1 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 1, giaNiemYet: 2_145_000, giaSan: 1_930_000, thueSuat: 0.08, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp8', maSanPham: 'PP.MBS3', ten: 'Thẻ 3 CLB 3 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 3, giaNiemYet: 5_469_750, giaSan: 4_376_000, thueSuat: 0.08, uuDaiToiDa: 0.1, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp9', maSanPham: 'PP.MBS6', ten: 'Thẻ 3 CLB 6 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 6, giaNiemYet: 9_009_000, giaSan: 6_306_000, thueSuat: 0.08, uuDaiToiDa: 0.2, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp10', maSanPham: 'PP.MBS12', ten: 'Thẻ 3 CLB 12 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 12, giaNiemYet: 12_870_000, giaSan: 7_979_000, thueSuat: 0.08, uuDaiToiDa: 0.3, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp11', maSanPham: 'PP.FML2-12', ten: 'Thẻ 3 CLB — gia đình 2 người 12 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 12, giaNiemYet: 20_592_000, giaSan: 12_767_000, thueSuat: 0.08, uuDaiToiDa: 0.3, soNguoi: 2, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp12', maSanPham: 'PP.FML3-12', ten: 'Thẻ 3 CLB — gia đình 3 người 12 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 12, giaNiemYet: 30_888_000, giaSan: 17_915_000, thueSuat: 0.08, uuDaiToiDa: 0.35, soNguoi: 3, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp13', maSanPham: 'MBSC01', ten: 'Thẻ hội viên 1 tháng — Class', loai: 'mbs', loaiHinh: 'class', soThang: 1, giaNiemYet: 1_500_000, giaSan: 1_350_000, thueSuat: 0.08, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp14', maSanPham: 'MBSC03', ten: 'Thẻ hội viên 3 tháng — Class', loai: 'mbs', loaiHinh: 'class', soThang: 3, giaNiemYet: 4_590_000, giaSan: 3_672_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp15', maSanPham: 'MBSC06', ten: 'Thẻ hội viên 6 tháng — Class', loai: 'mbs', loaiHinh: 'class', soThang: 6, giaNiemYet: 7_560_000, giaSan: 5_292_000, thueSuat: 0.08, uuDaiToiDa: 0.2, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp16', maSanPham: 'MBSC12', ten: 'Thẻ hội viên 12 tháng — Class', loai: 'mbs', loaiHinh: 'class', soThang: 12, giaNiemYet: 10_800_000, giaSan: 6_696_000, thueSuat: 0.08, uuDaiToiDa: 0.3, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp17', maSanPham: 'FMLC2-12', ten: 'Thẻ gia đình 2 người 12 tháng — Class', loai: 'mbs', loaiHinh: 'class', soThang: 12, giaNiemYet: 17_280_000, giaSan: 10_714_000, thueSuat: 0.08, uuDaiToiDa: 0.3, soNguoi: 2, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp18', maSanPham: 'FMLC3-12', ten: 'Thẻ gia đình 3 người 12 tháng — Class', loai: 'mbs', loaiHinh: 'class', soThang: 12, giaNiemYet: 25_920_000, giaSan: 15_034_000, thueSuat: 0.08, uuDaiToiDa: 0.35, soNguoi: 3, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp19', maSanPham: 'PP.MBSC1', ten: 'Thẻ 3 CLB 1 tháng — Class', loai: 'mbs', loaiHinh: 'class', soThang: 1, giaNiemYet: 1_650_000, giaSan: 1_485_000, thueSuat: 0.08, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp20', maSanPham: 'PP.MBSC3', ten: 'Thẻ 3 CLB 3 tháng — Class', loai: 'mbs', loaiHinh: 'class', soThang: 3, giaNiemYet: 5_049_000, giaSan: 4_039_000, thueSuat: 0.08, uuDaiToiDa: 0.1, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp21', maSanPham: 'PP.MBSC6', ten: 'Thẻ 3 CLB 6 tháng — Class', loai: 'mbs', loaiHinh: 'class', soThang: 6, giaNiemYet: 8_316_000, giaSan: 5_821_000, thueSuat: 0.08, uuDaiToiDa: 0.2, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp22', maSanPham: 'PP.MBSC12', ten: 'Thẻ 3 CLB 12 tháng — Class', loai: 'mbs', loaiHinh: 'class', soThang: 12, giaNiemYet: 11_880_000, giaSan: 7_366_000, thueSuat: 0.08, uuDaiToiDa: 0.3, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp23', maSanPham: 'PP.FMLC2-12', ten: 'Thẻ 3 CLB — gia đình 2 người 12 tháng — Class', loai: 'mbs', loaiHinh: 'class', soThang: 12, giaNiemYet: 19_008_000, giaSan: 11_785_000, thueSuat: 0.08, uuDaiToiDa: 0.3, soNguoi: 2, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp24', maSanPham: 'PP.FMLC3-12', ten: 'Thẻ 3 CLB — gia đình 3 người 12 tháng — Class', loai: 'mbs', loaiHinh: 'class', soThang: 12, giaNiemYet: 28_512_000, giaSan: 16_537_000, thueSuat: 0.08, uuDaiToiDa: 0.35, soNguoi: 3, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp25', maSanPham: 'MBSG01', ten: 'Thẻ hội viên 1 tháng — Gym', loai: 'mbs', loaiHinh: 'gym', soThang: 1, giaNiemYet: 1_500_000, giaSan: 1_350_000, thueSuat: 0.08, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp26', maSanPham: 'MBSG03', ten: 'Thẻ hội viên 3 tháng — Gym', loai: 'mbs', loaiHinh: 'gym', soThang: 3, giaNiemYet: 3_825_000, giaSan: 3_060_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp27', maSanPham: 'MBSG06', ten: 'Thẻ hội viên 6 tháng — Gym', loai: 'mbs', loaiHinh: 'gym', soThang: 6, giaNiemYet: 6_300_000, giaSan: 4_410_000, thueSuat: 0.08, uuDaiToiDa: 0.2, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp28', maSanPham: 'MBSG12', ten: 'Thẻ hội viên 12 tháng — Gym', loai: 'mbs', loaiHinh: 'gym', soThang: 12, giaNiemYet: 9_000_000, giaSan: 5_580_000, thueSuat: 0.08, uuDaiToiDa: 0.3, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp29', maSanPham: 'FMLG2-12', ten: 'Thẻ gia đình 2 người 12 tháng — Gym', loai: 'mbs', loaiHinh: 'gym', soThang: 12, giaNiemYet: 14_400_000, giaSan: 8_928_000, thueSuat: 0.08, uuDaiToiDa: 0.3, soNguoi: 2, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp30', maSanPham: 'FMLG3-12', ten: 'Thẻ gia đình 3 người 12 tháng — Gym', loai: 'mbs', loaiHinh: 'gym', soThang: 12, giaNiemYet: 21_600_000, giaSan: 12_528_000, thueSuat: 0.08, uuDaiToiDa: 0.35, soNguoi: 3, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp31', maSanPham: 'PP.MBSG1', ten: 'Thẻ 3 CLB 1 tháng — Gym', loai: 'mbs', loaiHinh: 'gym', soThang: 1, giaNiemYet: 1_650_000, giaSan: 1_485_000, thueSuat: 0.08, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp32', maSanPham: 'PP.MBSG3', ten: 'Thẻ 3 CLB 3 tháng — Gym', loai: 'mbs', loaiHinh: 'gym', soThang: 3, giaNiemYet: 4_207_500, giaSan: 3_366_000, thueSuat: 0.08, uuDaiToiDa: 0.1, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp33', maSanPham: 'PP.MBSG6', ten: 'Thẻ 3 CLB 6 tháng — Gym', loai: 'mbs', loaiHinh: 'gym', soThang: 6, giaNiemYet: 6_930_000, giaSan: 4_851_000, thueSuat: 0.08, uuDaiToiDa: 0.2, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp34', maSanPham: 'PP.MBSG12', ten: 'Thẻ 3 CLB 12 tháng — Gym', loai: 'mbs', loaiHinh: 'gym', soThang: 12, giaNiemYet: 9_900_000, giaSan: 6_138_000, thueSuat: 0.08, uuDaiToiDa: 0.3, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp35', maSanPham: 'PP.FMLG2-12', ten: 'Thẻ 3 CLB — gia đình 2 người 12 tháng — Gym', loai: 'mbs', loaiHinh: 'gym', soThang: 12, giaNiemYet: 15_840_000, giaSan: 9_821_000, thueSuat: 0.08, uuDaiToiDa: 0.3, soNguoi: 2, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp36', maSanPham: 'PP.FMLG3-12', ten: 'Thẻ 3 CLB — gia đình 3 người 12 tháng — Gym', loai: 'mbs', loaiHinh: 'gym', soThang: 12, giaNiemYet: 23_760_000, giaSan: 13_781_000, thueSuat: 0.08, uuDaiToiDa: 0.35, soNguoi: 3, locationIds: ['wb', 'lake', 'rc'], trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp37', maSanPham: 'PT 12ss', ten: 'PT kèm riêng 1-1 — 12 buổi', loai: 'pt', nhomPt: 'pt-1-1', soBuoi: 12, thoiHanNgay: 120, giaNiemYet: 12_000_000, giaSan: 9_840_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp38', maSanPham: 'PT 24ss', ten: 'PT kèm riêng 1-1 — 24 buổi', loai: 'pt', nhomPt: 'pt-1-1', soBuoi: 24, thoiHanNgay: 210, giaNiemYet: 22_800_000, giaSan: 18_696_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp39', maSanPham: 'PT 36ss', ten: 'PT kèm riêng 1-1 — 36 buổi', loai: 'pt', nhomPt: 'pt-1-1', soBuoi: 36, thoiHanNgay: 300, giaNiemYet: 32_400_000, giaSan: 26_568_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp40', maSanPham: 'PT 48ss', ten: 'PT kèm riêng 1-1 — 48 buổi', loai: 'pt', nhomPt: 'pt-1-1', soBuoi: 48, thoiHanNgay: 390, giaNiemYet: 40_800_000, giaSan: 33_456_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp41', maSanPham: 'PT 72ss', ten: 'PT kèm riêng 1-1 — 72 buổi', loai: 'pt', nhomPt: 'pt-1-1', soBuoi: 72, thoiHanNgay: 540, giaNiemYet: 57_600_000, giaSan: 47_232_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp42', maSanPham: 'PT 108ss', ten: 'PT kèm riêng 1-1 — 108 buổi', loai: 'pt', nhomPt: 'pt-1-1', soBuoi: 108, thoiHanNgay: 750, giaNiemYet: 83_700_000, giaSan: 68_634_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp43', maSanPham: 'PT 144ss', ten: 'PT kèm riêng 1-1 — 144 buổi', loai: 'pt', nhomPt: 'pt-1-1', soBuoi: 144, thoiHanNgay: 960, giaNiemYet: 108_000_000, giaSan: 88_560_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp44', maSanPham: 'PT2 12ss', ten: 'PT kèm đôi 1-2 — 12 buổi', loai: 'pt', nhomPt: 'pt-1-2', soBuoi: 12, thoiHanNgay: 120, giaNiemYet: 9_000_000, giaSan: 7_380_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp45', maSanPham: 'PT2 24ss', ten: 'PT kèm đôi 1-2 — 24 buổi', loai: 'pt', nhomPt: 'pt-1-2', soBuoi: 24, thoiHanNgay: 210, giaNiemYet: 17_100_000, giaSan: 14_022_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp46', maSanPham: 'PT2 36ss', ten: 'PT kèm đôi 1-2 — 36 buổi', loai: 'pt', nhomPt: 'pt-1-2', soBuoi: 36, thoiHanNgay: 300, giaNiemYet: 24_300_000, giaSan: 19_926_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp47', maSanPham: 'PT2 48ss', ten: 'PT kèm đôi 1-2 — 48 buổi', loai: 'pt', nhomPt: 'pt-1-2', soBuoi: 48, thoiHanNgay: 390, giaNiemYet: 30_600_000, giaSan: 25_092_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp48', maSanPham: 'PT2 72ss', ten: 'PT kèm đôi 1-2 — 72 buổi', loai: 'pt', nhomPt: 'pt-1-2', soBuoi: 72, thoiHanNgay: 540, giaNiemYet: 43_200_000, giaSan: 35_424_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp49', maSanPham: 'PT2 108ss', ten: 'PT kèm đôi 1-2 — 108 buổi', loai: 'pt', nhomPt: 'pt-1-2', soBuoi: 108, thoiHanNgay: 750, giaNiemYet: 62_775_000, giaSan: 51_476_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp50', maSanPham: 'PT2 144ss', ten: 'PT kèm đôi 1-2 — 144 buổi', loai: 'pt', nhomPt: 'pt-1-2', soBuoi: 144, thoiHanNgay: 960, giaNiemYet: 81_000_000, giaSan: 66_420_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp51', maSanPham: 'PTSM 12ss', ten: 'PT Smart 30 phút — 12 buổi', loai: 'pt', nhomPt: 'pt-smart', soBuoi: 12, thoiHanNgay: 120, giaNiemYet: 7_200_000, giaSan: 5_904_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp52', maSanPham: 'PTSM 24ss', ten: 'PT Smart 30 phút — 24 buổi', loai: 'pt', nhomPt: 'pt-smart', soBuoi: 24, thoiHanNgay: 210, giaNiemYet: 13_800_000, giaSan: 11_316_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp53', maSanPham: 'PTSM 36ss', ten: 'PT Smart 30 phút — 36 buổi', loai: 'pt', nhomPt: 'pt-smart', soBuoi: 36, thoiHanNgay: 300, giaNiemYet: 19_800_000, giaSan: 16_236_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp54', maSanPham: 'PTSM 48ss', ten: 'PT Smart 30 phút — 48 buổi', loai: 'pt', nhomPt: 'pt-smart', soBuoi: 48, thoiHanNgay: 390, giaNiemYet: 25_200_000, giaSan: 20_664_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp55', maSanPham: 'PTSM 72ss', ten: 'PT Smart 30 phút — 72 buổi', loai: 'pt', nhomPt: 'pt-smart', soBuoi: 72, thoiHanNgay: 540, giaNiemYet: 36_000_000, giaSan: 29_520_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp56', maSanPham: 'PTSM 108ss', ten: 'PT Smart 30 phút — 108 buổi', loai: 'pt', nhomPt: 'pt-smart', soBuoi: 108, thoiHanNgay: 750, giaNiemYet: 51_300_000, giaSan: 42_066_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp57', maSanPham: 'PTSM 144ss', ten: 'PT Smart 30 phút — 144 buổi', loai: 'pt', nhomPt: 'pt-smart', soBuoi: 144, thoiHanNgay: 960, giaNiemYet: 64_800_000, giaSan: 53_136_000, thueSuat: 0.08, uuDaiToiDa: 0.1, trangThai: 'dang-ban', ngayTao: '2026-01-02' },
  { id: 'sp58', maSanPham: 'PT Start', ten: 'PT Start 8 buổi — ưu đãi lần đầu', loai: 'pt', nhomPt: 'pt-uu-dai', soBuoi: 8, thoiHanNgay: 90, giaNiemYet: 4_000_000, giaSan: 0, thueSuat: 0.08, gioiHanMoiNguoi: 1, moTa: 'Mỗi khách chỉ mua được một lần. Chờ Giám đốc duyệt giá sàn.', trangThai: 'dang-ban', ngayTao: '2026-08-18' },
  { id: 'sp59', maSanPham: 'DAILY', ten: 'Vé tập ngày', loai: 'ban-le', giaNiemYet: 150_000, giaSan: 123_000, thueSuat: 0.08, trangThai: 'dang-ban', ngayTao: '2026-06-01' },
  { id: 'sp60', maSanPham: 'COMBO DAILY 10B', ten: 'Combo 10 buổi tập ngày', loai: 'ban-le', soBuoi: 10, thoiHanNgay: 180, giaNiemYet: 1_350_000, giaSan: 1_080_000, thueSuat: 0.08, trangThai: 'dang-ban', ngayTao: '2026-06-01' },
  { id: 'sp61', maSanPham: 'THERAPY 3SS', ten: 'Trị liệu phục hồi 3 buổi', loai: 'ban-le', soBuoi: 3, thoiHanNgay: 90, giaNiemYet: 3_000_000, giaSan: 0, thueSuat: 0.08, locationIds: ['wb'], moTa: 'Phòng trị liệu chỉ có ở West Bay. Chưa đặt giá sàn.', trangThai: 'dang-ban', ngayTao: '2026-06-01' },
  { id: 'sp62', maSanPham: 'CN', ten: 'Buổi lẻ lớp nhóm', loai: 'ban-le', soBuoi: 1, thoiHanNgay: 30, giaNiemYet: 500_000, giaSan: 410_000, thueSuat: 0.08, trangThai: 'dang-ban', ngayTao: '2026-06-01' },
  { id: 'sp63', maSanPham: 'MBS24', ten: 'Thẻ hội viên 24 tháng — Gym & Class', loai: 'mbs', loaiHinh: 'gym-class', soThang: 24, giaNiemYet: 21_000_000, giaSan: 13_020_000, thueSuat: 0.08, uuDaiToiDa: 0.3, moTa: 'Dừng bán từ quý III, hợp đồng cũ vẫn chạy tới hết hạn.', trangThai: 'ngung-ban', ngayTao: '2025-05-02' },
  { id: 'sp64', maSanPham: 'PT BX', ten: 'PT Boxing 12 buổi', loai: 'pt', nhomPt: 'pt-1-1', soBuoi: 12, thoiHanNgay: 120, giaNiemYet: 13_000_000, giaSan: 10_660_000, thueSuat: 0.08, uuDaiToiDa: 0.1, moTa: 'Ngừng bán khi HLV boxing nghỉ; hợp đồng cũ vẫn dạy tiếp.', trangThai: 'ngung-ban', ngayTao: '2025-09-02' },
];

/* KHUYẾN MÃI MẪU — đủ bốn trạng thái mà `trangThaiKhuyenMai()` suy ra (đang
   chạy / sắp tới / hết hạn / tạm dừng), và km6 CỐ Ý kéo vài phụ kiện xuống dưới
   giá sàn để thử cảnh báo "phá giá sàn" ở bảng khuyến mãi và bảng giá.

   Ngày viết theo mốc NGAY_MOC rồi dịch theo hôm nay, nên trạng thái giữ nguyên
   ý nghĩa dù mở màn vào lúc nào. */
const KHUYEN_MAI = [
  { id: 'km1', ma: 'HE2026', ten: 'Hè 2026 — giảm 10% thẻ hội viên', loaiGiam: 'phan-tram', giaTri: 10, tuNgay: '2026-06-01', denNgay: '2026-09-30', sanPhamIds: ['sp2', 'sp3', 'sp4', 'sp14', 'sp15', 'sp16', 'sp26', 'sp27', 'sp28'], kichHoat: true },
  { id: 'km2', ma: 'PT500', ten: 'Giảm 500k gói PT từ 48 buổi', loaiGiam: 'so-tien', giaTri: 500_000, tuNgay: '2026-08-01', denNgay: '2026-09-15', sanPhamIds: ['sp40', 'sp41', 'sp42', 'sp43'], kichHoat: true },
  { id: 'km3', ma: 'BACLB', ten: 'Ưu đãi thẻ 3 CLB — giảm 15%', loaiGiam: 'phan-tram', giaTri: 15, tuNgay: '2026-09-05', denNgay: '2026-10-05', sanPhamIds: ['sp10', 'sp22', 'sp34'], kichHoat: true },
  { id: 'km4', ma: 'T7GYM', ten: 'Back to gym tháng 7', loaiGiam: 'phan-tram', giaTri: 8, tuNgay: '2026-07-01', denNgay: '2026-07-31', kichHoat: true },
  { id: 'km5', ma: 'COMBO12', ten: 'Combo thẻ 12 tháng + PT 24 buổi', loaiGiam: 'so-tien', giaTri: 1_200_000, tuNgay: '2026-08-10', denNgay: '2026-12-31', sanPhamIds: ['sp4', 'sp38'], kichHoat: false },
  { id: 'km6', ma: 'QUAY20', ten: 'Hàng bán lẻ giảm 20%', loaiGiam: 'phan-tram', giaTri: 20, tuNgay: '2026-08-15', denNgay: '2026-09-30', sanPhamIds: ['sp59', 'sp60', 'sp62'], kichHoat: true },
];


const CHUYEN_TIEP = {
  'bao-gia': ['cho-thu-tien', 'da-huy'],
  'cho-thu-tien': ['cho-xac-minh', 'da-huy'],
  'cho-xac-minh': ['da-phat-hanh', 'da-huy'],
  'da-phat-hanh': ['da-ky'],
  'da-ky': ['dang-hieu-luc'],
  'dang-hieu-luc': [],
  'da-huy': [],
  'tam-dung': [],
};

const RANK = { ctv: 10, staff: 20, coach: 20, leader: 30, accountant: 35, manager: 40, director: 60, ceo: 100 };
const QUYEN = { 'bao-gia': 20, 'cho-thu-tien': 20, 'cho-xac-minh': 20, 'da-phat-hanh': 35, 'da-ky': 20, 'dang-hieu-luc': 20, 'da-huy': 30, 'tam-dung': 40 };

let seq = 4;
const HOP_DONG = [
  {
    id: 'hd1', maHopDong: 'HD0001', hoiVienId: 'hv1', hoiVienTen: 'Nguyễn Văn An', hoiVienSdt: '0901234567',
    locationId: 'wb', locationName: 'VFL West Bay', nguoiLapId: 'u-sale', nguoiLapTen: 'Trần Sales',
    dong: [{ sanPhamId: 'sp4', ten: 'Thẻ hội viên 12 tháng — Gym & Class', giaNiemYet: 12_636_000, giaSan: 8_845_200, donGia: 12_636_000, soLuong: 1 }],
    thanhToan: [], trangThai: 'bao-gia', ngayLap: '2026-08-20', ghiChu: 'Khách hẹn chuyển khoản trong tuần.',
    lichSu: [{ trangThai: 'bao-gia', luc: '2026-08-20T09:15', nguoiId: 'u-sale', nguoiTen: 'Trần Sales' }],
  },
  {
    id: 'hd2', maHopDong: 'HD0002', hoiVienId: 'hv2', hoiVienTen: 'Trần Thị Bình', hoiVienSdt: '0912345678',
    locationId: 'wb', locationName: 'VFL West Bay', nguoiLapId: 'u-sale', nguoiLapTen: 'Trần Sales',
    dong: [{ sanPhamId: 'sp2', ten: 'Thẻ hội viên 3 tháng — Gym & Class', giaNiemYet: 5_370_300, giaSan: 4_833_270, donGia: 5_370_300, soLuong: 1 }],
    thanhToan: [{ id: 'tt1', soTien: 5_370_300, phuongThuc: 'chuyen-khoan', luc: '2026-02-01T10:00', nguoiThuId: 'u-sale', nguoiThuTen: 'Trần Sales', daHuy: false }],
    trangThai: 'dang-hieu-luc', ngayLap: '2026-02-01', ngayBatDau: '2026-02-01', ngayKetThuc: '2026-05-01',
    ngayPhatHanh: '2026-02-01', ngayKy: '2026-02-01', nguoiXacMinhId: 'u-ketoan', nguoiXacMinhTen: 'Lê Kế Toán',
    lichSu: [{ trangThai: 'dang-hieu-luc', luc: '2026-02-01T11:00', nguoiId: 'u-sale', nguoiTen: 'Trần Sales' }],
  },
  /* Hai hợp đồng có phiếu thu trong tuần này — để biểu đồ dashboard có dữ liệu
     THƯA (21/8 và 24/8 có, 22–23 và 25–26 trống) mà kiểm tra phần điền 0. */
  {
    id: 'hd3', maHopDong: 'HD0003', hoiVienId: 'hv3', hoiVienTen: 'Lê Minh Cường', hoiVienSdt: '0987654321',
    locationId: 'wb', locationName: 'VFL West Bay', nguoiLapId: 'u-sale', nguoiLapTen: 'Trần Sales',
    dong: [{ sanPhamId: 'sp37', ten: 'PT kèm riêng 1-1 — 12 buổi', giaNiemYet: 12_960_000, giaSan: 11_664_000, donGia: 12_960_000, soLuong: 1 }],
    thanhToan: [{ id: 'tt3', soTien: 12_960_000, phuongThuc: 'tien-mat', luc: '2026-08-21T09:30', nguoiThuId: 'u-sale', nguoiThuTen: 'Trần Sales', daHuy: false }],
    trangThai: 'dang-hieu-luc', ngayLap: '2026-08-21', ngayBatDau: '2026-08-21', ngayKetThuc: '2026-11-21',
    ngayPhatHanh: '2026-08-21', ngayKy: '2026-08-21', nguoiXacMinhId: 'u-ketoan', nguoiXacMinhTen: 'Lê Kế Toán',
    lichSu: [{ trangThai: 'dang-hieu-luc', luc: '2026-08-21T10:00', nguoiId: 'u-ketoan', nguoiTen: 'Lê Kế Toán' }],
  },
  /* Bốn hợp đồng dưới đây thêm sau, khi danh mục sản phẩm mở rộng: nếu chỉ có
     ba hợp đồng cũ thì hơn hai chục sản phẩm đều hiện "chưa bán được cái nào"
     và cột doanh số của màn Sản phẩm không nói lên điều gì. Ngày nằm trong 30
     ngày gần mốc, CLB rải cả Q1 lẫn Q7. */
  {
    id: 'hd5', maHopDong: 'HD0005', hoiVienId: 'hv3', hoiVienTen: 'Lê Minh Cường', hoiVienSdt: '0987654321',
    locationId: 'lake', locationName: 'VFL Lake', nguoiLapId: 'nv5', nguoiLapTen: 'Đỗ Trưởng Nhóm',
    dong: [{ sanPhamId: 'sp38', ten: 'PT kèm riêng 1-1 — 24 buổi', giaNiemYet: 24_624_000, giaSan: 22_161_600, donGia: 23_500_000, soLuong: 1 }],
    thanhToan: [{ id: 'tt5', soTien: 23_500_000, phuongThuc: 'chuyen-khoan', luc: '2026-08-18T14:20', nguoiThuId: 'nv5', nguoiThuTen: 'Đỗ Trưởng Nhóm', daHuy: false }],
    trangThai: 'dang-hieu-luc', ngayLap: '2026-08-18', ngayBatDau: '2026-08-18', ngayKetThuc: '2027-02-14',
    ngayPhatHanh: '2026-08-18', ngayKy: '2026-08-18', nguoiXacMinhId: 'u-ketoan', nguoiXacMinhTen: 'Lê Kế Toán',
    lichSu: [{ trangThai: 'dang-hieu-luc', luc: '2026-08-18T15:00', nguoiId: 'u-ketoan', nguoiTen: 'Lê Kế Toán' }],
  },
  {
    id: 'hd6', maHopDong: 'HD0006', hoiVienId: 'hv2', hoiVienTen: 'Trần Thị Bình', hoiVienSdt: '0912345678',
    locationId: 'wb', locationName: 'VFL West Bay', nguoiLapId: 'u-sale', nguoiLapTen: 'Trần Sales',
    dong: [
      { sanPhamId: 'sp3', ten: 'Thẻ hội viên 6 tháng — Gym & Class', giaNiemYet: 8_845_200, giaSan: 7_076_160, donGia: 8_845_200, soLuong: 1 },
      { sanPhamId: 'sp62', ten: 'Buổi lẻ lớp nhóm', giaNiemYet: 540_000, giaSan: 453_600, donGia: 540_000, soLuong: 1 },
    ],
    khuyenMai: { ma: 'HE2026', ten: 'Hè 2026 — giảm 10% thẻ hội viên', loaiGiam: 'phan-tram', giaTri: 10 },
    thanhToan: [{ id: 'tt6', soTien: 8_486_680, phuongThuc: 'the', luc: '2026-08-22T10:10', nguoiThuId: 'u-sale', nguoiThuTen: 'Trần Sales', daHuy: false }],
    trangThai: 'dang-hieu-luc', ngayLap: '2026-08-22', ngayBatDau: '2026-08-22', ngayKetThuc: '2027-02-18',
    ngayPhatHanh: '2026-08-22', ngayKy: '2026-08-22', nguoiXacMinhId: 'u-ketoan', nguoiXacMinhTen: 'Lê Kế Toán',
    lichSu: [{ trangThai: 'dang-hieu-luc', luc: '2026-08-22T11:00', nguoiId: 'u-ketoan', nguoiTen: 'Lê Kế Toán' }],
  },
  {
    id: 'hd7', maHopDong: 'HD0007', hoiVienId: 'hv1', hoiVienTen: 'Nguyễn Văn An', hoiVienSdt: '0901234567',
    locationId: 'wb', locationName: 'VFL West Bay', nguoiLapId: 'u-sale', nguoiLapTen: 'Trần Sales',
    dong: [{ sanPhamId: 'sp60', ten: 'Combo 10 buổi tập ngày', giaNiemYet: 1_458_000, giaSan: 1_242_000, donGia: 1_458_000, soLuong: 1 }],
    thanhToan: [{ id: 'tt7', soTien: 1_458_000, phuongThuc: 'tien-mat', luc: '2026-08-23T18:30', nguoiThuId: 'u-sale', nguoiThuTen: 'Trần Sales', daHuy: false }],
    trangThai: 'dang-hieu-luc', ngayLap: '2026-08-23', ngayBatDau: '2026-08-23', ngayKetThuc: '2026-11-21',
    ngayPhatHanh: '2026-08-23', ngayKy: '2026-08-23', nguoiXacMinhId: 'u-ketoan', nguoiXacMinhTen: 'Lê Kế Toán',
    lichSu: [{ trangThai: 'dang-hieu-luc', luc: '2026-08-23T19:00', nguoiId: 'u-ketoan', nguoiTen: 'Lê Kế Toán' }],
  },
  {
    id: 'hd8', maHopDong: 'HD0008', hoiVienId: 'hv3', hoiVienTen: 'Lê Minh Cường', hoiVienSdt: '0987654321',
    locationId: 'lake', locationName: 'VFL Lake', nguoiLapId: 'nv5', nguoiLapTen: 'Đỗ Trưởng Nhóm',
    dong: [{ sanPhamId: 'sp10', ten: 'Thẻ 3 CLB 12 tháng — Gym & Class', giaNiemYet: 13_899_600, giaSan: 9_729_720, donGia: 13_899_600, soLuong: 1 }],
    thanhToan: [], trangThai: 'bao-gia', ngayLap: '2026-08-24', ghiChu: 'Khách cân nhắc giữa thẻ 3 CLB và thẻ 12 tháng thường.',
    lichSu: [{ trangThai: 'bao-gia', luc: '2026-08-24T16:40', nguoiId: 'nv5', nguoiTen: 'Đỗ Trưởng Nhóm' }],
  },
  {
    id: 'hd4', maHopDong: 'HD0004', hoiVienId: 'hv2', hoiVienTen: 'Trần Thị Bình', hoiVienSdt: '0912345678',
    locationId: 'wb', locationName: 'VFL West Bay', nguoiLapId: 'u-sale', nguoiLapTen: 'Trần Sales',
    dong: [{ sanPhamId: 'sp16', ten: 'Thẻ hội viên 12 tháng — Class', giaNiemYet: 11_664_000, giaSan: 8_164_800, donGia: 11_000_000, soLuong: 1 }],
    thanhToan: [{ id: 'tt4', soTien: 4_000_000, phuongThuc: 'chuyen-khoan', luc: '2026-08-24T15:00', nguoiThuId: 'u-sale', nguoiThuTen: 'Trần Sales', daHuy: false }],
    trangThai: 'cho-thu-tien', ngayLap: '2026-08-24', ngayBatDau: '2026-09-01',
    lichSu: [{ trangThai: 'cho-thu-tien', luc: '2026-08-24T15:00', nguoiId: 'u-sale', nguoiTen: 'Trần Sales' }],
  },
];

/* Buổi tập — thêm để diễn tập được màn Đặt lịch (mock trước đó chưa phủ, nên cả
   màn chỉ ra lỗi tải). Ngày sinh theo TUẦN CHỨA HÔM NAY để mở màn lên là thấy
   buổi ngay, không phải bấm lùi tuần.

   HLV lấy từ `NHAN_VIEN` để hai màn khớp nhau: HLV trong ô chọn đúng là người có
   trong danh bạ, không phải một danh sách bịa riêng. */
let seqBuoi = 1;
const buoiId = () => `bu${seqBuoi++}`;

/** 'YYYY-MM-DDTHH:mm' của ngày thứ Hai tuần này + `lech` ngày, tại giờ `gio`. */
function lucTrongTuan(lech, gio) {
  const d = new Date();
  const thu = (d.getDay() + 6) % 7; /* 0 = thứ Hai */
  d.setDate(d.getDate() - thu + lech);
  const p = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${gio}`;
}

const BUOI = [
  {
    id: buoiId(), loai: 'lop', ten: 'Yoga sáng', hlvId: 'nv4', hlvTen: 'Võ Huấn Luyện',
    locationId: 'wb', locationName: 'VFL West Bay',
    batDau: lucTrongTuan(0, '06:00'), ketThuc: lucTrongTuan(0, '07:00'),
    sucChua: 20,
    daDat: [
      { id: 'c1', hoiVienId: 'hv1', hoiVienTen: 'Nguyễn Văn An', giuCho: false },
      { id: 'c2', hoiVienId: 'hv2', hoiVienTen: 'Trần Thị Bình', giuCho: true, giuChoDenLuc: lucTrongTuan(6, '23:59') },
    ],
    hangCho: [], daHuy: false,
  },
  {
    /* PT 1 kèm 1 và ĐÃ ĐẦY — để thử được nhánh "Buổi đã đầy, có thể vào hàng chờ"
       và khối hàng chờ mà không phải tự dựng dữ liệu. */
    id: buoiId(), loai: 'pt', ten: 'PT sáng — anh Cường', hlvId: 'nv4', hlvTen: 'Võ Huấn Luyện',
    locationId: 'wb', locationName: 'VFL West Bay',
    batDau: lucTrongTuan(1, '08:00'), ketThuc: lucTrongTuan(1, '09:00'),
    sucChua: 1,
    daDat: [{ id: 'c3', hoiVienId: 'hv3', hoiVienTen: 'Lê Minh Cường', giuCho: false }],
    hangCho: [{ id: 'w1', hoiVienId: 'hv1', hoiVienTen: 'Nguyễn Văn An', thuTu: 1 }],
    daHuy: false,
  },
  {
    id: buoiId(), loai: 'sgt', ten: 'SGT chiều', locationId: 'wb', locationName: 'VFL West Bay',
    batDau: lucTrongTuan(2, '17:30'), ketThuc: lucTrongTuan(2, '18:30'),
    sucChua: 6, daDat: [], hangCho: [], daHuy: false,
  },
  {
    id: buoiId(), loai: 'lop', ten: 'Zumba tối', hlvId: 'nv5', hlvTen: 'Đỗ Trưởng Nhóm',
    locationId: 'lake', locationName: 'VFL Lake',
    batDau: lucTrongTuan(3, '19:00'), ketThuc: lucTrongTuan(3, '20:00'),
    sucChua: 25, daDat: [], hangCho: [], daHuy: false,
  },
  {
    /* Buổi ĐÃ HUỶ — để thấy thẻ mờ đi và nhánh "Buổi đã huỷ." */
    id: buoiId(), loai: 'lop', ten: 'Boxing (đã huỷ)', hlvId: 'nv4', hlvTen: 'Võ Huấn Luyện',
    locationId: 'wb', locationName: 'VFL West Bay',
    batDau: lucTrongTuan(4, '18:00'), ketThuc: lucTrongTuan(4, '19:00'),
    sucChua: 15, daDat: [], hangCho: [], daHuy: true,
  },
];

/* HÀNG BÁN TẠI QUẦY = CHÍNH DANH MỤC SẢN PHẨM, lọc hai nhóm bán lẻ và còn bán.

   Trước đây quầy giữ một danh sách riêng với id riêng ('v1', 'n1'…), nên giá ở
   quầy và giá trong bảng giá là hai con số không ai đối chiếu được, còn thống
   kê bán theo sản phẩm thì không khớp được dòng nào với danh mục. Tính tại chỗ
   mỗi lần gọi để đổi giá hay ngừng bán một món là quầy thấy ngay. */
const LOAI_BAN_QUAY = new Set(['ban-le']);

const hangQuay = () =>
  SAN_PHAM.filter((sp) => sp.trangThai === 'dang-ban' && LOAI_BAN_QUAY.has(sp.loai)).map((sp) => ({
    id: sp.id,
    maSanPham: sp.maSanPham,
    ten: sp.ten,
    gia: sp.giaNiemYet,
  }));

/** Chia số tiền của một giao dịch quầy mẫu thành các dòng hàng CÓ THẬT trong
    danh mục, tổng đúng bằng số tiền đó.

    Số tiền của các ca mẫu đã được tính tay để dựng kịch bản đối soát (xem
    seedCaQuay), nên đổi tiền là hỏng kịch bản — vậy giữ tiền, tìm tổ hợp món
    khớp nó. Quy hoạch động trên bước 1.000đ, lấy tổ hợp ít món nhất; không có
    tổ hợp nào khớp thì trả một dòng vé ngày đúng số tiền ấy. */
function dongQuay(tien) {
  const hang = hangQuay();
  const BUOC = 1000;
  const n = Math.round(tien / BUOC);
  const veNgay = hang.find((h) => h.maSanPham === 'DAILY') ?? hang[0];
  const leLoi = [{ sanPhamId: veNgay.id, ten: veNgay.ten, donGia: tien, soLuong: 1 }];
  if (!Number.isInteger(n) || n <= 0 || hang.length === 0) return leLoi;

  const tu = new Array(n + 1).fill(null);
  tu[0] = [];
  for (let i = 1; i <= n; i += 1) {
    for (const h of hang) {
      const k = Math.round(h.gia / BUOC);
      if (k <= 0 || k > i || !tu[i - k]) continue;
      if (!tu[i] || tu[i - k].length + 1 < tu[i].length) tu[i] = [...tu[i - k], h];
    }
  }
  if (!tu[n]) return leLoi;

  const gop = new Map();
  for (const h of tu[n]) {
    const cu = gop.get(h.id) ?? { sanPhamId: h.id, ten: h.ten, donGia: h.gia, soLuong: 0 };
    cu.soLuong += 1;
    gop.set(h.id, cu);
  }
  return [...gop.values()];
}

const CA_QUAY = [];
const CHOT_NGAY = [];

/* KHUNG CA CHUẨN — phải khớp `features/ban-hang-quay/khungCa.ts`. Mock giữ bản
   2 ca; đây là GIẢ ĐỊNH chờ vận hành chốt, và nếu mỗi CLB một khung khác nhau
   thì khung phải đi kèm `Location` chứ không nằm ở đây. */
const KHUNG_CA = [
  { id: 'sang', batDau: '06:00', ketThuc: '14:00' },
  { id: 'chieu', batDau: '14:00', ketThuc: '22:00' },
];

const phutCua = (hhmm) => Number(hhmm.slice(0, 2)) * 60 + Number(hhmm.slice(3, 5));

/** Khung chứa thời điểm 'YYYY-MM-DDTHH:mm', hoặc null. */
function khungCua(luc) {
  const t = phutCua(luc.slice(11, 16));
  return (
    KHUNG_CA.find((k) => {
      const bd = phutCua(k.batDau);
      const kt = phutCua(k.ketThuc);
      return kt > bd ? t >= bd && t < kt : t >= bd || t < kt;
    }) ?? null
  );
}

/** NGÀY LÀM VIỆC của một mốc — ca đêm sau nửa đêm thuộc về ngày hôm trước. */
function ngayLamViecCua(luc) {
  const k = khungCua(luc);
  if (!k) return luc.slice(0, 10);
  const bd = phutCua(k.batDau);
  const kt = phutCua(k.ketThuc);
  const t = phutCua(luc.slice(11, 16));
  return kt <= bd && t < kt ? congNgay(luc.slice(0, 10), -1) : luc.slice(0, 10);
}

/* Tiện ích thời gian cho phần Đặt lịch.

   Dùng chuỗi 'YYYY-MM-DDTHH:mm' giờ địa phương, giống quy ước ở
   features/dat-lich/types.ts. Đừng đổi sang toISOString(): ở múi +7 nó biến 0h
   ngày 1 thành ngày 31 tháng trước. */

const hai = (n) => String(n).padStart(2, '0');

/** 'YYYY-MM-DDTHH:mm' của thời điểm hiện tại. */
const thoiDiemNay = () => {
  const d = new Date();
  return `${d.getFullYear()}-${hai(d.getMonth() + 1)}-${hai(d.getDate())}T${hai(d.getHours())}:${hai(d.getMinutes())}`;
};

/** 'YYYY-MM-DD' + n ngày. */
function congNgay(ngay, n) {
  const [y, m2, d2] = ngay.split('-').map(Number);
  const d = new Date(y, m2 - 1, d2 + n);
  return `${d.getFullYear()}-${hai(d.getMonth() + 1)}-${hai(d.getDate())}`;
}

/** Thứ Hai của tuần chứa `ngay`. */
function thuHaiCua(ngay) {
  const [y, m2, d2] = ngay.split('-').map(Number);
  const d = new Date(y, m2 - 1, d2);
  return congNgay(ngay, -((d.getDay() + 6) % 7));
}

/** 'YYYY-MM-DDTHH:mm' + n phút. */
function congPhut(luc, n) {
  const [ngay, gio] = luc.split('T');
  const [y, m2, d2] = ngay.split('-').map(Number);
  const [hh, mm] = gio.split(':').map(Number);
  const d = new Date(y, m2 - 1, d2, hh, mm + n);
  return `${d.getFullYear()}-${hai(d.getMonth() + 1)}-${hai(d.getDate())}T${hai(d.getHours())}:${hai(d.getMinutes())}`;
}

/** Hai khoảng có chồng nhau không — nửa mở, chạm biên KHÔNG tính. */
const chongLan = (a1, a2, b1, b2) => a1 < b2 && b1 < a2;

/** Kiểm một buổi sắp lưu. Trả `null` nếu hợp lệ, hoặc mô tả lỗi để trả về.

    Đây mới là nơi giữ luật. Frontend có dò trùng lịch ngay lúc nhập, nhưng đó
    chỉ để báo sớm: giữa lúc mở form và lúc bấm lưu, người khác có thể đã xếp mất
    chỗ đó. */
function kiemBuoi(input, boQuaId) {
  if (!String(input.ten ?? '').trim()) {
    return { status: 400, detail: 'Thiếu tên buổi.', errors: { ten: ['Bắt buộc.'] } };
  }
  if (!input.batDau || !input.ketThuc || input.ketThuc <= input.batDau) {
    return {
      status: 400,
      detail: 'Giờ kết thúc phải sau giờ bắt đầu.',
      errors: { ketThuc: ['Phải sau giờ bắt đầu.'] },
    };
  }
  if (!Number.isInteger(input.sucChua) || input.sucChua < 1) {
    return {
      status: 400,
      detail: 'Sức chứa không hợp lệ.',
      errors: { sucChua: ['Phải là số nguyên từ 1.'] },
    };
  }
  if (input.loai === 'pt' && input.sucChua !== 1) {
    return {
      status: 400,
      detail: 'Buổi PT là 1 kèm 1.',
      errors: { sucChua: ['Buổi PT phải có sức chứa bằng 1.'] },
    };
  }
  if (input.hlvId) {
    /* Trùng lịch HLV soát TOÀN HỆ THỐNG, không lọc theo CLB — một người không
       đứng lớp ở hai CLB cùng lúc được. */
    const trung = BUOI.filter(
      (b) =>
        b.id !== boQuaId &&
        !b.daHuy &&
        b.hlvId === input.hlvId &&
        chongLan(input.batDau, input.ketThuc, b.batDau, b.ketThuc),
    );
    if (trung.length > 0) {
      return {
        status: 409,
        detail: `Huấn luyện viên đã có ${trung.length} buổi khác trùng giờ.`,
        errors: { hlvId: ['Trùng lịch.'] },
      };
    }
  }
  return null;
}


const json = (res, status, body) => {
  res.writeHead(status, { 'content-type': 'application/json; charset=utf-8' });
  res.end(JSON.stringify(body));
};

const problem = (res, status, detail, errors) =>
  json(res, status, { type: 'about:blank', title: detail, status, detail, ...(errors ? { errors } : {}) });

/** Chuẩn hoá chuỗi để tìm kiếm: thường hoá và BỎ DẤU, vì người dùng gõ "goi
    tap" mà tên sản phẩm là "Gói tập". So sánh thẳng toLowerCase() là gõ đúng
    từng dấu mới ra kết quả — bản trước làm vậy nên ô tìm kiếm gần như vô dụng
    với tiếng Việt. */
const khongDau = (s) =>
  String(s ?? '')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/đ/g, 'd')
    .replace(/Đ/g, 'D')
    .toLowerCase()
    .trim();

/** Thứ tự nhóm sản phẩm khi không chọn cách sắp xếp nào — khớp
    LOAI_SAN_PHAM_ORDER ở src/features/san-pham/types.ts. */
const LOAI_THU_TU = ['mbs', 'pt', 'ban-le'];

const paged = (items, url) => {
  const page = Number(url.searchParams.get('page') ?? 1);
  const pageSize = Number(url.searchParams.get('pageSize') ?? 20);
  const start = (page - 1) * pageSize;
  return {
    items: items.slice(start, start + pageSize),
    page,
    pageSize,
    total: items.length,
    totalPages: Math.max(1, Math.ceil(items.length / pageSize)),
  };
};

const body = (req) =>
  new Promise((resolve) => {
    let raw = '';
    req.on('data', (c) => (raw += c));
    req.on('end', () => resolve(raw ? JSON.parse(raw) : {}));
  });

/* NGƯỜI GỌI VÀ CLB CỦA DỮ LIỆU MẪU.

   Mock giờ còn phục vụ các màn chưa có endpoint ở backend thật, trong khi phiên
   đăng nhập là phiên THẬT: token ở đây không còn là `tok:<email>`, và id CLB
   người dùng gửi lên là id thật chứ không phải 'wb'/'lake'. Nếu cứ lọc theo id
   của mình thì mọi danh sách trả về rỗng và mọi lời gọi có locationId dính 403
   — đúng cảnh "màn trắng" mà việc này đang đi sửa.

   Nên proxy của Next gửi kèm hồ sơ thật ở header x-mock-user (base64 JSON, xem
   src/lib/server/mockDotnet.ts). Lần đầu nhận được, mock chuyển toàn bộ dữ liệu
   mẫu sang đúng CLB của người đó: CLB thứ nhất thay cho q1, thứ hai thay cho
   q7, ít hơn thì dồn về CLB cuối. Từ đó bộ lọc CLB trên thanh trên và các luật
   phân quyền theo CLB diễn đúng như với backend thật.

   Không có header thì mock chạy như cũ với ba tài khoản mẫu và `tok:<email>`. */

function doiClbSeed(clbThat) {
  const ds = (Array.isArray(clbThat) ? clbThat : []).filter(
    (c) => c && (typeof c.id === 'string' || typeof c.id === 'number'),
  );
  if (ds.length === 0) return;

  /* Đích của từng CLB mẫu, theo THỨ TỰ. Thiếu đích thì GIỮ NGUYÊN id cũ, đừng
     dồn hai CLB mẫu vào một id: dồn xong là không tách lại được nữa (đường lùi
     chỉ nhặt được một id CLB từ query, mà người dùng vẫn đổi CLB trên thanh
     trên — lần sau ánh xạ sẽ sai bét).

     String(): id của backend thật có thể là số, mà id trên query luôn là chuỗi
     — để lệch kiểu là mọi phép lọc theo CLB đều trượt. */
  const dich = LOCATIONS.map((clb, i) => {
    const moi = ds[i];
    return moi
      ? {
          id: String(moi.id),
          name: moi.name ?? clb.name,
          shortName: moi.shortName ?? moi.name ?? clb.shortName,
        }
      : { id: clb.id, name: clb.name, shortName: clb.shortName };
  });

  /* Hàm này chạy ở MỌI request; đúng CLB rồi thì thôi. */
  if (LOCATIONS.every((clb, i) => clb.id === dich[i].id)) return;

  const banDo = new Map(LOCATIONS.map((clb, i) => [clb.id, dich[i]]));

  /* Đổi dữ liệu trước khi động vào LOCATIONS: phép tra dùng id cũ. */
  const thay = (o) => {
    if (Array.isArray(o)) return void o.forEach(thay);
    if (!o || typeof o !== 'object') return;
    for (const [k, v] of Object.entries(o)) {
      if (k === 'locationId' && typeof v === 'string' && banDo.has(v)) {
        const moi = banDo.get(v);
        o.locationId = moi.id;
        if (typeof o.locationName === 'string') o.locationName = moi.name;
      } else if (k === 'locationIds' && Array.isArray(v)) {
        /* Sản phẩm bán ở NHIỀU CLB nên giữ một mảng id; đổi từng phần tử và
           dựng lại luôn mảng tên để màn khỏi phải tra ngược.

           Tra tên theo id CŨ, không tra theo id vừa đổi: `LOCATIONS` lúc này
           vẫn mang id cũ (nó chỉ được ghi đè ở cuối hàm), nên tra bằng id mới
           là trượt hết và cả mảng tên biến thành mảng id. */
        const dichClb = v.map((id) => banDo.get(id) ?? LOCATIONS.find((c) => c.id === id));
        o.locationIds = dichClb.map((c, i) => c?.id ?? v[i]);
        o.locationNames = dichClb.map((c, i) => c?.name ?? v[i]);
      } else if (v && typeof v === 'object') {
        thay(v);
      }
    }
  };
  for (const goc of [HOI_VIEN, NHAN_VIEN, SAN_PHAM, HOP_DONG, BUOI, CA_QUAY, CHOT_NGAY]) thay(goc);

  /* Sửa tại chỗ, đừng thay phần tử: USERS trỏ chung vào chính các object này. */
  LOCATIONS.forEach((clb, i) => Object.assign(clb, dich[i]));

  console.log('dữ liệu mẫu đã chuyển sang CLB:', LOCATIONS.map((c) => `${c.name} (${c.id})`).join(', '));
}

/* Người dùng dự phòng cho phiên thật. Dùng khi có token nhưng không đọc được
   hồ sơ — ví dụ proxy chưa kịp lấy /auth/me, hoặc mock bị gọi thẳng.

   Cố ý để allLocations: true và id lạ: mục đích của mock giờ là cho XEM được
   màn, nên thà nới quyền còn hơn trả 401 rồi cả màn chỉ còn chữ "Chưa đăng
   nhập". Id lạ để luật "người lập không tự xác minh hợp đồng của mình" vẫn diễn
   được. */
const NGUOI_DU_PHONG = {
  id: 'u-phien-that',
  fullName: 'Người dùng phiên thật',
  email: '',
  role: 'director',
  locations: LOCATIONS,
  allLocations: true,
};

let daBaoThieuHoSo = false;

/** Đọc hồ sơ thật ở đầu mỗi request. Gắn vào req để userOf() khỏi giải mã lại.

    Không có header thì vẫn cố nhận CLB: id CLB trên query là id thật, và dữ
    liệu mẫu phải chuyển về CLB đó, nếu không mọi danh sách lọc theo CLB đều
    rỗng — vẫn là màn trắng, chỉ khác lý do. */
function nhanDien(req, url) {
  const raw = req.headers['x-mock-user'];
  if (raw) {
    try {
      const u = JSON.parse(Buffer.from(String(raw), 'base64').toString('utf8'));
      if (u && typeof u === 'object') {
        doiClbSeed(u.locations);
        /* Nhận hồ sơ ở MỌI hình dạng. Bản trước đòi u.id là chuỗi rồi im lặng
           bỏ qua nếu không phải — backend thật trả id dạng số là cả màn về lại
           401 mà không ai biết vì sao. Thiếu trường nào thì bù trường đó:
           vai trò lạ cho mức cao nhất, thiếu cờ CLB thì coi như toàn hệ thống.
           Thà nới quyền trong mock còn hơn chặn nhầm. */
        req.nguoiDung = {
          ...u,
          id: String(u.id ?? NGUOI_DU_PHONG.id),
          fullName: u.fullName ?? NGUOI_DU_PHONG.fullName,
          role: RANK[u.role] ? u.role : 'director',
          locations: Array.isArray(u.locations)
            ? u.locations.map((c) => ({ ...c, id: String(c.id) }))
            : [],
          allLocations: u.allLocations ?? true,
        };
        return;
      }
    } catch {
      /* Header hỏng → rơi xuống đường lùi bên dưới. */
    }
  }

  if (req.headers.authorization && !daBaoThieuHoSo) {
    daBaoThieuHoSo = true;
    console.warn(
      'không nhận được x-mock-user — dùng người dùng dự phòng. ' +
        'Kiểm tra src/lib/server/mockDotnet.ts và xem backend thật có trả /auth/me không.',
    );
  }

  const loc = url.searchParams.get('locationId');
  if (loc) doiClbSeed([{ id: loc }]);
}

/** Người gọi: hồ sơ thật nếu proxy gửi kèm, rồi tới token giả `tok:<email>`,
    cuối cùng là người dùng dự phòng. Chỉ request không có token mới bị 401. */
const userOf = (req) => {
  if (req.nguoiDung) return req.nguoiDung;
  const auth = req.headers.authorization ?? '';
  if (!auth) return null;
  const email = auth.replace(/^Bearer tok:/, '');
  return USERS[email] ?? NGUOI_DU_PHONG;
};

const tongHopDong = (hd) => {
  const tamTinh = hd.dong.reduce((t, d) => t + d.donGia * d.soLuong, 0);
  if (!hd.khuyenMai) return tamTinh;
  const giam =
    hd.khuyenMai.loaiGiam === 'phan-tram'
      ? Math.round((tamTinh * hd.khuyenMai.giaTri) / 100 / 1000) * 1000
      : hd.khuyenMai.giaTri;
  return tamTinh - Math.min(Math.max(0, giam), tamTinh);
};

const daThu = (hd) => hd.thanhToan.filter((t) => !t.daHuy).reduce((t, x) => t + x.soTien, 0);
const conPhaiThu = (hd) => Math.max(0, tongHopDong(hd) - daThu(hd));

/* Giờ địa phương, không dùng toISOString().

   Bản đầu dùng new Date().toISOString().slice(0, 16), tức giờ UTC. Ở múi +7,
   một giao dịch lúc 9h sáng được ghi là 02:00 — lệch đúng 7 tiếng so với mọi
   thứ frontend hiển thị (`fmtDateTime` đọc chuỗi không có múi giờ là giờ ĐỊA
   PHƯƠNG). Với màn Giám sát ca thì sai này không còn vô hại: "ca mở quá 12
   tiếng" đo bằng hiệu hai mốc, nên ca vừa mở đã bị báo bỏ quên. Cùng bài học đã
   ghi ở phần Đặt lịch ngay trên. */
const nowIso = () => thoiDiemNay();
const todayIso = () => thoiDiemNay().slice(0, 10);

/* NGÀY CỦA DỮ LIỆU MẪU CHẠY THEO HÔM NAY.

   Hợp đồng và hội viên mẫu được viết với mốc "tuần này là 21–26/8/2026". Ca
   quầy và buổi tập thì tính theo hôm nay ngay từ đầu. Để lệch như vậy thì vài
   tuần sau màn Tổng quan mở ra toàn số 0 — không phải vì hỏng, mà vì kỳ đang
   xem không có phiếu thu nào — và người xem lại tưởng giao diện lỗi.

   Nên dịch cả chùm ngày của hai nhóm đó theo đúng một khoảng lệch: giữ nguyên
   khoảng cách giữa các mốc (21/8 có thu, 22–23 trống) để phần điền 0 của biểu
   đồ vẫn có cái mà kiểm. */
const NGAY_MOC = '2026-08-24';

(function doiNgayTheoHomNay() {
  const moc = new Date(...NGAY_MOC.split('-').map((x, i) => (i === 1 ? Number(x) - 1 : Number(x))));
  const homNay = new Date(...todayIso().split('-').map((x, i) => (i === 1 ? Number(x) - 1 : Number(x))));
  const lech = Math.round((homNay - moc) / 86_400_000);
  if (!lech) return;

  const laNgay = /^\d{4}-\d{2}-\d{2}(T\d{2}:\d{2})?$/;
  const doi = (o) => {
    if (Array.isArray(o)) return void o.forEach(doi);
    if (!o || typeof o !== 'object') return;
    for (const [k, v] of Object.entries(o)) {
      if (typeof v === 'string' && laNgay.test(v)) o[k] = congNgay(v.slice(0, 10), lech) + v.slice(10);
      else if (v && typeof v === 'object') doi(v);
    }
  };
  doi(HOP_DONG);
  doi(HOI_VIEN);
  /* Danh mục và khuyến mãi cũng dịch theo: nếu không, vài tuần sau mọi chương
     trình khuyến mãi mẫu đều "Hết hạn" và màn Sản phẩm không còn gì để xem. */
  doi(SAN_PHAM);
  doi(KHUYEN_MAI);
})();

/* CẢNH BÁO CỦA MỘT SẢN PHẨM — cùng bộ luật với src/features/san-pham/gia.ts.

   Trùng luật ở hai nơi là cố ý: màn phải tô được cảnh báo trên đúng dòng đang
   hiện, còn máy chủ phải LỌC và ĐẾM được trên toàn danh mục chứ không chỉ trang
   hiện tại. Sửa một bên thì sửa nốt bên kia — backend .NET/Spring khi làm thật
   cũng phải trả đúng năm cảnh báo này. */
const BIEN_MONG = 0.15;

/** Sản phẩm có bán ở CLB này không. KHÔNG gắn CLB nào = bán ở mọi CLB, nên lọc
    thẳng `sp.locationIds.includes(loc)` là danh mục trống trơn ngay khi chọn
    một CLB — cùng bẫy với bản một-CLB trước đây. */
const banTaiClb = (sp, loc) =>
  !loc || !Array.isArray(sp.locationIds) || sp.locationIds.length === 0 || sp.locationIds.includes(loc);

const giaSauGiamMock = (giaGoc, km) =>
  Math.max(0, giaGoc - (km.loaiGiam === 'phan-tram' ? Math.round((giaGoc * km.giaTri) / 100) : km.giaTri));

const kmDangChayCua = () => {
  const ngay = todayIso();
  return KHUYEN_MAI.filter((k) => k.kichHoat && k.tuNgay <= ngay && k.denNgay >= ngay);
};

/** Danh sách mã cảnh báo của một sản phẩm. Chỉ xét GIÁ và TRẠNG THÁI: doanh số
    thuộc màn Báo cáo & thống kê, không phải màn Sản phẩm. */
function canhBaoCua(sp, kmDangChay) {
  const ra = [];
  if (sp.trangThai === 'ngung-ban') {
    ra.push('ngung-ban');
    return ra; /* Hàng ngừng bán không xét giá nữa — nhắc cũng không sửa gì. */
  }
  if (!(sp.giaSan > 0)) ra.push('chua-gia-san');
  else if ((sp.giaNiemYet - sp.giaSan) / sp.giaNiemYet < BIEN_MONG) ra.push('bien-mong');
  if (
    sp.giaSan > 0 &&
    kmDangChay.some(
      (k) =>
        (!k.sanPhamIds || k.sanPhamIds.length === 0 || k.sanPhamIds.includes(sp.id)) &&
        giaSauGiamMock(sp.giaNiemYet, k) < sp.giaSan,
    )
  ) {
    ra.push('km-pha-san');
  }
  return ra;
}

/** Doanh số theo sản phẩm trong `soNgay` ngày gần nhất, gộp hợp đồng và quầy.
    Trả Map<sanPhamId, { soLuong, doanhThu, lanBanCuoi }>. */
function doanhSoTheoSanPham(soNgay, loc) {
  const denNgay = todayIso();
  const tuNgay = congNgay(denNgay, -(soNgay - 1));
  const trongKy = (ngay) => ngay >= tuNgay && ngay <= denNgay;
  const theoSp = new Map();
  const cong = (sanPhamId, soLuong, tien, luc) => {
    if (!sanPhamId) return;
    const cu = theoSp.get(sanPhamId) ?? { sanPhamId, soLuong: 0, doanhThu: 0, lanBanCuoi: undefined };
    cu.soLuong += soLuong;
    cu.doanhThu += tien;
    if (!cu.lanBanCuoi || luc > cu.lanBanCuoi) cu.lanBanCuoi = luc;
    theoSp.set(sanPhamId, cu);
  };

  /* Hợp đồng tính theo NGÀY THU TIỀN, không theo ngày lập: báo giá chưa thu
     đồng nào mà đã tính là bán được thì con số này vô nghĩa. */
  for (const hd of HOP_DONG) {
    if (loc && hd.locationId !== loc) continue;
    const thu = hd.thanhToan.filter((t) => !t.daHuy && trongKy(t.luc.slice(0, 10)));
    if (thu.length === 0) continue;
    const lucCuoi = thu.reduce((a, t) => (t.luc > a ? t.luc : a), thu[0].luc);
    for (const d of hd.dong) cong(d.sanPhamId, d.soLuong, d.donGia * d.soLuong, lucCuoi);
  }

  /* Quầy: giao dịch chưa huỷ. Dòng của nó nay trỏ đúng id sản phẩm trong danh
     mục (xem `dongQuay`), nên hai nguồn cộng chung được. */
  for (const ca of CA_QUAY) {
    if (loc && ca.locationId !== loc) continue;
    for (const g of ca.giaoDich) {
      if (g.daHuy || !trongKy(g.luc.slice(0, 10))) continue;
      for (const d of g.dong) cong(d.sanPhamId, d.soLuong, d.donGia * d.soLuong, g.luc);
    }
  }

  return { tuNgay, denNgay, theoSp };
}

/* HỢP ĐỒNG RẢI KHẮP DANH MỤC.

   Danh mục thật có hơn sáu chục mã; nếu chỉ tám hợp đồng viết tay ở trên thì
   gần như mọi dòng đều mang cảnh báo "chưa bán được cái nào" và cái thẻ đó mất
   nghĩa. Seed dưới đây dựng doanh số cho một tháng vận hành bình thường: mỗi
   dòng là (mã sản phẩm, hội viên, CLB, số ngày trước hôm nay, hình thức trả).

   Tiền ghi theo GIÁ ĐÃ GỒM VAT, đúng như cột "GIÁ NIÊM YẾT" của sổ doanh số —
   bảng giá chuẩn để giá chưa thuế, sổ bán hàng thì không. */
(function seedHopDongThem() {
  const DON = [
    ['sp1', 'hv1', 'wb', 1, 'chuyen-khoan'],
    ['sp2', 'hv4', 'wb', 2, 'the'],
    ['sp3', 'hv5', 'lake', 3, 'chuyen-khoan'],
    ['sp4', 'hv6', 'rc', 4, 'chuyen-khoan'],
    ['sp5', 'hv7', 'rc', 5, 'chuyen-khoan'],
    ['sp10', 'hv2', 'wb', 6, 'the'],
    ['sp14', 'hv8', 'lake', 7, 'tien-mat'],
    ['sp15', 'hv3', 'lake', 8, 'chuyen-khoan'],
    ['sp16', 'hv4', 'wb', 9, 'chuyen-khoan'],
    ['sp26', 'hv5', 'lake', 10, 'tien-mat'],
    ['sp27', 'hv6', 'rc', 11, 'chuyen-khoan'],
    ['sp28', 'hv7', 'rc', 12, 'the'],
    ['sp38', 'hv1', 'wb', 13, 'chuyen-khoan'],
    ['sp39', 'hv2', 'wb', 14, 'chuyen-khoan'],
    ['sp44', 'hv5', 'lake', 15, 'the'],
    ['sp45', 'hv8', 'lake', 16, 'chuyen-khoan'],
    ['sp51', 'hv6', 'rc', 17, 'tien-mat'],
    ['sp52', 'hv7', 'rc', 18, 'chuyen-khoan'],
    ['sp58', 'hv4', 'wb', 19, 'tien-mat'],
    ['sp61', 'hv1', 'wb', 20, 'chuyen-khoan'],
  ];

  let n = 100;
  for (const [spId, hvId, loc, lech, phuongThuc] of DON) {
    const sp = SAN_PHAM.find((x) => x.id === spId);
    const hv = HOI_VIEN.find((h) => h.id === hvId);
    if (!sp || !hv) continue;
    n += 1;
    const gia = Math.round(sp.giaNiemYet * (1 + (sp.thueSuat ?? 0)));
    const ngay = congNgay(todayIso(), -lech);
    const clb = LOCATIONS.find((l) => l.id === loc) ?? LOCATIONS[0];
    const ketThuc = sp.soThang
      ? congNgay(ngay, sp.soThang * 30)
      : sp.thoiHanNgay
        ? congNgay(ngay, sp.thoiHanNgay)
        : undefined;

    HOP_DONG.push({
      id: `hd-seed-${n}`,
      maHopDong: `HD${String(1000 + n)}`,
      hoiVienId: hv.id,
      hoiVienTen: hv.hoTen,
      hoiVienSdt: hv.soDienThoai,
      locationId: clb.id,
      locationName: clb.name,
      nguoiLapId: 'u-sale',
      nguoiLapTen: 'Trần Sales',
      dong: [
        {
          sanPhamId: sp.id,
          ten: sp.ten,
          giaNiemYet: gia,
          giaSan: Math.round(sp.giaSan * (1 + (sp.thueSuat ?? 0))),
          donGia: gia,
          soLuong: 1,
        },
      ],
      thanhToan: [
        {
          id: `tt-seed-${n}`,
          soTien: gia,
          phuongThuc,
          luc: `${ngay}T10:30`,
          nguoiThuId: 'u-sale',
          nguoiThuTen: 'Trần Sales',
          daHuy: false,
        },
      ],
      trangThai: 'dang-hieu-luc',
      ngayLap: ngay,
      ngayBatDau: ngay,
      ...(ketThuc ? { ngayKetThuc: ketThuc } : {}),
      ngayPhatHanh: ngay,
      ngayKy: ngay,
      nguoiXacMinhId: 'u-ketoan',
      nguoiXacMinhTen: 'Lê Kế Toán',
      lichSu: [
        { trangThai: 'dang-hieu-luc', luc: `${ngay}T11:00`, nguoiId: 'u-ketoan', nguoiTen: 'Lê Kế Toán' },
      ],
    });
  }
})();

// Định tuyến

const server = createServer(async (req, res) => {
  const url = new URL(req.url, `http://localhost:${PORT}`);
  const p = url.pathname;
  const m = req.method;
  const seg = p.split('/').filter(Boolean);

  nhanDien(req, url);

  console.log(m, p);

  if (p === '/auth/login' && m === 'POST') {
    /* Frontend và Spring API gửi `login` (tên đăng nhập hoặc email); bản mock cũ đọc `email`.
       Nhận cả hai để màn đăng nhập chạy được với mock (TC-02-01). */
    const { login, email } = await body(req);
    const user = USERS[String(login ?? email ?? '').trim().toLowerCase()];
    if (!user) return problem(res, 401, 'Email không tồn tại trong bản mock.');
    return json(res, 200, {
      accessToken: `tok:${user.email}`,
      refreshToken: `ref:${user.email}`,
      expiresIn: 900,
      refreshExpiresIn: 2_592_000,
      user,
    });
  }

  if (p === '/auth/refresh' && m === 'POST') {
    const { refreshToken } = await body(req);
    const email = String(refreshToken ?? '').replace(/^ref:/, '');
    const user = USERS[email];
    if (!user) return problem(res, 401, 'Refresh token không hợp lệ.');
    return json(res, 200, {
      accessToken: `tok:${user.email}`,
      refreshToken: `ref:${user.email}`,
      expiresIn: 900,
      refreshExpiresIn: 2_592_000,
      user,
    });
  }

  if (p === '/auth/logout') return json(res, 200, {});

  const me = userOf(req);
  if (p === '/auth/me') {
    if (!me) return problem(res, 401, 'Chưa đăng nhập.');
    return json(res, 200, me);
  }
  if (!me) return problem(res, 401, 'Chưa đăng nhập.');

  /* Hội viên / sản phẩm / khuyến mãi — chỉ đủ để màn hợp đồng chọn được. */
  if (p === '/hoi-vien' && m === 'GET') {
    const q = (url.searchParams.get('search') ?? '').toLowerCase();
    const loc = url.searchParams.get('locationId');
    const ds = HOI_VIEN.filter(
      (h) =>
        (!loc || h.locationId === loc) &&
        (!q || h.hoTen.toLowerCase().includes(q) || h.soDienThoai.includes(q)),
    );
    return json(res, 200, paged(ds, url));
  }

  /* Chi tiết / thêm / sửa / đổi trạng thái hội viên — thêm khi cần diễn tập màn
     Hội viên (trước đó mock chỉ có danh sách, nên ngăn chi tiết luôn trả 404). */
  if (seg[0] === 'hoi-vien' && seg[1] && !seg[2] && m === 'GET') {
    const hv = HOI_VIEN.find((h) => h.id === seg[1]);
    return hv ? json(res, 200, hv) : problem(res, 404, 'Không tìm thấy hội viên.');
  }

  if (p === '/hoi-vien' && m === 'POST') {
    const input = await body(req);
    if (!String(input.hoTen ?? '').trim()) {
      return problem(res, 400, 'Thiếu họ tên.', { hoTen: ['Bắt buộc.'] });
    }
    if (!String(input.soDienThoai ?? '').trim()) {
      return problem(res, 400, 'Thiếu số điện thoại.', { soDienThoai: ['Bắt buộc.'] });
    }
    const n = HOI_VIEN.length + 1;
    const hv = {
      id: `hv${n}`,
      maHoiVien: `HV${String(n).padStart(4, '0')}`,
      ...input,
      locationName: LOCATIONS.find((l) => l.id === input.locationId)?.name,
      trangThai: 'dang-hoat-dong',
      ngayThamGia: todayIso(),
    };
    HOI_VIEN.push(hv);
    return json(res, 201, hv);
  }

  if (seg[0] === 'hoi-vien' && seg[1] && m === 'PUT' && !seg[2]) {
    const hv = HOI_VIEN.find((h) => h.id === seg[1]);
    if (!hv) return problem(res, 404, 'Không tìm thấy hội viên.');
    Object.assign(hv, await body(req));
    hv.locationName = LOCATIONS.find((l) => l.id === hv.locationId)?.name;
    return json(res, 200, hv);
  }

  if (seg[0] === 'hoi-vien' && seg[1] && seg[2] === 'trang-thai' && m === 'PATCH') {
    const hv = HOI_VIEN.find((h) => h.id === seg[1]);
    if (!hv) return problem(res, 404, 'Không tìm thấy hội viên.');
    const { trangThai } = await body(req);
    if (!['dang-hoat-dong', 'tam-dung', 'het-han', 'huy'].includes(trangThai)) {
      return problem(res, 400, 'Trạng thái không hợp lệ.', { trangThai: ['Giá trị lạ.'] });
    }
    hv.trangThai = trangThai;
    return json(res, 200, hv);
  }

  /* Nhân viên. Mock tự kiểm đủ ba chiều phân quyền: frontend ẩn nút, còn đây
     mới là chỗ trả 403. Bỏ ẩn nút bằng devtools rồi bấm vẫn không qua được. */
  if (p === '/nhan-vien' && m === 'GET') {
    const q = (url.searchParams.get('search') ?? '').toLowerCase();
    const loc = url.searchParams.get('locationId');
    const vaiTro = url.searchParams.get('vaiTro');
    const trangThai = url.searchParams.get('trangThai');
    const ds = NHAN_VIEN.filter(
      (n) =>
        /* Người mang cờ toàn hệ thống hiện ở MỌI phạm vi CLB — nếu lọc mất thì
           Giám đốc biến khỏi danh sách ngay khi chọn một CLB cụ thể. */
        (!loc || n.locationId === loc || n.allLocations) &&
        (!vaiTro || n.vaiTro === vaiTro) &&
        (!trangThai || n.trangThai === trangThai) &&
        (!q ||
          n.hoTen.toLowerCase().includes(q) ||
          n.soDienThoai.includes(q) ||
          n.email.toLowerCase().includes(q) ||
          n.maNhanVien.toLowerCase().includes(q)),
    );
    return json(res, 200, paged(ds, url));
  }

  if (seg[0] === 'nhan-vien' && seg[1] && !seg[2] && m === 'GET') {
    const nv = NHAN_VIEN.find((n) => n.id === seg[1]);
    return nv ? json(res, 200, nv) : problem(res, 404, 'Không tìm thấy nhân viên.');
  }

  if (p === '/nhan-vien' && m === 'POST') {
    if (RANK[me.role] < RANK.manager) {
      return problem(res, 403, 'Chỉ Quản lý CLB trở lên mới thêm được nhân viên.');
    }
    const input = await body(req);
    const loi = {};
    if (!String(input.hoTen ?? '').trim()) loi.hoTen = ['Bắt buộc.'];
    if (!String(input.soDienThoai ?? '').trim()) loi.soDienThoai = ['Bắt buộc.'];
    if (!String(input.email ?? '').trim()) loi.email = ['Bắt buộc.'];
    else if (NHAN_VIEN.some((n) => n.email === input.email)) {
      /* Email là tài khoản đăng nhập nên phải duy nhất — kiểm ở đây để màn có
         chỗ thử hiện lỗi theo ô nhập. */
      loi.email = ['Email này đã có người dùng.'];
    }
    if (Object.keys(loi).length) return problem(res, 400, 'Dữ liệu chưa hợp lệ.', loi);

    const n = NHAN_VIEN.length + 1;
    const nv = {
      id: `nv${n}`,
      maNhanVien: `NV${String(n).padStart(4, '0')}`,
      ...input,
      locationName: LOCATIONS.find((l) => l.id === input.locationId)?.name,
      /* Vai trò KHÔNG nhận từ form thêm — gán sau qua endpoint riêng, đúng như
         dòng mô tả trên ngăn thêm. */
      vaiTro: 'ctv',
      allLocations: false,
      trangThai: 'dang-lam',
      ngayVaoLam: input.ngayVaoLam || todayIso(),
    };
    NHAN_VIEN.push(nv);
    return json(res, 201, nv);
  }

  if (seg[0] === 'nhan-vien' && seg[1] && !seg[2] && m === 'PUT') {
    const nv = NHAN_VIEN.find((n) => n.id === seg[1]);
    if (!nv) return problem(res, 404, 'Không tìm thấy nhân viên.');
    if (RANK[me.role] <= RANK[nv.vaiTro]) {
      return problem(res, 403, 'Không sửa được hồ sơ người ngang hoặc cao cấp hơn mình.');
    }
    const input = await body(req);
    Object.assign(nv, input);
    nv.locationName = LOCATIONS.find((l) => l.id === nv.locationId)?.name;
    return json(res, 200, nv);
  }

  if (seg[0] === 'nhan-vien' && seg[1] && seg[2] === 'vai-tro' && m === 'PATCH') {
    const nv = NHAN_VIEN.find((n) => n.id === seg[1]);
    if (!nv) return problem(res, 404, 'Không tìm thấy nhân viên.');
    const { vaiTro, allLocations } = await body(req);

    /* Chiều 1 — phải cao hơn HẲN, cả người bị đổi lẫn vai trò định gán. */
    if (me.id === nv.id) return problem(res, 403, 'Không tự đổi vai trò của chính mình.');
    if (RANK[me.role] <= RANK[nv.vaiTro]) {
      return problem(res, 403, 'Không đổi được vai trò người ngang hoặc cao cấp hơn mình.');
    }
    if (!RANK[vaiTro]) return problem(res, 400, 'Vai trò lạ.', { vaiTro: ['Giá trị lạ.'] });
    if (RANK[me.role] <= RANK[vaiTro]) {
      return problem(res, 403, 'Không gán được vai trò ngang hoặc cao hơn mình.', {
        vaiTro: ['Vượt quá cấp bậc của bạn.'],
      });
    }
    /* Chiều 3 — cờ toàn hệ thống chỉ Giám đốc trở lên gán được. */
    if (allLocations !== nv.allLocations && RANK[me.role] < RANK.director) {
      return problem(res, 403, 'Chỉ Giám đốc / Tổng giám đốc gán được cờ toàn hệ thống.', {
        allLocations: ['Vượt quá cấp bậc của bạn.'],
      });
    }
    nv.vaiTro = vaiTro;
    nv.allLocations = Boolean(allLocations);
    return json(res, 200, nv);
  }

  if (seg[0] === 'nhan-vien' && seg[1] && seg[2] === 'trang-thai' && m === 'PATCH') {
    const nv = NHAN_VIEN.find((n) => n.id === seg[1]);
    if (!nv) return problem(res, 404, 'Không tìm thấy nhân viên.');
    if (RANK[me.role] <= RANK[nv.vaiTro]) {
      return problem(res, 403, 'Không đổi được trạng thái người ngang hoặc cao cấp hơn mình.');
    }
    const { trangThai } = await body(req);
    if (!['dang-lam', 'nghi-phep', 'da-nghi'].includes(trangThai)) {
      return problem(res, 400, 'Trạng thái không hợp lệ.', { trangThai: ['Giá trị lạ.'] });
    }
    nv.trangThai = trangThai;
    return json(res, 200, nv);
  }

  /* Đặt lịch. Tự kiểm đúng những luật mà lich.ts chỉ cảnh báo sớm ở frontend:
       · HLV trùng lịch                      → 409
       · giờ kết thúc không sau giờ bắt đầu  → 400
       · PT mà sức chứa khác 1               → 400
       · đặt chỗ khi buổi huỷ / đã đầy       → 409 */
  const buoiCuaId = (id) => BUOI.find((b) => b.id === id);
  const choConHieuLuc = (b) =>
    b.daDat.filter((c) => !c.giuCho || (c.giuChoDenLuc ?? '') > thoiDiemNay());

  if (p === '/dat-lich/tuan' && m === 'GET') {
    const tuNgay = url.searchParams.get('tuNgay') ?? '';
    const loc = url.searchParams.get('locationId');
    const loai = url.searchParams.get('loai');
    const hlvId = url.searchParams.get('hlvId');
    const denNgay = congNgay(tuNgay, 7);
    const ds = BUOI.filter(
      (b) =>
        b.batDau.slice(0, 10) >= tuNgay &&
        b.batDau.slice(0, 10) < denNgay &&
        (!loc || b.locationId === loc) &&
        (!loai || b.loai === loai) &&
        (!hlvId || b.hlvId === hlvId),
    );
    return json(res, 200, ds);
  }

  if (seg[0] === 'dat-lich' && seg[1] === 'hlv' && seg[2] && m === 'GET') {
    /* Lịch của MỘT hlv, MỌI CLB — cố ý không lọc theo CLB, xem ghi chú ở
       `datLichApi.lichHlv`. Buổi huỷ vẫn trả về, phía frontend tự bỏ. */
    const tuNgay = url.searchParams.get('tuNgay') ?? '';
    const thuHai = thuHaiCua(tuNgay);
    const denNgay = congNgay(thuHai, 7);
    const ds = BUOI.filter(
      (b) =>
        b.hlvId === seg[2] && b.batDau.slice(0, 10) >= thuHai && b.batDau.slice(0, 10) < denNgay,
    ).map((b) => ({ id: b.id, hlvId: b.hlvId, batDau: b.batDau, ketThuc: b.ketThuc, daHuy: b.daHuy }));
    return json(res, 200, ds);
  }

  if (p === '/dat-lich/huan-luyen-vien' && m === 'GET') {
    const loc = url.searchParams.get('locationId');
    /* HLV lấy từ danh bạ nhân viên để hai màn khớp nhau: vai trò `coach` hoặc
       `leader`, chưa nghỉ việc. Không dựng một danh sách bịa riêng. */
    const ds = NHAN_VIEN.filter(
      (n) =>
        (n.vaiTro === 'coach' || n.vaiTro === 'leader') &&
        n.trangThai !== 'da-nghi' &&
        (!loc || n.locationId === loc || n.allLocations),
    ).map((n) => ({ id: n.id, hoTen: n.hoTen }));
    return json(res, 200, ds);
  }

  if (seg[0] === 'dat-lich' && seg[1] === 'buoi' && seg[2] && !seg[3] && m === 'GET') {
    const b = buoiCuaId(seg[2]);
    return b ? json(res, 200, b) : problem(res, 404, 'Không tìm thấy buổi.');
  }

  if (p === '/dat-lich/buoi' && m === 'POST') {
    if (RANK[me.role] < RANK.leader) return problem(res, 403, 'Không đủ quyền xếp lịch.');
    const input = await body(req);
    const loi = kiemBuoi(input, null);
    if (loi) return problem(res, loi.status, loi.detail, loi.errors);
    const b = {
      id: buoiId(),
      ...input,
      hlvTen: NHAN_VIEN.find((n) => n.id === input.hlvId)?.hoTen,
      locationName: LOCATIONS.find((l) => l.id === input.locationId)?.name,
      daDat: [],
      hangCho: [],
      daHuy: false,
    };
    BUOI.push(b);
    return json(res, 201, b);
  }

  if (seg[0] === 'dat-lich' && seg[1] === 'buoi' && seg[2] && !seg[3] && m === 'PUT') {
    if (RANK[me.role] < RANK.leader) return problem(res, 403, 'Không đủ quyền xếp lịch.');
    const b = buoiCuaId(seg[2]);
    if (!b) return problem(res, 404, 'Không tìm thấy buổi.');
    const input = await body(req);
    const loi = kiemBuoi(input, b.id);
    if (loi) return problem(res, loi.status, loi.detail, loi.errors);
    Object.assign(b, input);
    b.hlvTen = NHAN_VIEN.find((n) => n.id === b.hlvId)?.hoTen;
    b.locationName = LOCATIONS.find((l) => l.id === b.locationId)?.name;
    return json(res, 200, b);
  }

  if (seg[0] === 'dat-lich' && seg[1] === 'buoi' && seg[2] && seg[3] === 'huy' && m === 'PATCH') {
    if (RANK[me.role] < RANK.leader) return problem(res, 403, 'Không đủ quyền huỷ buổi.');
    const b = buoiCuaId(seg[2]);
    if (!b) return problem(res, 404, 'Không tìm thấy buổi.');
    b.daHuy = true;
    return json(res, 200, b);
  }

  if (seg[0] === 'dat-lich' && seg[1] === 'buoi' && seg[2] && seg[3] === 'giu-cho' && m === 'POST') {
    const b = buoiCuaId(seg[2]);
    if (!b) return problem(res, 404, 'Không tìm thấy buổi.');
    const { hoiVienId } = await body(req);
    if (b.daHuy) return problem(res, 409, 'Buổi đã huỷ.');
    if (b.ketThuc <= thoiDiemNay()) return problem(res, 409, 'Buổi đã kết thúc.');
    if (choConHieuLuc(b).some((c) => c.hoiVienId === hoiVienId)) {
      return problem(res, 409, 'Hội viên đã có chỗ trong buổi này.');
    }
    if (choConHieuLuc(b).length >= b.sucChua) return problem(res, 409, 'Buổi đã đầy.');
    const hv = HOI_VIEN.find((h) => h.id === hoiVienId);
    b.daDat.push({
      id: `c${seqBuoi++}`,
      hoiVienId,
      hoiVienTen: hv?.hoTen ?? hoiVienId,
      giuCho: true,
      /* Hạn giữ chỗ do BACKEND đặt, không do frontend — 15 phút. */
      giuChoDenLuc: congPhut(thoiDiemNay(), 15),
    });
    return json(res, 200, b);
  }

  if (seg[0] === 'dat-lich' && seg[1] === 'buoi' && seg[3] === 'cho' && seg[4] && seg[5] === 'chot' && m === 'POST') {
    const b = buoiCuaId(seg[2]);
    if (!b) return problem(res, 404, 'Không tìm thấy buổi.');
    const c = b.daDat.find((x) => x.id === seg[4]);
    if (!c) return problem(res, 404, 'Không tìm thấy chỗ.');
    c.giuCho = false;
    delete c.giuChoDenLuc;
    return json(res, 200, b);
  }

  if (seg[0] === 'dat-lich' && seg[1] === 'buoi' && seg[3] === 'cho' && seg[4] && !seg[5] && m === 'DELETE') {
    const b = buoiCuaId(seg[2]);
    if (!b) return problem(res, 404, 'Không tìm thấy buổi.');
    b.daDat = b.daDat.filter((x) => x.id !== seg[4]);
    return json(res, 200, b);
  }

  if (seg[0] === 'dat-lich' && seg[1] === 'buoi' && seg[2] && seg[3] === 'hang-cho' && !seg[4] && m === 'POST') {
    const b = buoiCuaId(seg[2]);
    if (!b) return problem(res, 404, 'Không tìm thấy buổi.');
    const { hoiVienId } = await body(req);
    if (b.hangCho.some((c) => c.hoiVienId === hoiVienId)) {
      return problem(res, 409, 'Hội viên đã ở trong hàng chờ.');
    }
    const hv = HOI_VIEN.find((h) => h.id === hoiVienId);
    b.hangCho.push({
      id: `w${seqBuoi++}`,
      hoiVienId,
      hoiVienTen: hv?.hoTen ?? hoiVienId,
      thuTu: b.hangCho.length + 1,
    });
    return json(res, 200, b);
  }

  if (seg[0] === 'dat-lich' && seg[1] === 'buoi' && seg[3] === 'hang-cho' && seg[4] && m === 'DELETE') {
    const b = buoiCuaId(seg[2]);
    if (!b) return problem(res, 404, 'Không tìm thấy buổi.');
    b.hangCho = b.hangCho.filter((x) => x.id !== seg[4]);
    /* Đánh lại số thứ tự — bỏ người thứ 1 mà giữ nguyên số thì hàng chờ bắt đầu
       từ 2, không ai hiểu. */
    b.hangCho.forEach((c, i) => {
      c.thuTu = i + 1;
    });
    return json(res, 200, b);
  }


  /* Danh mục: LỌC RỒI MỚI PHÂN TRANG. Bản trước trả thẳng paged(SAN_PHAM) nên
     mọi bộ lọc trên màn bấm vào đều không đổi gì — với ba dòng dữ liệu thì
     không ai nhận ra, với hai chục dòng thì thấy ngay.

     Sản phẩm KHÔNG có locationId là hàng bán ở mọi CLB, nên lọc theo CLB vẫn
     phải giữ nó lại; lọc thẳng `sp.locationId === loc` là danh mục trống trơn
     khi chọn một CLB. */
  if (p === '/san-pham' && m === 'GET') {
    const q = khongDau(url.searchParams.get('search') ?? '');
    /* Bộ lọc nhiều giá trị đi lên dạng 'a,b,c'. Danh sách rỗng = không lọc. */
    const nhieu = (ten) => (url.searchParams.get(ten) ?? '').split(',').filter(Boolean);
    const loai = nhieu('loai');
    const tt = nhieu('trangThai');
    const loaiHinh = nhieu('loaiHinh');
    const nhomPt = nhieu('nhomPt');
    const clbChon = nhieu('locationIds');
    const loc = url.searchParams.get('locationId');
    const sort = url.searchParams.get('sort') ?? '';
    const canhBao = url.searchParams.get('canhBao');
    const kmDangChay = kmDangChayCua();

    const ds = SAN_PHAM.filter(
      (sp) =>
        (loai.length === 0 || loai.includes(sp.loai)) &&
        (tt.length === 0 || tt.includes(sp.trangThai)) &&
        (loaiHinh.length === 0 || (sp.loaiHinh && loaiHinh.includes(sp.loaiHinh))) &&
        (nhomPt.length === 0 || (sp.nhomPt && nhomPt.includes(sp.nhomPt))) &&
        banTaiClb(sp, loc) &&
        (clbChon.length === 0 || clbChon.some((id) => banTaiClb(sp, id))) &&
        (!canhBao || canhBaoCua(sp, kmDangChay).includes(canhBao)) &&
        (!q ||
          khongDau(sp.ten).includes(q) ||
          khongDau(sp.maSanPham).includes(q) ||
          khongDau(sp.moTa ?? '').includes(q)),
    );

    const theo = {
      ten: (a, b) => a.ten.localeCompare(b.ten, 'vi'),
      '-ten': (a, b) => b.ten.localeCompare(a.ten, 'vi'),
      gia: (a, b) => a.giaNiemYet - b.giaNiemYet,
      '-gia': (a, b) => b.giaNiemYet - a.giaNiemYet,
      '-moi': (a, b) => (a.ngayTao < b.ngayTao ? 1 : a.ngayTao > b.ngayTao ? -1 : 0),
      loai: (a, b) =>
        LOAI_THU_TU.indexOf(a.loai) - LOAI_THU_TU.indexOf(b.loai) || a.giaNiemYet - b.giaNiemYet,
    };
    ds.sort(theo[sort] ?? theo.loai);

    return json(res, 200, paged(ds, url));
  }

  /* Thống kê bán theo sản phẩm — DÀNH CHO MÀN BÁO CÁO & THỐNG KÊ, màn Sản phẩm
     không gọi. Vẫn để dưới tiền tố `/san-pham` vì nó nhóm theo sản phẩm.

     PHẢI ĐỨNG TRƯỚC nhánh chi tiết `/san-pham/:id`, nếu không 'thong-ke' bị đọc
     thành id và trả 404. */
  if (p === '/san-pham/thong-ke' && m === 'GET') {
    const soNgay = Math.max(1, Number(url.searchParams.get('soNgay') ?? 30));
    const { tuNgay, denNgay, theoSp } = doanhSoTheoSanPham(soNgay, url.searchParams.get('locationId'));
    return json(res, 200, {
      soNgay,
      tuNgay,
      denNgay,
      items: [...theoSp.values()].sort((a, b) => b.doanhThu - a.doanhThu),
    });
  }

  /* Tổng quan danh mục: đếm theo nhóm và theo cảnh báo, trên TOÀN danh mục chứ
     không phải trang đang xem — cùng vai trò với `/lead/pheu` ở màn Lead.

     KHÔNG trả doanh thu: màn Sản phẩm không trình bày doanh số, con số đó nằm
     ở `/san-pham/thong-ke` cho màn Báo cáo & thống kê dùng. */
  if (p === '/san-pham/tong-quan' && m === 'GET') {
    const loc = url.searchParams.get('locationId');
    const q = khongDau(url.searchParams.get('search') ?? '');
    const kmDangChay = kmDangChayCua();

    const ds = SAN_PHAM.filter(
      (sp) =>
        banTaiClb(sp, loc) &&
        (!q || khongDau(sp.ten).includes(q) || khongDau(sp.maSanPham).includes(q)),
    );

    const theoLoai = {};
    for (const l of LOAI_THU_TU) theoLoai[l] = { tong: 0, dangBan: 0 };
    const canhBao = { 'chua-gia-san': 0, 'bien-mong': 0, 'km-pha-san': 0, 'ngung-ban': 0 };

    for (const sp of ds) {
      const o = theoLoai[sp.loai] ?? (theoLoai[sp.loai] = { tong: 0, dangBan: 0 });
      o.tong += 1;
      if (sp.trangThai === 'dang-ban') o.dangBan += 1;
      for (const c of canhBaoCua(sp, kmDangChay)) canhBao[c] += 1;
    }

    return json(res, 200, {
      tong: ds.length,
      dangBan: ds.filter((sp) => sp.trangThai === 'dang-ban').length,
      theoLoai,
      canhBao,
      soKhuyenMaiDangChay: kmDangChay.length,
    });
  }

  if (p === '/khuyen-mai' && m === 'GET') return json(res, 200, KHUYEN_MAI);

  /* Sản phẩm: chi tiết, thêm, sửa, giá sàn, trạng thái. Trước đó mock chỉ có
     danh sách nên ngăn chi tiết luôn trả 404 mà không ai để ý. */
  if (seg[0] === 'san-pham' && seg[1] && !seg[2] && m === 'GET') {
    const sp = SAN_PHAM.find((x) => x.id === seg[1]);
    return sp ? json(res, 200, sp) : problem(res, 404, 'Không tìm thấy sản phẩm.');
  }

  if (p === '/san-pham' && m === 'POST') {
    if (RANK[me.role] < RANK.manager) {
      return problem(res, 403, 'Chỉ Quản lý CLB trở lên mới thêm được sản phẩm.');
    }
    const input = await body(req);
    const loi = {};
    if (!String(input.ten ?? '').trim()) loi.ten = ['Bắt buộc.'];
    if (!(Number(input.giaNiemYet) > 0)) loi.giaNiemYet = ['Phải lớn hơn 0.'];
    if (Object.keys(loi).length) return problem(res, 400, 'Dữ liệu chưa hợp lệ.', loi);

    const n = SAN_PHAM.length + 1;
    const clb = Array.isArray(input.locationIds) ? input.locationIds : [];
    const sp = {
      id: `sp${n}`,
      maSanPham: `SP${String(n).padStart(4, '0')}`,
      ...input,
      locationIds: clb,
      locationNames: clb.map((id) => LOCATIONS.find((l) => l.id === id)?.name ?? id),
      /* Giá sàn KHÔNG nhận từ form thêm — đặt sau qua endpoint riêng, đúng như
         dòng mô tả trên ngăn thêm. Mặc định 0 nghĩa là chưa đặt. */
      giaSan: 0,
      trangThai: 'dang-ban',
      ngayTao: todayIso(),
    };
    SAN_PHAM.push(sp);
    return json(res, 201, sp);
  }

  if (seg[0] === 'san-pham' && seg[1] && !seg[2] && m === 'PUT') {
    if (RANK[me.role] < RANK.manager) return problem(res, 403, 'Không đủ quyền sửa sản phẩm.');
    const sp = SAN_PHAM.find((x) => x.id === seg[1]);
    if (!sp) return problem(res, 404, 'Không tìm thấy sản phẩm.');
    Object.assign(sp, await body(req));
    sp.locationIds = Array.isArray(sp.locationIds) ? sp.locationIds : [];
    sp.locationNames = sp.locationIds.map((id) => LOCATIONS.find((l) => l.id === id)?.name ?? id);
    return json(res, 200, sp);
  }

  if (seg[0] === 'san-pham' && seg[1] && seg[2] === 'gia-san' && m === 'PATCH') {
    const sp = SAN_PHAM.find((x) => x.id === seg[1]);
    if (!sp) return problem(res, 404, 'Không tìm thấy sản phẩm.');
    /* Quyền `san-pham.gia-san` — Giám đốc trở lên. Frontend đã ẩn khối nhập,
       nhưng luật nằm ở đây. */
    if (RANK[me.role] < RANK.director) {
      return problem(res, 403, 'Chỉ Giám đốc trở lên đặt được giá sàn.');
    }
    const { giaSan } = await body(req);
    if (!(Number(giaSan) >= 0)) {
      return problem(res, 400, 'Giá sàn không hợp lệ.', { giaSan: ['Không được âm.'] });
    }
    if (Number(giaSan) > sp.giaNiemYet) {
      return problem(res, 400, 'Giá sàn cao hơn giá niêm yết.', {
        giaSan: ['Không được cao hơn giá niêm yết.'],
      });
    }
    sp.giaSan = Number(giaSan);
    return json(res, 200, sp);
  }

  if (seg[0] === 'san-pham' && seg[1] && seg[2] === 'trang-thai' && m === 'PATCH') {
    if (RANK[me.role] < RANK.manager) return problem(res, 403, 'Không đủ quyền đổi trạng thái.');
    const sp = SAN_PHAM.find((x) => x.id === seg[1]);
    if (!sp) return problem(res, 404, 'Không tìm thấy sản phẩm.');
    const { trangThai } = await body(req);
    if (!['dang-ban', 'ngung-ban'].includes(trangThai)) {
      return problem(res, 400, 'Trạng thái không hợp lệ.', { trangThai: ['Giá trị lạ.'] });
    }
    sp.trangThai = trangThai;
    return json(res, 200, sp);
  }

  // Khuyến mãi: thêm, sửa, bật tắt
  if (p === '/khuyen-mai' && m === 'POST') {
    if (RANK[me.role] < RANK.manager) return problem(res, 403, 'Không đủ quyền thêm khuyến mãi.');
    const input = await body(req);
    const loi = {};
    if (!String(input.ma ?? '').trim()) loi.ma = ['Bắt buộc.'];
    else if (KHUYEN_MAI.some((k) => k.ma === String(input.ma).toUpperCase())) {
      loi.ma = ['Mã này đã có chương trình khác dùng.'];
    }
    if (!String(input.ten ?? '').trim()) loi.ten = ['Bắt buộc.'];
    if (Object.keys(loi).length) return problem(res, 400, 'Dữ liệu chưa hợp lệ.', loi);
    const km = { id: `km${KHUYEN_MAI.length + 1}`, ...input, ma: String(input.ma).toUpperCase() };
    KHUYEN_MAI.push(km);
    return json(res, 201, km);
  }

  if (seg[0] === 'khuyen-mai' && seg[1] && !seg[2] && m === 'PUT') {
    if (RANK[me.role] < RANK.manager) return problem(res, 403, 'Không đủ quyền sửa khuyến mãi.');
    const km = KHUYEN_MAI.find((k) => k.id === seg[1]);
    if (!km) return problem(res, 404, 'Không tìm thấy khuyến mãi.');
    Object.assign(km, await body(req));
    return json(res, 200, km);
  }

  if (seg[0] === 'khuyen-mai' && seg[1] && seg[2] === 'kich-hoat' && m === 'PATCH') {
    if (RANK[me.role] < RANK.manager) return problem(res, 403, 'Không đủ quyền bật/tắt khuyến mãi.');
    const km = KHUYEN_MAI.find((k) => k.id === seg[1]);
    if (!km) return problem(res, 404, 'Không tìm thấy khuyến mãi.');
    const { kichHoat } = await body(req);
    km.kichHoat = Boolean(kichHoat);
    return json(res, 200, km);
  }


  /* Hợp đồng */
  if (p === '/hop-dong' && m === 'GET') {
    const q = (url.searchParams.get('search') ?? '').toLowerCase();
    const tt = url.searchParams.get('trangThai');
    const loc = url.searchParams.get('locationId');
    const ds = HOP_DONG.filter(
      (h) =>
        (!loc || h.locationId === loc) &&
        (!tt || h.trangThai === tt) &&
        (!q || h.maHopDong.toLowerCase().includes(q) || h.hoiVienTen.toLowerCase().includes(q)),
    );
    return json(res, 200, paged(ds, url));
  }

  if (p === '/hop-dong' && m === 'POST') {
    const input = await body(req);
    const duoiSan = input.dong.filter((d) => d.donGia < d.giaSan);
    if (duoiSan.length > 0) {
      return problem(res, 400, 'Có dòng bán dưới giá sàn.', {
        dong: [`${duoiSan.length} dòng dưới giá sàn.`],
      });
    }
    const hv = HOI_VIEN.find((h) => h.id === input.hoiVienId);
    if (!hv) return problem(res, 400, 'Hội viên không tồn tại.', { hoiVienId: ['Không tìm thấy hội viên.'] });
    seq += 1;
    const hd = {
      id: `hd${seq}`,
      maHopDong: `HD${String(seq).padStart(4, '0')}`,
      hoiVienId: hv.id,
      hoiVienTen: hv.hoTen,
      hoiVienSdt: hv.soDienThoai,
      locationId: input.locationId,
      locationName: LOCATIONS.find((l) => l.id === input.locationId)?.name,
      nguoiLapId: me.id,
      nguoiLapTen: me.fullName,
      dong: input.dong,
      khuyenMai: input.khuyenMai,
      thanhToan: [],
      trangThai: 'bao-gia',
      ngayLap: todayIso(),
      ngayBatDau: input.ngayBatDau,
      ngayKetThuc: input.ngayKetThuc,
      ghiChu: input.ghiChu,
      lichSu: [{ trangThai: 'bao-gia', luc: nowIso(), nguoiId: me.id, nguoiTen: me.fullName }],
    };
    HOP_DONG.unshift(hd);
    return json(res, 201, hd);
  }

  if (seg[0] === 'hop-dong' && seg[1]) {
    const hd = HOP_DONG.find((h) => h.id === seg[1]);
    if (!hd) return problem(res, 404, 'Không tìm thấy hợp đồng.');

    if (seg.length === 2 && m === 'GET') return json(res, 200, hd);

    if (seg.length === 2 && m === 'PUT') {
      if (hd.trangThai !== 'bao-gia') return problem(res, 409, 'Chỉ sửa được khi còn là báo giá.');
      const input = await body(req);
      Object.assign(hd, {
        dong: input.dong,
        khuyenMai: input.khuyenMai,
        ngayBatDau: input.ngayBatDau,
        ngayKetThuc: input.ngayKetThuc,
        ghiChu: input.ghiChu,
      });
      return json(res, 200, hd);
    }

    if (seg[2] === 'chuyen-trang-thai' && m === 'POST') {
      const { den, ghiChu, chuKy } = await body(req);
      if (!CHUYEN_TIEP[hd.trangThai]?.includes(den)) {
        return problem(res, 409, `Không chuyển được từ ${hd.trangThai} sang ${den}.`);
      }
      if (RANK[me.role] < QUYEN[den]) return problem(res, 403, 'Không đủ quyền cho bước này.');
      if ((den === 'cho-xac-minh' || den === 'da-phat-hanh') && conPhaiThu(hd) > 0) {
        return problem(res, 409, `Chưa thu đủ — còn ${conPhaiThu(hd)} ₫.`);
      }
      if (den === 'da-phat-hanh' && me.id === hd.nguoiLapId) {
        return problem(res, 403, 'Người lập không được tự xác minh hợp đồng của mình.');
      }
      if (den === 'dang-hieu-luc' && !hd.ngayBatDau) {
        return problem(res, 409, 'Thiếu ngày bắt đầu hiệu lực.');
      }
      /* Chữ ký tay chỉ có nghĩa ở bước ký, và phải là ảnh PNG NHÚNG — một
         đường dẫn là chữ ký có thể chết hoặc bị thay sau khi hợp đồng đã ký.
         Backend .NET thật cũng phải kiểm đúng chỗ này.

         Kiểm xong hết rồi mới động vào hd. Đặt hai cửa này sau
         hd.trangThai = den thì hợp đồng đã sang trạng thái mới trước khi trả
         400: người dùng thấy lỗi mà chứng từ đã đi tiếp. */
      if (chuKy !== undefined && den !== 'da-ky') {
        return problem(res, 400, 'Chữ ký chỉ gửi kèm ở bước ký.', {
          chuKy: ['Chỉ hợp lệ khi den = da-ky.'],
        });
      }
      if (chuKy !== undefined && !String(chuKy).startsWith('data:image/png;base64,')) {
        return problem(res, 400, 'Chữ ký phải là ảnh PNG nhúng.', {
          chuKy: ['Phải là data URL image/png.'],
        });
      }

      hd.trangThai = den;
      if (den === 'da-phat-hanh') {
        hd.ngayPhatHanh = todayIso();
        hd.nguoiXacMinhId = me.id;
        hd.nguoiXacMinhTen = me.fullName;
      }
      /* Ký giấy (không kèm ảnh) vẫn đi tiếp được — xem `KyHopDongForm`. */
      if (den === 'da-ky') {
        hd.ngayKy = todayIso();
        if (chuKy) hd.chuKy = { anh: chuKy, luc: nowIso(), nguoiKyTen: hd.hoiVienTen };
      }
      hd.lichSu.push({ trangThai: den, luc: nowIso(), nguoiId: me.id, nguoiTen: me.fullName, ghiChu });
      return json(res, 200, hd);
    }

    if (seg[2] === 'thanh-toan' && m === 'POST') {
      const { soTien, phuongThuc, ghiChu } = await body(req);
      if (hd.trangThai !== 'cho-thu-tien') return problem(res, 409, 'Hợp đồng không ở bước thu tiền.');
      if (!(soTien > 0)) return problem(res, 400, 'Số tiền không hợp lệ.', { soTien: ['Phải lớn hơn 0.'] });
      if (soTien > conPhaiThu(hd)) {
        return problem(res, 400, 'Vượt quá số còn phải thu.', { soTien: ['Vượt quá số còn phải thu.'] });
      }
      hd.thanhToan.push({
        id: `tt${hd.thanhToan.length + 1}-${hd.id}`,
        soTien,
        phuongThuc,
        luc: nowIso(),
        nguoiThuId: me.id,
        nguoiThuTen: me.fullName,
        ghiChu,
        daHuy: false,
      });
      return json(res, 200, hd);
    }
  }

  // Bán vé ngày tại quầy

  if (seg[0] === 'ban-hang-quay') {
    /* Ca đang mở CỦA CHÍNH NGƯỜI ĐĂNG NHẬP tại CLB này. Hai thu ngân cùng CLB
       mỗi người một ca riêng — đó là điều kiện để đối soát cuối ca có nghĩa. */
    if (seg[1] === 'ca-dang-mo' && m === 'GET') {
      const loc = url.searchParams.get('locationId');
      const ca = CA_QUAY.find(
        (c) => c.trangThai === 'dang-mo' && c.locationId === loc && c.thuNganId === me.id,
      );
      return json(res, 200, ca ?? null);
    }

    if (seg[1] === 'hang' && m === 'GET') {
      return json(res, 200, hangQuay());
    }

    /* Chốt ngày: khoá một ngày làm việc của một CLB sau khi nhân viên xác
       nhận bản tổng kết. Thu ngân làm được, đây là ngày của chính họ. */
    if (seg[1] === 'chot-ngay' && m === 'POST') {
      const { ngay, locationId, ghiChu } = await body(req);
      if (!me.allLocations && !me.locations.some((l) => l.id === locationId)) {
        return problem(res, 403, 'Bạn không phụ trách CLB này.');
      }
      if (CHOT_NGAY.some((c) => c.ngay === ngay && c.locationId === locationId)) {
        return problem(res, 409, 'Ngày này đã chốt rồi.');
      }
      const caTrongNgay = CA_QUAY.filter(
        (c) => c.locationId === locationId && ngayLamViecCua(c.moLuc) === ngay,
      );
      if (caTrongNgay.length === 0) {
        return problem(res, 409, 'Ngày này không có ca nào để chốt.');
      }
      /* CÒN CA ĐANG MỞ THÌ KHÔNG CHỐT. Chốt một con số sẽ đổi ngay sau đó còn
         tệ hơn không chốt — nó tạo cảm giác đã xong. */
      if (caTrongNgay.some((c) => c.trangThai === 'dang-mo')) {
        return problem(res, 409, 'Còn ca chưa đóng — đóng hết ca rồi mới chốt ngày được.');
      }
      const ban = {
        id: `cn${CHOT_NGAY.length + 1}`,
        ngay,
        locationId,
        locationName: LOCATIONS.find((l) => l.id === locationId)?.name,
        chotLuc: nowIso(),
        nguoiChotId: me.id,
        nguoiChotTen: me.fullName,
        ghiChu: ghiChu || undefined,
      };
      CHOT_NGAY.push(ban);
      return json(res, 201, ban);
    }

    /* Một ngày làm việc: mọi ca trong ngày tại một CLB kèm trạng thái chốt.
       Thu ngân xem được ngày của CLB mình, vì họ phải nhìn cả chuỗi bàn giao
       mới xác nhận được, kể cả ca của người trực ca kia. */
    if (seg[1] === 'ngay' && m === 'GET') {
      const ngay = url.searchParams.get('ngay');
      const locationId = url.searchParams.get('locationId');
      if (!me.allLocations && !me.locations.some((l) => l.id === locationId)) {
        return problem(res, 403, 'Bạn không phụ trách CLB này.');
      }
      return json(res, 200, {
        ngay,
        locationId,
        ca: CA_QUAY.filter(
          (c) => c.locationId === locationId && ngayLamViecCua(c.moLuc) === ngay,
        ).sort((a, b) => (a.moLuc < b.moLuc ? -1 : 1)),
        chotNgay:
          CHOT_NGAY.find((c) => c.ngay === ngay && c.locationId === locationId) ?? null,
      });
    }

    /* Giám sát: danh sách ca của mọi thu ngân, kể cả ca đã đóng.

       Quyền chặn ở đây chứ không phải ở frontend: thu ngân (staff) gọi vào là
       403, và người không có cờ toàn hệ thống chỉ thấy CLB mình được giao kể cả
       khi tự sửa tham số locationId trên URL. */
    if (seg[1] === 'ca' && !seg[2] && m === 'GET') {
      if (RANK[me.role] < RANK.leader) {
        return problem(res, 403, 'Bạn không có quyền xem ca của người khác.');
      }
      const clbCuaToi = new Set(me.locations.map((l) => l.id));
      const tuNgay = url.searchParams.get('tuNgay');
      const denNgay = url.searchParams.get('denNgay');
      const locationId = url.searchParams.get('locationId');
      const thuNganId = url.searchParams.get('thuNganId');
      const trangThai = url.searchParams.get('trangThai');

      const ra = CA_QUAY.filter((c) => {
        if (!me.allLocations && !clbCuaToi.has(c.locationId)) return false;
        const ngayMo = c.moLuc.slice(0, 10);
        if (tuNgay && ngayMo < tuNgay) return false;
        if (denNgay && ngayMo > denNgay) return false;
        if (locationId && c.locationId !== locationId) return false;
        if (thuNganId && c.thuNganId !== thuNganId) return false;
        if (trangThai && c.trangThai !== trangThai) return false;
        return true;
      }).sort((a, b) => (a.moLuc < b.moLuc ? 1 : -1));

      return json(res, 200, ra);
    }

    if (seg[1] === 'ca' && seg[2] && !seg[3] && m === 'GET') {
      if (RANK[me.role] < RANK.leader) {
        return problem(res, 403, 'Bạn không có quyền xem ca của người khác.');
      }
      const ca = CA_QUAY.find((c) => c.id === seg[2]);
      if (!ca) return problem(res, 404, 'Không tìm thấy ca.');
      if (!me.allLocations && !me.locations.some((l) => l.id === ca.locationId)) {
        return problem(res, 403, 'Ca này thuộc CLB bạn không phụ trách.');
      }
      return json(res, 200, ca);
    }

    if (seg[1] === 'ca' && !seg[2] && m === 'POST') {
      const { locationId, tienDauCa } = await body(req);
      if (!LOCATIONS.some((l) => l.id === locationId)) {
        return problem(res, 400, 'CLB không hợp lệ.', { locationId: ['Không có CLB này.'] });
      }
      if (!(tienDauCa >= 0)) {
        return problem(res, 400, 'Tiền đầu ca không hợp lệ.', {
          tienDauCa: ['Phải từ 0 trở lên.'],
        });
      }
      /* Một người chỉ được mở MỘT ca tại một thời điểm — mở ca chồng nhau là
         tiền của ca này rơi vào đối soát của ca kia. */
      if (CA_QUAY.some((c) => c.trangThai === 'dang-mo' && c.thuNganId === me.id)) {
        return problem(res, 409, 'Bạn đang có một ca chưa đóng.');
      }
      /* Ngày đã chốt thì không mở thêm ca — chốt xong mà vẫn ghi thêm được là
         bản xác nhận của nhân viên chẳng còn nghĩa gì. */
      if (CHOT_NGAY.some((c) => c.ngay === ngayLamViecCua(nowIso()) && c.locationId === locationId)) {
        return problem(res, 409, 'Ngày làm việc này đã chốt.');
      }
      const ca = {
        id: `ca${CA_QUAY.length + 1}`,
        maCa: `CA${String(CA_QUAY.length + 1).padStart(3, '0')}`,
        thuNganId: me.id,
        thuNganTen: me.fullName,
        locationId,
        locationName: LOCATIONS.find((l) => l.id === locationId)?.name,
        moLuc: nowIso(),
        tienDauCa,
        trangThai: 'dang-mo',
        giaoDich: [],
      };
      CA_QUAY.push(ca);
      return json(res, 201, ca);
    }

    if (seg[1] === 'ca' && seg[2]) {
      const ca = CA_QUAY.find((c) => c.id === seg[2]);
      if (!ca) return problem(res, 404, 'Không tìm thấy ca.');

      /* Chuyển ca: chốt ca đang chạy rồi mở ngay ca kế tiếp, một thao tác.

         Không nhận tienDauCa — tiền đầu ca sau là tiền đếm của ca trước, do
         chính chỗ này gán. Cho client gõ là dựng lại đúng lỗ hổng mà cơ chế này
         sinh ra để bịt: hai con số do hai người gõ độc lập thì tiền bốc hơi ở
         khớp nối mà không ca nào sai cả.

         Áp nguyên luật của đóng ca: lệch thì phải ghi lý do. Thiếu là mở một
         đường vòng — cứ bấm "chuyển ca" thay vì "đóng ca" là thoát được yêu cầu
         giải thích. */
      if (seg[3] === 'chuyen-ca' && m === 'POST') {
        const { tienDemCuoiCa, ghiChu } = await body(req);
        if (ca.trangThai === 'da-dong') return problem(res, 409, 'Ca đã đóng rồi.');
        if (!(tienDemCuoiCa >= 0)) {
          return problem(res, 400, 'Tiền đếm cuối ca không hợp lệ.', {
            tienDemCuoiCa: ['Phải từ 0 trở lên.'],
          });
        }
        if (tienDemCuoiCa !== tienMatKyVongCua(ca) && !String(ghiChu ?? '').trim()) {
          return problem(res, 400, 'Lệch két thì phải ghi lý do.', {
            ghiChu: ['Bắt buộc khi tiền đếm được khác tiền kỳ vọng.'],
          });
        }
        const kHienTai = khungCua(ca.moLuc);
        const i = kHienTai ? KHUNG_CA.findIndex((k) => k.id === kHienTai.id) : -1;
        const keTiep = i >= 0 ? KHUNG_CA[i + 1] : undefined;
        if (!keTiep) {
          return problem(res, 409, 'Đây là ca cuối trong ngày — dùng Chốt ngày.');
        }
        if (CHOT_NGAY.some((c) => c.ngay === ngayLamViecCua(ca.moLuc) && c.locationId === ca.locationId)) {
          return problem(res, 409, 'Ngày này đã chốt — không mở thêm ca được.');
        }

        ca.trangThai = 'da-dong';
        ca.dongLuc = nowIso();
        ca.tienDemCuoiCa = tienDemCuoiCa;
        ca.ghiChuDongCa = ghiChu;

        const caMoi = {
          id: `ca${CA_QUAY.length + 1}`,
          maCa: `CA${String(CA_QUAY.length + 1).padStart(3, '0')}`,
          thuNganId: me.id,
          thuNganTen: me.fullName,
          locationId: ca.locationId,
          locationName: ca.locationName,
          moLuc: nowIso(),
          /* ĐÂY: nối cứng vào tiền đếm của ca trước. */
          tienDauCa: tienDemCuoiCa,
          trangThai: 'dang-mo',
          giaoDich: [],
        };
        CA_QUAY.push(caMoi);
        return json(res, 200, { caDaDong: ca, caMoi });
      }

      if (seg[3] === 'dong' && m === 'POST') {
        const { tienDemCuoiCa, ghiChu } = await body(req);
        if (ca.trangThai === 'da-dong') return problem(res, 409, 'Ca đã đóng rồi.');
        if (!(tienDemCuoiCa >= 0)) {
          return problem(res, 400, 'Tiền đếm cuối ca không hợp lệ.', {
            tienDemCuoiCa: ['Phải từ 0 trở lên.'],
          });
        }
        /* LỆCH KÉT THÌ BẮT BUỘC GHI LÝ DO — luật ở backend, không phải ở nút.

           Trước đây chỉ `DoiSoatCa.tsx` chặn, nên gọi thẳng API là đóng được ca
           lệch mà không giải thích một chữ. Màn Giám sát ca dựa vào đúng dữ liệu
           này để chỉ ra "lệch không ai giải thích", nên lỗ hổng ấy làm hỏng cả
           màn giám sát. Xem `features/ban-hang-quay/quay.ts`. */
        const kyVong = tienMatKyVongCua(ca);
        if (tienDemCuoiCa !== kyVong && !String(ghiChu ?? '').trim()) {
          return problem(res, 400, 'Lệch két thì phải ghi lý do.', {
            ghiChu: ['Bắt buộc khi tiền đếm được khác tiền kỳ vọng.'],
          });
        }
        ca.trangThai = 'da-dong';
        ca.dongLuc = nowIso();
        ca.tienDemCuoiCa = tienDemCuoiCa;
        ca.ghiChuDongCa = ghiChu;
        return json(res, 200, ca);
      }

      if (seg[3] === 'giao-dich' && !seg[4] && m === 'POST') {
        const { dong, phuongThuc, khachTen, khachSdt } = await body(req);
        if (ca.trangThai === 'da-dong') return problem(res, 409, 'Ca đã đóng.');
        if (!Array.isArray(dong) || dong.length === 0) {
          return problem(res, 400, 'Giỏ hàng trống.', { dong: ['Chưa có món nào.'] });
        }
        if (dong.some((d) => !(d.soLuong >= 1))) {
          return problem(res, 400, 'Số lượng không hợp lệ.', {
            dong: ['Số lượng phải từ 1 trở lên.'],
          });
        }
        const gd = {
          id: `gd${ca.giaoDich.length + 1}-${ca.id}`,
          maGiaoDich: `GD${String(ca.giaoDich.length + 1).padStart(4, '0')}`,
          dong,
          tongTien: dong.reduce((t, d) => t + d.donGia * d.soLuong, 0),
          phuongThuc,
          khachTen: khachTen || undefined,
          khachSdt: khachSdt || undefined,
          luc: nowIso(),
          daHuy: false,
        };
        ca.giaoDich.push(gd);
        return json(res, 201, gd);
      }

      if (seg[3] === 'giao-dich' && seg[4] && seg[5] === 'huy' && m === 'PATCH') {
        const { lyDo } = await body(req);
        const gd = ca.giaoDich.find((g) => g.id === seg[4]);
        if (!gd) return problem(res, 404, 'Không tìm thấy giao dịch.');
        if (gd.daHuy) return problem(res, 409, 'Giao dịch đã huỷ rồi.');
        if (!String(lyDo ?? '').trim()) {
          return problem(res, 400, 'Phải ghi lý do huỷ.', { lyDo: ['Bắt buộc.'] });
        }
        /* Bút toán đảo: giữ nguyên dòng, gắn cờ, không xoá. */
        gd.daHuy = true;
        gd.lyDoHuy = lyDo;
        return json(res, 200, gd);
      }
    }
  }

  // Dashboard

  if (seg[0] === 'tong-quan') {
    const tu = url.searchParams.get('tuNgay') ?? '0000-01-01';
    const den = url.searchParams.get('denNgay') ?? '9999-12-31';
    const loc = url.searchParams.get('locationId');
    const trongClb = (h) => !loc || h.locationId === loc;
    const trongKy = (ngay) => !!ngay && ngay >= tu && ngay <= den;
    const dsHd = HOP_DONG.filter(trongClb);
    /* Phiếu thu còn hiệu lực, kèm ngày (chuỗi 'YYYY-MM-DDTHH:mm' → cắt 10 ký tự). */
    const phieuThu = dsHd.flatMap((h) =>
      h.thanhToan.filter((t) => !t.daHuy).map((t) => ({ ...t, ngay: t.luc.slice(0, 10), hd: h })),
    );

    if (seg[1] === 'tom-tat') {
      const thuTrongKy = phieuThu.filter((t) => trongKy(t.ngay));
      return json(res, 200, {
        doanhThu: thuTrongKy.reduce((s, t) => s + t.soTien, 0),
        soHopDong: dsHd.filter((h) => trongKy(h.ngayPhatHanh)).length,
        hoiVienMoi: HOI_VIEN.filter(
          (h) => (!loc || h.locationId === loc) && trongKy(h.ngayThamGia),
        ).length,
        soBuoiTap: thuTrongKy.length * 3,
        doanhThuQuay: thuTrongKy
          .filter((t) => t.phuongThuc === 'tien-mat')
          .reduce((s, t) => s + t.soTien, 0),
        congNo: dsHd
          .filter((h) => h.trangThai !== 'da-huy')
          .reduce((s, h) => s + conPhaiThu(h), 0),
      });
    }

    if (seg[1] === 'doanh-thu') {
      /* Cố ý trả THƯA: chỉ những ngày có phát sinh. Frontend phải tự điền 0. */
      const theoNgay = new Map();
      for (const t of phieuThu.filter((x) => trongKy(x.ngay))) {
        const cu = theoNgay.get(t.ngay) ?? { ngay: t.ngay, doanhThu: 0, soGiaoDich: 0 };
        cu.doanhThu += t.soTien;
        cu.soGiaoDich += 1;
        theoNgay.set(t.ngay, cu);
      }
      return json(res, 200, [...theoNgay.values()].sort((a, b) => (a.ngay < b.ngay ? -1 : 1)));
    }

    if (seg[1] === 'top-san-pham') {
      const gioiHan = Number(url.searchParams.get('gioiHan') ?? 5);
      const theoSp = new Map();
      for (const h of dsHd.filter((x) => x.thanhToan.some((t) => !t.daHuy && trongKy(t.luc.slice(0, 10))))) {
        for (const d of h.dong) {
          const cu = theoSp.get(d.sanPhamId) ?? {
            sanPhamId: d.sanPhamId,
            ten: d.ten,
            soLuong: 0,
            doanhThu: 0,
          };
          cu.soLuong += d.soLuong;
          cu.doanhThu += d.donGia * d.soLuong;
          theoSp.set(d.sanPhamId, cu);
        }
      }
      return json(
        res,
        200,
        [...theoSp.values()].sort((a, b) => b.doanhThu - a.doanhThu).slice(0, gioiHan),
      );
    }

    if (seg[1] === 'hom-nay') {
      return json(res, 200, {
        soBuoiHomNay: 12,
        soBuoiConCho: 4,
        hopDongChoThuTien: dsHd.filter((h) => h.trangThai === 'cho-thu-tien').length,
        hopDongChoXacMinh: dsHd.filter((h) => h.trangThai === 'cho-xac-minh').length,
        caQuayDangMo: loc ? false : null,
      });
    }
  }

  problem(res, 404, `Mock chưa có endpoint ${m} ${p}.`);
});

/* Ca quầy dựng sẵn để diễn tập màn giám sát.

   Dựng theo đúng cách CLB đang vận hành: lễ tân chia 2 ca một ngày trên cùng
   một két, ca sau nhận tiền từ ca trước. Bảy ca dưới đây phủ những tình huống
   màn giám sát phải phân biệt được, mỗi ca ghi rõ nó dựng cho dấu hiệu nào.
   Số liệu tính tay, khớp với src/features/ban-hang-quay/khungCa.ts.

   Ca sáng 06:00–14:00, ca chiều 14:00–22:00. */

/** Tiền mặt lẽ ra phải có trong két — dùng cho cả seed lẫn luật đóng ca. */
function tienMatKyVongCua(ca) {
  return (
    ca.tienDauCa +
    ca.giaoDich
      .filter((g) => !g.daHuy && g.phuongThuc === 'tien-mat')
      .reduce((t, g) => t + g.tongTien, 0)
  );
}

(function seedCaQuay() {
  const homNay = todayIso();
  const homQua = congNgay(homNay, -1);
  const homKia = congNgay(homNay, -2);
  let n = 0;
  const gd = (ngay, gio, tien, phuongThuc, daHuy = false) => {
    n += 1;
    return {
      id: `gd-seed-${n}`,
      maGiaoDich: `GD${String(9000 + n)}`,
      dong: dongQuay(tien),
      tongTien: tien,
      phuongThuc,
      luc: `${ngay}T${gio}`,
      daHuy,
      ...(daHuy ? { lyDoHuy: 'Khách đổi ý, đã hoàn tiền.' } : {}),
    };
  };
  const ca = (o) => ({ locationName: LOCATIONS.find((l) => l.id === o.locationId)?.name, ...o });

  CA_QUAY.push(
    /* Hôm kia, West Bay — kịch bản quan trọng nhất: tiền bốc hơi giữa hai ca.

       Ca sáng đếm 800.000 và khớp két của nó; ca chiều khai đầu ca 600.000,
       cuối ca cũng khớp két của nó. Không ca nào sai mà 200.000 đã biến mất ở
       khớp nối. Đối soát từng ca riêng lẻ không thấy, chỉ chuỗi bàn giao mới
       thấy. */
    ca({
      id: 'ca-seed-1', maCa: 'CA901', thuNganId: 'u-sale', thuNganTen: 'Trần Sales',
      locationId: 'wb',
      moLuc: `${homKia}T06:00`, dongLuc: `${homKia}T14:00`,
      tienDauCa: 500_000, tienDemCuoiCa: 800_000, ghiChuDongCa: '', trangThai: 'da-dong',
      /* tiền mặt 300.000 → kỳ vọng 800.000, đếm 800.000 → khớp */
      giaoDich: [gd(homKia, '08:20', 300_000, 'tien-mat'), gd(homKia, '11:40', 250_000, 'chuyen-khoan')],
    }),
    ca({
      id: 'ca-seed-2', maCa: 'CA902', thuNganId: 'u-ketoan', thuNganTen: 'Lê Kế Toán',
      locationId: 'wb',
      moLuc: `${homKia}T14:00`, dongLuc: `${homKia}T22:00`,
      /* nhận 600.000 trong khi ca trước bàn giao 800.000 → lệch bàn giao −200.000 */
      tienDauCa: 600_000, tienDemCuoiCa: 780_000, ghiChuDongCa: '', trangThai: 'da-dong',
      /* tiền mặt 180.000 → kỳ vọng 780.000, đếm 780.000 → ca này cũng khớp */
      giaoDich: [gd(homKia, '16:10', 180_000, 'tien-mat'), gd(homKia, '19:00', 120_000, 'the')],
    }),

    /* Hôm qua, West Bay — bàn giao khớp nhưng ca chiều lệch két không lý do. */
    ca({
      id: 'ca-seed-3', maCa: 'CA903', thuNganId: 'u-sale', thuNganTen: 'Trần Sales',
      locationId: 'wb',
      moLuc: `${homQua}T06:00`, dongLuc: `${homQua}T14:00`,
      tienDauCa: 500_000, tienDemCuoiCa: 900_000,
      ghiChuDongCa: '', trangThai: 'da-dong',
      /* tiền mặt 400.000 → kỳ vọng 900.000, đếm 900.000 → khớp */
      giaoDich: [gd(homQua, '08:00', 150_000, 'tien-mat'), gd(homQua, '10:30', 250_000, 'tien-mat'), gd(homQua, '12:00', 300_000, 'chuyen-khoan')],
    }),
    ca({
      id: 'ca-seed-4', maCa: 'CA904', thuNganId: 'u-ketoan', thuNganTen: 'Lê Kế Toán',
      locationId: 'wb',
      moLuc: `${homQua}T14:00`, dongLuc: `${homQua}T22:00`,
      /* nhận đúng 900.000 nên bàn giao khớp, nhưng cuối ca thiếu 120.000 mà
         không ghi chữ nào → lệch không ai giải thích, và là lệch lớn */
      tienDauCa: 900_000, tienDemCuoiCa: 1_130_000, trangThai: 'da-dong',
      /* tiền mặt 350.000 → kỳ vọng 1.250.000, đếm 1.130.000 → thiếu 120.000 */
      giaoDich: [gd(homQua, '15:20', 150_000, 'tien-mat'), gd(homQua, '18:45', 200_000, 'tien-mat'), gd(homQua, '20:00', 180_000, 'the')],
    }),

    /* Hôm qua, Lake — ca chiều không ai mở ca. Chỉ có ca sáng, cả buổi chiều
       két không có người chịu trách nhiệm; danh sách ca không nói được điều đó
       vì nó chỉ liệt kê ca đã có. */
    ca({
      id: 'ca-seed-5', maCa: 'CA905', thuNganId: 'u-ketoan', thuNganTen: 'Lê Kế Toán',
      locationId: 'lake',
      moLuc: `${homQua}T08:00`, dongLuc: `${homQua}T13:30`,
      tienDauCa: 200_000, tienDemCuoiCa: 430_000,
      ghiChuDongCa: 'Khách bo 30k cho lễ tân, đã báo quản lý CLB.', trangThai: 'da-dong',
      /* tiền mặt 200.000 → kỳ vọng 400.000, đếm 430.000 → thừa 30.000, có lý do */
      giaoDich: [gd(homQua, '09:15', 200_000, 'tien-mat'), gd(homQua, '11:00', 250_000, 'chuyen-khoan')],
    }),

    /* Hôm qua, Lake, ca đêm ngoài khung 2 ca — huỷ nhiều bất thường. Khớp két
       hoàn hảo nhưng ba phiếu bị huỷ, đúng mẫu gian lận mà đối soát tiền không
       nhìn thấy. Mở 22:30 nên với khung 2 ca là ngoài khung; chuyển sang 3 ca
       thì nó vào đúng ca đêm. */
    ca({
      id: 'ca-seed-6', maCa: 'CA906', thuNganId: 'u-sale', thuNganTen: 'Trần Sales',
      locationId: 'lake',
      moLuc: `${homQua}T22:30`, dongLuc: `${homNay}T02:00`,
      tienDauCa: 100_000, tienDemCuoiCa: 250_000, ghiChuDongCa: '', trangThai: 'da-dong',
      /* tiền mặt còn hiệu lực 150.000 → kỳ vọng 250.000, đếm 250.000 → khớp */
      giaoDich: [
        gd(homQua, '22:40', 150_000, 'tien-mat'),
        gd(homQua, '23:20', 150_000, 'tien-mat', true),
        gd(homNay, '00:10', 100_000, 'tien-mat', true),
        gd(homNay, '01:35', 200_000, 'tien-mat', true),
      ],
    }),

    /* Hôm nay, West Bay — ca sáng đang mở, chưa đối soát. */
    ca({
      id: 'ca-seed-7', maCa: 'CA907', thuNganId: 'u-sale', thuNganTen: 'Trần Sales',
      locationId: 'wb',
      moLuc: `${homNay}T06:15`,
      tienDauCa: 400_000, trangThai: 'dang-mo',
      giaoDich: [gd(homNay, '07:20', 120_000, 'tien-mat'), gd(homNay, '09:05', 90_000, 'chuyen-khoan')],
    }),
  );
})();

server.listen(PORT, () => console.log(`mock .NET nghe ở http://localhost:${PORT}`));
