'use client';

import { useId, useState } from 'react';
import { AlertTriangle } from 'lucide-react';
import { Button, FormField, MoneyInput, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDate, money } from '@/lib/format';
import { DaiSo } from '../nhan-su/BangSo';
import { useLuongNhanVien } from '../../hooks/useNhanSu';
import { useDatLuong } from '../../hooks/useNhanSuMutations';
import { homNay } from '../../nhanSu';

/* Tab "Lương & BH" — chỉ dựng khi người xem được xem bảo mật (chính mình,
   hoặc Quản lý trở lên cấp cao hơn hẳn).

   Dải số: Lương tổng (P1+P2)/tháng · P1 (mức đóng BH theo chức vụ) · P2 · BH
   DN / NLĐ đóng (CTV không đóng BH). Dưới là lịch sử mốc lương, mới nhất trước.
   Form "Đặt mức lương mới" chỉ khi `suaDuoc`; backend không cho mốc lùi trước
   mốc gần nhất — cùng ngày thì ghi đè. */

export function TabLuong({ nhanVienId }: { nhanVienId: string }) {
  const t = useT();
  const uid = useId();
  const q = useLuongNhanVien(nhanVienId, true);
  const datLuong = useDatLuong();
  const [luongTong, setLuongTong] = useState<number | null>(null);
  const [tuNgay, setTuNgay] = useState(homNay());

  const l = q.data;
  const loi = datLuong.error instanceof ApiError ? datLuong.error : undefined;

  function luu(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (luongTong === null) return;
    datLuong.reset();
    datLuong.mutate(
      { id: nhanVienId, input: { luongTong, tuNgay: tuNgay || undefined } },
      { onSuccess: () => setLuongTong(null) },
    );
  }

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

          <section className="space-y-1.5">
            <h3 className="text-xs font-semibold uppercase tracking-wide text-muted">{t('nhanSu.ds.lichSuLuong')}</h3>
            {l.lichSu.length ? (
              <ul className="divide-y divide-line rounded-card border border-line">
                {l.lichSu.map((m) => (
                  <li key={m.tuNgay} className="flex flex-wrap items-center justify-between gap-2 px-3 py-1.5 text-sm">
                    <span className="tabular-nums text-muted">
                      {fmtDate(m.tuNgay)} → {m.denNgay ? fmtDate(m.denNgay) : t('nhanSu.ds.nay')}
                    </span>
                    <span className="font-semibold tabular-nums text-ink">{money(m.luongTong)}</span>
                  </li>
                ))}
              </ul>
            ) : (
              <p className="text-sm text-muted">{t('nhanSu.ds.chuaDatLuong')}</p>
            )}
          </section>

          {l.suaDuoc ? (
            <form onSubmit={luu} className="space-y-2 rounded-card border border-line bg-bg/50 p-3" noValidate>
              <h3 className="text-sm font-semibold text-ink">{t('nhanSu.ds.datLuongMoi')}</h3>
              <div className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_minmax(0,11rem)_auto] sm:items-start">
                <FormField
                  label={t('nhanSu.ds.luongTongThang')}
                  htmlFor={`${uid}-lt`}
                  error={loi?.fieldError('luongTong')}
                  required
                >
                  <MoneyInput
                    id={`${uid}-lt`}
                    value={luongTong}
                    onValueChange={setLuongTong}
                    placeholder="0"
                  />
                </FormField>
                <FormField label={t('nhanSu.ds.apDungTu')} htmlFor={`${uid}-tu`} error={loi?.fieldError('tuNgay')}>
                  <input
                    id={`${uid}-tu`}
                    type="date"
                    className="field"
                    value={tuNgay}
                    onChange={(e) => setTuNgay(e.target.value)}
                  />
                </FormField>
                <Button type="submit" className="sm:mt-6" disabled={luongTong === null || datLuong.isPending}>
                  {datLuong.isPending ? t('state.dangLuu') : t('action.luu')}
                </Button>
              </div>
              <p className="text-xs text-muted">{t('nhanSu.ds.luongQuyTac')}</p>
            </form>
          ) : null}
        </div>
      ) : null}
    </QueryState>
  );
}
