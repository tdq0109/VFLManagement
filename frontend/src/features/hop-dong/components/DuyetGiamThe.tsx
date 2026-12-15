'use client';

import { useId, useState } from 'react';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, Pill } from '@/components/ui';
import { ApiError } from '@/lib/api';
import { fmtDateTime, money } from '@/lib/format';
import { cn } from '@/lib/utils';
import type { YeuCauDuyetGiam } from '../apiGiam';
import { useLenhDuyetGiam } from '../hooks/useDuyetGiam';

/* Thẻ một yêu cầu duyệt giảm tay (ORD-01) — dùng chung cho khu trên chi tiết hợp đồng và hàng
   chờ /ban-hang/duyet-giam. Nút chỉ hiện theo cờ backend tính (`duocDuyet`, `duocRut`): đúng cấp
   L1/L2 tại CLB của đơn (người lập cũng duyệt được). Ẩn nút không phải cơ chế bảo vệ — backend kiểm lại. */

const TONE = {
  'cho-duyet': 'warn',
  'da-duyet': 'ok',
  'tu-choi': 'bad',
  'da-huy': 'default',
} as const;

export function phanTram(tyLe: number): string {
  return new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 }).format(tyLe * 100);
}

export function DuyetGiamThe({
  yc,
  hienHopDong,
  className,
}: {
  yc: YeuCauDuyetGiam;
  /** Hàng chờ cần thấy hợp đồng / khách; khu trên chi tiết hợp đồng thì không. */
  hienHopDong?: boolean;
  className?: string;
}) {
  const t = useT();
  const uid = useId();
  const lenh = useLenhDuyetGiam();
  const [ghiChu, setGhiChu] = useState('');
  const loiGhiChu = lenh.error instanceof ApiError ? lenh.error.fieldError('ghiChu') : undefined;

  return (
    <div className={cn('space-y-2 rounded-control border border-line bg-surface p-3 text-sm', className)}>
      <div className="flex flex-wrap items-center gap-2">
        <Pill tone={TONE[yc.trangThai]}>{t(`dcGiam.trangThai.${yc.trangThai}`)}</Pill>
        <span className="font-medium text-ink">
          {t('dcGiam.yeuCauGiam', { so: money(yc.soTienGiam), pt: phanTram(yc.tyLe) })}
        </span>
        <span className="text-muted">· {t(`dcGiam.cap.${yc.cap}`)}</span>
        {hienHopDong && yc.maHopDong ? (
          <span className="text-muted">· {yc.maHopDong}{yc.khachTen ? ` — ${yc.khachTen}` : ''}</span>
        ) : null}
        {hienHopDong && yc.locationTen ? <span className="text-muted">· {yc.locationTen}</span> : null}
      </div>
      <p className="text-muted">
        {t('dcGiam.chiTietGiam', {
          niemYet: money(yc.giaNiemYet),
          khac: money(yc.giamKhac),
        })}
      </p>
      <p className="text-ink">
        <span className="text-muted">{t('dcGiam.lyDo')}: </span>
        {yc.lyDo}
      </p>
      <p className="text-xs text-muted">
        {t('dcGiam.nguoiLap', { ten: yc.nguoiLap.ten, luc: fmtDateTime(yc.luc) })}
        {yc.nguoiDuyet
          ? ` · ${t('dcGiam.nguoiQuyet', { ten: yc.nguoiDuyet.ten, luc: fmtDateTime(yc.lucDuyet ?? null) })}`
          : ''}
      </p>
      {yc.ghiChu ? (
        <p className="text-xs text-muted">
          {t('dcGiam.ghiChu')}: {yc.ghiChu}
        </p>
      ) : null}
      {!yc.conHieuLuc && yc.trangThai !== 'da-huy' ? (
        <p className="text-xs text-warn">{t('dcGiam.khongConHieuLuc')}</p>
      ) : null}

      {yc.duocDuyet ? (
        <div className="space-y-2">
          <label htmlFor={`${uid}-gc`} className="sr-only">
            {t('dcGiam.ghiChu')}
          </label>
          <textarea
            id={`${uid}-gc`}
            rows={2}
            maxLength={500}
            placeholder={t('dcGiam.ghiChuGoiY')}
            className="w-full rounded-control border border-line bg-surface px-3 py-2 text-sm text-ink"
            value={ghiChu}
            onChange={(e) => setGhiChu(e.target.value)}
          />
          {loiGhiChu ? <p className="text-xs text-bad">{loiGhiChu}</p> : null}
          <div className="flex flex-wrap gap-2">
            <Button
              size="sm"
              disabled={lenh.isPending}
              onClick={() => lenh.mutate({ loai: 'duyet', id: yc.id, ghiChu: ghiChu.trim() || undefined })}
            >
              {t('dcGiam.nut.duyet')}
            </Button>
            <Button
              size="sm"
              variant="danger"
              disabled={lenh.isPending}
              title={ghiChu.trim() ? undefined : t('dcGiam.canGhiChuTuChoi')}
              onClick={() => lenh.mutate({ loai: 'tu-choi', id: yc.id, ghiChu: ghiChu.trim() })}
            >
              {t('dcGiam.nut.tuChoi')}
            </Button>
          </div>
        </div>
      ) : null}
      {yc.duocRut ? (
        <Button
          size="sm"
          variant="ghost"
          disabled={lenh.isPending}
          onClick={() => lenh.mutate({ loai: 'rut', id: yc.id })}
        >
          {t('dcGiam.nut.rut')}
        </Button>
      ) : null}
    </div>
  );
}
