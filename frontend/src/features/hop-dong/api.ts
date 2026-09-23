import { api } from '@/lib/api';
import type { Paged } from '@/lib/api/types';
import type {
  ChuyenTrangThaiInput,
  HopDong,
  HopDongInput,
  HopDongListParams,
  ThanhToanInput,
} from './types';
import type { KetQuaXacNhanThanhToan, PreviewGia, PreviewGiaInput } from './giaHopDong';

/* Nơi duy nhất biết đường dẫn endpoint của nhóm Hợp đồng. Cố ý chưa có endpoint
   sửa hay huỷ phiếu thu đã ghi, huỷ hoá đơn đã phát hành hay trả góp — những
   việc đó phải làm bằng bút toán đảo. */

const BASE = '/v1/orders';

/* Xem trước giá KHÔNG nằm dưới /v1/orders: nó không tạo đơn, không giữ chỗ, và màn lập hợp
   đồng cần thấy tiền ngay khi vừa chọn gói đầu tiên — trước khi có đơn nào tồn tại.
   Đối chiếu: crm ContractPricingController @RequestMapping("/api/v1/contracts"). */
const BASE_GIA = '/v1/contracts';

export const hopDongApi = {
  list(params: HopDongListParams): Promise<Paged<HopDong>> {
    return api.get<Paged<HopDong>>(BASE, {
      query: {
        page: params.page,
        pageSize: params.pageSize,
        search: params.search,
        trangThai: params.trangThai,
        locationId: params.locationId,
      },
    });
  },

  detail(id: string): Promise<HopDong> {
    return api.get<HopDong>(`${BASE}/${id}`);
  },

  create(input: HopDongInput): Promise<HopDong> {
    return api.post<HopDong>(BASE, input);
  },

  /** Chỉ sửa được khi hợp đồng còn ở `bao-gia` — backend PHẢI kiểm lại. */
  update(id: string, input: HopDongInput): Promise<HopDong> {
    return api.put<HopDong>(`${BASE}/${id}`, input);
  },

  /** Một cửa duy nhất cho MỌI bước của máy trạng thái. Backend kiểm lại bảng
      chuyển tiếp, cấp bậc, tách nhiệm và điều kiện thu đủ — frontend chỉ chặn
      sớm. Trùng trạng thái / sai điều kiện: trả 409 kèm ProblemDetails. */
  chuyenTrangThai(id: string, input: ChuyenTrangThaiInput): Promise<HopDong> {
    return api.post<HopDong>(`${BASE}/${id}/transition`, input);
  },

  /** Ghi một phiếu thu. Trả về hợp đồng đã cập nhật để màn tính lại còn phải thu. */
  thanhToan(id: string, input: ThanhToanInput): Promise<HopDong> {
    return api.post<HopDong>(`${BASE}/${id}/thanh-toan`, input);
  },

  /**
   * Nút "Xác nhận đã thanh toán" — một lệnh, gói trọn phần còn lại của quy trình.
   *
   * Backend xác nhận các phiếu thu đang chờ, đặt mốc Won, và nếu đã thu ĐỦ thì cấp gói rồi
   * đóng hợp đồng. Thu một phần: tiền vào sổ, lead chuyển Won, nhưng gói CHƯA cấp — cấp quyền
   * lợi khi mới thu một phần là trao hàng trước khi có tiền.
   *
   * `idempotencyKey` giữ nguyên khi bấm lại. Hợp đồng đã hoàn tất trả về kết quả cũ kèm
   * `idempotentReplay: true` thay vì cấp gói lần hai — nên mất mạng sau submit thì cứ bấm lại,
   * không cần biết server đã commit hay chưa.
   *
   * Quyền `PAYMENT_CONFIRM` tại CLB bán. Sale và PT được cấp mã này.
   */
  async xacNhanDaThanhToan(id: string, idempotencyKey: string): Promise<KetQuaXacNhanThanhToan> {
    const wire = await api.post<{ success: boolean; data: KetQuaXacNhanThanhToan; message?: string }>(
      `${BASE_GIA}/${id}/confirm-payment`,
      undefined,
      { headers: { 'Idempotency-Key': idempotencyKey } },
    );
    if (!wire.success) throw new Error(wire.message || 'Không xác nhận được thanh toán');
    return wire.data;
  },

  /**
   * Xem trước giá — NGUỒN TIỀN CHÍNH THỨC.
   *
   * Backend tính base theo giá niêm yết, cộng mọi khoản giảm (hạ đơn giá + chương trình
   * hoặc nhập tay) rồi kiểm trần 30%. Trả về cả `pricingFingerprint`; lệnh xác nhận gửi
   * lại giá trị đó và backend tính lại từ đầu — preview cũ thì nhận 409.
   *
   * Lỗi không phải chuyện bất thường mà là một phần hợp đồng: 409 khi vượt trần hoặc
   * chương trình hết hiệu lực, 403 khi thiếu quyền giảm tay, 422 khi thiếu lý do. Màn phải
   * hiện đúng thông điệp chứ không nuốt lỗi.
   *
   * `signal` để bỏ kết quả của lượt gõ trước: người dùng đổi số lượng liên tục thì chỉ lượt
   * cuối được phép ghi đè bảng tổng tiền.
   */
  async previewGia(input: PreviewGiaInput, signal?: AbortSignal): Promise<PreviewGia> {
    /* Endpoint này dùng envelope ApiResponse<T> (`{ success, data, message, timestamp }`),
       giống nhóm gói hội viên và khác nhóm hồ sơ. Bóc ở đây chứ KHÔNG sửa lib/api/client.ts
       để tự bóc — client bóc tự động sẽ làm hỏng các endpoint trả thẳng. Xem
       crm/docs/contracts/membership-decisions.md §8. */
    const wire = await api.post<{ success: boolean; data: PreviewGia; message?: string }>(
      `${BASE_GIA}/preview`,
      input,
      { signal },
    );
    if (!wire.success) throw new Error(wire.message || 'Không tính được giá hợp đồng');
    return wire.data;
  },
};
