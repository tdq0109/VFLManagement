import { api } from '@/lib/api';
import type {
  DotVoucher,
  DotVoucherInput,
  KetQuaKiemMa,
  KiemMaInput,
  MaListParams,
  MaVoucher,
  PhatHanhInput,
  SuDungInput,
  TrangThaiDot,
  LoaiDotVoucher,
} from './types';
import type { Paged } from '@/lib/api/types';

/* Nơi duy nhất biết đường dẫn endpoint của nhóm Voucher. */

const BASE = '/v1/voucher';

export const voucherApi = {
  listDot(params: { search?: string; loai?: LoaiDotVoucher; trangThai?: TrangThaiDot } = {}): Promise<DotVoucher[]> {
    return api.get<DotVoucher[]>(`${BASE}/dot`, { query: params });
  },

  createDot(input: DotVoucherInput): Promise<DotVoucher> {
    return api.post<DotVoucher>(`${BASE}/dot`, input);
  },

  updateDot(id: string, input: DotVoucherInput): Promise<DotVoucher> {
    return api.put<DotVoucher>(`${BASE}/dot/${id}`, input);
  },

  doiKichHoat(id: string, kichHoat: boolean): Promise<DotVoucher> {
    return api.patch<DotVoucher>(`${BASE}/dot/${id}/kich-hoat`, { kichHoat });
  },

  phatHanh(id: string, input: PhatHanhInput): Promise<MaVoucher[]> {
    return api.post<MaVoucher[]>(`${BASE}/dot/${id}/phat-hanh`, input);
  },

  listMa(params: MaListParams): Promise<Paged<MaVoucher>> {
    return api.get<Paged<MaVoucher>>(BASE, { query: { ...params } });
  },

  thuHoi(id: string, lyDo?: string): Promise<MaVoucher> {
    return api.post<MaVoucher>(`${BASE}/${id}/thu-hoi`, { lyDo });
  },

  /* Kiểm mã chỉ đọc, dùng mã mới ghi sổ — hai đường tách đôi cố ý, nhưng máy
     chủ chạy chung một hàm chấm nên xem trước thấy gì thì tiêu ra đúng thế. */
  kiemMa(input: KiemMaInput): Promise<KetQuaKiemMa> {
    return api.post<KetQuaKiemMa>(`${BASE}/kiem-ma`, input);
  },

  suDung(input: SuDungInput): Promise<KetQuaKiemMa> {
    return api.post<KetQuaKiemMa>(`${BASE}/su-dung`, input);
  },
};
