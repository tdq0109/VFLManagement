'use client';

import { useState } from 'react';
import Link from 'next/link';
import { Bell } from 'lucide-react';
import { Button, Drawer, Pill, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { manXuLy } from './api';
import { useDaDoc, useDocHet, useHopThu } from './hooks';
import type { MucDoThongBao, ThongBao } from './types';

/* SYS-05 — chuông thông báo trên thanh đầu trang.

   Mỗi dòng là một VIỆC cần người nhận làm (Lead chưa giao, lịch PT chờ xác nhận, yêu cầu chờ
   duyệt…), không phải tin nhắn: khi điều kiện hết (đã giao, đã duyệt) job tự đóng việc, người
   dùng không phải xoá. "Đã đọc" chỉ tắt số đỏ; việc còn mở vẫn nằm trong hộp tới khi xử lý xong. */

const TONE: Record<MucDoThongBao, 'bad' | 'warn' | 'default'> = {
  critical: 'bad',
  warning: 'warn',
  info: 'default',
};

export function ChuongThongBao() {
  const t = useT();
  const [mo, setMo] = useState(false);
  const [caDaXuLy, setCaDaXuLy] = useState(false);
  const dem = useHopThu(false);
  const hop = useHopThu(caDaXuLy);
  const docHet = useDocHet();
  const chuaDoc = dem.data?.chuaDoc ?? 0;

  return (
    <>
      <Button variant="ghost" size="icon" className="relative rounded-full border-0 bg-transparent hover:bg-bg"
        onClick={() => setMo(true)}
        aria-label={chuaDoc > 0 ? t('thongBao.moChuongCo', { so: chuaDoc }) : t('thongBao.moChuong')}
      >
        <Bell className="h-4 w-4" aria-hidden />
        {chuaDoc > 0 ? (
          <span className="absolute -right-0.5 -top-0.5 min-w-4 rounded-full bg-pill-bad-fg px-1 text-center text-2xs font-semibold leading-4 text-surface">
            {chuaDoc > 99 ? '99+' : chuaDoc}
          </span>
        ) : null}
      </Button>

      <Drawer
        open={mo}
        onOpenChange={setMo}
        title={t('thongBao.tieuDe')}
        description={t('thongBao.moTa', { so: dem.data?.dangMo ?? 0 })}
      >
        <div className="space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <label className="flex items-center gap-2 text-sm text-ink">
              <input type="checkbox" checked={caDaXuLy} onChange={(e) => setCaDaXuLy(e.target.checked)} />
              {t('thongBao.caDaXuLy')}
            </label>
            {chuaDoc > 0 ? (
              <Button size="sm" variant="ghost" disabled={docHet.isPending} onClick={() => docHet.mutate()}>
                {t('thongBao.docHet')}
              </Button>
            ) : null}
          </div>
          <QueryState
            isLoading={hop.isLoading}
            isError={hop.isError}
            error={hop.error}
            isEmpty={(hop.data?.items ?? []).length === 0}
            emptyText={t('thongBao.trong')}
            onRetry={() => void hop.refetch()}
          >
            <ul className="divide-y divide-line">
              {(hop.data?.items ?? []).map((tb) => (
                <DongThongBao key={tb.id} tb={tb} onMo={() => setMo(false)} />
              ))}
            </ul>
          </QueryState>
        </div>
      </Drawer>
    </>
  );
}

function DongThongBao({ tb, onMo }: { tb: ThongBao; onMo: () => void }) {
  const t = useT();
  const daDoc = useDaDoc();
  const href = manXuLy(tb);

  return (
    <li className={cn('space-y-1 py-3 text-sm', tb.daXuLy && 'opacity-60')}>
      <div className="flex items-start justify-between gap-2">
        <span className={cn('text-ink', !tb.daDoc && !tb.daXuLy && 'font-semibold')}>{tb.tieuDe}</span>
        {tb.daXuLy ? (
          <Pill tone="ok">{t('thongBao.daXuLy')}</Pill>
        ) : (
          <Pill tone={TONE[tb.mucDo] ?? 'default'}>{t(`thongBao.mucDo.${tb.mucDo}`)}</Pill>
        )}
      </div>
      {tb.noiDung ? <p className="text-muted">{tb.noiDung}</p> : null}
      <div className="flex flex-wrap items-center gap-3 text-xs text-muted">
        <span>{tb.taoLuc}</span>
        {tb.hanXuLy ? <span>{t('thongBao.han', { luc: tb.hanXuLy })}</span> : null}
        {href && !tb.daXuLy ? (
          <Link
            href={href}
            className="font-semibold text-ink underline"
            onClick={() => {
              if (!tb.daDoc) daDoc.mutate(tb.id);
              onMo();
            }}
          >
            {t('thongBao.xuLy')}
          </Link>
        ) : null}
        {!tb.daDoc && !tb.daXuLy ? (
          <Button variant="link" className="min-h-0 px-0 text-xs text-muted underline" onClick={() => daDoc.mutate(tb.id)}>
            {t('thongBao.danhDauDaDoc')}
          </Button>
        ) : null}
      </div>
    </li>
  );
}
