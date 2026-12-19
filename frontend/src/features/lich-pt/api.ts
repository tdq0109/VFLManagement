import { api } from '@/lib/api';
import type {
  BuoiPt,
  CauHinhPt,
  CoachCard,
  DanhMucPt,
  DatCauHinhInput,
  DatLichInput,
  DatTapThuInput,
  DoiLichInput,
  FaceCheckInOptions,
  FocAdjustInput,
  FocGrant,
  FocGrantInput,
  FaceDeviceWait,
  GoiParams,
  GoiPt,
  HoiVienTapThu,
  HoiVienTapThuParams,
  KetQuaKhungTrong,
  KhungTrongParams,
  LichParams,
  LichPt,
  LichSuGoi,
  OverrideInput,
  RatingsParams,
  RatingsReport,
} from './types';

/* Nơi duy nhất biết endpoint của cụm Lịch PT (backend Spring: /api/v1/lich-pt). */

const BASE = '/v1/lich-pt';

export const lichPtApi = {
  danhMuc: (locationId?: string): Promise<DanhMucPt> => api.get(`${BASE}/danh-muc`, { query: { locationId } }),
  /* S-26: coach card on the booking grid. */
  coachCard: (coachId: string): Promise<CoachCard> => api.get(`${BASE}/coaches/${coachId}/card`),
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
  /* 31/10 — tập thử F0 / FA cho hội viên (1 F0 + 1 FA mỗi chu kỳ 3 tháng) hoặc khách tiềm năng. */
  datTapThu: (input: DatTapThuInput): Promise<BuoiPt> => api.post(`${BASE}/tap-thu`, input),
  hoiVienTapThu: (p: HoiVienTapThuParams): Promise<HoiVienTapThu[]> =>
    api.get(`${BASE}/tap-thu/hoi-vien`, { query: { locationId: p.locationId, search: p.search, chuaDung: p.chuaDung } }),
  xacNhan: (id: string): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/xac-nhan`),
  doiLich: (id: string, input: DoiLichInput): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/doi-lich`, input),
  huy: (id: string, ghiChu: string, clbHuy: boolean): Promise<BuoiPt> =>
    api.post(`${BASE}/buoi/${id}/huy`, { ghiChu, clbHuy }),
  /** Staff check-in by hand: the reason is required and kept in the booking history (sổ lỗi #8). */
  checkIn: (id: string, lyDo: string): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/check-in`, { lyDo }),
  /** Face ID check-in (sổ lỗi #8): club devices / camera availability, then camera frames or a device-scan poll. */
  faceOptions: (id: string): Promise<FaceCheckInOptions> => api.get(`${BASE}/buoi/${id}/check-in-face`),
  faceCamera: (id: string, photos: string[]): Promise<BuoiPt> =>
    api.post(`${BASE}/buoi/${id}/check-in-face/camera`, { photos }),
  faceDevice: (id: string, since: string): Promise<FaceDeviceWait> =>
    api.post(`${BASE}/buoi/${id}/check-in-face/device`, { since }),
  hoanThanh: (id: string, ghiChu?: string): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/hoan-thanh`, { ghiChu }),
  vang: (id: string, ghiChu?: string): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/vang`, { ghiChu }),
  override: (id: string, input: OverrideInput): Promise<BuoiPt> => api.post(`${BASE}/buoi/${id}/override`, input),
  datCauHinh: (input: DatCauHinhInput): Promise<CauHinhPt> => api.put(`${BASE}/cau-hinh`, input),
  ratings: (p: RatingsParams): Promise<RatingsReport> =>
    api.get(`${BASE}/ratings`, {
      query: { locationId: p.locationId, coachId: p.coachId, from: p.from, to: p.to, page: p.page, pageSize: p.pageSize },
    }),
};

/* FOC (V90): company-gifted PT sessions — backend /api/v1/pt-foc. */
const FOC_BASE = '/v1/pt-foc';

export const focApi = {
  list: (customerId: string): Promise<FocGrant[]> => api.get(FOC_BASE, { query: { customerId } }),
  grant: (input: FocGrantInput): Promise<FocGrant> => api.post(FOC_BASE, input),
  adjust: (id: string, input: FocAdjustInput): Promise<FocGrant> => api.put(`${FOC_BASE}/${id}/sessions`, input),
};
