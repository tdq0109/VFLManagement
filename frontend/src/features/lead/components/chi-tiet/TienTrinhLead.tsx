'use client';

import { Check, Minus, X } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { BUOC_FLOW, SO_BUOC_KET_QUA, SO_BUOC_MBS, soBuocCua } from '../../flow';
import { mocLich } from '../../thoiGian';
import type { LeadChiTiet } from '../../types';

/* Tiến trình của MỘT lead trên 9 bước, kèm thời điểm vào từng bước lấy từ
   lead_stage_history. Bước không có dấu vết mà lead đã vượt qua (walk-in bỏ
   Đã giao – Đã hẹn, nhảy giai đoạn, đăng ký ngay không tập thử) hiện là "Bỏ qua".
   Dòng lịch sử trước V31 mang giá trị cũ được quy về giai đoạn mới (chuanHoaStage). */

type TrangThai = 'xong' | 'hien-tai' | 'bo-qua' | 'chua' | 'that-bai';

export function TienTrinhLead({ lead, now }: { lead: LeadChiTiet; now: Date }) {
  const t = useT();
  const hienTai = soBuocCua(lead);

  /* Lần gần nhất vào mỗi bước. */
  const vaoLuc = new Map<number, string>();
  for (const e of lead.suKien) {
    let so: number | null = null;
    if (e.loai === 'stage' && e.denStage) so = soBuocCua({ stage: e.denStage, laHoiVien: false });
    if (e.loai === 'hoi-vien') so = SO_BUOC_MBS;
    if (so !== null) vaoLuc.set(so, e.luc);
  }

  /* Lead đóng giữa chừng: các bước sau bước xa nhất từng tới là "chưa tới",
     không phải "bỏ qua". */
  const xaNhat = Math.max(0, ...[...vaoLuc.keys()].filter((so) => so < SO_BUOC_KET_QUA));

  function trangThai(so: number): TrangThai {
    if (lead.stage === 'lost') {
      if (so === SO_BUOC_KET_QUA) return 'that-bai';
      if (so > SO_BUOC_KET_QUA || so > xaNhat) return 'chua';
    }
    if (so === hienTai) return lead.stage === 'won' && so === SO_BUOC_MBS ? 'xong' : 'hien-tai';
    if (so < hienTai) return vaoLuc.has(so) ? 'xong' : 'bo-qua';
    return 'chua';
  }

  return (
    <ol className="grid grid-cols-9 gap-0" aria-label={t('lead.chiTiet.tienTrinh')}>
      {BUOC_FLOW.map((b, i) => {
        const tt = trangThai(b.so);
        const luc = vaoLuc.get(b.so);
        const nhan =
          b.so === SO_BUOC_KET_QUA && lead.stage === 'lost'
            ? t('lead.stage.lost')
            : b.so === SO_BUOC_KET_QUA && lead.stage === 'won'
              ? t('lead.stage.won')
              : b.buoc === 'trial' && lead.tapThu
                ? t(`lead.stage.trial_${lead.tapThu.loai}`)
                : t(b.nhanKhoa);
        return (
          <li key={b.so} className="relative flex flex-col items-center text-center" aria-current={tt === 'hien-tai' ? 'step' : undefined}>
            {i > 0 ? (
              <span
                aria-hidden
                className={cn(
                  'absolute right-1/2 top-3 h-0.5 w-full -translate-y-1/2',
                  tt === 'chua' ? 'bg-line' : tt === 'bo-qua' ? 'border-t-2 border-dashed border-line bg-transparent' : 'bg-brand',
                )}
              />
            ) : null}
            <span
              className={cn(
                'relative z-10 inline-flex h-6 w-6 items-center justify-center rounded-full border-2 text-[11px] font-bold',
                tt === 'xong' && 'border-brand bg-brand text-white',
                tt === 'hien-tai' && 'border-brand bg-surface text-brand ring-4 ring-brand/15',
                tt === 'bo-qua' && 'border-dashed border-muted bg-surface text-muted',
                tt === 'chua' && 'border-line bg-surface text-muted',
                tt === 'that-bai' && 'border-bad bg-bad text-white',
              )}
            >
              {tt === 'xong' ? (
                <Check className="h-3.5 w-3.5" aria-hidden />
              ) : tt === 'that-bai' ? (
                <X className="h-3.5 w-3.5" aria-hidden />
              ) : tt === 'bo-qua' ? (
                <Minus className="h-3 w-3" aria-hidden />
              ) : (
                b.so
              )}
            </span>
            <span
              className={cn(
                'mt-1 line-clamp-2 px-0.5 text-[11px] font-semibold leading-tight',
                tt === 'hien-tai' ? 'text-brand-ink' : tt === 'that-bai' ? 'text-bad' : tt === 'chua' ? 'text-muted' : 'text-ink',
              )}
            >
              {nhan}
            </span>
            <span className="text-[10px] leading-tight text-muted">
              {tt === 'bo-qua'
                ? t('lead.chiTiet.boQua')
                : luc && tt !== 'chua'
                  ? t(mocLich(luc, now).khoa, mocLich(luc, now).thamSo)
                  : ''}
            </span>
          </li>
        );
      })}
    </ol>
  );
}
