import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import type { BoLocLop, BuoiLop, DangKyLop, DanhMucLop, HlvLop, HoiVienChon, Lop, LuuLopInput, Studio } from './types';

/* Nơi duy nhất biết đường dẫn của Lớp nhóm. Backend: LopNhomController (/api/v1/lop-nhom). */

const BASE = '/v1/lop-nhom';

export const lopNhomApi = {
  danhMuc: (): Promise<DanhMucLop[]> => api.get<DanhMucLop[]>(`${BASE}/danh-muc`),
  taoDanhMuc: (ten: string): Promise<DanhMucLop> => api.post<DanhMucLop>(`${BASE}/danh-muc`, { ten }),
  suaDanhMuc: (id: string, ten: string, dangDung: boolean): Promise<DanhMucLop> =>
    api.patch<DanhMucLop>(`${BASE}/danh-muc/${id}`, { ten, dangDung }),
  studio: (locationId: string, tatCa = false): Promise<Studio[]> =>
    api.get<Studio[]>(`${BASE}/studio`, { query: { locationId, ...(tatCa ? { tatCa: true } : {}) } }),
  updateStudio: (id: string, input: { ten?: string; sucChua?: number; dangDung?: boolean }): Promise<Studio> =>
    api.patch<Studio>(`${BASE}/studio/${id}`, input),
  taoStudio: (input: { locationId: string; ten: string; ma?: string; sucChua?: number }): Promise<Studio> =>
    api.post<Studio>(`${BASE}/studio`, input),
  hlv: (locationId: string): Promise<HlvLop[]> => api.get<HlvLop[]>(`${BASE}/hlv`, { query: { locationId } }),
  lop: (loc: BoLocLop): Promise<Paged<Lop>> =>
    api.get<Paged<Lop>>(`${BASE}/lop`, {
      query: {
        locationId: loc.locationId ?? null,
        danhMucId: loc.danhMucId ?? null,
        trangThai: loc.trangThai ?? null,
        q: loc.q ?? null,
        page: loc.page ?? null,
        pageSize: loc.pageSize ?? null,
      },
    }),
  taoLop: (input: LuuLopInput): Promise<Lop> => api.post<Lop>(`${BASE}/lop`, input),
  suaLop: (id: string, input: LuuLopInput): Promise<Lop> => api.put<Lop>(`${BASE}/lop/${id}`, input),
  ngungLop: (id: string, lyDo: string): Promise<Lop> => api.post<Lop>(`${BASE}/lop/${id}/ngung`, { lyDo }),
  buoi: (loc: { locationId?: string; tuNgay: string; denNgay: string; lopId?: string }): Promise<BuoiLop[]> =>
    api.get<BuoiLop[]>(`${BASE}/buoi`, {
      query: { locationId: loc.locationId ?? null, tuNgay: loc.tuNgay, denNgay: loc.denNgay, lopId: loc.lopId ?? null },
    }),
  suaBuoi: (id: string, input: { batDau?: string; thoiLuongPhut?: number; hlvId?: string; studioId?: string }): Promise<BuoiLop> =>
    api.patch<BuoiLop>(`${BASE}/buoi/${id}`, input),
  huyBuoi: (id: string, lyDo: string): Promise<BuoiLop> => api.post<BuoiLop>(`${BASE}/buoi/${id}/huy`, { lyDo }),
  hoiVien: (locationId: string, q: string): Promise<HoiVienChon[]> =>
    api.get<HoiVienChon[]>(`${BASE}/hoi-vien`, { query: { locationId, q: q || null } }),
  dangKy: (lopId: string): Promise<DangKyLop[]> => api.get<DangKyLop[]>(`${BASE}/lop/${lopId}/dang-ky`),
  taoDangKy: (lopId: string, khachId: string): Promise<DangKyLop> =>
    api.post<DangKyLop>(`${BASE}/lop/${lopId}/dang-ky`, { khachId }),
  dangKyBuoi: (buoiId: string): Promise<DangKyLop[]> => api.get<DangKyLop[]>(`${BASE}/buoi/${buoiId}/dang-ky`),
  taoDangKyBuoi: (buoiId: string, khachId: string): Promise<DangKyLop> =>
    api.post<DangKyLop>(`${BASE}/buoi/${buoiId}/dang-ky`, { khachId }),
  huyDangKy: (id: string, lyDo?: string): Promise<DangKyLop> =>
    api.post<DangKyLop>(`${BASE}/dang-ky/${id}/huy`, { lyDo: lyDo ?? null }),
};
