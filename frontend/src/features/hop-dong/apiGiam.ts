import { api } from '@/lib/api';

/* Duyệt giảm tay vượt hạn mức (ORD-01, RV-T25) — đợt C.
   Đối chiếu: crm controller/sales/DuyetGiamTayController.java, dto/sales/GiamTayViews.java.
   Các endpoint này trả THẲNG (không bọc ApiResponse), cùng quy ước với /v1/contracts. */

/** Trạng thái yêu cầu — từ vựng đợt C (TuVungDotC). */
export type TrangThaiDuyetGiam = 'cho-duyet' | 'da-duyet' | 'tu-choi' | 'da-huy';

/** Tình trạng chặn chốt bán của một hợp đồng (khớp HopDong.duyetGiamTay). */
export type TinhTrangGiamTay = 'khong-can' | 'cho-duyet' | 'da-duyet' | 'tu-choi';

/** L1 = Quản lý CLB hoặc Ban điều hành duyệt. L2 (chỉ Ban điều hành) chỉ còn ở yêu cầu lập trước 03/12/2026. */
export type CapDuyetGiam = 'L1' | 'L2';

export interface NguoiRutGon {
  id: string;
  ten: string;
}

export interface YeuCauDuyetGiam {
  id: string;
  hopDongId?: string;
  maHopDong?: string;
  donHangId: string;
  khachTen?: string;
  locationId: string;
  locationTen?: string;
  /** Tổng giá niêm yết của đơn — mẫu số của tyLe. VND. */
  giaNiemYet: number;
  soTienGiam: number;
  /** 0..1 — total discount rate (manual + others) since 03/12/2026; manual alone before. */
  tyLe: number;
  /** Khuyến mại + voucher đã áp trước giảm tay. */
  giamKhac: number;
  cap: CapDuyetGiam;
  lyDo: string;
  trangThai: TrangThaiDuyetGiam;
  nguoiLap: NguoiRutGon;
  luc: string;
  nguoiDuyet?: NguoiRutGon;
  lucDuyet?: string;
  ghiChu?: string;
  /** Người đang xem duyệt / từ chối được (đúng cấp, còn chờ; người lập cũng duyệt được, có ghi nhật ký). */
  duocDuyet: boolean;
  /** Người đang xem là người lập và yêu cầu còn chờ. */
  duocRut: boolean;
  /** Khớp báo giá hiện tại; false = báo giá đã sửa sau khi lập yêu cầu. */
  conHieuLuc: boolean;
}

export interface DuyetGiamCuaHopDong {
  tinhTrang: TinhTrangGiamTay;
  yeuCau?: YeuCauDuyetGiam;
}

export interface DuyetGiamListParams {
  locationId?: string;
  /** Bỏ trống = cho-duyet. */
  trangThai?: TrangThaiDuyetGiam | 'tat-ca';
}

export const duyetGiamApi = {
  list(params: DuyetGiamListParams): Promise<YeuCauDuyetGiam[]> {
    return api.get('/v1/duyet-giam', { query: { ...params } });
  },
  cuaHopDong(hopDongId: string): Promise<DuyetGiamCuaHopDong> {
    return api.get(`/v1/contracts/${hopDongId}/duyet-giam`);
  },
  duyet(id: string, ghiChu?: string): Promise<YeuCauDuyetGiam> {
    return api.post(`/v1/duyet-giam/${id}/duyet`, { ghiChu });
  },
  /** Từ chối bắt buộc ghi chú — backend trả 400 REASON_REQUIRED khi trống. */
  tuChoi(id: string, ghiChu: string): Promise<YeuCauDuyetGiam> {
    return api.post(`/v1/duyet-giam/${id}/tu-choi`, { ghiChu });
  },
  rut(id: string): Promise<YeuCauDuyetGiam> {
    return api.post(`/v1/duyet-giam/${id}/rut`, {});
  },
};
