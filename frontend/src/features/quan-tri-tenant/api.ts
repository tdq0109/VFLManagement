import { api } from '@/lib/api';
import type { BoLocTenant, DanhSachTenant, KetQuaXoa, SuaTenantInput, TaoTenantInput, TenantChiTiet, TrangThaiTenant } from './types';

/* Nơi duy nhất biết endpoint /quan-tri/tenant (TenantAdminController.java). */

const BASE = '/v1/quan-tri/tenant';

export const tenantApi = {
  danhSach: (loc: BoLocTenant): Promise<DanhSachTenant> =>
    api.get(BASE, { query: { q: loc.q || null, loc: loc.loc || null, page: loc.page ?? null, pageSize: loc.pageSize ?? null } }),
  chiTiet: (id: string): Promise<TenantChiTiet> => api.get(`${BASE}/${id}`),
  tao: (input: TaoTenantInput): Promise<TenantChiTiet> => api.post(BASE, input),
  sua: (id: string, input: SuaTenantInput): Promise<TenantChiTiet> => api.put(`${BASE}/${id}`, input),
  doiTrangThai: (id: string, trangThai: TrangThaiTenant): Promise<TenantChiTiet> =>
    api.post(`${BASE}/${id}/trang-thai`, { trangThai }),
  datLaiMatKhau: (id: string, taiKhoanId: string, matKhau: string): Promise<void> =>
    api.post(`${BASE}/${id}/dat-lai-mat-khau`, { taiKhoanId, matKhau }),
  xoaDuLieu: (id: string, ma: string): Promise<KetQuaXoa> => api.post(`${BASE}/${id}/xoa-du-lieu`, { ma }),
  xoa: (id: string, ma: string): Promise<KetQuaXoa> => api.post(`${BASE}/${id}/xoa`, { ma }),
};
