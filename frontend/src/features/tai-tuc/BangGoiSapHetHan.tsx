'use client';

import { useMemo, useState, type ReactNode } from 'react';
import { Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate } from '@/lib/format';
import type { GoiSapHetHan } from './types';

/* Bảng gói sắp hết hạn (RPT-07) kèm bộ lọc khoảng còn lại / chưa có Lead — dùng chung cho màn Gói sắp
   hết hạn (Quản lý, cả CLB) và tab "Gói sắp hết hạn" trong Màn làm việc của Sale (khách mình phụ trách,
   mọi CLB). Hai nơi chỉ khác nguồn dữ liệu, nên nguồn truyền vào từ ngoài. */

type Khoang = 'tat-ca' | '7' | '15' | '30';
const KHOANG: Khoang[] = ['tat-ca', '7', '15', '30'];

function tone(d: GoiSapHetHan): 'bad' | 'warn' | 'default' {
  if (d.loai === 'pt') return (d.conBuoi ?? 99) <= 1 ? 'bad' : 'warn';
  const n = d.conNgay ?? 99;
  return n <= 7 ? 'bad' : n <= 15 ? 'warn' : 'default';
}

interface Props {
  ds: {
    data?: GoiSapHetHan[];
    isLoading: boolean;
    isError: boolean;
    error: unknown;
    refetch: () => unknown;
  };
  /** Nút / bộ lọc riêng của màn gọi (vd. "Quét tái tục ngay", chọn CLB) — đứng bên phải hàng lọc. */
  congCu?: ReactNode;
  /** Hiện cột Sale phụ trách Lead tái tục (màn Quản lý). Tab của Sale ẩn — đều là khách của mình. */
  hienSale?: boolean;
}

export function BangGoiSapHetHan({ ds, congCu, hienSale = true }: Props) {
  const t = useT();
  const [khoang, setKhoang] = useState<Khoang>('tat-ca');
  const [chuaCoLead, setChuaCoLead] = useState(false);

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
        {congCu}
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
                  <Td>{fmtDate(d.hetHan)}</Td>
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
                        {hienSale ? (
                          <span className="block text-[11px] text-muted">{d.saleTen ?? t('taiTuc.chuaGiao')}</span>
                        ) : null}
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
