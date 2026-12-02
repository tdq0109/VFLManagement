'use client';

import { useId, useState } from 'react';
import { AlertTriangle, CalendarPlus, Send, X } from 'lucide-react';
import { Button, Card, FormField, NgayInput } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useDangKyOff } from '../../hooks/useNhanSuMutations';
import { ChonNhanVien } from '../nhan-su/ChonNhanVien';
import { ngayTrungTuan, thuCua } from './nghiPhep';
import { loiTruong, QuyTac } from './phan';

/* Đăng ký OFF tuần — gom nhiều ngày thành "chip" rồi gửi một lần.

   Chip xếp theo ngày, không trùng. Hai chip cùng tuần (thứ Hai → Chủ nhật) tô
   vàng báo trước vì backend chỉ nhận 1 ngày/tuần. Backend trả {daGui, loi}:
   ngày đã gửi rời khỏi danh sách, ngày lỗi ở lại kèm lý do ngay dưới chip để
   sửa rồi gửi lại. Người = '' là chính mình (gửi nhanVienId undefined). */

const TOI_DA = 12;

export function DangKyOffThe({ locationId, selfOnly = false }: { locationId?: string; /** "Của tôi" (S-08): only for oneself, no person picker. */ selfOnly?: boolean }) {
  const t = useT();
  const id = useId();
  const dangKy = useDangKyOff();
  const [nguoi, setNguoi] = useState('');
  const [ngayNhap, setNgayNhap] = useState('');
  const [chip, setChip] = useState<string[]>([]);
  const [loi, setLoi] = useState<Record<string, string>>({});

  const trungTuan = ngayTrungTuan(chip);
  const loiNgay = loiTruong(dangKy.error, 'ngay');

  const them = () => {
    if (!ngayNhap || chip.includes(ngayNhap) || chip.length >= TOI_DA) return;
    setChip([...chip, ngayNhap].sort());
    setNgayNhap('');
  };

  const bo = (n: string) => {
    setChip(chip.filter((x) => x !== n));
    setLoi((cu) => Object.fromEntries(Object.entries(cu).filter(([k]) => k !== n)));
  };

  const gui = () => {
    if (chip.length === 0) return;
    dangKy.mutate(
      { nhanVienId: nguoi || undefined, ngay: chip },
      {
        onSuccess: (kq) => {
          const daGui = new Set(kq.daGui.map((d) => d.tuNgay));
          setChip((cu) => cu.filter((n) => !daGui.has(n)));
          setLoi(Object.fromEntries(kq.loi.map((l) => [l.ngay, l.lyDo])));
        },
      },
    );
  };

  return (
    <Card className="flex flex-col gap-3">
      <h3 className="text-base font-bold text-ink">{t('nhanSu.nghi.off.tieuDe')}</h3>

      {selfOnly ? null : (
      <FormField label={t('nhanSu.nghi.nguoi')} htmlFor={`${id}-nguoi`}>
        <ChonNhanVien
          id={`${id}-nguoi`}
          giaTri={nguoi}
          onChange={(v) => {
            setNguoi(v);
            setLoi({});
          }}
          nhanTrong={t('nhanSu.chung.toi')}
          locationId={locationId}
        />
      </FormField>
      )}

      <FormField label={t('nhanSu.nghi.off.ngay')} htmlFor={`${id}-ngay`} error={loiNgay}>
        <div className="flex gap-2">
          <NgayInput
            id={`${id}-ngay`}
            className="field"
            value={ngayNhap}
            onChange={(e) => setNgayNhap(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') {
                e.preventDefault();
                them();
              }
            }}
          />
          <Button
            variant="ghost"
            className="shrink-0"
            onClick={them}
            disabled={!ngayNhap || chip.includes(ngayNhap) || chip.length >= TOI_DA}
          >
            <CalendarPlus className="h-4 w-4" aria-hidden />
            {t('action.them')}
          </Button>
        </div>
      </FormField>

      {chip.length === 0 ? (
        <p className="text-sm text-muted">{t('nhanSu.nghi.off.chuaChon')}</p>
      ) : (
        <ul className="flex flex-wrap gap-2" aria-label={t('nhanSu.nghi.off.dsNgay')}>
          {chip.map((n) => {
            const thu = thuCua(n);
            const lyDo = loi[n];
            const trung = trungTuan.has(n);
            return (
              <li key={n} className="max-w-full">
                <span
                  className={cn(
                    'inline-flex items-center gap-1 rounded-full border py-0.5 pl-2.5 pr-1 text-xs font-semibold tabular-nums',
                    lyDo
                      ? 'border-bad/40 bg-pill-bad-bg text-pill-bad-fg'
                      : trung
                        ? 'border-warn/40 bg-pill-warn-bg text-pill-warn-fg'
                        : 'border-line bg-bg text-ink',
                  )}
                >
                  {trung && !lyDo ? <AlertTriangle className="h-3 w-3" aria-hidden /> : null}
                  {thu !== null ? `${t(`nhanSu.thu.${thu}`)}, ` : ''}
                  {fmtDate(n)}
                  <button
                    type="button"
                    className="rounded-full p-0.5 hover:bg-ink/10"
                    aria-label={t('nhanSu.nghi.off.boNgay', { ngay: fmtDate(n) })}
                    onClick={() => bo(n)}
                  >
                    <X className="h-3 w-3" aria-hidden />
                  </button>
                </span>
                {lyDo ? <p className="mt-0.5 max-w-[16rem] px-1 text-xs text-bad">{lyDo}</p> : null}
              </li>
            );
          })}
        </ul>
      )}
      {trungTuan.size > 0 ? <p className="text-xs text-warn">{t('nhanSu.nghi.off.cungTuan')}</p> : null}

      <div className="mt-auto space-y-3 pt-1">
        <QuyTac>{t('nhanSu.nghi.off.quyTac')}</QuyTac>
        <Button onClick={gui} disabled={chip.length === 0 || dangKy.isPending} className="w-full sm:w-auto">
          <Send className="h-4 w-4" aria-hidden />
          {dangKy.isPending ? t('state.dangXuLy') : t('nhanSu.nghi.off.gui', { so: chip.length })}
        </Button>
      </div>
    </Card>
  );
}
