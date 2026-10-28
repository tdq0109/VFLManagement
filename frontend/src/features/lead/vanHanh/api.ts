import { api } from '@/lib/api';
import type {
  BangSla,
  DanhSachTapThu,
  DatNguongSlaInput,
  LeTanNgay,
  LichParams,
  MucLich,
  TapThuParams,
} from './types';

/* Các màn vận hành CRM (LeadVanHanhController, /api/v1/lead/...). Chỉ ĐỌC — ghi nhận khách
   đến, kết quả lịch hẹn, kết quả tập thử dùng lại lệnh của leadApi để mọi lần đổi stage đi
   chung một đường (và cùng làm mới cache lead). */

const BASE = '/v1/lead';

export const vanHanhApi = {
  lich: (p: LichParams): Promise<MucLich[]> =>
    api.get(`${BASE}/lich`, {
      query: { tuNgay: p.tuNgay, denNgay: p.denNgay, locationId: p.locationId, nhanVienId: p.nhanVienId, loai: p.loai },
    }),
  leTan: (p: { locationId?: string; ngay?: string }): Promise<LeTanNgay> =>
    api.get(`${BASE}/le-tan`, { query: { locationId: p.locationId, ngay: p.ngay } }),
  tapThu: (p: TapThuParams): Promise<DanhSachTapThu> =>
    api.get(`${BASE}/tap-thu`, {
      query: { tuNgay: p.tuNgay, denNgay: p.denNgay, locationId: p.locationId, trangThai: p.trangThai, loai: p.loai },
    }),
  sla: (p: { locationId?: string }): Promise<BangSla> => api.get(`${BASE}/sla`, { query: { locationId: p.locationId } }),
  datNguongSla: (input: DatNguongSlaInput): Promise<BangSla> => api.put(`${BASE}/sla/nguong`, input),
};
