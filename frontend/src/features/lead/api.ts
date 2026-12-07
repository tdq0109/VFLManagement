import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import type {
  CapNhatLichHenInput,
  ChotDangKyInput,
  DanhMucLead,
  DenClbInput,
  ChuyenGiaiDoanInput,
  QuayLaiInput,
  BaoCaoQuayLai,
  DongLeadInput,
  GiaoSaleInput,
  HoSoInput,
  HoatDongInput,
  HopDongRutGon,
  KetQuaLapHopDong,
  KetQuaTapThuInput,
  KetQuaTimKhach,
  LeadChiTiet,
  LeadListParams,
  LapHopDongInput,
  LeadTomTat,
  LichHenInput,
  PheuLead,
  TaoLeadInput,
  TapThuInput,
  ThuTienInput,
  SanPhamBan,
  HieuSuatCuaToi,
  HieuSuatLead,
  HieuSuatParams,
  HieuSuatTheoNguon,
  DatChiTieuInput,
  DanhMucNguon,
  TaoNguonInput,
  SuaNguonInput,
  SuaChiTietInput,
  HoSoMoRongInput,
  ViecLead,
  ViecCuaToi,
  TaoViecInput,
  CapNhatViecInput,
  ParqForm,
  ParqInput,
  ThayDoiTruong,
} from './types';

/* Nơi duy nhất biết endpoint của nhóm Khách tiềm năng.

   Gọi backend thật qua proxy /api/* → {DOTNET_API_URL}/lead/... (backend
   Spring: /api/v1/lead). Bộ giả lập mockApi.ts không còn được dùng.

   Mỗi lệnh chuyển bước là một endpoint riêng chứ không phải PATCH stage: đổi
   stage luôn đi kèm bằng chứng (lịch hẹn, lượt đến, buổi tập thử, hợp đồng) và
   phải ghi cùng một transaction với lead_stage_history. */

export interface LeadApi {
  list(params: LeadListParams): Promise<Paged<LeadTomTat>>;
  pheu(params: Omit<LeadListParams, 'page' | 'pageSize' | 'buoc' | 'locNhanh'>): Promise<PheuLead>;
  danhMuc(locationId?: string): Promise<DanhMucLead>;
  timKhach(q: {
    soDienThoai?: string;
    facebookPsid?: string;
    locationId?: string;
    dichVuQuanTamId?: string;
  }): Promise<KetQuaTimKhach | null>;
  detail(id: string): Promise<LeadChiTiet>;
  hopDongChoChot(id: string): Promise<HopDongRutGon[]>;
  sanPhamBanDuoc(): Promise<SanPhamBan[]>;

  create(input: TaoLeadInput): Promise<LeadChiTiet>;
  capNhatHoSo(id: string, input: HoSoInput): Promise<LeadChiTiet>;
  giaoSale(input: GiaoSaleInput): Promise<void>;
  ghiHoatDong(id: string, input: HoatDongInput): Promise<LeadChiTiet>;
  datLichHen(id: string, input: LichHenInput): Promise<LeadChiTiet>;
  capNhatLichHen(id: string, lichHenId: string, input: CapNhatLichHenInput): Promise<LeadChiTiet>;
  ghiNhanDen(id: string, input: DenClbInput): Promise<LeadChiTiet>;
  datTapThu(id: string, input: TapThuInput): Promise<LeadChiTiet>;
  ketQuaTapThu(id: string, tapThuId: string, input: KetQuaTapThuInput): Promise<LeadChiTiet>;
  lapHopDong(id: string, input: LapHopDongInput): Promise<KetQuaLapHopDong>;
  thuTienHopDong(id: string, hopDongId: string, input: ThuTienInput): Promise<KetQuaLapHopDong>;
  chotDangKy(id: string, input: ChotDangKyInput): Promise<LeadChiTiet>;
  dongLead(id: string, input: DongLeadInput): Promise<LeadChiTiet>;
  /** CRM-10: chuyển tới giai đoạn phía sau. */
  chuyenGiaiDoan(id: string, input: ChuyenGiaiDoanInput): Promise<LeadChiTiet>;
  /** S-30B: quay lại bước trước, bắt buộc lý do. */
  quayLai(id: string, input: QuayLaiInput): Promise<LeadChiTiet>;
  doVeMbs(id: string): Promise<LeadChiTiet>;
  moCoHoiMoi(id: string): Promise<LeadChiTiet>;
}

const BASE = '/v1/lead';

const leadDotnetApi: LeadApi = {
  list: (p) =>
    api.get(BASE, {
      query: {
        page: p.page,
        pageSize: p.pageSize,
        search: p.search,
        sort: p.sort,
        buoc: p.buoc,
        maNguon: p.maNguon,
        saleId: p.saleId,
        locNhanh: p.locNhanh,
        locationId: p.locationId,
        tuNgay: p.tuNgay,
        denNgay: p.denNgay,
      },
    }),
  pheu: (p) =>
    api.get(`${BASE}/pheu`, {
      query: {
        search: p.search,
        maNguon: p.maNguon,
        saleId: p.saleId,
        locationId: p.locationId,
        tuNgay: p.tuNgay,
        denNgay: p.denNgay,
      },
    }),
  danhMuc: (locationId) => api.get(`${BASE}/danh-muc`, { query: { locationId } }),
  timKhach: (q) => api.get(`${BASE}/tim-khach`, { query: q }),
  detail: (id) => api.get(`${BASE}/${id}`),
  hopDongChoChot: (id) => api.get(`${BASE}/${id}/hop-dong-cho-chot`),
  sanPhamBanDuoc: () => api.get(`${BASE}/san-pham-ban-duoc`),

  create: (input) => api.post(BASE, input),
  capNhatHoSo: (id, input) => api.put(`${BASE}/${id}/ho-so`, input),
  giaoSale: (input) => api.post(`${BASE}/giao-sale`, input),
  ghiHoatDong: (id, input) => api.post(`${BASE}/${id}/hoat-dong`, input),
  datLichHen: (id, input) => api.post(`${BASE}/${id}/lich-hen`, input),
  capNhatLichHen: (id, lichHenId, input) =>
    api.post(`${BASE}/${id}/lich-hen/${lichHenId}/ket-qua`, input),
  ghiNhanDen: (id, input) => api.post(`${BASE}/${id}/den-clb`, input),
  datTapThu: (id, input) => api.post(`${BASE}/${id}/tap-thu`, input),
  ketQuaTapThu: (id, tapThuId, input) =>
    api.post(`${BASE}/${id}/tap-thu/${tapThuId}/ket-qua`, input),
  lapHopDong: (id, input) => api.post(`${BASE}/${id}/hop-dong`, input),
  thuTienHopDong: (id, hopDongId, input) =>
    api.post(`${BASE}/${id}/hop-dong/${hopDongId}/thu-tien`, input),
  chotDangKy: (id, input) => api.post(`${BASE}/${id}/chot`, input),
  dongLead: (id, input) => api.post(`${BASE}/${id}/dong`, input),
  chuyenGiaiDoan: (id, input) => api.post(`${BASE}/${id}/giai-doan`, input),
  quayLai: (id, input) => api.post(`${BASE}/${id}/quay-lai`, input),
  doVeMbs: (id) => api.post(`${BASE}/${id}/do-mbs`),
  moCoHoiMoi: (id) => api.post(`${BASE}/${id}/co-hoi-moi`),
};

export const leadApi: LeadApi = leadDotnetApi;

/* Hiệu suất bán hàng và báo cáo theo nguồn — backend thật (LeadBaoCaoController).
   Bộ giả lập hieuSuatMau.ts không còn được import. Định nghĩa từng chỉ số nằm ở
   LeadHieuSuatService.java; backend chỉ trả số đếm, tỉ lệ chia ở hieuSuat.ts. */

export const hieuSuatApi = {
  tongHop(p: HieuSuatParams): Promise<HieuSuatLead> {
    return api.get(`${BASE}/hieu-suat`, {
      query: { ky: p.ky, locationId: p.locationId, vaiTro: p.vaiTro },
    });
  },

  /** Số của chính người gọi — backend tự biết người gọi từ token. */
  cuaToi(p: Omit<HieuSuatParams, 'vaiTro'>): Promise<HieuSuatCuaToi> {
    return api.get(`${BASE}/hieu-suat/cua-toi`, { query: { ky: p.ky, locationId: p.locationId } });
  },

  /** Lead tạo trong kỳ theo nguồn → nguồn chi tiết. */
  theoNguon(p: Omit<HieuSuatParams, 'vaiTro'>): Promise<HieuSuatTheoNguon> {
    return api.get(`${BASE}/hieu-suat/theo-nguon`, { query: { ky: p.ky, locationId: p.locationId } });
  },

  /** S-30B: số lần quay lại bước trước theo người (Quản lý trở lên). */
  quayLai(p: Omit<HieuSuatParams, 'vaiTro'>): Promise<BaoCaoQuayLai> {
    return api.get(`${BASE}/hieu-suat/quay-lai`, { query: { ky: p.ky, locationId: p.locationId } });
  },

  datChiTieu(input: DatChiTieuInput): Promise<void> {
    return api.put(`${BASE}/hieu-suat/chi-tieu`, input);
  },
};

/* Hồ sơ mở rộng, việc cần làm, lịch sử thay đổi (LeadHoSoController). */
export const hoSoLeadApi = {
  capNhatHoSoMoRong: (id: string, input: HoSoMoRongInput): Promise<LeadChiTiet> =>
    api.put(`${BASE}/${id}/ho-so-mo-rong`, input),
  lichSu: (id: string): Promise<ThayDoiTruong[]> => api.get(`${BASE}/${id}/lich-su-thay-doi`),
  viec: (id: string): Promise<ViecLead[]> => api.get(`${BASE}/${id}/viec`),
  taoViec: (id: string, input: TaoViecInput): Promise<ViecLead> => api.post(`${BASE}/${id}/viec`, input),
  capNhatViec: (viecId: string, input: CapNhatViecInput): Promise<ViecLead> =>
    api.patch(`${BASE}/viec/${viecId}`, input),
  viecCuaToi: (): Promise<ViecCuaToi> => api.get(`${BASE}/viec/cua-toi`),
};

/* PAR-Q (LeadHoSoController). */
export const parqApi = {
  get: (id: string): Promise<ParqForm> => api.get(`${BASE}/${id}/parq`),
  confirm: (id: string, input: ParqInput): Promise<LeadChiTiet> => api.post(`${BASE}/${id}/parq`, input),
};

/* Danh mục nguồn — lệnh ghi trả lại cả danh mục để màn vẽ lại trong một lượt. */
export const nguonApi = {
  danhSach: (): Promise<DanhMucNguon> => api.get(`${BASE}/nguon`),
  taoNguon: (input: TaoNguonInput): Promise<DanhMucNguon> => api.post(`${BASE}/nguon`, input),
  suaNguon: (id: string, input: SuaNguonInput): Promise<DanhMucNguon> => api.put(`${BASE}/nguon/${id}`, input),
  taoChiTiet: (nguonId: string, input: TaoNguonInput): Promise<DanhMucNguon> =>
    api.post(`${BASE}/nguon/${nguonId}/chi-tiet`, input),
  suaChiTiet: (id: string, input: SuaChiTietInput): Promise<DanhMucNguon> =>
    api.put(`${BASE}/nguon-chi-tiet/${id}`, input),
};
