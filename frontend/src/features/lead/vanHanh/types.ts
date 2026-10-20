import type { KetQuaTapThu, LeadStage, LoaiTapThu, TrangThaiTapThu } from '../types';

/* Dữ liệu các màn vận hành CRM — khớp từng field với
   VLF_CRM_Backend/.../dto/lead/VanHanhViews.java (LeadVanHanhController, /api/v1/lead/...). */

export type LoaiLich = 'hen' | 'tap-thu';

/** consultation_appointments.status */
export type TrangThaiHen = 'scheduled' | 'arrived' | 'completed' | 'no_show' | 'cancelled' | 'rescheduled';

/** Một mục trên lịch: lịch hẹn tư vấn hoặc buổi tập thử. */
export interface MucLich {
  id: string;
  loai: LoaiLich;
  leadId: string;
  stage: LeadStage;
  khachTen: string;
  soDienThoai?: string;
  maKhach?: string;
  locationId: string;
  locationTen: string;
  batDau: string;
  ketThuc: string;
  /** hen: nhân viên tư vấn; tap-thu: HLV */
  nhanVienId?: string;
  nhanVienTen?: string;
  trangThai: TrangThaiHen | TrangThaiTapThu;
  ghiChu?: string;
  maTapThu?: string;
  loaiTapThu?: LoaiTapThu;
  ketQuaTapThu?: KetQuaTapThu;
  buoiSo?: number;
  /** Là lịch hẹn / buổi tập thử mới nhất của lead — lệnh ghi kết quả chỉ nhận bản mới nhất. */
  laMoiNhat: boolean;
  /** Còn chờ kết quả và ghi được ngay. */
  choKetQua: boolean;
  /** Bấm "Khách đến" được (lịch hẹn, lead còn chuyển sang Đã lên CLB được). */
  denDuoc: boolean;
}

export interface LichParams {
  tuNgay: string;
  denNgay: string;
  locationId?: string;
  nhanVienId?: string;
  loai?: LoaiLich;
}

export interface LuotDenNgay {
  id: string;
  leadId?: string;
  stage?: LeadStage;
  khachTen: string;
  soDienThoai?: string;
  maKhach?: string;
  locationId: string;
  locationTen: string;
  denLuc: string;
  leTanTen?: string;
  saleTen?: string;
  ptTen?: string;
  ghiChu?: string;
}

export interface LeTanNgay {
  /** yyyy-MM-dd */
  ngay: string;
  duKien: MucLich[];
  daDen: LuotDenNgay[];
}

export type LocTapThu = TrangThaiTapThu | 'cho-ket-qua';

export interface TapThuParams {
  tuNgay: string;
  denNgay: string;
  locationId?: string;
  trangThai?: LocTapThu;
  loai?: LoaiTapThu;
}

export interface DanhSachTapThu {
  items: MucLich[];
  /** Đếm TRƯỚC khi lọc trạng thái. */
  demTheoTrangThai: Record<LocTapThu, number>;
}

export type LoaiSla = 'chua-giao' | 'chua-lien-he' | 'qua-han-cham-soc' | 'hen-chua-cap-nhat' | 'tap-thu-chua-ket-qua';

export const LOAI_SLA: readonly LoaiSla[] = [
  'chua-giao',
  'chua-lien-he',
  'qua-han-cham-soc',
  'hen-chua-cap-nhat',
  'tap-thu-chua-ket-qua',
];

export interface NguongSla {
  loai: LoaiSla;
  phut: number;
  phutMacDinh: number;
  /** Chưa cấu hình, đang dùng mặc định. */
  macDinh: boolean;
  /** CLB của quy tắc đang áp dụng; trống = quy tắc chung. */
  locationId?: string;
}

export interface CanhBaoSla {
  loai: LoaiSla;
  leadId: string;
  stage: LeadStage;
  khachTen: string;
  soDienThoai?: string;
  maKhach?: string;
  locationId?: string;
  locationTen?: string;
  saleId?: string;
  saleTen?: string;
  nguonTen?: string;
  mocLuc: string;
  hanLuc: string;
  nguongPhut: number;
  quaPhut: number;
  mucDo: 'warning' | 'critical';
}

export interface BangSla {
  luc: string;
  nguong: NguongSla[];
  items: CanhBaoSla[];
  demTheoLoai: Record<LoaiSla, number>;
  nghiemTrong: number;
  biCat: boolean;
}

export interface DatNguongSlaInput {
  loai: LoaiSla;
  locationId?: string;
  /** null / 0 = bỏ cấu hình, quay về ngưỡng chung hoặc mặc định. */
  phut: number | null;
}
