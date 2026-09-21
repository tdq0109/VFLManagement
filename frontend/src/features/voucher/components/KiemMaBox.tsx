'use client';

import { useId, useState } from 'react';
import { AlertTriangle, CheckCircle2, Ticket, XCircle } from 'lucide-react';
import { Button, FormField } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useKiemMa } from '../hooks';
import type { KetQuaKiemMa } from '../types';

/* Ô nhập mã voucher — dùng chung cho tab Voucher (để thử) và sau này cho màn
   Hợp đồng / POS (để áp vào đơn thật).

   Cố ý CHỈ KIỂM, không tiêu: người bán xem trước rồi mới quyết. Việc tiêu là
   một lệnh riêng, gọi lúc chốt đơn, vì tiêu xong là khoá mã lại không lùi được. */

interface Props {
  /** Tiền hàng chưa VAT mà voucher áp vào. */
  soTien: number;
  khachHangId?: string;
  sanPhamId?: string;
  /** Có thì hiện nút "Áp dụng" — màn cha nhận mã và kết quả để ghép vào đơn. */
  onApDung?: (ma: string, ketQua: KetQuaKiemMa) => void;
  className?: string;
}

export function KiemMaBox({ soTien, khachHangId, sanPhamId, onApDung, className }: Props) {
  const t = useT();
  const uid = useId();
  const [ma, setMa] = useState('');
  const kiem = useKiemMa();
  const kq = kiem.data;

  function gui() {
    const v = ma.trim();
    if (!v) return;
    kiem.mutate({ ma: v, khachHangId, sanPhamId, soTien });
  }

  return (
    <div className={cn('space-y-3 rounded-control border border-line p-3', className)}>
      <div className="flex items-end gap-2">
        <div className="flex-1">
          <FormField label={t('voucher.nhapMa')} htmlFor={`${uid}-ma`}>
            <input
              id={`${uid}-ma`}
              className="field font-mono uppercase"
              value={ma}
              placeholder={t('voucher.viDuMa')}
              onChange={(e) => setMa(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  e.preventDefault();
                  gui();
                }
              }}
            />
          </FormField>
        </div>
        <Button size="sm" disabled={!ma.trim() || kiem.isPending} onClick={gui}>
          {kiem.isPending ? t('state.dangTai') : t('voucher.kiemMa')}
        </Button>
      </div>

      {kq ? (
        <div
          className={cn(
            'flex items-start gap-2 rounded-control p-2 text-sm',
            kq.hopLe ? 'bg-brand-tint text-ink' : 'border border-line text-bad',
          )}
        >
          {kq.hopLe ? (
            <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-ok" />
          ) : (
            <XCircle className="mt-0.5 h-4 w-4 shrink-0" />
          )}
          <div className="min-w-0 flex-1 space-y-1">
            {kq.hopLe ? (
              <>
                <p className="font-medium">
                  {kq.soTienGiam > 0
                    ? t('voucher.giamLa', { soTien: money(kq.soTienGiam) })
                    : t('voucher.tangThemLa', {
                        noiDung: [
                          kq.tangBuoi ? t('voucher.soBuoi', { so: kq.tangBuoi }) : null,
                          kq.tangThang ? t('voucher.soThang', { so: kq.tangThang }) : null,
                          kq.tangNgay ? t('voucher.soNgay', { so: kq.tangNgay }) : null,
                        ]
                          .filter(Boolean)
                          .join(' · '),
                      })}
                </p>
                {kq.dot ? (
                  <p className="text-xs text-muted">
                    <span className="font-mono">{kq.dot.ma}</span> · {kq.dot.ten}
                  </p>
                ) : null}
                {kq.duoiGiaSan ? (
                  <p className="flex items-center gap-1 text-xs font-medium text-warn">
                    <AlertTriangle className="h-3.5 w-3.5" />
                    {kq.canDuyet ? t('voucher.phaSanCanDuyet') : t('voucher.phaSan')}
                  </p>
                ) : null}
              </>
            ) : (
              <p className="font-medium">{kq.lyDo}</p>
            )}
          </div>
          {kq.hopLe && onApDung ? (
            <Button size="sm" variant="ghost" onClick={() => onApDung(ma.trim().toUpperCase(), kq)}>
              {t('voucher.apDung')}
            </Button>
          ) : null}
        </div>
      ) : (
        <p className="flex items-center gap-1.5 text-xs text-muted">
          <Ticket className="h-3.5 w-3.5" />
          {t('voucher.kiemMaGoiY', { soTien: money(soTien) })}
        </p>
      )}
    </div>
  );
}
