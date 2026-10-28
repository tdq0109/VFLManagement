import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { khachHangApi } from '../api';
import type { KhachHangListParams } from '../types';

/** Danh sách khách hàng có tìm kiếm + phân trang. Giữ trang cũ khi đang tải
    trang mới để bảng không nhấp nháy. */
export function useKhachHangList(params: KhachHangListParams, scope: object, enabled = true) {
  return useQuery({
    queryKey: keys.khachHang.list(params, scope),
    queryFn: () => khachHangApi.list(params),
    placeholderData: keepPreviousData,
    enabled,
    retry: false,
  });
}

export function useKhachHangDetail(id: string | null, scope: object, enabled = true) {
  return useQuery({
    queryKey: keys.khachHang.detail(id ?? '', scope),
    queryFn: () => khachHangApi.detail(id as string),
    enabled: enabled && id !== null,
    retry: false,
  });
}

/** Gói của một khách hàng. Chỉ tải khi đã mở panel chi tiết. */
export function useGoiCuaKhachHang(id: string | null, scope: object, enabled = true) {
  return useQuery({
    queryKey: keys.khachHang.packages(id ?? '', scope),
    queryFn: () => khachHangApi.goi(id as string),
    enabled: enabled && id !== null,
    retry: false,
  });
}

/** SRS v1.0: phần hồ sơ mới (khoá tên, đồng ý, giám hộ, ngừng dùng) của một khách. */
export function useHoSoSrs(id: string | null, scope: object, enabled = true) {
  return useQuery({
    queryKey: keys.khachHang.hoSoSrs(id ?? '', scope),
    queryFn: () => khachHangApi.hoSoSrs(id as string),
    enabled: enabled && id !== null,
    retry: false,
  });
}

/** SYS-06: yêu cầu đổi họ tên đang chờ người xem duyệt (rỗng nếu không có quyền ở đâu). */
export function useYeuCauDoiTen(scope: object, enabled = true) {
  return useQuery({
    queryKey: keys.khachHang.yeuCauDoiTen(scope),
    queryFn: () => khachHangApi.yeuCauDoiTen(),
    enabled,
    retry: false,
  });
}

/** SYS-10: tra cứu toàn công ty, gõ từ 2 ký tự, chờ 350 ms sau lần gõ cuối. */
export function useTraCuuKhach(q: string, scope: object) {
  const tu = useDebouncedValue(q.trim(), 350);
  return useQuery({
    queryKey: keys.khachHang.traCuu(tu, scope),
    queryFn: () => khachHangApi.traCuu(tu),
    enabled: tu.length >= 2,
    retry: false,
  });
}
