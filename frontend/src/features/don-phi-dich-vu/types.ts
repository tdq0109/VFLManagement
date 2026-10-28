import type { Vnd } from '@/lib/api/types';

/* ĐƠN PHÍ DỊCH VỤ (ORD-06) — khớp crm/.../dto/sales/DonPhiDichVuDtos.java.

   Đơn chỉ gồm sản phẩm loại Phí dịch vụ (phí tạm khóa, phí chuyển nhượng, phí
   làm lại thẻ…). Không sinh gói, không cần hợp đồng (BR-51). Tạo xong là Đã
   chốt; thu tiền một nút, cần quyền xác nhận thanh toán tại CLB. */

export type TrangThaiDonPhi = 'da-chot' | 'da-huy';
export type ThanhToanDonPhi = 'chua-thu' | 'thu-mot-phan' | 'da-thu-du';

export interface DongDonPhi {
  sanPhamId: string;
  ten: string;
  soLuong: number;
  donGia: Vnd;
  thanhTien: Vnd;
}

export interface PhieuThuDonPhi {
  soPhieu: string;
  soTien: Vnd;
  phuongThuc: string;
  luc: string;
}

export interface DonPhi {
  id: string;
  maDon: string;
  trangThai: TrangThaiDonPhi;
  thanhToan: ThanhToanDonPhi;
  khachHangId: string;
  khachHangTen: string;
  khachHangSdt?: string;
  locationId: string;
  locationTen: string;
  yeuCauId?: string;
  loaiYeuCau?: string;
  ghiChu?: string;
  ngayTao: string;
  dong: DongDonPhi[];
  tongTien: Vnd;
  daThu: Vnd;
  conLai: Vnd;
  phieuThu: PhieuThuDonPhi[];
}

export interface TaoDonPhiInput {
  khachHangId: string;
  locationId: string;
  /** Yêu cầu thay đổi gói đã duyệt — tùy chọn. */
  yeuCauId?: string;
  ghiChu?: string;
  dong: { sanPhamId: string; soLuong: number }[];
}

export type PhuongThucThu = 'cash' | 'bank_transfer' | 'card';
export const PHUONG_THUC_THU: PhuongThucThu[] = ['cash', 'bank_transfer', 'card'];

export interface KetQuaThuDonPhi {
  don: DonPhi;
  soPhieu: string;
  soTien: Vnd;
  idempotentReplay: boolean;
}
