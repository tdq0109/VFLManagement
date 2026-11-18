'use client';

import { useState, type FormEvent } from 'react';
import { MessageCircle, Phone, StickyNote, Users, type LucideIcon } from 'lucide-react';
import { Button, Chip, FormField, NgayGioInput, NhomChon } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { dangMo } from '../../flow';
import { useGhiHoatDong } from '../../hooks/useLeadMutations';
import { mocGoiY, sangODatetime, tuODatetime } from '../../thoiGian';
import type { KetQuaHoatDong, LeadChiTiet, LoaiHoatDong } from '../../types';

/* Ghi một hoạt động chăm sóc (lead_activities). Hai dáng:

   gon  — khung gọn đặt trên cùng tab Dòng thời gian (nơi sale làm việc nhiều
          nhất ở bước 2): hàng loại + ô kết quả, ô nội dung, hàng hẹn lại + nút
          Ghi. Ghi xong thì xoá trắng để ghi tiếp.
   mặc định — trong hộp thoại: loại → kết quả → nội dung → hẹn lại.

   Lead đã đóng thì chỉ còn Ghi chú. */

export const ICON_HD: Record<LoaiHoatDong, LucideIcon> = {
  call: Phone,
  message: MessageCircle,
  meeting: Users,
  note: StickyNote,
};

const LOAI_HD: readonly LoaiHoatDong[] = ['call', 'message', 'meeting', 'note'];
const KET_QUA: Record<LoaiHoatDong, readonly KetQuaHoatDong[]> = {
  call: ['answered', 'no_answer', 'busy', 'callback', 'interested', 'rejected', 'wrong_number'],
  message: ['answered', 'interested', 'callback', 'rejected'],
  meeting: ['interested', 'callback', 'rejected'],
  note: [],
};

export function GhiChamSocForm({
  lead,
  onXong,
  gon = false,
}: {
  lead: LeadChiTiet;
  /** Dáng hộp thoại: đóng khi huỷ / ghi xong. Dáng gọn không cần. */
  onXong?: () => void;
  gon?: boolean;
}) {
  const t = useT();
  const ghi = useGhiHoatDong();
  const mo = dangMo(lead.stage);
  const [loai, setLoai] = useState<LoaiHoatDong>(mo ? 'call' : 'note');
  const [ketQua, setKetQua] = useState<KetQuaHoatDong | ''>('');
  const [ghiChu, setGhiChu] = useState('');
  const [henLai, setHenLai] = useState('');
  const [loiNhap, setLoiNhap] = useState<string | null>(null);
  const loiMay = ghi.error instanceof ApiError ? ghi.error.fieldError('ghiChu') : undefined;
  /* CRM-04 / BR-40: lần liên hệ trên Lead còn mở cần việc tiếp theo — backend trả NEXT_ACTION_REQUIRED. */
  const loiHenLai = ghi.error instanceof ApiError ? ghi.error.fieldError('henLaiLuc') : undefined;

  const loaiCho: readonly LoaiHoatDong[] = mo ? LOAI_HD : ['note'];
  const loaiHieuLuc: LoaiHoatDong = mo ? loai : 'note';

  const goiY: { nhan: string; gia: () => string }[] = [
    { nhan: t('lead.tl.sau2Gio'), gia: () => mocGoiY(120) },
    {
      nhan: t('lead.tl.sangMai'),
      gia: () => {
        const d = new Date();
        d.setDate(d.getDate() + 1);
        d.setHours(9, 0, 0, 0);
        return sangODatetime(d);
      },
    },
    { nhan: t('lead.tl.sau3Ngay'), gia: () => mocGoiY(3 * 24 * 60) },
  ];

  function gui(e: FormEvent) {
    e.preventDefault();
    if (!ghiChu.trim()) {
      setLoiNhap(t('lead.loi.nhapNoiDung'));
      return;
    }
    ghi.mutate(
      {
        id: lead.id,
        input: { loai: loaiHieuLuc, ketQua: ketQua || undefined, ghiChu: ghiChu.trim(), henLaiLuc: tuODatetime(henLai) },
      },
      {
        onSuccess: () => {
          setGhiChu('');
          setKetQua('');
          setHenLai('');
          setLoiNhap(null);
          onXong?.();
        },
      },
    );
  }

  if (gon) {
    return (
      <form onSubmit={gui} className="rounded-card border border-line bg-surface p-3" noValidate>
        <NhomChon
          aria-label={t('lead.tl.loai')}
          className="flex-wrap"
          value={loaiHieuLuc}
          onChange={(l) => {
            setLoai(l);
            setKetQua('');
          }}
          options={loaiCho.map((l) => ({ value: l, label: t(`lead.hd.${l}`), icon: ICON_HD[l] }))}
        />

        <textarea
          id="gcs-nd"
          aria-label={t('lead.tl.noiDung')}
          rows={2}
          value={ghiChu}
          onChange={(e) => {
            setGhiChu(e.target.value);
            setLoiNhap(null);
          }}
          placeholder={t('lead.tl.noiDungGoiY')}
          className="field mt-2 resize-none text-sm"
        />
        {loiNhap || loiMay ? <p className="mt-1 text-xs text-bad">{loiNhap ?? loiMay}</p> : null}
        {loiHenLai ? <p className="mt-1 text-xs text-bad">{loiHenLai}</p> : null}

        <div className="mt-2 flex flex-wrap items-center gap-1.5">
          {mo ? (
            <>
              <span className="text-xs text-muted">{t('lead.tl.henLai')}</span>
              <NgayGioInput
                aria-label={t('lead.tl.henLai')}
                value={henLai}
                onChange={(e) => setHenLai(e.target.value)}
                className="field h-8 w-auto py-1 text-xs"
              />
              {goiY.map((g) => (
                <Chip key={g.nhan} onClick={() => setHenLai(g.gia())}>
                  {g.nhan}
                </Chip>
              ))}
            </>
          ) : null}
          <Button size="sm" type="submit" className="ml-auto" disabled={ghi.isPending}>
            {ghi.isPending ? t('state.dangLuu') : t('lead.tl.ghi')}
          </Button>
        </div>
      </form>
    );
  }

  return (
    <form onSubmit={gui} className="space-y-4" noValidate>
      <div>
        <p className="mb-1.5 text-xs font-semibold text-muted">{t('lead.tl.loai')}</p>
        <div className="grid grid-cols-2 gap-1.5 sm:grid-cols-4" role="group" aria-label={t('lead.tl.loai')}>
          {loaiCho.map((l) => {
            const Icon = ICON_HD[l];
            const dang = loaiHieuLuc === l;
            return (
              <Button
                key={l}
                variant={dang ? 'primary' : 'ghost'}
                aria-pressed={dang}
                onClick={() => {
                  setLoai(l);
                  setKetQua('');
                }}
              >
                <Icon className="h-4 w-4" aria-hidden />
                {t(`lead.hd.${l}`)}
              </Button>
            );
          })}
        </div>
      </div>

      {KET_QUA[loaiHieuLuc].length ? (
        <div>
          <p className="mb-1.5 text-xs font-semibold text-muted">{t('lead.tl.ketQua')}</p>
          <div className="flex flex-wrap gap-1.5" role="group" aria-label={t('lead.tl.ketQua')}>
            {KET_QUA[loaiHieuLuc].map((k) => (
              <Chip key={k} chon={ketQua === k} onClick={() => setKetQua(ketQua === k ? '' : k)}>
                {t(`lead.kq.${k}`)}
              </Chip>
            ))}
          </div>
        </div>
      ) : null}

      <FormField label={t('lead.tl.noiDung')} htmlFor="gcs-nd" required error={loiNhap ?? loiMay}>
        <textarea
          id="gcs-nd"
          rows={3}
          autoFocus
          value={ghiChu}
          onChange={(e) => {
            setGhiChu(e.target.value);
            setLoiNhap(null);
          }}
          placeholder={t('lead.tl.noiDungGoiY')}
          className="field resize-none text-sm"
        />
      </FormField>

      {mo ? (
        <FormField label={t('lead.tl.henLai')} htmlFor="gcs-hl" error={loiHenLai}
          hint={t('lead.tl.henLaiBatBuoc')}>
          <div className="flex flex-wrap items-center gap-1.5">
            <NgayGioInput
              id="gcs-hl"
              value={henLai}
              onChange={(e) => setHenLai(e.target.value)}
              className="field w-auto text-sm"
            />
            {goiY.map((g) => (
              <Chip key={g.nhan} onClick={() => setHenLai(g.gia())}>
                {g.nhan}
              </Chip>
            ))}
          </div>
        </FormField>
      ) : null}

      <div className="flex justify-end gap-2 border-t border-line pt-3">
        <Button variant="ghost" onClick={onXong}>
          {t('action.huy')}
        </Button>
        <Button type="submit" disabled={ghi.isPending}>
          {ghi.isPending ? t('state.dangLuu') : t('lead.tl.ghi')}
        </Button>
      </div>
    </form>
  );
}
