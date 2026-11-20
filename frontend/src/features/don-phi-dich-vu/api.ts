import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import type { DonPhi, KetQuaThuDonPhi, PhuongThucThu, TaoDonPhiInput } from './types';

/* Nơi duy nhất biết đường dẫn endpoint của đơn phí dịch vụ.
     DonPhiDichVuController  @RequestMapping("/api/v1/don-phi-dich-vu") */

const BASE = '/v1/don-phi-dich-vu';

export function khoaChongLap(): string {
  return globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

export const donPhiApi = {
  list(params: { khachHangId?: string; locationId?: string; page?: number; pageSize?: number }): Promise<Paged<DonPhi>> {
    return api.get<Paged<DonPhi>>(BASE, { query: params });
  },

  tao(input: TaoDonPhiInput): Promise<DonPhi> {
    return api.post<DonPhi>(BASE, input);
  },

  thuTien(
    id: string,
    input: { phuongThuc: PhuongThucThu; soTien?: number; maThamChieu?: string },
    khoa: string,
  ): Promise<KetQuaThuDonPhi> {
    return api.post<KetQuaThuDonPhi>(`${BASE}/${id}/thu-tien`, input, { headers: { 'Idempotency-Key': khoa } });
  },

  huy(id: string, lyDo: string): Promise<DonPhi> {
    return api.post<DonPhi>(`${BASE}/${id}/huy`, { lyDo });
  },
};
