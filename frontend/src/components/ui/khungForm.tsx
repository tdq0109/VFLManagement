'use client';

import { useState } from 'react';
import { useT } from '@/components/shell/NgonNguProvider';
import { oNhapDau } from '@/lib/hooks/enterChuyenO';
import { useCanhBaoRoiTrang } from '@/lib/hooks/useChuaLuu';
import { ConfirmDialog } from './ConfirmDialog';

/* Phần dùng chung của Drawer và HopThoai khi chúng chứa form (CHUAN_UI.md §4):
   - `chuaLuu`: đóng bằng Esc / bấm nền / nút ✕ thì hỏi "Bỏ thay đổi?"; tải lại
     trang thì trình duyệt hỏi.
   - `focusODau`: mở ra là con trỏ ở ô nhập đầu tiên (bỏ qua nếu ô nào đó đã
     autoFocus). Chỉ trên máy có chuột — trên tablet tự bật bàn phím ảo che nửa
     màn là phiền hơn lợi.
   - Esc khi ô chọn bên trong đang mở thì chỉ đóng ô chọn, không đóng cả khung. */

interface Tuy {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  chuaLuu?: boolean;
  focusODau?: boolean;
}

const O_CHON_DANG_MO = '[role="combobox"][aria-expanded="true"], [aria-haspopup][aria-expanded="true"]';

export function useKhungForm({ open, onOpenChange, chuaLuu = false, focusODau = false }: Tuy) {
  const [hoiBo, setHoiBo] = useState(false);
  useCanhBaoRoiTrang(open && chuaLuu);

  function doiMo(mo: boolean) {
    if (!mo && chuaLuu) {
      setHoiBo(true);
      return;
    }
    onOpenChange(mo);
  }

  function khiMoTuFocus(e: Event) {
    if (!focusODau) return;
    if (!window.matchMedia('(pointer: fine)').matches) return;
    const khung = e.currentTarget as HTMLElement | null;
    const o = khung ? oNhapDau(khung) : undefined;
    if (!o) return;
    e.preventDefault();
    o.focus();
  }

  function khiEsc(e: KeyboardEvent) {
    const khung = (e.target as HTMLElement | null)?.closest('[role="dialog"]');
    if (khung?.querySelector(O_CHON_DANG_MO)) e.preventDefault();
  }

  const hoiBoThayDoi = (
    <HoiBoThayDoi
      open={hoiBo}
      onOpenChange={setHoiBo}
      onBo={() => {
        setHoiBo(false);
        onOpenChange(false);
      }}
    />
  );

  return { doiMo, khiMoTuFocus, khiEsc, hoiBoThayDoi };
}

function HoiBoThayDoi({
  open,
  onOpenChange,
  onBo,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  onBo: () => void;
}) {
  const t = useT();
  return (
    <ConfirmDialog
      open={open}
      onOpenChange={onOpenChange}
      title={t('nen.boThayDoi.tieuDe')}
      description={t('nen.boThayDoi.moTa')}
      confirmLabel={t('action.boThayDoi')}
      cancelLabel={t('action.tiepTucSua')}
      danger
      onConfirm={onBo}
    />
  );
}
