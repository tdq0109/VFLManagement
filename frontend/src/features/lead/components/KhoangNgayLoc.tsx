'use client';

import { useState } from 'react';
import { CalendarRange } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { addDays, monthBounds, toIsoDate } from '@/lib/format';
import { NgayInput } from '@/components/ui';

/* Lọc lead theo NGÀY TẠO: chọn nhanh (hôm nay, 7 ngày, 30 ngày, tháng này,
   tháng trước) hoặc tự nhập hai đầu. Hai đầu tính cả, theo ngày của máy người
   dùng — backend quy đổi sang giờ Việt Nam.

   Chỉ áp cho danh sách, phễu và các thẻ "cần xử lý". Hiệu suất bán hàng và báo
   cáo theo nguồn vẫn chọn theo tháng riêng. */

type MaKhoang = 'tat-ca' | 'hom-nay' | '7-ngay' | '30-ngay' | 'thang-nay' | 'thang-truoc' | 'tuy-chon';

const CHON_NHANH: readonly Exclude<MaKhoang, 'tuy-chon'>[] = [
  'tat-ca',
  'hom-nay',
  '7-ngay',
  '30-ngay',
  'thang-nay',
  'thang-truoc',
];

/** Hai đầu của một lựa chọn nhanh, tính từ hôm nay. */
function khoangCua(ma: Exclude<MaKhoang, 'tuy-chon'>, now = new Date()): { tu?: string; den?: string } {
  const homNay = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  switch (ma) {
    case 'tat-ca':
      return {};
    case 'hom-nay':
      return { tu: toIsoDate(homNay), den: toIsoDate(homNay) };
    case '7-ngay':
      return { tu: toIsoDate(addDays(homNay, -6)), den: toIsoDate(homNay) };
    case '30-ngay':
      return { tu: toIsoDate(addDays(homNay, -29)), den: toIsoDate(homNay) };
    case 'thang-nay': {
      const { start } = monthBounds(homNay);
      return { tu: toIsoDate(start), den: toIsoDate(homNay) };
    }
    case 'thang-truoc': {
      const { start, end } = monthBounds(new Date(homNay.getFullYear(), homNay.getMonth() - 1, 1));
      return { tu: toIsoDate(start), den: toIsoDate(end) };
    }
  }
}

/** Khoảng đang lọc ứng với lựa chọn nhanh nào; không khớp cái nào = tự chọn. */
function nhanDien(tu?: string, den?: string): MaKhoang {
  for (const ma of CHON_NHANH) {
    const k = khoangCua(ma);
    if (k.tu === tu && k.den === den) return ma;
  }
  return 'tuy-chon';
}

interface Props {
  tuNgay?: string;
  denNgay?: string;
  onChange: (tuNgay: string | undefined, denNgay: string | undefined) => void;
}

export function KhoangNgayLoc({ tuNgay, denNgay, onChange }: Props) {
  const t = useT();
  /* Bấm "Tự chọn" khi chưa nhập ngày thì vẫn phải hiện hai ô ngày. */
  const [tuChon, setTuChon] = useState(false);
  const ma = tuChon ? 'tuy-chon' : nhanDien(tuNgay, denNgay);
  const sai = Boolean(tuNgay && denNgay && tuNgay > denNgay);

  return (
    <div className="flex flex-wrap items-center gap-1.5">
      <label className="relative min-w-[170px] flex-1 sm:flex-none">
        <span className="sr-only">{t('lead.khoangNgay.nhan')}</span>
        <CalendarRange
          className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted"
          aria-hidden
        />
        <select
          className="field h-9 py-1.5 pl-8 text-sm"
          value={ma}
          onChange={(e) => {
            const moi = e.target.value as MaKhoang;
            if (moi === 'tuy-chon') {
              setTuChon(true);
              return;
            }
            setTuChon(false);
            const k = khoangCua(moi);
            onChange(k.tu, k.den);
          }}
        >
          {CHON_NHANH.map((m) => (
            <option key={m} value={m}>
              {t(`lead.khoangNgay.${m}`)}
            </option>
          ))}
          <option value="tuy-chon">{t('lead.khoangNgay.tuy-chon')}</option>
        </select>
      </label>

      {ma === 'tuy-chon' ? (
        <>
          <NgayInput
            aria-label={t('lead.khoangNgay.tuNgay')}
            className="field h-9 w-[150px] py-1.5 text-sm"
            value={tuNgay ?? ''}
            max={denNgay}
            onChange={(e) => onChange(e.target.value || undefined, denNgay)}
          />
          <span className="text-xs text-muted" aria-hidden>
            –
          </span>
          <NgayInput
            aria-label={t('lead.khoangNgay.denNgay')}
            className="field h-9 w-[150px] py-1.5 text-sm"
            value={denNgay ?? ''}
            min={tuNgay}
            onChange={(e) => onChange(tuNgay, e.target.value || undefined)}
          />
          {sai ? <span className="text-xs text-bad">{t('lead.khoangNgay.sai')}</span> : null}
        </>
      ) : null}
    </div>
  );
}
