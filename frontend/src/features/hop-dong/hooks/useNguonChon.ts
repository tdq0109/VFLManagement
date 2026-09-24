import { useQuery } from '@tanstack/react-query';
import { hoiVienApi } from '@/features/hoi-vien';
import { sanPhamApi, trangThaiKhuyenMai } from '@/features/san-pham';
import { useSession } from '@/components/auth/SessionProvider';
import { keys } from '@/lib/query/keys';

/* Nguồn dữ liệu để CHỌN khi lập hợp đồng: hội viên, sản phẩm đang bán, khuyến
   mãi đang chạy. Dùng lại api và khoá cache của hai nhóm kia — không tự đặt
   endpoint mới, không tự đặt khoá mới. */

const HV_PAGE_SIZE = 20;
const SP_PAGE_SIZE = 100;

/* `enabled` để ba truy vấn này chỉ chạy khi form soạn thảo đang mở — danh sách
   sản phẩm và khuyến mãi vô ích với người chỉ vào xem hợp đồng. */

/** Tìm hội viên để gắn vào hợp đồng. Chuỗi tìm đã được debounce ở màn. */
export function useHoiVienChon(search: string, locationId: string | undefined, enabled: boolean) {
  const user = useSession();
  const params = {
    page: 1,
    pageSize: HV_PAGE_SIZE,
    search: search || undefined,
    trangThai: undefined,
    locationId,
  };
  const scope = {
    tenantId: user.activeTenantId ?? 'none',
    userId: user.id,
    locationScope: locationId ?? 'all',
    permissionScope: 'hop-dong-source',
  };
  return useQuery({
    queryKey: keys.hoiVien.list(params, scope),
    queryFn: () => hoiVienApi.list(params),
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
      items: ds.items.filter((sp) => sp.phienBanConHieuLuc !== false),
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
