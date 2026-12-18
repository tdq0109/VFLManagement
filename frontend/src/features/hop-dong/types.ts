import type { LoaiHopDong } from './giaHopDong';
import type { IsoDateTime } from '@/features/dat-lich/types';
import type { PhuongThuc } from '@/features/ban-hang-quay/types';
import type { IsoDate, Vnd } from '@/lib/api/types';

/* Kiểu + khoá i18n của nhãn nhóm Hợp đồng. Đây là chỗ tiền chạy qua, ba nguyên
   tắc đừng phá: tổng tiền không lưu ở đây mà tính bằng tinhTongHopDong(); giá
   niêm yết chụp lại vào từng dòng lúc lập hợp đồng; thanh toán đã
   huỷ vẫn nằm trong danh sách và gắn cờ daHuy chứ không sửa đè. */

/** Máy trạng thái hợp đồng. Bảng chuyển tiếp hợp lệ nằm ở hop-dong.ts, đừng
    rải if trong component. */
export type TrangThaiHopDong =
  | 'bao-gia'
  | 'cho-thu-tien'
  | 'cho-xac-minh'
  | 'da-phat-hanh'
  | 'da-ky'
  /* Đã ký, gói đã cấp nhưng chưa sống (hẹn ngày bắt đầu, hoặc vướng điều kiện kích hoạt).
     Từ V35 (QĐ10) là trạng thái LƯU ở backend (`awaiting_activation`), không còn suy từ gói.
     Không ai bấm để tới: hệ thống đặt sau khi ký, và tự sang 'da-kich-hoat' khi gói sống. */
  | 'cho-kich-hoat'
  /* Gói của hợp đồng đã sống (QĐ10, thay tên cũ 'dang-hieu-luc' "Hoàn tất / Hiệu lực").
     Backend cũ có thể còn trả 'dang-hieu-luc' — chuanHoaHopDong() đổi về tên này. */
  | 'da-kich-hoat'
  | 'da-huy'
  /* CRM-12: mọi gói của hợp đồng đã huỷ. Điểm dừng, chỉ luồng huỷ gói đưa tới. */
  | 'da-cham-dut'
  | 'tam-dung';

/** Tên cũ của 'da-kich-hoat' mà backend trước đợt C trả về. */
const TEN_CU: Record<string, TrangThaiHopDong> = { 'dang-hieu-luc': 'da-kich-hoat' };

/** Đổi tên trạng thái cũ về từ vựng hiện hành — để hợp đồng đọc từ backend cũ vẫn vẽ đúng. */
export function chuanHoaTrangThai(tt: string): TrangThaiHopDong {
  return TEN_CU[tt] ?? (tt as TrangThaiHopDong);
}

/** Chuẩn hoá một hợp đồng vừa đọc từ backend (trạng thái + nhật ký). */
export function chuanHoaHopDong(hd: HopDong): HopDong {
  const tt = chuanHoaTrangThai(hd.trangThai);
  const lichSuCu = (hd.lichSu ?? []).some((m) => m.trangThai !== chuanHoaTrangThai(m.trangThai));
  if (tt === hd.trangThai && !lichSuCu) return hd;
  return {
    ...hd,
    trangThai: tt,
    lichSu: (hd.lichSu ?? []).map((m) => ({ ...m, trangThai: chuanHoaTrangThai(m.trangThai) })),
  };
}

export const TRANG_THAI_HOP_DONG_KHOA: Record<TrangThaiHopDong, string> = {
  'bao-gia': 'hopDong.trangThai.bao-gia',
  'cho-thu-tien': 'hopDong.trangThai.cho-thu-tien',
  'cho-xac-minh': 'hopDong.trangThai.cho-xac-minh',
  'da-phat-hanh': 'hopDong.trangThai.da-phat-hanh',
  'da-ky': 'hopDong.trangThai.da-ky',
  'cho-kich-hoat': 'hopDong.trangThai.cho-kich-hoat',
  'da-kich-hoat': 'hopDong.trangThai.da-kich-hoat',
  'da-huy': 'hopDong.trangThai.da-huy',
  'da-cham-dut': 'hopDong.trangThai.da-cham-dut',
  'tam-dung': 'hopDong.trangThai.tam-dung',
};

export const TRANG_THAI_HOP_DONG_ORDER: TrangThaiHopDong[] = [
  'bao-gia',
  'cho-thu-tien',
  'cho-xac-minh',
  'da-phat-hanh',
  'da-ky',
  'cho-kich-hoat',
  'da-kich-hoat',
  'da-cham-dut',
  'tam-dung',
  'da-huy',
];

/** Trạng thái để hiển thị — thêm het-han suy ra từ ngày kết thúc, không lưu.
    Cùng nguyên lý với trangThaiKhuyenMai() và trangThaiBuoi(): hợp đồng hết hạn
    ba tháng mà bản ghi vẫn ghi "đang hiệu lực" là lỗi kinh điển của hệ cũ. */
export type TrangThaiHienThi = TrangThaiHopDong | 'het-han';

export const TRANG_THAI_HIEN_THI_KHOA: Record<TrangThaiHienThi, string> = {
  ...TRANG_THAI_HOP_DONG_KHOA,
  'het-han': 'hopDong.trangThai.het-han',
};

/** Khoá nhãn nút cho từng bước chuyển, đọc theo góc nhìn người bấm. Hai bảng
    khác nhau cho cùng một tập trạng thái là cố ý: bảng trên mô tả ("Đã huỷ"),
    bảng này sai khiến ("Huỷ hợp đồng"). */
export const HANH_DONG_KHOA: Record<TrangThaiHopDong, string> = {
  'bao-gia': 'hopDong.hanhDong.bao-gia',
  'cho-thu-tien': 'hopDong.hanhDong.cho-thu-tien',
  'cho-xac-minh': 'hopDong.hanhDong.cho-xac-minh',
  'da-phat-hanh': 'hopDong.hanhDong.da-phat-hanh',
  'da-ky': 'hopDong.hanhDong.da-ky',
  'cho-kich-hoat': 'hopDong.hanhDong.cho-kich-hoat',
  'da-kich-hoat': 'hopDong.hanhDong.da-kich-hoat',
  'da-huy': 'hopDong.hanhDong.da-huy',
  'da-cham-dut': 'hopDong.hanhDong.da-cham-dut',
  'tam-dung': 'hopDong.hanhDong.tam-dung',
};

/** Một dòng sản phẩm trong hợp đồng. giaNiemYet là ảnh chụp tại thời điểm
    lập — xem nguyên tắc 2 ở đầu tệp. Hệ thống bán theo MỘT giá niêm yết chung:
    không còn giá sàn, không cho sales sửa đơn giá. */
export interface DongHopDong {
  sanPhamId: string;
  /** Phiên bản giá đã chọn; hợp đồng cũ có thể chưa trả trường này. */
  phienBanId?: string;
  ten: string;
  giaNiemYet: Vnd;
  /** Đơn giá bán — luôn bằng giaNiemYet (giữ trường riêng để hợp đồng cũ đọc
      đúng con số đã chụp). Giảm giá chỉ đi qua khuyến mãi / voucher. */
  donGia: Vnd;
  soLuong: number;
  /** Sức chứa của một gói; > 1 là Family. */
  soNguoiToiDa?: number;
  /** Danh sách được chốt trên hợp đồng và sẽ cùng tham gia một gói. */
  nguoiThamGia?: NguoiThamGiaHopDong[];
  /* QĐ1 (V39): giaNiemYet / donGia là tiền CHƯA VAT, VAT cộng thêm theo dòng. */
  /** Thuế suất 0..1 (0.08 = 8%). Dòng nháp lấy từ sản phẩm; dòng đã lưu lấy từ backend. */
  thueSuat?: number;
  /** VAT cộng thêm của dòng (backend). Dòng cũ trước V39 = 0 vì thuế đã nằm trong giá. */
  thue?: Vnd;
  /** Số khách trả của dòng = sau giảm + VAT (backend). */
  thanhTien?: Vnd;
  /** Dòng lập trước V39: giá đã gồm VAT. */
  giaGomThue?: boolean;
  /**
   * Ngày bắt đầu của gói sinh từ dòng này (yyyy-MM-dd) — mỗi dòng một ngày, vì khách mua cùng lúc
   * nhiều gói (hội viên + PT…) thường không bắt đầu cùng ngày. Trống = tính từ lúc kích hoạt.
   * Đi lên backend thành `items[].requestedStartAt`.
   */
  ngayBatDau?: string;
  /** Thời hạn gói (phiên bản giá + phần tặng) để tính ngày kết thúc; trống = dòng không có thời hạn. */
  soThang?: number;
  soNgay?: number;
  /** Hiệu lực thật của gói sinh từ dòng (yyyy-MM-dd) — chỉ có khi gói đã kích hoạt. */
  hieuLucTu?: string;
  hieuLucDen?: string;
  /** V48 — quà của dòng: tháng tặng (đã gồm trong `soThang`), buổi PT tặng, vật phẩm / ghi chú quà. */
  tangThang?: number;
  tangBuoi?: number;
  quaTang?: string;
  /** V80 — gift days of the line (inside `soNgay`). */
  tangNgay?: number;
  /** V80 — hand-typed gifts (part of tangThang / tangNgay / tangBuoi); sent as items[].bonus*. */
  tangTayThang?: number;
  tangTayNgay?: number;
  tangTayBuoi?: number;
  /** Order line id (saved lines only). */
  orderItemId?: string;
  /** V88 — director approval of a start date further out than allowed after signing. */
  startApprovalStatus?: 'pending' | 'approved' | 'rejected' | null;
  startApprovalNote?: string | null;
  /** A package of this line that waits for its start date and may be activated early. */
  earlyActivationMembershipId?: string | null;
}

export interface NguoiThamGiaHopDong {
  /** Id khách; người MỚI (chưa có hồ sơ) mang id tạm bắt đầu bằng `moi:` — xem `moi`. */
  customerId: string;
  hoTen: string;
  soDienThoai?: string | null;
  relationshipLabel?: string;
  /**
   * Người đi kèm CHƯA có hồ sơ (gia đình tập lần đầu). Backend tạo hồ sơ khách cho họ cùng
   * transaction với hợp đồng; FE không gọi tạo khách riêng.
   */
  moi?: { ngaySinh?: string; gioiTinh?: string };
}

/** Khuyến mãi áp cho cả hợp đồng — chụp lại để về sau sửa khuyến mãi gốc không
    làm đổi hợp đồng đã lập. */
export interface KhuyenMaiApDung {
  id?: string;
  ma: string;
  ten: string;
  /** `tang-kem` (V48): chỉ tặng kèm, giaTri = 0 — quà nằm trên từng dòng (`tangThang`, `tangBuoi`, `quaTang`). */
  loaiGiam: 'phan-tram' | 'so-tien' | 'tang-kem';
  giaTri: number;
}

export interface ThanhToanHopDong {
  id: string;
  soTien: Vnd;
  phuongThuc: PhuongThuc;
  luc: IsoDateTime;
  nguoiThuId: string;
  nguoiThuTen: string;
  ghiChu?: string;
  /** Huỷ phiếu thu là ghi cờ, không xoá dòng. */
  daHuy: boolean;
  lyDoHuy?: string;
  /**
   * Phiếu đã được XÁC MINH là tiền về chưa.
   *
   * Ghi phiếu không phải nhận tiền: người bán ghi phiếu, người có quyền
   * PAYMENT_CONFIRM mới xác minh. Trước 24/09 trường này không tồn tại nên màn
   * cộng cả phiếu chờ vào "đã thu" và khoá cứng luồng — xem `tienDaThu`.
   */
  daXacMinh: boolean;
}

/** Chữ ký tay của hội viên, chụp ở bước ký. anh là ảnh PNG dạng data URL, nền
    đã đục trong.

    Nhúng ảnh chứ không lưu đường dẫn: hợp đồng là chứng từ, một đường dẫn có
    thể chết hoặc bị thay tệp mà không ai biết. Mới giữ chữ ký bên B; chữ ký đại
    diện CLB lấy từ cấu hình thương hiệu, chưa port. */
export interface ChuKyHopDong {
  anh: string;
  luc: IsoDateTime;
  nguoiKyTen?: string;
}

/** Một mốc trong nhật ký chuyển trạng thái. Hợp đồng là chứng từ — phải truy
    được ai chuyển, lúc nào, vì sao. */
export interface MocHopDong {
  trangThai: TrangThaiHopDong;
  luc: IsoDateTime;
  nguoiId: string;
  nguoiTen: string;
  ghiChu?: string;
}

/** Gói hội viên do hợp đồng sinh ra. `trangThai` là của GÓI, không phải của hợp đồng. */
export interface GoiDaCap {
  id: string;
  maGoi: string;
  trangThai: string;
  /** Mã vướng của lượt kích hoạt gần nhất (vd `DURATION_DEFINED`); trống khi không vướng. */
  maVuong?: string | null;
  /** Câu lý do đọc được đi kèm `maVuong`. */
  lyDoVuong?: string | null;
}

/** Một bản PDF đã lưu. `loai` cũng là giá trị `?loai=` khi tải. */
export interface TaiLieuHopDong {
  loai: 'phat-hanh' | 'da-ky';
  tenTep: string;
  kichThuoc: number;
  sha256: string;
  luc: IsoDate;
  /** In sau thời điểm phát hành/ký của nó — tệp mang dòng "BẢN IN BÙ". */
  inBu: boolean;
}

export interface HopDong {
  id: string;
  maHopDong: string;
  /** Loại hợp đồng đã lưu. Form sửa dùng nó để giữ đúng loại thay vì lùi về `new`. */
  loaiHopDong?: LoaiHopDong;
  hoiVienId: string;
  /** Khách hàng đứng sau hồ sơ hội viên; cần khi sửa để không đổi nhầm người mua. */
  customerId?: string;
  hoiVienTen: string;
  hoiVienSdt?: string;
  locationId: string;
  locationName?: string;
  /** Người lập — không được tự xác minh hợp đồng của chính mình. */
  nguoiLapId: string;
  nguoiLapTen: string;
  dong: DongHopDong[];
  khuyenMai?: KhuyenMaiApDung;
  /** 31/10: mọi chương trình đã áp (khuyenMai = chương trình đầu, giữ cho chỗ đọc cũ). */
  dsKhuyenMai?: KhuyenMaiApDung[];
  discountSource?: 'none' | 'program' | 'manual';
  promotionId?: string;
  promotionIds?: string[];
  manualAmount?: string;
  manualReason?: string;
  quoteDigest?: string;
  thanhToan: ThanhToanHopDong[];
  trangThai: TrangThaiHopDong;
  ngayLap: IsoDate;
  /** Hiệu lực — bắt buộc trước khi kích hoạt. */
  ngayBatDau?: IsoDate;
  ngayKetThuc?: IsoDate;
  ngayPhatHanh?: IsoDate;
  ngayKy?: IsoDate;
  /** Có khi hội viên ký trên màn. Ký giấy thì trống, hệ vẫn ghi ngayKy. */
  chuKy?: ChuKyHopDong;
  nguoiXacMinhId?: string;
  nguoiXacMinhTen?: string;
  ghiChu?: string;
  lichSu: MocHopDong[];
  /** Gói sinh từ hợp đồng này; rỗng khi chưa cấp. Dùng để link sang màn Hội viên. */
  goiDaCap?: GoiDaCap[];
  /** 30/10: sale bán của hợp đồng (tối đa 2, chia đều); rỗng = chưa khai (tính cho sale của lead). */
  saleBan?: { id: string; hoTen: string }[];
  /** Bản PDF in lúc phát hành / lúc ký; rỗng khi chưa phát hành. */
  taiLieu?: TaiLieuHopDong[];
  /** Hành động backend cho phép (đã lọc quyền huỷ theo bước — ORD-03). Gợi ý hiển thị. */
  allowedActions?: string[];
  /** ORD-01: tình trạng duyệt giảm tay — chặn Chốt bán khi 'cho-duyet' / 'tu-choi'. */
  duyetGiamTay?: TinhTrangDuyetGiamTay;
  /** 6.12: ngày bắt đầu dự kiến của hợp đồng Chờ kích hoạt. */
  ngayBatDauDuKien?: IsoDateTime;
  /** Từng nguồn giảm cấp hợp đồng (KM + giảm tay cộng dồn từ đợt C). */
  nguonGiam?: NguonGiamHopDong[];
  tongGiamNguon?: Vnd;
  /** 03/11 — đặt cọc / trả góp: tiền tối thiểu phải thu để phát hành / ký / kích hoạt (theo % của từng gói). */
  nguongPhatHanh?: Vnd | null;
  /** 03/11 — lịch kỳ góp kèm tình trạng; rỗng = không chia kỳ. */
  lichTraGop?: KyTraGop[];
  /** 14/12 — party B details still empty (email, date of birth, ID card…), to add later. Empty = complete. */
  thongTinKhachThieu?: string[];
  /** CRM-12: ngày và lý do chấm dứt (mọi gói đã huỷ). */
  ngayChamDut?: IsoDateTime;
  lyDoChamDut?: string;
}

export type TinhTrangDuyetGiamTay = 'khong-can' | 'cho-duyet' | 'da-duyet' | 'tu-choi';

export interface NguonGiamHopDong {
  nguon: 'program' | 'manual';
  soTien: Vnd;
  ma?: string;
  ten?: string;
  lyDo?: string;
}

export interface HopDongListParams {
  page: number;
  pageSize: number;
  search?: string;
  trangThai?: TrangThaiHopDong;
  locationId?: string;
  /** Bộ lọc 04/11/2026 — xem HopDongQueryService.BoLoc ở backend. */
  theo?: MocLocHopDong;
  tuNgay?: string;
  denNgay?: string;
  tuGio?: string;
  denGio?: string;
  loaiGoi?: 'hoi-vien' | 'pt';
  saleId?: string;
  thanhToan?: ThanhToanLocHopDong;
}

/** Mốc thời gian để lọc theo khoảng ngày / giờ. */
export const MOC_LOC_HOP_DONG = ['lap', 'ban', 'ky', 'kich-hoat'] as const;
export type MocLocHopDong = (typeof MOC_LOC_HOP_DONG)[number];

/** Tình trạng thu tiền: so tiền đã xác nhận với tổng hợp đồng. */
export const THANH_TOAN_LOC_HOP_DONG = ['chua-thu', 'con-no', 'da-du'] as const;
export type ThanhToanLocHopDong = (typeof THANH_TOAN_LOC_HOP_DONG)[number];

/** Dữ liệu lập / sửa hợp đồng. Chỉ sửa được khi còn ở `bao-gia`. */
/** Thông tin khách mới nhập ngay trên form hợp đồng. */
export interface KhachMoiInput {
  hoTen: string;
  soDienThoai: string;
  email?: string;
  gioiTinh?: string;
  ngaySinh?: string;
  diaChi?: string;
  /** Số CCCD hoặc hộ chiếu — hợp đồng in đủ. */
  cccd?: string;
  /** Ngày cấp CCCD, yyyy-MM-dd. */
  ngayCapCccd?: string;
  /** Guardian of a customer under 18 (18/12/2026), all optional. */
  giamHoHoTen?: string;
  giamHoQuanHe?: string;
  giamHoSdt?: string;
  giamHoCccd?: string;
  /** Nguồn khách (lead) — bắt buộc, lead luôn có nguồn. */
  nguonId: string;
  nguonChiTietId?: string;
}

export interface HopDongInput {
  /**
   * ID KHÁCH HÀNG — thứ đơn hàng gắn vào, và thứ form thực sự chọn.
   *
   * BẮT BUỘC. Trước đây form chọn HỒ SƠ HỘI VIÊN rồi suy ra customerId từ hồ sơ đó, nên một
   * khách chưa có hồ sơ hội viên không xuất hiện trong danh sách — và vì lối tạo hội viên thủ
   * công đã bị gỡ, KHÔNG còn đường nào bán hợp đồng đầu tiên cho một khách mới. Kiểm thử UI
   * 25/09 phát hiện (F-02). Hồ sơ hội viên là KẾT QUẢ của hợp đồng, không phải điều kiện.
   */
  customerId: string;
  /**
   * Khách MỚI (FN03): có trường này thì `customerId` để trống, và backend tạo khách + lead
   * nguồn bán trực tiếp + đơn + hợp đồng trong MỘT lần lưu — lỗi bước nào lùi cả. FE không tự
   * gọi tạo khách rồi tạo lead rồi tạo hợp đồng: ba request rời thì hỏng giữa chừng sẽ để lại
   * khách/lead mồ côi.
   */
  khachMoi?: KhachMoiInput;
  /**
   * ID hồ sơ hội viên, nếu khách đã có.
   *
   * Chỉ để hiển thị và để liên kết sang màn Hội viên; không lệnh nào của backend cần nó.
   */
  hoiVienId?: string;
  /** Lead mà hợp đồng này chốt (lập từ màn Lead). Backend kiểm lead cùng khách, còn mở. */
  leadId?: string;
  locationId: string;
  /**
   * Loại hợp đồng. Bỏ trống = `new`.
   *
   * Quyết định hai thứ: giá trị `contracts.contract_type`, và phạm vi chương trình khuyến mãi
   * áp được (D10) — nên nó phải đi cùng CẢ preview và lệnh lưu, nếu không hai bên tính ra hai
   * tổng khác nhau và lệnh lưu bị từ chối vì digest lệch.
   */
  loaiHopDong?: LoaiHopDong;
  dong: DongHopDong[];
  khuyenMai?: KhuyenMaiApDung;
  discountSource?: 'none' | 'program' | 'manual';
  /** Chương trình đầu tiên — giữ cho backend cũ. */
  promotionId?: string;
  /** 31/10: mọi chương trình đã chọn, theo thứ tự chọn (áp nối tiếp). */
  promotionIds?: string[];
  manualAmount?: string;
  manualReason?: string;
  quoteDigest?: string;
  ngayBatDau?: string;
  ngayKetThuc?: string;
  ghiChu?: string;
  /** 30/10: sale bán (tối đa 2, chia đều doanh số). Bỏ trống = sale phụ trách lead. */
  saleBanIds?: string[];
}

export interface ChuyenTrangThaiInput {
  den: TrangThaiHopDong;
  ghiChu?: string;
  /** Chỉ có nghĩa khi den === 'da-ky': ảnh PNG data URL của chữ ký hội viên.
      Bỏ trống là ký giấy, hệ chỉ ghi nhận trạng thái và ngày. */
  chuKy?: string;
}

export interface ThanhToanInput {
  soTien: Vnd;
  phuongThuc: PhuongThuc;
  ghiChu?: string;
  /** Phần số của số biên nhận BN-<CLB>-…; trống = hệ thống cấp số kế tiếp. */
  soBienNhan?: string;
  /** Ảnh bill chuyển khoản / quẹt thẻ, data URL — tuỳ chọn. */
  anhBill?: string;
}

/** Cổng thanh toán online (V82). */
export type OnlineProvider = 'vnpay' | 'momo';

/** Link / QR vừa tạo cho khách trả qua cổng. */
export interface OnlinePayment {
  txnRef: string;
  provider: OnlineProvider;
  amount: Vnd;
  payUrl: string;
  qrContent: string | null;
  expiresAt: string;
}

/** Trạng thái một lần trả online: pending | paid | failed | expired. */
export interface OnlinePaymentStatus {
  txnRef: string;
  provider: OnlineProvider;
  amount: Vnd;
  status: 'pending' | 'paid' | 'failed' | 'expired';
  gatewayTxnNo: string | null;
  expiresAt: string | null;
  /** Đã ghi phiếu thu BN- cho lần trả này. */
  recorded: boolean;
}

/** Lý do chặn một thao tác: khoá i18n + tham số, để màn dịch ra chữ.

    Không trả câu tiếng Việt vì hàm thuần không biết ngôn ngữ hiện hành; không
    trả mỗi khoá vì phần lớn lý do có số hoặc tên kèm theo mà chỉ hàm thuần mới
    biết. Ghép câu bằng lyDoThanhChu() trong lyDo.ts. */
export interface LyDoChan {
  khoa: string;
  thamSo?: Record<string, string | number>;
}

/** Phụ lục hợp đồng (gia hạn / chuyển nhượng) — sinh khi gửi yêu cầu thay đổi gói. */
export interface PhuLucHopDong {
  id: string;
  soPhuLuc: string;
  loai: 'gia-han' | 'chuyen-nhuong';
  trangThai: 'requested' | 'approved' | 'rejected' | 'signed' | 'completed' | 'void';
  contractId: string;
  soHopDong: string;
  membershipId: string;
  changeRequestId?: string;
  benChuyenTen?: string;
  benNhanTen?: string;
  hanCu?: string;
  hanMoi?: string;
  phi: number;
  cheDoKy?: 'paper' | 'on_screen';
  kyLuc?: string;
  /** Đã có bản PDF đã ký được lưu. */
  coTep: boolean;
  taoLuc?: string;
}

/** Lead chưa đóng của khách — màn Hợp đồng cảnh báo trước khi lưu (`GET /contracts/lead-dang-mo`). */
export interface LeadDangMoCuaKhach {
  id: string;
  /** Stage của lead (`new`, `contacted`…) — nhãn ở `lead.stage.*`. */
  giaiDoan: string;
  locationTen?: string;
  saleTen?: string;
}

/** 03/11 — một kỳ trả góp (backend `HopDongViews.KyTraGop`). */
export interface KyTraGop {
  id: string;
  soThuTu: number;
  /** deposit | installment | final */
  loai: string;
  /** yyyy-MM-dd */
  hanTra: string;
  soTien: Vnd;
  daTra: Vnd;
  trangThai: 'da-tra' | 'mot-phan' | 'chua-den-han' | 'den-han' | 'qua-han';
}

/** 03/11 — một kỳ khi soạn lịch. */
export interface KyTraGopNhap {
  hanTra: string;
  soTien: number;
  ghiChu?: string;
}

/** Seller pre-filled on a new contract; fields are null when the customer has none. */
export interface SuggestedSeller {
  employeeId: string | null;
  name: string | null;
  source: 'take_care' | 'last_sale' | null;
}
