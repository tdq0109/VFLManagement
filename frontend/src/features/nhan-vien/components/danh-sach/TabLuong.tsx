'use client';

import { AlertTriangle } from 'lucide-react';
import { QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { PayTermsPanel } from '@/features/hr-profile';
import { DaiSo } from '../nhan-su/BangSo';
import { useLuongNhanVien } from '../../hooks/useNhanSu';

/* Tab "Lương & BH" — chỉ dựng khi người xem được xem bảo mật (chính mình,
   hoặc Quản lý trở lên cấp cao hơn hẳn).

   Dải số: Lương tổng (P1+P2)/tháng · P1 (mức đóng BH theo chức vụ) · P2 · BH
   DN / NLĐ đóng (CTV không đóng BH). Below: pay terms by effective date (S-05, features/hr-profile),
   replacing the old "Đặt mức lương mới" form and salary history. */

export function TabLuong({ nhanVienId }: { nhanVienId: string }) {
  const t = useT();
  const q = useLuongNhanVien(nhanVienId, true);
  const l = q.data;

  return (
    <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
      {l ? (
        <div className="space-y-4">
          <DaiSo
            o={[
              {
                nhan: t('nhanSu.ds.luongTong'),
                giaTri: l.luongTong !== undefined && l.luongTong !== null ? money(l.luongTong) : '—',
                phu: t('nhanSu.ds.moiThang'),
                noiBat: true,
              },
              { nhan: t('nhanSu.ds.p1'), giaTri: money(l.p1), phu: t('nhanSu.ds.p1Phu') },
              { nhan: t('nhanSu.ds.p2'), giaTri: money(l.p2), phu: t('nhanSu.ds.p2Phu') },
              l.dongBh
                ? {
                    nhan: t('nhanSu.ds.baoHiem'),
                    giaTri: money(l.dnDong + l.nldDong),
                    phu: t('nhanSu.ds.bhChiTiet', { dn: money(l.dnDong), nld: money(l.nldDong) }),
                  }
                : { nhan: t('nhanSu.ds.baoHiem'), giaTri: '—', phu: t('nhanSu.ds.ctvKhongBh') },
            ]}
          />

          {l.luongTong !== undefined && l.luongTong !== null && l.luongTong > 0 && l.luongTong < l.p1 ? (
            <p role="alert" className="flex items-center gap-1.5 text-xs font-medium text-warn">
              <AlertTriangle className="h-3.5 w-3.5 shrink-0" aria-hidden />
              {t('nhanSu.ds.duoiP1', { p1: money(l.p1) })}
            </p>
          ) : null}

          <PayTermsPanel employeeId={nhanVienId} />
        </div>
      ) : null}
    </QueryState>
  );
}
