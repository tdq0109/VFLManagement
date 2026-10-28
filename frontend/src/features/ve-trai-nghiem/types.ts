import type { Vnd } from '@/lib/api/types';

/* VÉ TRẢI NGHIỆM (CRM-08, QĐ9 họp 15/10/2026) — khớp
   crm/src/main/java/vn/vfl/crm/dto/trial/VeTraiNghiemDtos.java.

   Mỗi loại vé là một sản phẩm loại `ve-trai-nghiem`, cấu hình: dịch vụ (MBS vào
   cửa; PT / lớp đặt buổi thử có lịch), cách tính (theo buổi / theo ngày), giá
   0đ hoặc có phí, số lần mỗi khách được nhận. Vé có phí sinh đơn và chỉ dùng
   được sau khi thu đủ.

   Thời điểm là chuỗi giờ VN "yyyy-MM-dd HH:mm" do backend định dạng sẵn. */

export type DichVuVe = 'mbs' | 'pt' | 'class';
export type CachTinhVe = 'theo-buoi' | 'theo-ngay';
export type TinhTuVe = 'ngay-cap' | 'lan-dau';

export type TrangThaiVe = 'cho-thu-tien' | 'con-hieu-luc' | 'da-dung-het' | 'het-han' | 'da-huy';

export const TRANG_THAI_VE_TONE: Record<TrangThaiVe, 'ok' | 'warn' | 'bad' | 'default'> = {
  'cho-thu-tien': 'warn',
  'con-hieu-luc': 'ok',
  'da-dung-het': 'default',
  'het-han': 'default',
  'da-huy': 'bad',
};

export interface LoaiVe {
  sanPhamId: string;
  ten: string;
  dichVu: DichVuVe;
  cachTinh: CachTinhVe;
  soBuoi?: number;
  soNgay?: number;
  tinhTu?: TinhTuVe;
  hanDung?: number;
  /** Đã gồm thuế. 0 = vé tặng. */
  gia: Vnd;
  gioiHanMoiKhach: number;
  /** Chỉ khi hỏi theo một khách. */
  daNhan?: number;
  conNhanDuoc?: boolean;
  locationIds: string[];
}

export interface LuotDungVe {
  luc: string;
  loai: 'vao-cua' | 'buoi-thu';
  locationTen: string;
  truBuoi: number;
}

export interface VeTraiNghiem {
  id: string;
  ma: string;
  sanPhamId: string;
  tenLoai: string;
  dichVu: DichVuVe;
  cachTinh: CachTinhVe;
  soBuoi?: number;
  daDung: number;
  conLai?: number;
  soNgay?: number;
  tinhTu?: TinhTuVe;
  trangThai: TrangThaiVe;
  khachHangId: string;
  leadId?: string;
  locationId: string;
  locationTen: string;
  ngayCap: string;
  nguoiCap?: string;
  /** Hết hạn từ thời điểm này. Vé "từ lần dùng đầu" chưa dùng: hạn kích hoạt. */
  hanDen?: string;
  lanDauDung?: string;
  gia: Vnd;
  donId?: string;
  maDon?: string;
  conPhaiThu: Vnd;
  lyDoHuy?: string;
  lichSu: LuotDungVe[];
}

export interface KetQuaVaoCua {
  ve: VeTraiNghiem;
  truBuoi: number;
  vaoLaiTrongNgay: boolean;
}

/** Cùng mã với backend: cash | bank_transfer | card | other. */
export type PhuongThucThuVe = 'cash' | 'bank_transfer' | 'card';
export const PHUONG_THUC_THU_VE: PhuongThucThuVe[] = ['cash', 'bank_transfer', 'card'];
