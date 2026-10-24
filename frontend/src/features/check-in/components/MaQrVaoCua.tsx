'use client';

import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { QrCode } from 'lucide-react';
import { Button, ConfirmDialog, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime } from '@/lib/format';
import { keys } from '@/lib/query/keys';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { MaQR } from '@/packages/vietqr';
import { checkInApi } from '../api';
import type { MaQrVaoCua as MaQrVuaCap } from '../types';

/* Mã QR vào cửa của khách (CHK-01). Backend chỉ giữ bản băm, nên chuỗi mã chỉ có trong response lúc
   cấp: giữ ở state của khối này, đóng hồ sơ là mất — muốn xem lại thì cấp mã mới (mã cũ hết dùng). */

interface Props {
  khachId: string;
  locationId: string;
}

export function MaQrVaoCua({ khachId, locationId }: Props) {
  const t = useT();
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  const [vuaCap, setVuaCap] = useState<MaQrVuaCap | null>(null);
  const [hoiThuHoi, setHoiThuHoi] = useState(false);

  const trangThai = useQuery({
    queryKey: keys.checkIn.maQr(khachId, locationId),
    queryFn: () => checkInApi.trangThaiMaQr(khachId, locationId),
  });
  const lamMoi = () => qc.invalidateQueries({ queryKey: keys.checkIn.maQr(khachId, locationId) });

  const cap = useMutation({
    mutationFn: () => checkInApi.capMaQr(khachId, locationId),
    onSuccess: async (ma) => {
      setVuaCap(ma);
      await lamMoi();
      toast.ok(t('checkIn.maQr.daCap'));
    },
    onError: baoLoi,
  });
  const thuHoi = useMutation({
    mutationFn: () => checkInApi.thuHoiMaQr(khachId, locationId),
    onSuccess: async () => {
      setVuaCap(null);
      setHoiThuHoi(false);
      await lamMoi();
      toast.ok(t('checkIn.maQr.daThuHoi'));
    },
    onError: baoLoi,
  });

  const tt = trangThai.data;
  const coMa = tt?.coMa ?? false;

  return (
    <section className="space-y-3 border-t border-line pt-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="flex items-center gap-2 text-sm font-semibold text-ink">
          <QrCode className="h-4 w-4" />
          {t('checkIn.maQr.tieuDe')}
        </h3>
        <div className="flex flex-wrap gap-2">
          <Button
            size="sm"
            variant={coMa ? 'ghost' : 'primary'}
            disabled={!tt?.coGoi || cap.isPending}
            onClick={() => cap.mutate()}
          >
            {t(coMa ? 'checkIn.maQr.capLai' : 'checkIn.maQr.cap')}
          </Button>
          {coMa ? (
            <Button size="sm" variant="ghost" onClick={() => setHoiThuHoi(true)}>
              {t('checkIn.maQr.thuHoi')}
            </Button>
          ) : null}
        </div>
      </div>

      {trangThai.isLoading ? null : !tt?.coGoi ? (
        <p className="text-sm text-muted">{t('checkIn.maQr.chuaCoGoi')}</p>
      ) : coMa ? (
        <p className="text-sm text-muted">
          {t('checkIn.maQr.dangCo', { cap: fmtDateTime(tt.capLuc), het: fmtDateTime(tt.hetHanLuc) })}
        </p>
      ) : (
        <p className="text-sm text-muted">{t('checkIn.maQr.chuaCo')}</p>
      )}

      {vuaCap ? (
        <div className="flex flex-col items-start gap-2 sm:flex-row sm:items-center">
          <MaQR chuoi={vuaCap.ma} vietQR={false} label={t('checkIn.maQr.tieuDe')} className="h-48 w-48 shrink-0" />
          <div className="space-y-1 text-sm">
            <p className="break-all font-mono text-ink">{vuaCap.ma}</p>
            <p className="text-muted">{t('checkIn.maQr.chiHienMotLan')}</p>
            <p className="text-muted">{t('checkIn.maQr.hetHan', { luc: fmtDateTime(vuaCap.hetHanLuc) })}</p>
          </div>
        </div>
      ) : null}

      <ConfirmDialog
        open={hoiThuHoi}
        onOpenChange={(open) => {
          if (!thuHoi.isPending && !open) setHoiThuHoi(false);
        }}
        title={t('checkIn.maQr.thuHoiTieuDe')}
        description={t('checkIn.maQr.thuHoiMoTa')}
        confirmLabel={t('checkIn.maQr.thuHoi')}
        danger
        pending={thuHoi.isPending}
        onConfirm={() => thuHoi.mutate()}
      />
    </section>
  );
}
