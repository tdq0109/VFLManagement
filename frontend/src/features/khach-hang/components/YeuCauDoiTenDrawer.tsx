'use client';

import { useState } from 'react';
import { Button, Drawer } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useDuyetDoiTen } from '../hooks/useKhachHangMutations';
import type { YeuCauDoiTen } from '../types';

/* SYS-06 — yêu cầu đổi họ tên đang chờ, chỉ những yêu cầu người xem duyệt được (Quản lý CLB
   tại CLB của khách, hoặc điều hành). Từ chối bắt buộc ghi lý do. */

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  ds: YeuCauDoiTen[];
  onMoHoSo: (id: string) => void;
}

export function YeuCauDoiTenDrawer({ open, onOpenChange, ds, onMoHoSo }: Props) {
  const t = useT();
  return (
    <Drawer open={open} onOpenChange={onOpenChange} title={t('khachHang.srs.yeuCauDoiTenTieuDe')}
      description={t('khachHang.srs.yeuCauDoiTenMoTa')}>
      {ds.length === 0 ? (
        <p className="text-sm text-muted">{t('khachHang.srs.khongCoYeuCau')}</p>
      ) : (
        <ul className="space-y-3">
          {ds.map((yc) => (
            <DongYeuCau key={yc.id} yc={yc} onMoHoSo={onMoHoSo} />
          ))}
        </ul>
      )}
    </Drawer>
  );
}

function DongYeuCau({ yc, onMoHoSo }: { yc: YeuCauDoiTen; onMoHoSo: (id: string) => void }) {
  const t = useT();
  const duyet = useDuyetDoiTen();
  const [ghiChu, setGhiChu] = useState('');
  return (
    <li className="space-y-2 rounded-card border border-line p-3 text-sm">
      <Button variant="link" className="justify-start px-0 text-left font-medium" onClick={() => onMoHoSo(yc.khachHangId)}>
        {yc.maKhach ?? yc.khachHangId}
      </Button>
      <p className="text-ink">{t('khachHang.srs.yeuCauCho', { cu: yc.hoTenCu ?? '—', moi: yc.hoTenMoi })}</p>
      <p className="text-xs text-muted">
        {t('khachHang.srs.yeuCauBoi', {
          ai: yc.nguoiYeuCau ?? '—',
          luc: new Date(yc.yeuCauLuc).toLocaleString('vi-VN', { dateStyle: 'short', timeStyle: 'short' }),
        })}{' '}
        · {yc.lyDo}
      </p>
      <div className="flex flex-wrap items-center gap-2">
        <input
          aria-label={t('khachHang.srs.ghiChuDuyet')}
          placeholder={t('khachHang.srs.ghiChuDuyet')}
          className="field max-w-xs text-sm"
          value={ghiChu}
          onChange={(e) => setGhiChu(e.target.value)}
        />
        <Button size="sm" disabled={duyet.isPending}
          onClick={() => duyet.mutate({ id: yc.id, input: { dongY: true, ghiChu: ghiChu.trim() || undefined } })}>
          {t('khachHang.srs.duyet')}
        </Button>
        <Button size="sm" variant="danger" disabled={duyet.isPending || !ghiChu.trim()} title={t('khachHang.srs.tuChoiCanLyDo')}
          onClick={() => duyet.mutate({ id: yc.id, input: { dongY: false, ghiChu: ghiChu.trim() } })}>
          {t('khachHang.srs.tuChoi')}
        </Button>
      </div>
    </li>
  );
}
