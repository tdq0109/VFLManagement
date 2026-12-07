/* Máy chấm công khuôn mặt (V60) — khớp KhuonMatViews ở backend. */

export type MucDichMay = 'member_checkin' | 'staff_attendance' | 'both';

/** Device models the CRM supports: Dahahi (MQTT) and Hikvision (ISUP). */
export const DEVICE_MODELS = ['DAH1017', 'DS-K1T670'] as const;
export type DeviceModel = (typeof DEVICE_MODELS)[number];

export type TrangThaiSuKien =
  | 'received'
  | 'processed'
  | 'denied'
  | 'duplicate'
  | 'unmapped'
  | 'stale'
  | 'ignored'
  | 'error';

export const TRANG_THAI_SU_KIEN: readonly TrangThaiSuKien[] = [
  'processed',
  'denied',
  'duplicate',
  'unmapped',
  'stale',
  'error',
  'ignored',
  'received',
];

export interface ThietBi {
  id: string;
  sn: string;
  model: string;
  ten: string | null;
  clbId: string;
  clb: string;
  mucDich: MucDichMay;
  taiKhoanHeThong: string | null;
  nguongTuongDong: number | null;
  giayCu: number;
  hoatDong: boolean;
  online: boolean | null;
  lanCuoiThay: string | null;
  lanCuoiSuKien: string | null;
  soChuaGhep: number;
  soLoiHomNay: number;
}

export interface LuuThietBi {
  sn?: string;
  model?: string;
  ten?: string;
  locationId?: string;
  mucDich?: MucDichMay;
  nguongTuongDong?: number | null;
  giayCu?: number;
  hoatDong?: boolean;
}

export interface SuKien {
  id: string;
  thietBiId: string;
  thietBi: string;
  clbId: string;
  clb: string;
  luc: string;
  nhanLuc: string;
  maNguoiTrenMay: string | null;
  tenTrenMay: string | null;
  customId: string | null;
  tuongDong: number | null;
  guiBu: boolean;
  trangThai: TrangThaiSuKien;
  loaiNguoi: 'customer' | 'employee' | null;
  khachId: string | null;
  khachMa: string | null;
  khachTen: string | null;
  nhanVienId: string | null;
  nhanVienMa: string | null;
  nhanVienTen: string | null;
  luotVaoId: string | null;
  luotTuChoiId: string | null;
  chamCongId: string | null;
  chamCong: 'clock_in' | 'clock_out' | 'no_change' | null;
  maLyDo: string | null;
  loi: string | null;
}

export interface TrangSuKien {
  items: SuKien[];
  tong: number;
  trang: number;
  kichThuoc: number;
  demTheoTrangThai: Partial<Record<TrangThaiSuKien, number>>;
}

export type LoaiNguoiLoc = '' | 'khach' | 'nhan-vien' | 'chua-ghep';

export interface LocSuKien {
  locationId?: string;
  thietBiId?: string;
  trangThai?: TrangThaiSuKien | '';
  loaiNguoi?: LoaiNguoiLoc;
  tuNgay?: string;
  denNgay?: string;
  q?: string;
  trang: number;
  kichThuoc: number;
}

export interface NguoiTrenMay {
  thietBiId: string;
  thietBi: string;
  maNguoiTrenMay: string;
  tenTrenMay: string | null;
  customId: string | null;
  soSuKien: number;
  lanCuoi: string | null;
  soChuaXuLy: number;
  loaiNguoi: 'khach' | 'nhan-vien' | null;
  khachId: string | null;
  khachMa: string | null;
  khachTen: string | null;
  nhanVienId: string | null;
  nhanVienMa: string | null;
  nhanVienTen: string | null;
  cachGhep: 'auto_custom_id' | 'manual' | 'crm_register' | null;
}

export interface UngVienGhep {
  loai: 'khach' | 'nhan-vien';
  id: string;
  ma: string | null;
  ten: string;
  phu: string | null;
}

export interface KetQuaGhep {
  nguoi: NguoiTrenMay | null;
  soXuLyLai: number;
  ketQuaXuLyLai: Partial<Record<TrangThaiSuKien, number>>;
}

/* V61 — đăng ký khuôn mặt lên máy qua hàng đợi lệnh (CRM → face-bridge → máy). */
export type TrangThaiDangKy = 'pending' | 'sent' | 'done' | 'failed' | 'cancelled';

export interface LenhDangKy {
  id: string;
  lenh: 'upsert_person' | 'delete_person' | 'capture_face';
  thietBiId: string;
  thietBi: string;
  clb: string;
  customId: string;
  ten: string;
  loaiNguoi: 'khach' | 'nhan-vien';
  nguoiId: string;
  trangThai: TrangThaiDangKy;
  soLan: number;
  maKetQua: string | null;
  chiTiet: string | null;
  maNguoiTrenMay: string | null;
  taoLuc: string;
  nguoiTao: string;
  xongLuc: string | null;
}

/* V62 — hồ sơ khuôn mặt: CRM giữ ảnh + đồng ý, đẩy ra máy cửa và webcam quầy. */
export interface HoSoTrenMay {
  thietBiId: string;
  thietBi: string;
  clb: string;
  lenh: 'upsert_person' | 'delete_person' | 'capture_face';
  trangThai: TrangThaiDangKy;
  maKetQua: string | null;
  chiTiet: string | null;
  luc: string | null;
}

/** Phạm vi màn đang làm: hội viên (màn Check-in — lễ tân dùng được) hay nhân viên (Nhân sự → Chấm công). */
export type DoiTuongKhuonMat = 'hoi-vien' | 'nhan-vien';

export interface HoSoKhuonMat {
  id: string;
  loaiNguoi: 'khach' | 'nhan-vien';
  nguoiId: string;
  ma: string;
  ten: string;
  trangThai: 'active' | 'revoked';
  soAnh: number;
  anhChinh: number;
  dongYLuc: string;
  nguoiGhiDongY: string;
  rutLuc: string | null;
  trenMay: HoSoTrenMay[];
}

export interface DangKyHoSo {
  khachId?: string;
  nhanVienId?: string;
  /** JPEG data URL, 1–5 ảnh. */
  anh: string[];
  /** 1-based: ảnh gửi máy cửa. */
  anhChinh: number;
  dongY: boolean;
  thietBiIds: string[];
  /** Capture on this device instead of sending photos (anh empty): the device takes the photo and sends it back. */
  captureDeviceId?: string;
}
