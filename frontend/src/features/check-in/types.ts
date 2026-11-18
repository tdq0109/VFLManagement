/* Kiểu dữ liệu màn check-in tại quầy — khớp `CheckInQuayViews` ở backend
   (crm/src/main/java/vn/vfl/crm/dto/checkin/CheckInQuayViews.java). Mốc thời gian
   là chuỗi ISO-8601 UTC; mã lý do thuộc bộ mã thống nhất BR-81. */

/** Bộ mã lý do (SRS v2.1 CHK-01…10). Màn rẽ nhánh theo mã, không theo câu chữ. */
export type MaLyDo =
  | 'CUSTOMER_NOT_FOUND'
  | 'NO_VALID_ENTITLEMENT'
  | 'PACKAGE_EXPIRED'
  | 'PACKAGE_NOT_ACTIVATED'
  | 'WRONG_CLUB'
  | 'PACKAGE_FROZEN'
  | 'PAYMENT_OVERDUE'
  | 'ACCESS_RESTRICTED'
  | 'NO_BOOKING_IN_WINDOW'
  | 'DUPLICATE_CHECKIN';

export interface KhachTim {
  id: string;
  maKhach: string | null;
  hoTen: string;
  /** SĐT đã che một phần. */
  sdt: string | null;
  namSinh: number | null;
  anh: string | null;
  theo: 'qr' | 'ma' | 'sdt' | 'ten';
  biChan: boolean;
}

export interface KetQuaTim {
  khach: KhachTim[];
  maLyDo: MaLyDo | null;
}

export interface QuyenLoi {
  /** access | pt | class */
  loai: string;
  /** null = không giới hạn */
  conLai: number | null;
  tong: number | null;
}

export interface GoiKhach {
  loai: 'goi' | 've-trai-nghiem';
  id: string;
  ma: string | null;
  ten: string | null;
  trangThai: string;
  hieuLucTu: string | null;
  hetHan: string | null;
  clb: string[];
  quyenLoi: QuyenLoi[];
}

export type LoaiQuyen = 'goi-thoi-han' | 'goi-luot' | 've-trai-nghiem' | 'lich-pt';

export interface QuyenVaoCua {
  /** Gửi lại khi vào cửa: goi:<id> | ve:<id> | lich:<id>. */
  khoa: string;
  loai: LoaiQuyen;
  ten: string | null;
  ma: string | null;
  hetHan: string | null;
  conLai: number | null;
  truLuot: boolean;
  hopLe: boolean;
  maLyDo: MaLyDo | null;
  lyDo: string | null;
  clb: string | null;
  batDau: string | null;
  ketThuc: string | null;
  /** 03/11 — cảnh báo không chặn (kỳ trả góp quá hạn): vẫn vào được, lễ tân nhắc khách. */
  canhBao?: string | null;
}

export type KieuLuot = 'package' | 'trial' | 'pt_booking' | 'exception';

export interface Luot {
  id: string;
  loai: 'vao' | 'tu-choi';
  kieu: KieuLuot | null;
  luc: string;
  clbId: string;
  clb: string;
  maLyDo: MaLyDo | null;
  ghiChu: string | null;
  quyen: string | null;
  truLuot: number;
  nguoiThaoTac: string | null;
  khachId: string | null;
  khachTen: string | null;
  khachMa: string | null;
}

export interface HoSoVaoCua {
  id: string;
  maKhach: string | null;
  maHoiVien: string | null;
  hoTen: string;
  sdt: string | null;
  namSinh: number | null;
  anh: string | null;
  biChan: boolean;
  goi: GoiKhach[];
  quyen: QuyenVaoCua[];
  quyenDeXuat: string | null;
  maLyDo: MaLyDo | null;
  lyDo: string | null;
  vuaVao: Luot | null;
  ganDay: Luot[];
}

export interface KetQuaVaoCua {
  ketQua: 'cho-vao' | 'tu-choi' | 'trung';
  maLyDo: MaLyDo | null;
  lyDo: string | null;
  luot: Luot | null;
  quyen: string | null;
  truLuot: number;
  conLai: number | null;
  lichPtCheckIn: string | null;
  /** 03/11 — cho vào nhưng có cảnh báo (kỳ trả góp quá hạn). */
  canhBao?: string | null;
}

export type LocLuot = 'tat-ca' | 'vao' | 'tu-choi' | 'ngoai-le';

/** Một trang lượt trong ngày + số lượt vào / bị từ chối CẢ NGÀY (không theo bộ lọc). */
export interface TrangLuot {
  items: Luot[];
  page: number;
  pageSize: number;
  total: number;
  totalPages: number;
  soVao: number;
  soTuChoi: number;
}

/** Mã QR vào cửa vừa cấp. `ma` chỉ có ở lần cấp này — backend chỉ giữ bản băm. */
export interface MaQrVaoCua {
  ma: string;
  capLuc: string;
  hetHanLuc: string;
}

/** Khách đang có mã QR còn dùng được không. `coGoi` = có gói đang dùng (chưa có thì chưa cấp được). */
export interface TrangThaiMaQr {
  coMa: boolean;
  capLuc?: string | null;
  hetHanLuc?: string | null;
  coGoi: boolean;
}
