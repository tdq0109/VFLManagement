import { api } from '@/lib/api';
import type { GoiSapHetHan, KetQuaQuet } from './types';

/* Nơi duy nhất biết đường dẫn của màn tái tục.
     TaiTucController  @RequestMapping("/api/v1/tai-tuc") */

const BASE = '/v1/tai-tuc';

export const taiTucApi = {
  /** `cuaToi` (01/11): chỉ gói của khách người đăng nhập phụ trách, ở mọi CLB — tab của Sale. */
  sapHetHan(locationId?: string, cuaToi?: boolean): Promise<GoiSapHetHan[]> {
    return api.get<GoiSapHetHan[]>(`${BASE}/sap-het-han`, {
      query: { locationId, cuaToi: cuaToi ? 'true' : undefined },
    });
  },

  /** Chạy JOB-04 ngay cho tenant (không chờ 07:00). Chạy lại không tạo trùng (AC-068). */
  quet(): Promise<KetQuaQuet> {
    return api.post<KetQuaQuet>(`${BASE}/quet`, {});
  },
};
