import { api } from '@/lib/api';
import type { HopThu, ThongBao } from './types';

/* Nơi duy nhất biết đường dẫn của hộp thông báo.
     ThongBaoController  @RequestMapping("/api/v1/thong-bao") */

const BASE = '/v1/thong-bao';

export const thongBaoApi = {
  hopThu(caDaXuLy: boolean): Promise<HopThu> {
    return api.get<HopThu>(BASE, { query: { caDaXuLy, gioiHan: 50 } });
  },

  daDoc(id: string): Promise<void> {
    return api.post<void>(`${BASE}/${id}/da-doc`, {});
  },

  docHet(): Promise<{ soDong: number }> {
    return api.post<{ soDong: number }>(`${BASE}/doc-het`, {});
  },
};

/**
 * Màn xử lý việc; null = chỉ để biết. Việc gắn một bản ghi cụ thể thì mở thẳng bản ghi đó
 * (yêu cầu đổi gói → drawer duyệt trên màn Quản lý gói hội viên).
 */
/* Push messages open the same screens: backend service/push/PushLinks.java mirrors this — change both. */
export function manXuLy(tb: Pick<ThongBao, 'suKien' | 'doiTuongId'>): string | null {
  const { suKien } = tb;
  if (suKien === 'duyet.yeu_cau_goi' && tb.doiTuongId) {
    return `/hoi-vien/quan-ly?requestId=${encodeURIComponent(tb.doiTuongId)}`;
  }
  if (suKien === 'goi.sap_het_han') return '/tai-tuc';
  /* 03/11 — kỳ trả góp quá hạn: mở thẳng hợp đồng để ghi phiếu thu. */
  if (suKien === 'hop_dong.tra_gop_qua_han' && tb.doiTuongId) {
    return `/ban-hang/hop-dong?mo=${encodeURIComponent(tb.doiTuongId)}`;
  }
  /* V83/V84 — nhắc gửi nhật ký công việc: mở màn Kế hoạch & nhật ký. */
  if (suKien.startsWith('work_log.')) return '/m/work-log';
  if (suKien.startsWith('lead.')) return '/lead/cua-toi/lam-viec';
  if (suKien.startsWith('lich_pt.')) return '/lich-pt';
  if (suKien === 'hoi_vien.lech' || suKien === 'duyet.yeu_cau_goi' || suKien === 'duyet.tam_khoa') return '/hoi-vien';
  if (suKien.startsWith('duyet.giam_tay')) return '/ban-hang/duyet-giam';
  /* Sổ lỗi dòng 16 — ngày bắt đầu chờ Giám đốc: mở thẳng hợp đồng, nút Duyệt / Từ chối nằm trong đó. */
  if (suKien === 'duyet.ngay_bat_dau' && tb.doiTuongId) {
    return `/ban-hang/hop-dong?mo=${encodeURIComponent(tb.doiTuongId)}`;
  }
  if (suKien.startsWith('duyet.hoan_tien')) return '/ban-hang/hoan-tien';
  if (suKien === 'duyet.huy_phieu') return '/ban-hang/giam-sat-ca';
  if (suKien === 'duyet.doi_ten') return '/khach-hang';
  return null;
}
