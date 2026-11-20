'use client';

import { useState } from 'react';
import { Button, FormField, HopThoai, Pill, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { KhachTimThay } from '../types';

/* SYS-01 — SĐT vừa nhập đã có hồ sơ. Trùng chỉ là cảnh báo, nhưng người tạo phải chọn:
   "đúng người này" (mở hồ sơ cũ, không tạo mới) hoặc "người khác" kèm lý do (vd. con dùng
   SĐT của mẹ). Hồ sơ ngoài phạm vi chỉ hiện họ tên + SĐT che (SYS-10) và không mở được. */

interface Props {
  open: boolean;
  ds: KhachTimThay[];
  pending: boolean;
  loiLyDo?: string;
  onMoHoSo: (id: string) => void;
  onNguoiKhac: (lyDo: string) => void;
  onDong: () => void;
}

export function TrungSdtHop({ open, ds, pending, loiLyDo, onMoHoSo, onNguoiKhac, onDong }: Props) {
  const t = useT();
  const [lyDo, setLyDo] = useState('');

  return (
    <HopThoai
      open={open}
      onOpenChange={(o) => {
        if (!o) onDong();
      }}
      title={t('khachHang.srs.trungTieuDe')}
      description={t('khachHang.srs.trungMoTa', { so: ds.length })}
    >
      <div className="space-y-4">
        <ul className="divide-y divide-line rounded-control border border-line">
          {ds.map((k, i) => (
            <li key={k.id ?? `che-${i}`} className="flex items-center justify-between gap-3 px-3 py-2 text-sm">
              <div className="min-w-0">
                <div className="truncate font-medium text-ink">
                  {k.hoTen}
                  {k.maKhach ? <span className="ml-2 text-xs text-muted">{k.maKhach}</span> : null}
                </div>
                <div className="text-xs text-muted">
                  {k.soDienThoai ?? '—'}
                  {k.daChe ? ` · ${t('khachHang.srs.ngoaiPhamVi')}` : ''}
                </div>
              </div>
              {k.ngungDung ? <Pill tone="bad">{t('khachHang.srs.ngungDung')}</Pill> : null}
              {k.id && !k.daChe ? (
                <Button size="sm" variant="ghost" onClick={() => onMoHoSo(k.id as string)}>
                  {t('khachHang.srs.dungNguoiNay')}
                </Button>
              ) : null}
            </li>
          ))}
        </ul>

        <VungNhap>
        <form
          className="space-y-3 border-t border-line pt-3"
          onSubmit={(e) => {
            e.preventDefault();
            if (lyDo.trim()) onNguoiKhac(lyDo.trim());
          }}
        >
          <FormField
            label={t('khachHang.srs.lyDoNguoiKhac')}
            htmlFor="trung-ly-do"
            hint={t('khachHang.srs.lyDoNguoiKhacGoiY')}
            error={loiLyDo}
            required
          >
            <input id="trung-ly-do" className="field" value={lyDo} onChange={(e) => setLyDo(e.target.value)} />
          </FormField>
          <div className="flex justify-end gap-2">
            <Button variant="ghost" onClick={onDong}>
              {t('action.huy')}
            </Button>
            <Button type="submit" disabled={!lyDo.trim() || pending}>
              {pending ? t('state.dangLuu') : t('khachHang.srs.taoNguoiKhac')}
            </Button>
          </div>
        </form>
        </VungNhap>
      </div>
    </HopThoai>
  );
}
