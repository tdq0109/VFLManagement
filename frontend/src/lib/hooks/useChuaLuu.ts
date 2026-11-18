'use client';

import { useEffect, useState } from 'react';

/* Form đang sửa dở — để Drawer / HopThoai hỏi "Bỏ thay đổi?" trước khi đóng
   (truyền vào prop `chuaLuu`), và trình duyệt hỏi trước khi rời trang.

   ```tsx
   const chuaLuu = useChuaLuu(giaTriBanDau, form);
   <Drawer open={mo} onOpenChange={setMo} chuaLuu={chuaLuu && !luu.isPending}>…
   ```
   Lưu xong thì đóng bằng setMo(false) trực tiếp — không đi qua câu hỏi. */

/** So giá trị lúc mở form với giá trị hiện tại. Ảnh chụp ban đầu lấy ở lần
    render đầu, và chụp lại khi `khoa` đổi — truyền id bản ghi (hoặc
    `${id}-${capNhatLuc}`) để form nạp dữ liệu sau khi mở không bị coi là đã sửa. */
export function useChuaLuu<T>(banDau: T, hienTai: T, khoa?: string | number): boolean {
  const [moc, setMoc] = useState(() => ({ khoa, chup: JSON.stringify(banDau) }));
  if (moc.khoa !== khoa) setMoc({ khoa, chup: JSON.stringify(banDau) });
  return JSON.stringify(hienTai) !== moc.chup;
}

/** Hỏi của trình duyệt khi tải lại / đóng tab lúc `bat`. */
export function useCanhBaoRoiTrang(bat: boolean): void {
  useEffect(() => {
    if (!bat) return;
    function truocKhiRoi(e: BeforeUnloadEvent) {
      e.preventDefault();
      /* Chrome cũ cần returnValue khác rỗng mới hiện hộp hỏi. */
      e.returnValue = '';
    }
    window.addEventListener('beforeunload', truocKhiRoi);
    return () => window.removeEventListener('beforeunload', truocKhiRoi);
  }, [bat]);
}
