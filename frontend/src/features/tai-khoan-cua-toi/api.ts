import { api } from '@/lib/api';
import type { DoiMatKhauInput, TaiKhoanCuaToi } from './types';

/* Nơi duy nhất biết đường dẫn của "Tài khoản của tôi".
     TaiKhoanCuaToiController  @RequestMapping("/api/v1/tai-khoan-cua-toi")

   Không nhận id tài khoản: backend lấy từ phiên đăng nhập, nên không có đường nào đọc / đổi mật
   khẩu tài khoản người khác từ đây. */

const BASE = '/v1/tai-khoan-cua-toi';

export const taiKhoanCuaToiApi = {
  xem(): Promise<TaiKhoanCuaToi> {
    return api.get<TaiKhoanCuaToi>(BASE);
  },

  /** Đổi xong: phiên này giữ nguyên, mọi thiết bị khác bị đăng xuất. */
  doiMatKhau(input: DoiMatKhauInput): Promise<void> {
    return api.post<void>(`${BASE}/doi-mat-khau`, input);
  },
};
