'use client';

import { useId, useState } from 'react';
import { Lock } from 'lucide-react';
import { Button, FormField, MoneyInput } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { hasMinRole } from '@/lib/auth/permissions';
import type { UserProfile } from '@/lib/auth/types';
import { money } from '@/lib/format';
import { kiemTraGiaSan } from '../gia';
import type { NguongGiaInput, SanPham } from '../types';

/* NGƯỠNG BÁN THẤP NHẤT — một ngưỡng, hai đơn vị.

   Ô tiền là "giá sàn", ô phần trăm là "ưu đãi tối đa"; sửa ô nào thì ô kia tính
   theo. Chỉ TIỀN được gửi lên: phần trăm chỉ lưu được 4 chữ số thập phân nên nó
   là cách đọc, không phải bản gốc — backend tự suy phần trăm ra từ tiền.

   Quản lý CLB trở lên đặt được (quyết định 19/09). Đây chỉ là lớp ẩn/hiện,
   backend vẫn kiểm tra lại quyền. */

interface Props {
  sanPham: SanPham;
  actor: UserProfile;
  fieldErrors?: Record<string, string>;
  submitting?: boolean;
  onSubmit: (input: NguongGiaInput) => void;
}

/** Phần trăm giảm suy từ giá sàn, làm tròn tới 0,1% cho dễ đọc. */
function phanTramCua(giaNiemYet: number, giaSan: number): number {
  if (!(giaNiemYet > 0) || !(giaSan > 0)) return 0;
  return Math.round(((giaNiemYet - giaSan) / giaNiemYet) * 1000) / 10;
}

export function GiaSanPanel({ sanPham, actor, fieldErrors = {}, submitting, onSubmit }: Props) {
  const t = useT();
  const uid = useId();
  const [giaSan, setGiaSan] = useState(sanPham.giaSan);
  const [phanTram, setPhanTram] = useState(() => phanTramCua(sanPham.giaNiemYet, sanPham.giaSan));

  const duocDat = hasMinRole(actor, 'manager');

  if (!duocDat) {
    return (
      <div className="space-y-1 rounded-control border border-line bg-brand-tint p-3">
        <div className="flex items-center gap-2 text-sm font-medium text-ink">
          <Lock className="h-4 w-4 text-muted" />
          {t('sanPham.giaSanLa', { soTien: money(sanPham.giaSan) })}
        </div>
        <p className="text-xs text-muted">{t('sanPham.chiQuanLyDatGiaSan')}</p>
      </div>
    );
  }

  function doiTien(v: number) {
    setGiaSan(v);
    setPhanTram(phanTramCua(sanPham.giaNiemYet, v));
  }

  function doiPhanTram(v: number) {
    const p = Number.isFinite(v) ? Math.min(100, Math.max(0, v)) : 0;
    setPhanTram(p);
    setGiaSan(Math.round(sanPham.giaNiemYet * (1 - p / 100)));
  }

  const loi = kiemTraGiaSan(sanPham.giaNiemYet, giaSan);
  const daDoi = giaSan !== sanPham.giaSan;

  return (
    <div className="space-y-3 rounded-control border border-line p-3">
      <div className="grid gap-3 sm:grid-cols-2">
        <FormField
          label={t('sanPham.giaSan')}
          htmlFor={`${uid}-gs`}
          /* `loi` là KHOÁ i18n do `kiemTraGiaSan()` trả về — dịch tại đây. */
          error={fieldErrors.giaSan ?? (loi ? t(loi) : undefined)}
          hint={t('sanPham.giaNiemYetLa', { soTien: money(sanPham.giaNiemYet) })}
        >
          <MoneyInput id={`${uid}-gs`} value={giaSan} onValueChange={doiTien} />
        </FormField>

        <FormField
          label={t('sanPham.uuDaiToiDa')}
          htmlFor={`${uid}-ud`}
          hint={t('sanPham.nguongLienDong')}
        >
          <div className="flex items-center gap-2">
            <input
              id={`${uid}-ud`}
              className="field tabular-nums"
              type="number"
              min={0}
              max={100}
              step={0.1}
              value={phanTram}
              onChange={(e) => doiPhanTram(e.target.valueAsNumber)}
            />
            <span className="text-sm text-muted">%</span>
          </div>
        </FormField>
      </div>

      <Button
        size="sm"
        disabled={!daDoi || loi !== null || submitting}
        onClick={() => onSubmit({ giaSan })}
      >
        {submitting ? t('state.dangLuu') : t('sanPham.datGiaSan')}
      </Button>
    </div>
  );
}
