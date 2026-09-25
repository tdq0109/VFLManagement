import { api } from '@/lib/api';
import type {
  BangBhxh,
  BangHoaHong,
  BangLuongCoBan,
  BangLuongLop,
  CaiDatHr,
  CaiDatHrInput,
  CongBuInput,
  DangKyOffInput,
  DanhSachPhieu,
  DanhSachProSkill,
  DonGiaInput,
  DongHlv,
  DongPhieu,
  DonNghi,
  DonNghiParams,
  DonPhepInput,
  KetQuaDangKyOff,
  LuongParams,
  PhieuLuong,
  PhieuLuongInput,
  ProSkill,
  ProSkillInput,
  QuyetDinhInput,
  SoCongBu,
  SoDuCongBu,
  SoDuNghi,
} from './nhanSuTypes';

/* Nơi duy nhất biết endpoint /nhan-su (NhanSuController.java). */

const BASE = '/v1/nhan-su';

export const nhanSuApi = {
  /* Cài đặt */
  caiDat: (): Promise<CaiDatHr> => api.get(`${BASE}/cai-dat`),
  luuCaiDat: (input: CaiDatHrInput): Promise<CaiDatHr> => api.put(`${BASE}/cai-dat`, input),

  /* Nghỉ phép & OFF */
  choDuyet: (): Promise<DonNghi[]> => api.get(`${BASE}/nghi/cho-duyet`),
  donNghi: (p: DonNghiParams): Promise<DonNghi[]> =>
    api.get(`${BASE}/nghi`, {
      query: { nhanVienId: p.nhanVienId, tuNgay: p.tuNgay, denNgay: p.denNgay, trangThai: p.trangThai, locationId: p.locationId },
    }),
  soDuNghi: (nhanVienId?: string): Promise<SoDuNghi> => api.get(`${BASE}/nghi/so-du`, { query: { nhanVienId } }),
  dangKyOff: (input: DangKyOffInput): Promise<KetQuaDangKyOff> => api.post(`${BASE}/nghi/off`, input),
  taoDonPhep: (input: DonPhepInput): Promise<DonNghi> => api.post(`${BASE}/nghi/phep`, input),
  quyetDinh: (id: string, input: QuyetDinhInput): Promise<DonNghi> => api.post(`${BASE}/nghi/${id}/quyet-dinh`, input),
  huyDon: (id: string): Promise<DonNghi> => api.post(`${BASE}/nghi/${id}/huy`),

  /* Công bù */
  tongHopCongBu: (locationId?: string): Promise<SoDuCongBu[]> => api.get(`${BASE}/cong-bu`, { query: { locationId } }),
  soCongBu: (nhanVienId: string): Promise<SoCongBu> => api.get(`${BASE}/cong-bu/${nhanVienId}`),
  ghiCongBu: (input: CongBuInput): Promise<SoCongBu> => api.post(`${BASE}/cong-bu`, input),
  xoaCongBu: (id: string): Promise<SoCongBu> => api.delete(`${BASE}/cong-bu/dong/${id}`),

  /* Bảng lương */
  bhxh: (locationId?: string): Promise<BangBhxh> => api.get(`${BASE}/luong/bhxh`, { query: { locationId } }),
  luongCoBan: (p: LuongParams): Promise<BangLuongCoBan> =>
    api.get(`${BASE}/luong/co-ban`, { query: { thang: p.thang, locationId: p.locationId } }),
  hoaHong: (p: LuongParams): Promise<BangHoaHong> =>
    api.get(`${BASE}/luong/hoa-hong`, { query: { thang: p.thang, locationId: p.locationId } }),
  luongLop: (p: LuongParams): Promise<BangLuongLop> =>
    api.get(`${BASE}/luong/lop`, { query: { thang: p.thang, locationId: p.locationId } }),
  datDonGia: (nhanVienId: string, input: DonGiaInput): Promise<DongHlv> =>
    api.put(`${BASE}/luong/don-gia/${nhanVienId}`, input),

  /* Phiếu lương */
  danhSachPhieu: (ky: string): Promise<DanhSachPhieu> => api.get(`${BASE}/phieu-luong`, { query: { ky } }),
  goiYPhieu: (nhanVienId: string, ky: string): Promise<DongPhieu[]> =>
    api.get(`${BASE}/phieu-luong/goi-y`, { query: { nhanVienId, ky } }),
  phieuCuaToi: (): Promise<PhieuLuong[]> => api.get(`${BASE}/phieu-luong/cua-toi`),
  chiTietPhieu: (id: string): Promise<PhieuLuong> => api.get(`${BASE}/phieu-luong/${id}`),
  taoPhieu: (input: PhieuLuongInput): Promise<PhieuLuong> => api.post(`${BASE}/phieu-luong`, input),
  suaPhieu: (id: string, input: PhieuLuongInput): Promise<PhieuLuong> => api.put(`${BASE}/phieu-luong/${id}`, input),
  xoaPhieu: (id: string): Promise<void> => api.delete(`${BASE}/phieu-luong/${id}`),
  phatHanhPhieu: (id: string): Promise<PhieuLuong> => api.post(`${BASE}/phieu-luong/${id}/phat-hanh`),

  /* Pro Skill */
  proSkill: (locationId?: string): Promise<DanhSachProSkill> => api.get(`${BASE}/pro-skill`, { query: { locationId } }),
  proSkillCua: (nhanVienId: string): Promise<ProSkill> => api.get(`${BASE}/pro-skill/${nhanVienId}`),
  themProSkill: (nhanVienId: string): Promise<ProSkill> => api.post(`${BASE}/pro-skill/${nhanVienId}`),
  luuProSkill: (nhanVienId: string, input: ProSkillInput): Promise<ProSkill> =>
    api.put(`${BASE}/pro-skill/${nhanVienId}`, input),
};
