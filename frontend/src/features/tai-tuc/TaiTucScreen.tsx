'use client';

import { useMemo, useState } from 'react';
import { RefreshCw } from 'lucide-react';
import { Button, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { hasMinRole } from '@/lib/auth/permissions';
import { useGoiSapHetHan, useQuetTaiTuc } from './hooks';
import type { GoiSapHetHan } from './types';

/* RPT-07 — Gói sắp hết hạn & tái tục (REN-01…03, PTP-12; QĐ11).

   Danh sách gói Đang hiệu lực / Tạm khoá còn ≤ 30 ngày, và gói PT còn ≤ 3 buổi, chưa có gói nối
   tiếp. JOB-04 chạy 07:00 mỗi ngày: mốc 30 ngày tạo Lead loại "tái tục" giao Sale đã bán gói;
   mốc 15 / 7 ngày thêm việc nhắc trên chính Lead đó (AC-068, không tạo Lead mới).

   "Tái tục" là mua gói mới nối tiếp — khác "gia hạn" (kéo dài gói đang dùng, ở màn Hội viên). */

type Khoang = 'tat-ca' | '7' | '15' | '30';
const KHOANG: Khoang[] = ['tat-ca', '7', '15', '30'];

function tone(d: GoiSapHetHan): 'bad' | 'warn' | 'default' {
  if (d.loai === 'pt') return (d.conBuoi ?? 99) <= 1 ? 'bad' : 'warn';
  const n = d.conNgay ?? 99;
  return n <= 7 ? 'bad' : n <= 15 ? 'warn' : 'default';
}

export function TaiTucScreen() {
  const t = useT();
  const actor = useSession();
  const { current } = useLocationScope();
  const locationId = current !== ALL_LOCATIONS ? current : undefined;
  const ds = useGoiSapHetHan(locationId);
  const quet = useQuetTaiTuc();
  const [khoang, setKhoang] = useState<Khoang>('tat-ca');
  const [chuaCoLead, setChuaCoLead] = useState(false);

  /* Khớp @PreAuthorize của POST /tai-tuc/quet: Quản lý trở lên hoặc người giao Lead. */
  const duocQuet = hasMinRole(actor, 'manager') || coQuyenTaiClb(actor, 'LEAD_ASSIGN', locationId);

  const loc = useMemo(
    () =>
      (ds.data ?? [])
        .filter((d) => khoang === 'tat-ca' || d.loai === 'pt' || (d.conNgay ?? 99) <= Number(khoang))
        .filter((d) => !chuaCoLead || !d.leadId)
        .sort((a, b) => (a.conNgay ?? 0) - (b.conNgay ?? 0)),
    [ds.data, khoang, chuaCoLead],
  );

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-3">
          <select
            aria-label={t('taiTuc.khoang')}
            className="field h-9 w-auto py-0 text-sm"
            value={khoang}
            onChange={(e) => setKhoang(e.target.value as Khoang)}
          >
            {KHOANG.map((k) => (
              <option key={k} value={k}>
                {t(`taiTuc.khoang.${k}`)}
              </option>
            ))}
          </select>
          <label className="flex items-center gap-2 text-sm text-ink">
            <input type="checkbox" checked={chuaCoLead} onChange={(e) => setChuaCoLead(e.target.checked)} />
            {t('taiTuc.chuaCoLead')}
          </label>
        </div>
        {duocQuet ? (
          <Button variant="ghost" disabled={quet.isPending} onClick={() => quet.mutate()}>
            <RefreshCw className="h-4 w-4" aria-hidden />
            {t('taiTuc.quetNgay')}
          </Button>
        ) : null}
      </div>

      <div className="rounded-card border border-line bg-surface shadow-card">
        <QueryState
          isLoading={ds.isLoading}
          isError={ds.isError}
          error={ds.error}
          isEmpty={loc.length === 0}
          emptyText={t('taiTuc.trong')}
          onRetry={() => void ds.refetch()}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('taiTuc.khachHang')}</Th>
                <Th>{t('taiTuc.goi')}</Th>
                <Th>{t('taiTuc.hetHan')}</Th>
                <Th>{t('taiTuc.conLai')}</Th>
                <Th>{t('taiTuc.leadTaiTuc')}</Th>
              </tr>
            </thead>
            <tbody>
              {loc.map((d) => (
                <tr key={d.membershipId} className="border-b border-line align-top">
                  <Td>
                    <span className="block">{d.khachHangTen}</span>
                    {d.khachHangSdt ? <span className="block text-[11px] text-muted">{d.khachHangSdt}</span> : null}
                  </Td>
                  <Td>
                    <span className="block">{d.sanPham}</span>
                    <span className="block font-mono text-[11px] text-muted">
                      {d.maGoi} · {d.locationTen}
                    </span>
                  </Td>
                  <Td>{d.hetHan ?? '—'}</Td>
                  <Td>
                    <Pill tone={tone(d)}>
                      {d.loai === 'pt'
                        ? t('taiTuc.conBuoi', { so: d.conBuoi ?? 0 })
                        : t('taiTuc.conNgay', { so: d.conNgay ?? 0 })}
                    </Pill>
                  </Td>
                  <Td>
                    {d.leadId ? (
                      <>
                        <span className="block">{d.leadStage ? t(`lead.stage.${d.leadStage}`) : '—'}</span>
                        <span className="block text-[11px] text-muted">{d.saleTen ?? t('taiTuc.chuaGiao')}</span>
                      </>
                    ) : (
                      <span className="text-muted">{t('taiTuc.chuaTaoLead')}</span>
                    )}
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </div>
    </div>
  );
}
