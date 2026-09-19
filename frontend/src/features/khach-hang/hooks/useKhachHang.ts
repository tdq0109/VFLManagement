import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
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
