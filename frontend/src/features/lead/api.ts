import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import { leadMockApi } from './mockApi';
import type {
  CapNhatLichHenInput,
  ChotDangKyInput,
  DanhMucLead,
  DenClbInput,
  DongLeadInput,
  GiaoSaleInput,
  HoSoInput,
  HoatDongInput,
  HopDongRutGon,
  KetQuaTapThuInput,
  KetQuaTimKhach,
  LeadChiTiet,
  LeadListParams,
  LeadTomTat,
  LichHenInput,
  PheuLead,
  TaoLeadInput,
  TapThuInput,
} from './types';

/* Nơi duy nhất biết endpoint của nhóm Khách tiềm năng.

   Backend .NET chưa có endpoint lead nên mặc định chạy bộ giả lập trong trình
   duyệt (mockApi.ts) — cùng hợp đồng, có độ trễ và có kiểm tra như DB. Khi
   .NET xong, đặt NEXT_PUBLIC_LEAD_API=dotnet trong .env.local là màn gọi thật,
   không sửa component nào.

   Mỗi lệnh chuyển bước là một endpoint riêng chứ không phải PATCH stage: đổi
   stage luôn đi kèm bằng chứng (lịch hẹn, lượt đến, buổi tập thử, hợp đồng) và
   phải ghi cùng một transaction với lead_stage_history. */

export interface LeadApi {
  list(params: LeadListParams): Promise<Paged<LeadTomTat>>;
  pheu(params: Omit<LeadListParams, 'page' | 'pageSize' | 'buoc' | 'locNhanh'>): Promise<PheuLead>;
  danhMuc(locationId?: string): Promise<DanhMucLead>;
  timKhach(q: { soDienThoai?: string; facebookPsid?: string }): Promise<KetQuaTimKhach | null>;
  detail(id: string): Promise<LeadChiTiet>;
  hopDongChoChot(id: string): Promise<HopDongRutGon[]>;

  create(input: TaoLeadInput): Promise<LeadChiTiet>;
  capNhatHoSo(id: string, input: HoSoInput): Promise<LeadChiTiet>;
  giaoSale(input: GiaoSaleInput): Promise<void>;
  ghiHoatDong(id: string, input: HoatDongInput): Promise<LeadChiTiet>;
  datLichHen(id: string, input: LichHenInput): Promise<LeadChiTiet>;
  capNhatLichHen(id: string, lichHenId: string, input: CapNhatLichHenInput): Promise<LeadChiTiet>;
  ghiNhanDen(id: string, input: DenClbInput): Promise<LeadChiTiet>;
  datTapThu(id: string, input: TapThuInput): Promise<LeadChiTiet>;
  ketQuaTapThu(id: string, tapThuId: string, input: KetQuaTapThuInput): Promise<LeadChiTiet>;
  chotDangKy(id: string, input: ChotDangKyInput): Promise<LeadChiTiet>;
  dongLead(id: string, input: DongLeadInput): Promise<LeadChiTiet>;
  doVeMbs(id: string): Promise<LeadChiTiet>;
  moCoHoiMoi(id: string): Promise<LeadChiTiet>;
}

const BASE = '/lead';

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
      },
    }),
  pheu: (p) =>
    api.get(`${BASE}/pheu`, {
      query: { search: p.search, maNguon: p.maNguon, saleId: p.saleId, locationId: p.locationId },
    }),
  danhMuc: (locationId) => api.get(`${BASE}/danh-muc`, { query: { locationId } }),
  timKhach: (q) => api.get(`${BASE}/tim-khach`, { query: q }),
  detail: (id) => api.get(`${BASE}/${id}`),
  hopDongChoChot: (id) => api.get(`${BASE}/${id}/hop-dong-cho-chot`),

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
  chotDangKy: (id, input) => api.post(`${BASE}/${id}/chot`, input),
  dongLead: (id, input) => api.post(`${BASE}/${id}/dong`, input),
  doVeMbs: (id) => api.post(`${BASE}/${id}/do-mbs`),
  moCoHoiMoi: (id) => api.post(`${BASE}/${id}/co-hoi-moi`),
};

export const leadApi: LeadApi =
  process.env.NEXT_PUBLIC_LEAD_API === 'dotnet' ? leadDotnetApi : leadMockApi;
