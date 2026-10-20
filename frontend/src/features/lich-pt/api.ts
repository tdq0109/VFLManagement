import { api } from '@/lib/api';
import type {
  BuoiPt,
  CauHinhPt,
  DanhMucPt,
  DatCauHinhInput,
  DatLichInput,
  DoiLichInput,
  GoiParams,
  GoiPt,
  KetQuaKhungTrong,
  KhungTrongParams,
  LichParams,
  LichPt,
  LichSuGoi,
  OverrideInput,
} from './types';

/* Nơi duy nhất biết endpoint của cụm Lịch PT (backend Spring: /api/v1/lich-pt). */

const BASE = '/v1/lich-pt';

export const lichPtApi = {
  danhMuc: (locationId?: string): Promise<DanhMucPt> => api.get(`${BASE}/danh-muc`, { query: { locationId } }),
  lich: (p: LichParams): Promise<LichPt> =>
    api.get(`${BASE}/lich`, { query: { tuNgay: p.tuNgay, denNgay: p.denNgay, locationId: p.locationId, hlvId: p.hlvId } }),
  khungTrong: (p: KhungTrongParams): Promise<KetQuaKhungTrong> =>
    api.get(`${BASE}/khung-trong`, {
      query: { locationId: p.locationId, hlvId: p.hlvId, tuNgay: p.tuNgay, denNgay: p.denNgay, thoiLuong: p.thoiLuong },
    }),
  goi: (p: GoiParams): Promise<GoiPt[]> =>
    api.get(`${BASE}/goi`, { query: { locationId: p.locationId, search: p.search, hlvId: p.hlvId, tatCa: p.tatCa } }),
  lichSuGoi: (entitlementId: string, participantId?: string): Promise<LichSuGoi> =>
    api.get(`${BASE}/goi/${entitlementId}`, { query: { participantId } }),

  datLich: (input: DatLichInput): Promise<BuoiPt> => api.post(`${BASE}/buoi`, input),
  xacNhan: (id: string): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/xac-nhan`),
  doiLich: (id: string, input: DoiLichInput): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/doi-lich`, input),
  huy: (id: string, ghiChu: string): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/huy`, { ghiChu }),
  checkIn: (id: string): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/check-in`),
  hoanThanh: (id: string, ghiChu?: string): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/hoan-thanh`, { ghiChu }),
  vang: (id: string, ghiChu?: string): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/vang`, { ghiChu }),
  override: (id: string, input: OverrideInput): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/override`, input),
  datCauHinh: (input: DatCauHinhInput): Promise<CauHinhPt> => api.put(`${BASE}/cau-hinh`, input),
};
