'use client';

import { useId, useState, type FormEvent } from 'react';
import { Send } from 'lucide-react';
import { Button, Card, FormField, NgayInput, NhomChon, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { useSoDuNghi } from '../../hooks/useNhanSu';
import { useTaoDonPhep } from '../../hooks/useNhanSuMutations';
import { soNgay } from '../../nhanSu';
import { LOAI_PHEP, type DayPart, type DonPhepInput } from '../../nhanSuTypes';
import { ChonNhanVien } from '../nhan-su/ChonNhanVien';
import { soNgayGiua } from './nghiPhep';
import { loiTruong, QuyTac } from './phan';

/* Đơn phép — một form gọn: người, loại, từ–đến (tự đếm số ngày), lý do.

   Số dư của người đang chọn (phép năm còn lại, công bù) hiện thành hai chip ở
   đầu thẻ để người gửi thấy ngay trước khi chọn loại. Lỗi nghiệp vụ (xin trước
   30 ngày, vượt quỹ phép, trùng ngày) do backend trả theo field và gắn vào
   đúng ô. Gửi xong giữ người và loại, xoá ngày và lý do. */

type LoaiPhep = DonPhepInput['loai'];

export function DonPhepThe({ locationId, selfOnly = false }: { locationId?: string; /** "Của tôi" (S-08): only for oneself, no person picker. */ selfOnly?: boolean }) {
  const t = useT();
  const id = useId();
  const tao = useTaoDonPhep();
  const [nguoi, setNguoi] = useState('');
  const [loai, setLoai] = useState<LoaiPhep | ''>('');
  const [tuNgay, setTuNgay] = useState('');
  const [denNgay, setDenNgay] = useState('');
  const [lyDo, setLyDo] = useState('');
  /* V71: half day (morning / afternoon) only on a one-day request — "Đến ngày" follows "Từ ngày". */
  const [dayPart, setDayPart] = useState<DayPart>('full');
  const half = dayPart !== 'full';
  const soDu = useSoDuNghi(nguoi);

  const so = half ? (tuNgay ? 0.5 : null) : soNgayGiua(tuNgay, denNgay);
  const loi = (ten: string) => loiTruong(tao.error, ten);

  const gui = (e: FormEvent) => {
    e.preventDefault();
    tao.mutate(
      {
        nhanVienId: nguoi || undefined,
        loai: loai as LoaiPhep,
        tuNgay,
        denNgay: half ? tuNgay : denNgay,
        lyDo: lyDo.trim() || undefined,
        dayPart,
      },
      {
        onSuccess: () => {
          setTuNgay('');
          setDenNgay('');
          setLyDo('');
        },
      },
    );
  };

  return (
    <Card className="flex flex-col gap-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-base font-bold text-ink">{t('nhanSu.nghi.phep.tieuDe')}</h3>
        {soDu.data ? (
          <div className="flex flex-wrap gap-1.5" aria-label={t('nhanSu.nghi.phep.soDu')}>
            <span className="rounded-full bg-brand-tint px-2 py-0.5 text-xs font-semibold tabular-nums text-brand-ink">
              {t('nhanSu.nghi.phep.conPhepNam', {
                con: soNgay(soDu.data.phepNamConLai),
                tong: soDu.data.phepNamTong,
              })}
            </span>
            <span
              className={cn(
                'rounded-full px-2 py-0.5 text-xs font-semibold tabular-nums',
                soDu.data.congBu < 0
                  ? 'bg-pill-bad-bg text-pill-bad-fg'
                  : soDu.data.congBu > 0
                    ? 'bg-pill-ok-bg text-pill-ok-fg'
                    : 'bg-pill-bg text-pill-fg',
              )}
            >
              {t('nhanSu.nghi.phep.congBu', { so: soDu.data.congBu > 0 ? `+${soDu.data.congBu}` : soDu.data.congBu })}
            </span>
          </div>
        ) : null}
      </div>

      <VungNhap>
      <form onSubmit={gui} className="flex flex-1 flex-col gap-3" noValidate>
        <div className="grid gap-3 sm:grid-cols-2">
          {selfOnly ? null : (
          <FormField label={t('nhanSu.nghi.nguoi')} htmlFor={`${id}-nguoi`}>
            <ChonNhanVien
              id={`${id}-nguoi`}
              giaTri={nguoi}
              onChange={setNguoi}
              nhanTrong={t('nhanSu.chung.toi')}
              locationId={locationId}
            />
          </FormField>
          )}
          <FormField label={t('nhanSu.nghi.phep.loai')} htmlFor={`${id}-loai`} error={loi('loai')} required>
            <select
              id={`${id}-loai`}
              className="field"
              value={loai}
              onChange={(e) => setLoai(e.target.value as LoaiPhep | '')}
            >
              <option value="">{t('nhanSu.nghi.chonLoai')}</option>
              {LOAI_PHEP.map((l) => (
                <option key={l} value={l}>
                  {t(`nhanSu.loaiNghi.${l}`)}
                </option>
              ))}
            </select>
          </FormField>
          <FormField label={t('leave.dayPart.label')} error={loi('dayPart')} required>
            <NhomChon
              aria-label={t('leave.dayPart.label')}
              value={dayPart}
              onChange={setDayPart}
              options={[
                { value: 'full', label: t('leave.dayPart.full') },
                { value: 'morning', label: t('leave.dayPart.morning') },
                { value: 'afternoon', label: t('leave.dayPart.afternoon') },
              ]}
            />
          </FormField>
          <FormField
            label={half ? t('leave.dayPart.day') : t('chung.tuNgay')}
            htmlFor={`${id}-tu`}
            error={loi('tuNgay')}
            hint={half && so !== null ? t('nhanSu.chung.ngay', { so: soNgay(so) }) : undefined}
            required
          >
            <NgayInput
              id={`${id}-tu`}
              className="field"
              value={tuNgay}
              max={half ? undefined : denNgay || undefined}
              onChange={(e) => setTuNgay(e.target.value)}
            />
          </FormField>
          {half ? null : (
          <FormField
            label={t('chung.denNgay')}
            htmlFor={`${id}-den`}
            error={loi('denNgay')}
            hint={so !== null ? t('nhanSu.chung.ngay', { so }) : undefined}
            required
          >
            <NgayInput
              id={`${id}-den`}
              className="field"
              value={denNgay}
              min={tuNgay || undefined}
              onChange={(e) => setDenNgay(e.target.value)}
            />
          </FormField>
          )}
        </div>
        <FormField label={t('nhanSu.nghi.lyDo')} htmlFor={`${id}-lydo`} error={loi('lyDo')}>
          <textarea
            id={`${id}-lydo`}
            className="field min-h-[64px]"
            maxLength={500}
            value={lyDo}
            onChange={(e) => setLyDo(e.target.value)}
          />
        </FormField>

        <div className="mt-auto space-y-3 pt-1">
          <QuyTac>{t('nhanSu.nghi.phep.quyTac')}</QuyTac>
          <Button type="submit" disabled={tao.isPending} className="w-full sm:w-auto">
            <Send className="h-4 w-4" aria-hidden />
            {tao.isPending ? t('state.dangXuLy') : t('nhanSu.nghi.phep.gui')}
          </Button>
        </div>
      </form>
      </VungNhap>
    </Card>
  );
}
