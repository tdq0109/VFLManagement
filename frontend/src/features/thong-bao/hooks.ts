import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { invalidateAffected, keys } from '@/lib/query/keys';
import { thongBaoApi } from './api';

/* Job sinh thông báo chạy mỗi 5 phút (DotFScheduleJob); hỏi lại mỗi phút là đủ, và khi người dùng
   quay lại tab. Lỗi mạng ở chuông không được làm phiền — chuông chỉ ẩn số. */
export function useHopThu(caDaXuLy = false) {
  return useQuery({
    queryKey: keys.thongBao.hopThu(caDaXuLy),
    queryFn: () => thongBaoApi.hopThu(caDaXuLy),
    refetchInterval: 60_000,
    refetchOnWindowFocus: true,
    retry: false,
  });
}

export function useDaDoc() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (id: string) => thongBaoApi.daDoc(id),
    onSuccess: () => invalidateAffected(qc, 'thongBaoThayDoi'),
  });
}

export function useDocHet() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () => thongBaoApi.docHet(),
    onSuccess: () => invalidateAffected(qc, 'thongBaoThayDoi'),
  });
}
