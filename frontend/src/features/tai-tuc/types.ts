/* RPT-07 — Gói sắp hết hạn & tái tục (REN-01…03, QĐ11). Khớp `GoiSapHetHanService.Dong`. */

export type LoaiGoiTaiTuc = 'mbs' | 'pt';

export interface GoiSapHetHan {
  membershipId: string;
  maGoi: string;
  khachHangId: string;
  khachHangTen: string;
  khachHangSdt?: string | null;
  sanPham: string;
  loai: LoaiGoiTaiTuc;
  trangThai: string;
  /** yyyy-MM-dd, giờ CLB. */
  hetHan?: string | null;
  conNgay?: number | null;
  conBuoi?: number | null;
  locationId: string;
  locationTen: string;
  /** Lead tái tục đang mở (JOB-04 tạo ở mốc 30 ngày / còn 3 buổi). */
  leadId?: string | null;
  leadStage?: string | null;
  saleTen?: string | null;
}

export interface KetQuaQuet {
  leadMoi: number;
  viecNhac: number;
}
