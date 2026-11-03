import { api } from '@/lib/api';
import type {
  DoiVaiTroTaiKhoanInput,
  GanVaiTroClb,
  QuyenRiengTaiKhoan,
  TaiKhoan,
  TaiKhoanListParams,
  TaoTaiKhoanInput,
  VaiTroTaiKhoan,
} from './types';

/* Nơi duy nhất biết đường dẫn endpoint của nhóm Tài khoản.

   `/v1/accounts` chứ không phải `/v1/users`: màn quản lý LỐI VÀO, không quản lý
   con người — hồ sơ con người ở `/v1/employees`. Xem javadoc TaiKhoanController.

   Không dùng `/v1/auth/register`: endpoint đó nhận `tenantId` từ thân yêu cầu và
   chạy bằng `hasRole('ADMIN')`. */

const BASE = '/v1/accounts';

interface PagedTaiKhoan {
  items: TaiKhoan[];
  page: number;
  pageSize: number;
  total: number;
  totalPages: number;
}

/* Id ở FE là chuỗi (quy ước chung của mọi màn), ở backend là `Long`. Đổi ở đúng
   một chỗ — biên gửi đi — và NÉM khi không đổi được, thay vì để `NaN` trôi vào
   thân yêu cầu và biến thành `null` sau khi JSON hoá. Một vai trò bị bỏ im lặng
   nghĩa là ai đó tưởng mình vừa cấp quyền mà thực ra không. */
function so(giaTri: string, truong: string): number {
  const n = Number(giaTri);
  if (!Number.isInteger(n)) {
    throw new Error(`Giá trị '${giaTri}' của ${truong} không phải id hợp lệ.`);
  }
  return n;
}

function cumClb(cum: GanVaiTroClb[]): { locationId: number; vaiTroIds: number[] }[] {
  return cum
    .filter((c) => c.vaiTroIds.length > 0)
    .map((c) => ({
      locationId: so(c.locationId, 'locationId'),
      vaiTroIds: c.vaiTroIds.map((id) => so(id, 'vaiTroIds')),
    }));
}

export const taiKhoanApi = {
  list(params: TaiKhoanListParams): Promise<PagedTaiKhoan> {
    return api.get<PagedTaiKhoan>(BASE, {
      query: {
        page: params.page,
        pageSize: params.pageSize,
        search: params.search,
        dangHoatDong: params.dangHoatDong,
      },
    });
  },

  detail(id: string): Promise<TaiKhoan> {
    return api.get<TaiKhoan>(`${BASE}/${id}`);
  },

  /** Vai trò của đơn vị, để đổ vào ô chọn. Cần ACCOUNT_VIEW. */
  vaiTro(): Promise<VaiTroTaiKhoan[]> {
    return api.get<VaiTroTaiKhoan[]>(`${BASE}/vai-tro`);
  },

  tao(input: TaoTaiKhoanInput): Promise<TaiKhoan> {
    return api.post<TaiKhoan>(BASE, {
      dangNhap: input.dangNhap.trim(),
      matKhau: input.matKhau,
      nhanVienId: input.nhanVienId ? so(input.nhanVienId, 'nhanVienId') : null,
      vaiTroTenantIds: input.vaiTroTenantIds.map((id) => so(id, 'vaiTroTenantIds')),
      vaiTroClb: cumClb(input.vaiTroClb),
    });
  },

  doiVaiTro(id: string, input: DoiVaiTroTaiKhoanInput): Promise<TaiKhoan> {
    return api.patch<TaiKhoan>(`${BASE}/${id}/vai-tro`, {
      vaiTroTenantIds: input.vaiTroTenantIds.map((rid) => so(rid, 'vaiTroTenantIds')),
      vaiTroClb: cumClb(input.vaiTroClb),
    });
  },

  doiTrangThai(id: string, dangHoatDong: boolean): Promise<TaiKhoan> {
    return api.patch<TaiKhoan>(`${BASE}/${id}/trang-thai`, { dangHoatDong });
  },

  /** V55 — quyền riêng của tài khoản + danh mục mã quyền. Cần ACCOUNT_VIEW. */
  quyenRieng(id: string): Promise<QuyenRiengTaiKhoan> {
    return api.get<QuyenRiengTaiKhoan>(`${BASE}/${id}/quyen-rieng`);
  },

  /** V55 — đặt lại toàn bộ quyền riêng. Cần ACCOUNT_ROLE_ASSIGN; không tự cấp cho mình. */
  doiQuyenRieng(id: string, quyen: string[]): Promise<QuyenRiengTaiKhoan> {
    return api.put<QuyenRiengTaiKhoan>(`${BASE}/${id}/quyen-rieng`, { quyen });
  },

  /** Trả 204 — không có gì đi kèm phản hồi của một lần đặt lại mật khẩu. */
  datLaiMatKhau(id: string, matKhauMoi: string): Promise<void> {
    return api.post<void>(`${BASE}/${id}/mat-khau`, { matKhauMoi });
  },
};
