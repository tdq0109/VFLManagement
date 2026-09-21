import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { sanPhamApi } from '../api';
import type { SanPhamListParams } from '../types';

/** Danh mục sản phẩm có lọc + phân trang.

    `enabled = false` cho tab chưa mở: tab Bảng giá kéo cả danh mục một lượt,
    tải sẵn cho một tab người dùng có thể không bao giờ bấm vào là phí. */
export function useSanPhamList(params: SanPhamListParams, enabled = true) {
  return useQuery({
    queryKey: keys.sanPham.list(params),
    queryFn: () => sanPhamApi.list(params),
    placeholderData: keepPreviousData,
    enabled,
  });
}

/** Chi tiết một sản phẩm. `id = null` thì không gọi. */
export function useSanPhamDetail(id: string | null) {
  return useQuery({
    queryKey: keys.sanPham.detail(id ?? ''),
    queryFn: () => sanPhamApi.detail(id as string),
    enabled: id !== null,
  });
}

/** Đếm theo nhóm và theo cảnh báo trên TOÀN danh mục — nuôi thanh nhóm và hàng
    thẻ cảnh báo đầu màn. Chỉ nhận CLB và ô tìm kiếm: các bộ lọc khác (nhóm,
    trạng thái, cảnh báo) chính là thứ người dùng bấm trên hai dải này, số đếm
    phải giữ nguyên khi bấm chứ không tự thu hẹp theo. */
export function useTongQuanSanPham(params: { locationId?: string; search?: string }) {
  return useQuery({
    queryKey: keys.sanPham.tongQuan(params),
    queryFn: () => sanPhamApi.tongQuan(params),
    placeholderData: keepPreviousData,
  });
}

/** Danh sách khuyến mãi. Ít bản ghi nên không phân trang. */
export function useKhuyenMaiList() {
  return useQuery({
    queryKey: keys.khuyenMai.all,
    queryFn: () => sanPhamApi.listKhuyenMai(),
  });
}
