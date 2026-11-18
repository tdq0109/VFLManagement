'use client';

import { useCallback, useSyncExternalStore } from 'react';

/* Khối phụ đóng / mở được (thống kê, xếp hạng…) nhớ lựa chọn của người dùng
   trên máy này (CHUAN_UI.md §5 — khối phụ không đẩy danh sách khỏi màn đầu:
   mặc định thu gọn, ai mở thì lần sau vẫn mở).

   Đọc qua useSyncExternalStore: lúc dựng ở server và lần hydrate đầu dùng
   `macDinh`, nên không lệch HTML; sau đó mới lấy giá trị đã nhớ. */

const SU_KIEN = 'vfl:nhoMo';
/* Dự phòng khi trình duyệt chặn localStorage: vẫn đổi được trong phiên trang. */
const tamThoi = new Map<string, boolean>();

function doc(khoa: string, macDinh: boolean): boolean {
  const tam = tamThoi.get(khoa);
  if (tam !== undefined) return tam;
  try {
    const v = window.localStorage.getItem(khoa);
    return v === null ? macDinh : v === '1';
  } catch {
    return macDinh;
  }
}

function nghe(baoDoi: () => void) {
  window.addEventListener(SU_KIEN, baoDoi);
  window.addEventListener('storage', baoDoi);
  return () => {
    window.removeEventListener(SU_KIEN, baoDoi);
    window.removeEventListener('storage', baoDoi);
  };
}

/** `[mo, datMo]` — `khoa` đặt theo màn + khối, vd. 'vfl.lead.hieuSuat'. */
export function useNhoMo(khoa: string, macDinh = false): readonly [boolean, (mo: boolean) => void] {
  const mo = useSyncExternalStore(
    nghe,
    () => doc(khoa, macDinh),
    () => macDinh,
  );
  const datMo = useCallback(
    (moi: boolean) => {
      tamThoi.set(khoa, moi);
      try {
        window.localStorage.setItem(khoa, moi ? '1' : '0');
      } catch {
        /* Không ghi được thì chỉ mất phần nhớ qua lần tải sau. */
      }
      window.dispatchEvent(new Event(SU_KIEN));
    },
    [khoa],
  );
  return [mo, datMo] as const;
}
