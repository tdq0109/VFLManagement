'use client';

import { useId, useState } from 'react';
import { ArrowRightLeft, RotateCcw, UserX, X } from 'lucide-react';
import { Button, ConfirmDialog } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api/types';
import { useHangLoat } from '../../hooks/useNhanSuMutations';
import type { HanhDongHangLoat, KetQuaHangLoat } from '../../types';

/* Thanh thao tác hàng loạt của danh bạ — nổi ở đáy màn khi đã chọn ≥ 1 người.

   Chuyển CLB (chọn CLB rồi bấm Chuyển) · Ngừng làm việc (hỏi lại, vì khoá luôn
   tài khoản) · Kích hoạt lại · Bỏ chọn. Backend tự bỏ qua người ngang/cao cấp
   hơn hoặc ngoài phạm vi và trả lý do; danh sách bị bỏ qua hiện ngay dưới thanh
   (đóng được), giữ lại cả sau khi đã bỏ chọn. Xong một lệnh thì bỏ chọn. */

interface Props {
  ids: readonly string[];
  locations: Location[];
  onBoChon: () => void;
}

export function ThanhHangLoat({ ids, locations, onBoChon }: Props) {
  const t = useT();
  const uid = useId();
  const hangLoat = useHangLoat();
  const [clbDich, setClbDich] = useState('');
  const [hoiNgung, setHoiNgung] = useState(false);
  const [boQua, setBoQua] = useState<KetQuaHangLoat['boQua']>([]);

  function chay(hanhDong: HanhDongHangLoat) {
    setBoQua([]);
    hangLoat.mutate(
      { ids: [...ids], hanhDong, locationId: hanhDong === 'chuyen-clb' ? clbDich : undefined },
      {
        onSuccess: (kq) => {
          setBoQua(kq.boQua);
          setHoiNgung(false);
          setClbDich('');
          onBoChon();
        },
      },
    );
  }

  const dang = hangLoat.isPending;

  return (
    <>
      {boQua.length ? (
        <div role="status" className="rounded-card border border-warn/30 bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">
          <div className="flex items-start justify-between gap-2">
            <p className="font-semibold">{t('nhanSu.ds.boQuaTieuDe', { so: boQua.length })}</p>
            <Button variant="ghost" size="icon" className="border-0 bg-transparent text-pill-warn-fg hover:bg-surface/60"
              aria-label={t('action.dong')}
              onClick={() => setBoQua([])}
            >
              <X className="h-4 w-4" aria-hidden />
            </Button>
          </div>
          <ul className="mt-1 space-y-0.5 text-xs">
            {boQua.map((b) => (
              <li key={b.id}>
                <span className="font-semibold">{b.hoTen ?? b.id}</span> — {b.lyDo}
              </li>
            ))}
          </ul>
        </div>
      ) : null}

      {ids.length ? (
        <div
          role="toolbar"
          aria-label={t('nhanSu.ds.thaoTacHangLoat')}
          className="sticky bottom-3 z-20 flex flex-wrap items-center gap-2 rounded-card border border-brand/30 bg-surface px-3 py-2 text-sm shadow-menu"
        >
          <span className="font-semibold tabular-nums text-brand-ink">{t('nhanSu.ds.daChon', { so: ids.length })}</span>
          <span className="hidden h-5 w-px bg-line sm:block" aria-hidden />

          <div className="flex items-center gap-1">
            <label htmlFor={`${uid}-clb`} className="sr-only">
              {t('nhanSu.ds.chuyenClbDen')}
            </label>
            <select
              id={`${uid}-clb`}
              className="field h-8 w-auto min-w-36 py-0 text-xs"
              value={clbDich}
              onChange={(e) => setClbDich(e.target.value)}
              disabled={dang}
            >
              <option value="">{t('nhanSu.ds.chuyenClbDen')}</option>
              {locations.map((l) => (
                <option key={l.id} value={l.id}>
                  {l.name}
                </option>
              ))}
            </select>
            <Button size="sm" variant="subtle" disabled={!clbDich || dang} onClick={() => chay('chuyen-clb')}>
              <ArrowRightLeft className="h-3.5 w-3.5" aria-hidden />
              {t('nhanSu.ds.chuyenClb')}
            </Button>
          </div>

          <Button size="sm" variant="ghost" disabled={dang} onClick={() => setHoiNgung(true)}>
            <UserX className="h-3.5 w-3.5 text-bad" aria-hidden />
            {t('nhanSu.ds.ngungLam')}
          </Button>
          <Button size="sm" variant="ghost" disabled={dang} onClick={() => chay('kich-hoat')}>
            <RotateCcw className="h-3.5 w-3.5" aria-hidden />
            {t('nhanSu.ds.kichHoatLai')}
          </Button>
          <Button size="sm" variant="ghost" disabled={dang} onClick={onBoChon} className="ml-auto">
            <X className="h-3.5 w-3.5" aria-hidden />
            {t('nhanSu.ds.boChon')}
          </Button>
        </div>
      ) : null}

      <ConfirmDialog
        open={hoiNgung}
        onOpenChange={setHoiNgung}
        danger
        pending={dang}
        title={t('nhanSu.ds.ngungHoi', { so: ids.length })}
        description={t('nhanSu.ds.ngungGiaiThich')}
        confirmLabel={t('nhanSu.ds.ngungLam')}
        onConfirm={() => chay('ngung')}
      />
    </>
  );
}
