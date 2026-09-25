import { useMutation } from '@tanstack/react-query';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { nhanSuApi } from '../nhanSuApi';

/* Hook riêng của khu Bảng lương. Gợi ý dòng phiếu lương là lệnh ĐỌC nhưng chạy
   theo cú bấm ("Gợi ý từ bảng lương") và kết quả đổ thẳng vào form đang soạn —
   không cần cache, nên dùng useMutation thay vì useQuery. */

export function useGoiYPhieu() {
  const baoLoi = useBaoLoiGhi();
  return useMutation({
    mutationFn: (v: { nhanVienId: string; ky: string }) => nhanSuApi.goiYPhieu(v.nhanVienId, v.ky),
    onError: baoLoi,
  });
}
