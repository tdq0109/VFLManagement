import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import type {
  BoPhanInput,
  DanhMucNhanVien,
  HangLoatInput,
  KetQuaHangLoat,
  DoiViTriInput,
  DoiVaiTroInput,
  NhanVien,
  NhanVienInput,
  NhanVienListParams,
  NhanVienStatus,
} from './types';
import type { LuongInput, LuongNhanVien } from './nhanSuTypes';

/* Nơi duy nhất biết đường dẫn endpoint của nhóm Nhân viên. */

/* Màn Nhân sự dùng NhanVienController (/api/v1/nhan-vien) của nhánh tdq0109 — danh bạ, bộ phận,
   vị trí, CCCD, lương. EmployeeController (/api/v1/employees) vẫn còn cho các luồng cũ. */
const BASE = '/v1/nhan-vien';

export const nhanVienApi = {
  list(params: NhanVienListParams): Promise<Paged<NhanVien>> {
    return api.get<Paged<NhanVien>>(BASE, {
      query: {
        page: params.page,
        pageSize: params.pageSize,
        search: params.search,
        vaiTro: params.vaiTro,
        trangThai: params.trangThai,
        locationId: params.locationId,
        boPhanId: params.boPhanId,
      },
    });
  },

  detail(id: string): Promise<NhanVien> {
    return api.get<NhanVien>(`${BASE}/${id}`);
  },

  create(input: NhanVienInput): Promise<NhanVien> {
    return api.post<NhanVien>(BASE, input);
  },

  update(id: string, input: NhanVienInput): Promise<NhanVien> {
    return api.put<NhanVien>(`${BASE}/${id}`, input);
  },

  /** Endpoint riêng: backend kiểm tra cấp bậc người gán so với vai trò được gán. */
  doiVaiTro(id: string, input: DoiVaiTroInput): Promise<NhanVien> {
    return api.patch<NhanVien>(`${BASE}/${id}/vai-tro`, input);
  },

  doiTrangThai(id: string, trangThai: NhanVienStatus): Promise<NhanVien> {
    return api.patch<NhanVien>(`${BASE}/${id}/trang-thai`, { trangThai });
  },

  /** Thay các vị trí công việc tại CLB (Sale, PT…). */
  doiViTri(id: string, input: DoiViTriInput): Promise<NhanVien> {
    return api.put<NhanVien>(`${BASE}/${id}/vi-tri`, input);
  },

  danhMuc(): Promise<DanhMucNhanVien> {
    return api.get<DanhMucNhanVien>(`${BASE}/danh-muc`);
  },

  /** Chuyển CLB / ngừng / kích hoạt nhiều người; người ngoài quyền bị bỏ qua kèm lý do. */
  hangLoat(input: HangLoatInput): Promise<KetQuaHangLoat> {
    return api.post<KetQuaHangLoat>(`${BASE}/hang-loat`, input);
  },

  taoBoPhan(input: BoPhanInput): Promise<DanhMucNhanVien> {
    return api.post<DanhMucNhanVien>(`${BASE}/bo-phan`, input);
  },

  suaBoPhan(id: string, input: BoPhanInput): Promise<DanhMucNhanVien> {
    return api.put<DanhMucNhanVien>(`${BASE}/bo-phan/${id}`, input);
  },

  /** Số CCCD đầy đủ — backend ghi nhật ký mỗi lần xem. */
  cccd(id: string): Promise<{ cccd?: string }> {
    return api.get<{ cccd?: string }>(`${BASE}/${id}/cccd`);
  },

  luong(id: string): Promise<LuongNhanVien> {
    return api.get<LuongNhanVien>(`${BASE}/${id}/luong`);
  },

  datLuong(id: string, input: LuongInput): Promise<LuongNhanVien> {
    return api.put<LuongNhanVien>(`${BASE}/${id}/luong`, input);
  },
};
