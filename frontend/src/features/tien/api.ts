import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import type {
  BienNhan,
  BoLocHoan,
  ChiHoanInput,
  CongNoDon,
  CongNoKhach,
  LapYeuCauHoanInput,
  PhieuThuHoanDuoc,
  YeuCauHoan,
} from './types';

/* Nơi duy nhất biết đường dẫn endpoint của nhóm Tiền đợt C. Backend: TienController
   (/api/v1/payments/{id}/bien-nhan, /api/v1/cong-no, /api/v1/refund-requests). JSON trần. */

export const tienApi = {
  /* ── Biên nhận ── */
  bienNhan(phieuThuId: string): Promise<BienNhan> {
    return api.get<BienNhan>(`/v1/payments/${phieuThuId}/bien-nhan`);
  },
  /** In / in lại: đếm lần in; lần 2 trở đi trả banSao = true. */
  inBienNhan(phieuThuId: string): Promise<BienNhan> {
    return api.post<BienNhan>(`/v1/payments/${phieuThuId}/bien-nhan/in`, {});
  },
  /** PDF A5 — không tăng số lần in. */
  pdfBienNhan(phieuThuId: string): Promise<Blob> {
    return api.getBlob(`/v1/payments/${phieuThuId}/bien-nhan/pdf`);
  },

  /* ── Công nợ ── */
  congNoHopDong(hopDongId: string): Promise<CongNoDon> {
    return api.get<CongNoDon>(`/v1/cong-no/hop-dong/${hopDongId}`);
  },
  congNoKhach(khachHangId: string): Promise<CongNoKhach> {
    return api.get<CongNoKhach>(`/v1/cong-no/khach-hang/${khachHangId}`);
  },

  /* ── Hoàn tiền ── */
  danhSachHoan(loc: BoLocHoan): Promise<Paged<YeuCauHoan>> {
    return api.get<Paged<YeuCauHoan>>('/v1/refund-requests', {
      query: {
        locationId: loc.locationId ?? null,
        trangThai: loc.trangThai,
        orderId: loc.orderId ?? null,
        changeRequestId: loc.changeRequestId ?? null,
        page: loc.page ?? null,
        pageSize: loc.pageSize ?? null,
      },
    });
  },
  phieuThuGoc(orderId: string): Promise<PhieuThuHoanDuoc[]> {
    return api.get<PhieuThuHoanDuoc[]>('/v1/refund-requests/phieu-thu-goc', { query: { orderId } });
  },
  lapHoan(input: LapYeuCauHoanInput): Promise<YeuCauHoan> {
    return api.post<YeuCauHoan>('/v1/refund-requests', input);
  },
  duyetHoan(id: string, ghiChu?: string): Promise<YeuCauHoan> {
    return api.post<YeuCauHoan>(`/v1/refund-requests/${id}/duyet`, { ghiChu: ghiChu ?? null });
  },
  tuChoiHoan(id: string, ghiChu: string): Promise<YeuCauHoan> {
    return api.post<YeuCauHoan>(`/v1/refund-requests/${id}/tu-choi`, { ghiChu });
  },
  rutHoan(id: string): Promise<YeuCauHoan> {
    return api.post<YeuCauHoan>(`/v1/refund-requests/${id}/rut`, {});
  },
  chiHoan(id: string, input: ChiHoanInput): Promise<YeuCauHoan> {
    return api.post<YeuCauHoan>(`/v1/refund-requests/${id}/chi`, input);
  },
};
