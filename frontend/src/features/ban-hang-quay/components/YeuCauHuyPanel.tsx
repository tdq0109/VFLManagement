'use client';

import { useState } from 'react';
import { Button, Card, ConfirmDialog, Pill, QueryState, Table, Td, Th, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime, money } from '@/lib/format';
import { useYeuCauHuy } from '../hooks/useYeuCauHuy';
import { useQuyetYeuCauHuy } from '../hooks/useQuayMutations';
import { PHUONG_THUC_KHOA, type YeuCauHuy } from '../types';

interface Props {
  /** undefined = mọi CLB người dùng xem được. */
  locationId: string | undefined;
}

/* Hàng chờ duyệt huỷ phiếu thu (PAY-13). Ai cũng thấy yêu cầu mình gửi; người duyệt thấy cả
   CLB. Nút Duyệt / Từ chối chỉ hiện khi backend báo duyetDuoc — người duyệt phải khác người
   gửi và người lập phiếu, và backend kiểm lại. Không có yêu cầu nào thì panel không chiếm chỗ. */
export function YeuCauHuyPanel({ locationId }: Props) {
  const t = useT();
  const query = useYeuCauHuy(locationId, 'cho-duyet');
  const quyet = useQuyetYeuCauHuy();
  const [tuChoi, setTuChoi] = useState<YeuCauHuy | null>(null);
  const [lyDo, setLyDo] = useState('');

  const ds = query.data ?? [];
  if (!query.isLoading && !query.isError && ds.length === 0) return null;

  return (
    <Card className="space-y-3">
      <div className="flex items-center gap-2">
        <h2 className="text-sm font-semibold text-ink">{t('quay.huy.hangCho')}</h2>
        <Pill tone="warn">{ds.length}</Pill>
        <span className="text-xs text-muted">{t('quay.huy.hangChoGiaiThich')}</span>
      </div>
      <QueryState
        isLoading={query.isLoading}
        isError={query.isError}
        error={query.error}
        onRetry={() => query.refetch()}
      >
        <div className="overflow-x-auto">
          <Table>
            <thead>
              <tr>
                <Th>{t('chung.ma')}</Th>
                <Th>{t('quay.huy.ca')}</Th>
                <Th align="right">{t('chung.soTien')}</Th>
                <Th>{t('quay.thanhToan')}</Th>
                <Th>{t('quay.lyDoHuy')}</Th>
                <Th>{t('quay.huy.nguoiGui')}</Th>
                <Th />
              </tr>
            </thead>
            <tbody>
              {ds.map((yc) => (
                <tr key={yc.id}>
                  <Td className="font-medium text-ink">
                    {yc.maGiaoDich}
                    {yc.nguon === 'hop-dong' ? (
                      <span className="ml-1 text-xs text-muted">{t('quay.huy.phieuHopDong')}</span>
                    ) : null}
                  </Td>
                  <Td className="whitespace-nowrap">
                    {yc.maCa ?? '—'}
                    {yc.locationName ? (
                      <span className="block text-xs text-muted">{yc.locationName}</span>
                    ) : null}
                  </Td>
                  <Td align="right" className="font-semibold tabular-nums">
                    {money(yc.tongTien)}
                  </Td>
                  <Td>{t(PHUONG_THUC_KHOA[yc.phuongThuc])}</Td>
                  <Td className="max-w-56">{yc.lyDo}</Td>
                  <Td className="whitespace-nowrap">
                    {yc.nguoiYeuCauTen}
                    <span className="block text-xs text-muted">{fmtDateTime(yc.luc)}</span>
                  </Td>
                  <Td align="right" className="whitespace-nowrap">
                    {yc.duyetDuoc ? (
                      <div className="flex justify-end gap-2">
                        <Button
                          size="sm"
                          variant="danger"
                          disabled={quyet.isPending}
                          onClick={() => quyet.mutate({ id: yc.id, viec: 'duyet' })}
                        >
                          {t('quay.huy.duyet')}
                        </Button>
                        <Button
                          size="sm"
                          variant="ghost"
                          disabled={quyet.isPending}
                          onClick={() => {
                            setLyDo('');
                            setTuChoi(yc);
                          }}
                        >
                          {t('quay.huy.tuChoi')}
                        </Button>
                      </div>
                    ) : (
                      <span className="text-xs text-muted">{t('quay.huy.choNguoiKhacDuyet')}</span>
                    )}
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </div>
      </QueryState>

      <ConfirmDialog
        open={tuChoi !== null}
        onOpenChange={(mo) => {
          if (!mo) setTuChoi(null);
        }}
        title={t('quay.huy.tuChoiTieuDe')}
        description={tuChoi ? `${tuChoi.maGiaoDich} — ${money(tuChoi.tongTien)}` : undefined}
        confirmLabel={t('quay.huy.tuChoi')}
        pending={quyet.isPending}
        onConfirm={() => {
          if (!tuChoi) return;
          if (lyDo.trim() === '') {
            toast.error(t('quay.huy.nhapLyDoTuChoi'));
            return;
          }
          quyet.mutate(
            { id: tuChoi.id, viec: 'tu-choi', ghiChu: lyDo.trim() },
            { onSuccess: () => setTuChoi(null) },
          );
        }}
      >
        <label htmlFor="ly-do-tu-choi" className="text-sm font-medium text-ink">
          {t('quay.huy.lyDoTuChoi')} <span className="text-bad">*</span>
        </label>
        <input
          id="ly-do-tu-choi"
          className="field mt-1"
          value={lyDo}
          onChange={(e) => setLyDo(e.target.value)}
        />
      </ConfirmDialog>
    </Card>
  );
}
