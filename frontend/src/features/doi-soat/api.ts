import { api } from '@/lib/api';
import type { BangDoiSoat, DongChiTiet, KetQuaKichHoatDenHan, MaTinHieu } from './types';

/* Nơi duy nhất biết đường dẫn của nhóm Đối soát.

   Quyền là `RECONCILIATION_VIEW` ở cấp ĐƠN VỊ, không cấp CLB: số liệu ở đây gộp tiền, hợp đồng và
   gói của toàn đơn vị, nên một trưởng CLB xem được là xem được doanh thu CLB khác. Xem javadoc
   DoiSoatService. */

const BASE = '/v1/doi-soat';

interface ApiEnvelope<T> {
  success: boolean;
  data: T;
  message?: string | null;
}

function unwrap<T>(wire: ApiEnvelope<T>): T {
  if (!wire.success) throw new Error(wire.message || 'Không đọc được bảng đối soát');
  return wire.data;
}

export const doiSoatApi = {
  /** Sáu con số. Đây là lượt đọc rẻ; danh sách chi tiết chỉ nạp khi người dùng mở ra. */
  async bang(): Promise<BangDoiSoat> {
    return unwrap(await api.get<ApiEnvelope<BangDoiSoat>>(BASE));
  },

  /**
   * Các bản ghi đang lệch của MỘT tín hiệu.
   *
   * Backend chặn ở 200 dòng: đây là màn chẩn đoán để biết lỗi trông thế nào, không phải màn
   * duyệt dữ liệu. Lệch hơn 200 bản ghi thì vấn đề là hệ thống, không phải từng dòng.
   */
  async chiTiet(ma: MaTinHieu, gioiHan = 50): Promise<DongChiTiet[]> {
    return unwrap(
      await api.get<ApiEnvelope<DongChiTiet[]>>(`${BASE}/${ma}`, { query: { gioiHan } }),
    );
  },

  /**
   * Chạy tay lượt kích hoạt gói đã hẹn ngày.
   *
   * Cần `MEMBERSHIP_ACTIVATION_RETRY`, không phải quyền xem bảng: đây là lệnh GHI đưa gói sang
   * `active`, và người được xem số liệu không đương nhiên được đổi trạng thái gói.
   */
  async kichHoatDenHan(): Promise<KetQuaKichHoatDenHan> {
    return unwrap(
      await api.post<ApiEnvelope<KetQuaKichHoatDenHan>>(`${BASE}/kich-hoat-den-han`, undefined),
    );
  },
};
