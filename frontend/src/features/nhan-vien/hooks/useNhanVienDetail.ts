import { useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { nhanVienApi } from '../api';

/** Hồ sơ một nhân viên. `id = null` thì không gọi. */
export function useNhanVienDetail(id: string | null) {
  return useQuery({
    queryKey: keys.nhanVien.detail(id ?? ''),
    queryFn: () => nhanVienApi.detail(id as string),
    enabled: id !== null,
  });
}

/** Danh mục vị trí công việc — ít đổi. */
export function useDanhMucNhanVien(enabled = true) {
  return useQuery({
    queryKey: keys.nhanVien.danhMuc,
    queryFn: () => nhanVienApi.danhMuc(),
    enabled,
    staleTime: 10 * 60_000,
  });
}
