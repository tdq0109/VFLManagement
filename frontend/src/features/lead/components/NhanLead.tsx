'use client';

import { useEffect, useState } from 'react';
import { AtSign, Phone, PhoneOff, UserCheck } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { initials } from '@/lib/format';
import { cn } from '@/lib/utils';
import { chuanHoaStage, soBuocCua, TONG_BUOC, TONG_STAGE, type TongStage } from '../flow';
import type { KhachHang, LeadStageLichSu, LeadTomTat, NguonLead } from '../types';
import { viecKeTiep, type TongViec } from '../viecKeTiep';

/* Mảnh hiển thị nhỏ dùng chung cho bảng, bảng Kanban và chi tiết. */

export const TONG_CLASS: Record<TongStage, { pill: string; dot: string; vien: string }> = {
  neutral: { pill: 'bg-pill-muted-bg text-pill-muted-fg', dot: 'bg-muted', vien: 'border-muted' },
  brand: { pill: 'bg-brand-soft text-brand-ink', dot: 'bg-brand', vien: 'border-brand' },
  info: { pill: 'bg-pill-bg text-pill-fg', dot: 'bg-info', vien: 'border-info' },
  warn: { pill: 'bg-pill-warn-bg text-pill-warn-fg', dot: 'bg-warn', vien: 'border-warn' },
  violet: { pill: 'bg-pill-alt-bg text-pill-alt-fg', dot: 'bg-alt', vien: 'border-alt' },
  ok: { pill: 'bg-pill-ok-bg text-pill-ok-fg', dot: 'bg-ok', vien: 'border-ok' },
  bad: { pill: 'bg-pill-bad-bg text-pill-bad-fg', dot: 'bg-bad', vien: 'border-bad' },
};

export function StagePill({
  stage,
  laHoiVien,
  className,
}: {
  /** Dòng thời gian có thể mang giá trị cũ (trước V31): giữ nhãn cũ, tô màu theo giai đoạn mới. */
  stage: LeadStageLichSu;
  laHoiVien?: boolean;
  className?: string;
}) {
  const t = useT();
  const tone = TONG_CLASS[TONG_STAGE[chuanHoaStage(stage)]];
  return (
    <span
      className={cn(
        'inline-flex items-center gap-1.5 whitespace-nowrap rounded-full px-2 py-0.5 text-xs font-semibold',
        tone.pill,
        className,
      )}
    >
      <span className={cn('h-1.5 w-1.5 rounded-full', tone.dot)} />
      {t(`lead.stage.${stage}`)}
      {stage === 'won' && laHoiVien ? (
        <span className="rounded bg-ok px-1 text-[10px] font-bold text-white">MBS</span>
      ) : null}
    </span>
  );
}

export function NguonBadge({ nguon, chiTiet }: { nguon?: NguonLead; chiTiet?: string }) {
  const t = useT();
  if (!nguon) return <span className="text-muted">—</span>;
  const laFlow = nguon.ma === 'PAGE' || nguon.ma === 'DATA_REPORT';
  return (
    <div className="min-w-0">
      <span
        className={cn(
          'inline-flex items-center rounded-md border px-1.5 py-0.5 text-[11px] font-semibold',
          laFlow ? 'border-brand/30 bg-brand-tint text-brand-ink' : 'border-line bg-surface text-muted',
        )}
      >
        {nguon.ma === 'PAGE' ? t('lead.nguon.page') : nguon.ma === 'DATA_REPORT' ? t('lead.nguon.data') : nguon.ten}
      </span>
      {chiTiet ? <div className="mt-0.5 truncate text-[11px] text-muted">{chiTiet}</div> : null}
    </div>
  );
}

/** SĐT + Facebook, hoặc nhãn "Chưa có số" (customers.has_phone = false). */
export function LienHe({ khach, gon = false }: { khach: KhachHang; gon?: boolean }) {
  const t = useT();
  return (
    <div className={cn('flex items-center gap-1.5', gon ? 'text-xs' : 'text-sm')}>
      {khach.coSo ? (
        <span className="inline-flex items-center gap-1 tabular-nums text-ink">
          <Phone className="h-3.5 w-3.5 text-muted" aria-hidden />
          {khach.soDienThoai}
        </span>
      ) : (
        <span className="inline-flex items-center gap-1 whitespace-nowrap rounded-md bg-pill-warn-bg px-1.5 py-0.5 text-[11px] font-semibold text-pill-warn-fg">
          <PhoneOff className="h-3 w-3" aria-hidden />
          {t('lead.lienHe.chuaCoSo')}
        </span>
      )}
      {khach.facebookUrl || khach.facebookPsid ? (
        <span
          title={khach.facebookUrl ?? `PSID ${khach.facebookPsid}`}
          className="inline-flex h-5 w-5 items-center justify-center rounded bg-brand-tint text-brand-ink"
        >
          <AtSign className="h-3 w-3" aria-hidden />
          <span className="sr-only">{t('lead.lienHe.coFacebook')}</span>
        </span>
      ) : null}
    </div>
  );
}

export function SaleTen({ lead }: { lead: Pick<LeadTomTat, 'saleTen'> }) {
  const t = useT();
  if (!lead.saleTen) {
    return <span className="text-xs font-medium text-warn">{t('lead.chuaGiaoSale')}</span>;
  }
  return (
    <span className="inline-flex items-center gap-1 text-sm text-ink">
      <UserCheck className="h-3.5 w-3.5 text-muted" aria-hidden />
      {lead.saleTen}
    </span>
  );
}

export function AnhDaiDien({ ten, className }: { ten: string; className?: string }) {
  return (
    <span
      aria-hidden
      className={cn(
        'inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-brand-soft text-xs font-bold text-brand-ink',
        className,
      )}
    >
      {initials(ten)}
    </span>
  );
}

/** "Bây giờ", tự cập nhật mỗi phút để nhãn quá hạn / hôm nay không đứng yên.
    Giá trị đầu là thời điểm gắn component — chỉ dùng trong component client
    đã tải xong dữ liệu nên không lệch hydration. */
export function useBayGio(): Date {
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const h = setInterval(() => setNow(new Date()), 60_000);
    return () => clearInterval(h);
  }, []);
  return now;
}

const TONG_VIEC: Record<TongViec, string> = {
  'binh-thuong': 'text-ink',
  gap: 'font-semibold text-bad',
  'canh-bao': 'font-medium text-warn',
  xong: 'font-medium text-ok',
  tat: 'text-muted',
};

/** Câu "việc kế tiếp" đã dịch, tô màu theo độ gấp. */
export function ViecKeTiepText({ lead, now, className }: { lead: LeadTomTat; now: Date; className?: string }) {
  const t = useT();
  const v = viecKeTiep(lead, now);
  const luc = v.luc ? t(v.luc.khoa, v.luc.thamSo) : '';
  return <span className={cn('text-sm', TONG_VIEC[v.tong], className)}>{t(v.khoa, { ...v.thamSo, luc })}</span>;
}

/** Thanh 9 nấc: lead đang ở bước mấy trong 9 giai đoạn. */
export function TienTrinhMini({ lead }: { lead: Pick<LeadTomTat, 'stage' | 'laHoiVien'> }) {
  const t = useT();
  const buoc = soBuocCua(lead);
  const mau = lead.stage === 'lost' ? 'bg-bad' : lead.stage === 'won' ? 'bg-ok' : 'bg-brand';
  return (
    <span
      className="mt-1 flex gap-0.5"
      role="img"
      aria-label={t('lead.buocSo', { so: buoc, tong: TONG_BUOC })}
      title={t('lead.buocSo', { so: buoc, tong: TONG_BUOC })}
    >
      {Array.from({ length: TONG_BUOC }, (_, k) => k + 1).map((i) => (
        <span key={i} className={cn('h-1 w-3 rounded-full', i <= buoc ? mau : 'bg-line')} />
      ))}
    </span>
  );
}
