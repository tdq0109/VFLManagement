import { api } from '@/lib/api';
import type { BangQuyen } from './types';

/* Nơi duy nhất biết đường dẫn của màn Vai trò & quyền.
     QuyenVaiTroController  @RequestMapping("/api/v1/vai-tro-quyen") */

const BASE = '/v1/vai-tro-quyen';

export const vaiTroQuyenApi = {
  xem(): Promise<BangQuyen> {
    return api.get<BangQuyen>(BASE);
  },

  /** V53 — bật / tắt "Làm việc ở mọi CLB" của vai trò; trả lại cả bảng đã cập nhật. */
  doiMoiClb(vaiTroId: string, moiClb: boolean): Promise<BangQuyen> {
    return api.put<BangQuyen>(`${BASE}/${vaiTroId}/moi-clb`, { moiClb });
  },

  /** Thay TOÀN BỘ tập quyền của vai trò; trả lại cả bảng đã cập nhật. */
  sua(vaiTroId: string, quyen: string[]): Promise<BangQuyen> {
    return api.put<BangQuyen>(`${BASE}/${vaiTroId}`, { quyen });
  },
};
