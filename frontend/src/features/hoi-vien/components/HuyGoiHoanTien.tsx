'use client';

/* Đợt C (MEM-10, PTP-09 → PAY-09) — sau khi yêu cầu huỷ gói đã ÁP DỤNG: hiện các yêu cầu hoàn
   gắn với lần huỷ này và nút "Lập yêu cầu hoàn" mở form của nhóm Tiền.
   Huỷ gói KHÔNG tự sinh hoàn (AC-046): hoàn là bước riêng, do Quản lý CLB lập, số tiền nhập tay. */

import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Banknote } from 'lucide-react';
import { Button, Pill, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { keys } from '@/lib/query/keys';
import { YeuCauHoanForm } from '@/features/tien';
import { hoiVienApi } from '../api';
import type { MembershipChangeRequest } from '../types';

export function HuyGoiHoanTien({ request }: { request: MembershipChangeRequest }) {
  const t = useT();
  const qc = useQueryClient();
  const [mo, setMo] = useState(false);
  /* Khoá con của keys.hoiVien.all: mọi lệnh ghi hội viên đều làm mới danh sách này. */
  const khoa = [...keys.hoiVien.all, 'hoan-theo-huy-goi', request.id] as const;
  const hoan = useQuery({ queryKey: khoa, queryFn: () => hoiVienApi.refundsOfChange(request.id) });

  if (request.requestType !== 'cancellation' || request.status !== 'applied') return null;

  return (
    <div className="space-y-2 border-t border-line pt-4">
      <div className="flex items-center justify-between gap-2">
        <p className="text-sm font-semibold text-ink">{t('dcGoi.huy.hoanTitle')}</p>
        {request.orderId && request.locationId && !mo ? (
          <Button size="sm" variant="ghost" onClick={() => setMo(true)}><Banknote className="h-4 w-4" />{t('dcGoi.huy.lapHoan')}</Button>
        ) : null}
      </div>
      <p className="text-xs text-muted">{t('dcGoi.huy.khongTuHoan')}</p>
      <QueryState isLoading={hoan.isLoading} isError={hoan.isError} error={hoan.error} isEmpty={(hoan.data ?? []).length === 0} emptyText={t('dcGoi.huy.chuaCoHoan')} onRetry={() => hoan.refetch()}>
        <div className="divide-y divide-line">
          {(hoan.data ?? []).map((h) => (
            <div key={h.id} className="flex items-center justify-between gap-2 py-2 text-sm">
              <span className="text-ink">{money(h.soTien)}{h.soPhieuChi ? ` · ${h.soPhieuChi}` : ''}</span>
              <Pill tone={h.trangThai === 'da-chi' ? 'ok' : h.trangThai === 'tu-choi' || h.trangThai === 'da-huy' ? 'bad' : 'warn'}>
                {t(`dcGoi.huy.hoanTrangThai.${h.trangThai || 'khac'}`)}
              </Pill>
            </div>
          ))}
        </div>
      </QueryState>
      {mo && request.orderId && request.locationId ? (
        <YeuCauHoanForm
          orderId={request.orderId}
          locationId={request.locationId}
          lyDo="huy-goi"
          changeRequestId={request.id}
          membershipId={request.membershipId}
          onXong={() => { setMo(false); void qc.invalidateQueries({ queryKey: khoa }); }}
          onHuy={() => setMo(false)}
        />
      ) : null}
    </div>
  );
}
