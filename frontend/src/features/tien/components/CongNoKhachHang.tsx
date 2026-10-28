'use client';

import { Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { money } from '@/lib/format';
import { useCongNoKhach } from '../hooks/useTien';
import { TINH_TRANG_CONG_NO_TONE } from '../types';

/* Khu công nợ trong hồ sơ khách (PAY-12, việc 13): mọi đơn đã chốt của khách còn chênh — còn nợ,
   hoặc âm (thu vượt, cần đối soát). Backend kiểm quyền xem khách như màn Khách hàng; không đủ
   quyền (403/404) thì không vẽ gì thay vì báo lỗi giữa hồ sơ. */

export interface CongNoKhachHangProps {
  khachHangId: string;
}

export function CongNoKhachHang({ khachHangId }: CongNoKhachHangProps) {
  const t = useT();
  const q = useCongNoKhach(khachHangId);
  if (q.error instanceof ApiError && (q.error.isForbidden || q.error.isNotFound)) return null;
  const cn = q.data;

  return (
    <section className="space-y-2">
      <div className="flex items-baseline justify-between gap-2">
        <h3 className="text-sm font-bold text-ink">{t('dcTien.congNo.khachTieuDe')}</h3>
        {cn ? (
          <span className="text-sm text-muted">
            {t('dcTien.congNo.conPhaiTra')}{' '}
            <span className={cn.tongConPhaiTra > 0 ? 'font-bold tabular-nums text-bad' : 'font-bold tabular-nums'}>
              {money(cn.tongConPhaiTra)}
            </span>
          </span>
        ) : null}
      </div>
      <QueryState
        isLoading={q.isLoading}
        isError={q.isError}
        error={q.error}
        isEmpty={!!cn && cn.don.length === 0}
        emptyText={t('dcTien.congNo.khachKhongNo')}
        onRetry={() => q.refetch()}
      >
        <Table>
          <thead>
            <tr>
              <Th>{t('dcTien.congNo.hopDong')}</Th>
              <Th>{t('chung.clb')}</Th>
              <Th align="right">{t('dcTien.congNo.phaiTra')}</Th>
              <Th align="right">{t('dcTien.congNo.daThuThuan')}</Th>
              <Th align="right">{t('dcTien.congNo.conPhaiTra')}</Th>
              <Th />
            </tr>
          </thead>
          <tbody>
            {(cn?.don ?? []).map((d) => (
              <tr key={d.orderId}>
                <Td className="font-medium text-ink">
                  {d.maHopDong ?? d.maDon}
                  {d.choXacMinh > 0 ? (
                    <div className="text-xs text-warn">
                      {t('dcTien.congNo.choXacMinh', { soTien: money(d.choXacMinh) })}
                    </div>
                  ) : null}
                </Td>
                <Td className="text-xs">{d.locationName}</Td>
                <Td align="right">{money(d.phaiTra)}</Td>
                <Td align="right">{money(d.thuThuan)}</Td>
                <Td align="right" className="font-semibold">
                  {money(d.conPhaiTra)}
                </Td>
                <Td align="right">
                  <Pill tone={TINH_TRANG_CONG_NO_TONE[d.tinhTrang]}>
                    {t(`dcTien.congNo.tinhTrang.${d.tinhTrang}`)}
                  </Pill>
                </Td>
              </tr>
            ))}
          </tbody>
        </Table>
      </QueryState>
    </section>
  );
}
