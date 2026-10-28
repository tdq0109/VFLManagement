import { useQuery } from '@tanstack/react-query';
import { khachHangApi } from '@/features/khach-hang/api';
import { LOAI_KHONG_HOP_DONG, sanPhamApi, trangThaiKhuyenMai } from '@/features/san-pham';
import { useSession } from '@/components/auth/SessionProvider';
import { keys } from '@/lib/query/keys';

/* Nguồn dữ liệu để CHỌN khi lập hợp đồng: hội viên, sản phẩm đang bán, khuyến
   mãi đang chạy. Dùng lại api và khoá cache của hai nhóm kia — không tự đặt
   endpoint mới, không tự đặt khoá mới. */

const HV_PAGE_SIZE = 20;
const SP_PAGE_SIZE = 100;

/* `enabled` để ba truy vấn này chỉ chạy khi form soạn thảo đang mở — danh sách
   sản phẩm và khuyến mãi vô ích với người chỉ vào xem hợp đồng. */

/**
 * Tìm KHÁCH HÀNG để gắn vào hợp đồng. Chuỗi tìm đã được debounce ở màn.
 *
 * Trước đây hàm này gọi `hoiVienApi.list` — danh sách HỒ SƠ HỘI VIÊN. Một khách đã có trong
 * `customers` nhưng chưa có hồ sơ hội viên không xuất hiện, nên không cách nào chọn được.
 * Cộng với việc lối tạo hội viên thủ công đã bị gỡ (quyết định "hội viên chỉ sinh từ hợp
 * đồng"), kết quả là KHÔNG còn đường nào bán hợp đồng đầu tiên cho một khách mới — đúng thứ
 * mà quyết định ấy cần hoạt động được. Kiểm thử UI 25/09 phát hiện (F-02).
 *
 * Hồ sơ hội viên là KẾT QUẢ của hợp đồng. Điều kiện để lập hợp đồng là có khách hàng.
 *
 * Không lọc theo CLB: khách hàng thuộc về đơn vị, không thuộc về một CLB — chỉ hồ sơ hội viên
 * mới có CLB. Lọc đi thì một khách của CLB khác sẽ không mua được hàng ở đây.
 */
export function useKhachHangChon(search: string, enabled: boolean) {
  const user = useSession();
  const params = { page: 1, pageSize: HV_PAGE_SIZE, search: search || undefined };
  const scope = {
    tenantId: user.activeTenantId ?? 'none',
    userId: user.id,
    permissionScope: 'hop-dong-source',
  };
  return useQuery({
    queryKey: keys.khachHang.list(params, scope),
    queryFn: () => khachHangApi.list(params),
    enabled,
  });
}

/** Sản phẩm đang bán tại CLB — nguồn cho dòng hợp đồng. */
export function useSanPhamBanDuoc(locationId: string | undefined, enabled: boolean) {
  const params = {
    page: 1,
    pageSize: SP_PAGE_SIZE,
    /* Bộ lọc của nhóm Sản phẩm nay nhận NHIỀU giá trị, nên truyền mảng. */
    trangThai: ['dang-ban' as const],
    locationId,
    /* Chỉ gói dùng được tại CLB đang bán — gói chưa khai CLB sẽ bị chặn lúc lưu. */
    chiBanDuoc: true,
  };
  return useQuery({
    queryKey: keys.sanPham.list(params),
    queryFn: () => sanPhamApi.list(params),
    /* `trangThai: 'dang-ban'` chỉ lọc ở mức SẢN PHẨM. Hiệu lực nằm ở PHIÊN BẢN GIÁ, và một
       sản phẩm đang bán vẫn có thể trỏ vào phiên bản đã hết hạn — đúng ca "Gói hết hiệu lực"
       vẫn hiện trong ô chọn rồi bị từ chối lúc lưu (kiểm thử 24/09).

       `!== false` chứ không `=== true`: backend cũ không trả trường này, và khi đó lọc mất
       hàng đang bán được còn tệ hơn. */
    select: (ds) => ({
      ...ds,
      /* Phí dịch vụ đi đơn phí riêng, vé trải nghiệm cấp từ Lead — cả hai không vào hợp
         đồng (BR-51); backend cũng chặn lúc lưu. */
      items: ds.items.filter(
        (sp) => sp.phienBanConHieuLuc !== false && !LOAI_KHONG_HOP_DONG.includes(sp.loai),
      ),
    }),
    enabled,
  });
}

/** Chỉ khuyến mãi đang chạy mới áp được — trạng thái suy từ ngày, không lưu. */
export function useKhuyenMaiDangChay(enabled: boolean) {
  return useQuery({
    queryKey: keys.khuyenMai.all,
    queryFn: () => sanPhamApi.listKhuyenMai(),
    select: (ds) => ds.filter((km) => trangThaiKhuyenMai(km) === 'dang-chay'),
    enabled,
  });
}
