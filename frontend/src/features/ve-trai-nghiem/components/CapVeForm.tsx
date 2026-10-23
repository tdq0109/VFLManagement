'use client';

import { useState } from 'react';
import { Button, FormField } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { ApiError } from '@/lib/api';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import type { LeadChiTiet } from '@/features/lead/types';
import { useCapVe, useLoaiVe } from '../hooks';
import type { LoaiVe } from '../types';

/* Cấp vé trải nghiệm từ Lead (CRM-08).

   Danh sách là các LOẠI vé đang cấp được tại CLB (sản phẩm loại "Vé trải
   nghiệm"), kèm số lần khách này đã nhận. Loại đã nhận đủ số lần cho phép
   (RV-T21) hiện mờ và không chọn được — backend cũng chặn (TRIAL_NOT_ELIGIBLE).

   Vé 0đ dùng được ngay. Vé có phí sinh đơn chờ thu: thu ở khối "Vé trải
   nghiệm" bên phải sau khi cấp. */

export function moTaLoaiVe(t: ReturnType<typeof useT>, v: Pick<LoaiVe, 'dichVu' | 'cachTinh' | 'soBuoi' | 'soNgay' | 'tinhTu'>) {
  const dv = t(`sanPham.ve.dichVu.${v.dichVu}`);
  const cach =
    v.cachTinh === 'theo-buoi'
      ? t('sanPham.ve.moTaTheoBuoi', { so: v.soBuoi ?? 0 })
      : t(v.tinhTu === 'lan-dau' ? 'sanPham.ve.moTaTheoNgayLanDau' : 'sanPham.ve.moTaTheoNgay', { so: v.soNgay ?? 0 });
  return `${dv} · ${cach}`;
}

export function CapVeForm({ lead, onXong }: { lead: LeadChiTiet; onXong: () => void }) {
  const t = useT();
  const { current, options } = useLocationScope();
  const [clb, setClb] = useState(
    lead.locationId ?? (current !== ALL_LOCATIONS ? current : undefined) ?? (options.length === 1 ? options[0]?.id : '') ?? '',
  );
  const loai = useLoaiVe({ khachHangId: lead.khachHang.id, locationId: clb || undefined });
  const [chon, setChon] = useState<string>('');
  const cap = useCapVe();
  const loi = cap.error instanceof ApiError ? cap.error : null;

  function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!chon) return;
    cap.mutate({ leadId: lead.id, sanPhamId: chon, locationId: clb || undefined }, { onSuccess: onXong });
  }

  const ds = loai.data ?? [];
  return (
    <form onSubmit={submit} className="space-y-3" noValidate>
      {options.length > 1 || !clb ? (
        <FormField label={t('veTraiNghiem.clb')} htmlFor="ve-clb" error={loi?.fieldError('locationId')} required>
          <select id="ve-clb" className="field" value={clb} onChange={(e) => setClb(e.target.value)}>
            <option value="">{t('veTraiNghiem.chonClb')}</option>
            {options.map((o) => (
              <option key={o.id} value={o.id}>
                {o.name}
              </option>
            ))}
          </select>
        </FormField>
      ) : null}

      <FormField label={t('veTraiNghiem.loaiVe')} error={loi?.fieldError('sanPhamId')} required>
        {loai.isLoading ? (
          <p className="text-sm text-muted">{t('state.dangTai')}</p>
        ) : ds.length === 0 ? (
          <p className="rounded-control border border-line bg-bg/60 px-3 py-2 text-sm text-muted">
            {t('veTraiNghiem.chuaCoLoai')}
          </p>
        ) : (
          <ul className="space-y-1.5" role="radiogroup">
            {ds.map((v) => {
              const het = v.conNhanDuoc === false;
              return (
                <li key={v.sanPhamId}>
                  <label
                    className={cn(
                      'flex cursor-pointer items-start gap-2 rounded-control border px-3 py-2',
                      chon === v.sanPhamId ? 'border-brand bg-brand-tint' : 'border-line',
                      het && 'cursor-not-allowed opacity-50',
                    )}
                  >
                    <input
                      type="radio"
                      name="loai-ve"
                      className="mt-1"
                      value={v.sanPhamId}
                      disabled={het}
                      checked={chon === v.sanPhamId}
                      onChange={() => setChon(v.sanPhamId)}
                    />
                    <span className="min-w-0 flex-1">
                      <span className="flex items-center justify-between gap-2">
                        <span className="truncate text-sm font-medium text-ink">{v.ten}</span>
                        <span className="shrink-0 text-sm font-semibold tabular-nums text-ink">
                          {v.gia > 0 ? money(v.gia) : t('veTraiNghiem.mienPhi')}
                        </span>
                      </span>
                      <span className="block text-xs text-muted">{moTaLoaiVe(t, v)}</span>
                      <span className="block text-[11px] text-muted">
                        {t('veTraiNghiem.daNhanTren', { da: v.daNhan ?? 0, toiDa: v.gioiHanMoiKhach })}
                      </span>
                    </span>
                  </label>
                </li>
              );
            })}
          </ul>
        )}
      </FormField>

      <div className="flex justify-end gap-2 border-t border-line pt-3">
        <Button type="button" variant="ghost" onClick={onXong}>
          {t('action.huy')}
        </Button>
        <Button type="submit" disabled={!chon || !clb || cap.isPending}>
          {cap.isPending ? t('state.dangLuu') : t('veTraiNghiem.capVe')}
        </Button>
      </div>
    </form>
  );
}
