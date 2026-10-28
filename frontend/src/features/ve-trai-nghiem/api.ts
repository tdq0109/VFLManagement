import { api } from '@/lib/api';
import type { LeadChiTiet } from '@/features/lead/types';
import type { KetQuaVaoCua, LoaiVe, PhuongThucThuVe, VeTraiNghiem } from './types';

/* Nơi duy nhất biết đường dẫn endpoint của vé trải nghiệm.

     VeTraiNghiemController  @RequestMapping("/api/v1/ve-trai-nghiem")
     LeadFlowController      POST/GET /api/v1/lead/{id}/ve-trai-nghiem  (cấp vé từ Lead) */

const BASE = '/v1/ve-trai-nghiem';

/** Khoá chống lặp cho một lần thu: giữ nguyên khi bấm lại để backend không thu hai lần. */
export function khoaChongLap(): string {
  return globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

export const veTraiNghiemApi = {
  loaiVe(params: { khachHangId?: string; locationId?: string }): Promise<LoaiVe[]> {
    return api.get<LoaiVe[]>(`${BASE}/loai`, { query: params });
  },

  cuaLead(leadId: string): Promise<VeTraiNghiem[]> {
    return api.get<VeTraiNghiem[]>(`/v1/lead/${leadId}/ve-trai-nghiem`);
  },

  capTuLead(leadId: string, input: { sanPhamId: string; locationId?: string }): Promise<LeadChiTiet> {
    return api.post<LeadChiTiet>(`/v1/lead/${leadId}/ve-trai-nghiem`, input);
  },

  vaoCua(id: string, locationId: string): Promise<KetQuaVaoCua> {
    return api.post<KetQuaVaoCua>(`${BASE}/${id}/vao-cua`, { locationId });
  },

  huy(id: string, lyDo: string): Promise<VeTraiNghiem> {
    return api.post<VeTraiNghiem>(`${BASE}/${id}/huy`, { lyDo });
  },

  thuTien(id: string, input: { phuongThuc: PhuongThucThuVe; maThamChieu?: string }, khoa: string): Promise<VeTraiNghiem> {
    return api.post<VeTraiNghiem>(`${BASE}/${id}/thu-tien`, input, { headers: { 'Idempotency-Key': khoa } });
  },
};
