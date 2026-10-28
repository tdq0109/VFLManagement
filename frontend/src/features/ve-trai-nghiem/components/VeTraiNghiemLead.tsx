'use client';

import { useState } from 'react';
import { Ticket } from 'lucide-react';
import { Button, Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { money } from '@/lib/format';
import type { LeadChiTiet } from '@/features/lead/types';
import { khoaChongLap } from '../api';
import { useHuyVe, useThuTienVe, useVaoCuaVe, useVeCuaLead } from '../hooks';
import {
  PHUONG_THUC_THU_VE,
  TRANG_THAI_VE_TONE,
  type PhuongThucThuVe,
  type VeTraiNghiem,
} from '../types';
import { moTaLoaiVe } from './CapVeForm';

/* Khối "Vé trải nghiệm" ở cột phải hồ sơ Lead (CRM-08, CHK-05).

   Mỗi vé hiện trạng thái, số buổi còn / hạn dùng và đúng những thao tác hợp lệ:
   - Vé MBS còn hiệu lực: "Ghi vào cửa" — trừ 1 buổi (vé theo buổi), vào lại
     cùng ngày cùng CLB không trừ thêm, quét lại trong 30 phút bị chặn.
   - Vé có phí chờ thu: "Thu tiền" — thu đủ một lần, xong là dùng được.
   - Vé chưa dùng: "Hủy" kèm lý do. Vé đã thu tiền phải hoàn tiền trước.
   Vé PT / lớp dùng khi đặt buổi tập thử; hoàn thành buổi thì trừ buổi. */

export function VeTraiNghiemLead({ lead }: { lead: LeadChiTiet }) {
  const t = useT();
  const ds = useVeCuaLead(lead.id);
  if (ds.isLoading) return <p className="text-xs text-muted">{t('state.dangTai')}</p>;
  if (!ds.data || ds.data.length === 0) return null;
  return (
    <ul className="space-y-2">
      {ds.data.map((ve) => (
        <li key={ve.id}>
          <MotVe lead={lead} ve={ve} />
        </li>
      ))}
    </ul>
  );
}

function MotVe({ lead, ve }: { lead: LeadChiTiet; ve: VeTraiNghiem }) {
  const t = useT();
  const { current } = useLocationScope();
  const vaoCua = useVaoCuaVe();
  const huy = useHuyVe();
  const thu = useThuTienVe();
  const [mo, setMo] = useState<'thu' | 'huy' | null>(null);
  const [phuongThuc, setPhuongThuc] = useState<PhuongThucThuVe>('cash');
  const [khoa, setKhoa] = useState(khoaChongLap);
  const [lyDo, setLyDo] = useState('');

  const clbVao = current !== ALL_LOCATIONS ? current : (lead.locationId ?? ve.locationId);
  const conHieuLuc = ve.trangThai === 'con-hieu-luc';
  const chuaDung = !ve.lanDauDung && ve.daDung === 0;
  const huyDuoc = (conHieuLuc || ve.trangThai === 'cho-thu-tien') && chuaDung && ve.conPhaiThu === ve.gia;

  return (
    <div className="rounded-control border border-line bg-bg/60 p-2.5">
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0">
          <p className="flex items-center gap-1.5 text-sm font-medium text-ink">
            <Ticket className="h-3.5 w-3.5 text-brand" aria-hidden />
            <span className="truncate">{ve.tenLoai}</span>
          </p>
          <p className="text-[11px] text-muted">
            <span className="font-mono">{ve.ma}</span> · {moTaLoaiVe(t, ve)} · {ve.locationTen}
          </p>
        </div>
        <Pill tone={TRANG_THAI_VE_TONE[ve.trangThai]}>{t(`veTraiNghiem.trangThai.${ve.trangThai}`)}</Pill>
      </div>

      <p className="mt-1 text-xs text-muted">
        {ve.cachTinh === 'theo-buoi' ? t('veTraiNghiem.conLai', { con: ve.conLai ?? 0, tong: ve.soBuoi ?? 0 }) : null}
        {ve.cachTinh === 'theo-buoi' && ve.hanDen ? ' · ' : null}
        {ve.hanDen
          ? t(ve.cachTinh === 'theo-ngay' && ve.tinhTu === 'lan-dau' && !ve.lanDauDung ? 'veTraiNghiem.kichHoatTruoc' : 'veTraiNghiem.hanDen', {
              luc: ve.hanDen,
            })
          : null}
        {ve.gia > 0 ? ` · ${money(ve.gia)}` : ` · ${t('veTraiNghiem.mienPhi')}`}
        {ve.conPhaiThu > 0 ? ` · ${t('veTraiNghiem.conPhaiThu', { soTien: money(ve.conPhaiThu) })}` : null}
      </p>
      {ve.lyDoHuy ? <p className="mt-0.5 text-[11px] text-muted">{ve.lyDoHuy}</p> : null}
      {ve.lichSu.length > 0 ? (
        <p className="mt-0.5 text-[11px] text-muted">
          {t('veTraiNghiem.lanDungGanNhat', { luc: ve.lichSu[0]!.luc, clb: ve.lichSu[0]!.locationTen })}
        </p>
      ) : null}

      <div className="mt-2 flex flex-wrap gap-1.5">
        {conHieuLuc && ve.dichVu === 'mbs' && clbVao ? (
          <Button
            size="sm"
            disabled={vaoCua.isPending}
            onClick={() => vaoCua.mutate({ id: ve.id, locationId: clbVao })}
          >
            {t('veTraiNghiem.ghiVaoCua')}
          </Button>
        ) : null}
        {ve.trangThai === 'cho-thu-tien' ? (
          <Button size="sm" onClick={() => setMo(mo === 'thu' ? null : 'thu')}>
            {t('veTraiNghiem.thuTien')}
          </Button>
        ) : null}
        {huyDuoc ? (
          <Button size="sm" variant="ghost" onClick={() => setMo(mo === 'huy' ? null : 'huy')}>
            {t('veTraiNghiem.huyVe')}
          </Button>
        ) : null}
      </div>

      {mo === 'thu' ? (
        <div className="mt-2 flex flex-wrap items-center gap-2">
          <select
            aria-label={t('veTraiNghiem.phuongThuc')}
            className="field h-8 w-auto py-0 text-sm"
            value={phuongThuc}
            onChange={(e) => setPhuongThuc(e.target.value as PhuongThucThuVe)}
          >
            {PHUONG_THUC_THU_VE.map((p) => (
              <option key={p} value={p}>
                {t(`veTraiNghiem.phuongThuc.${p}`)}
              </option>
            ))}
          </select>
          <Button
            size="sm"
            disabled={thu.isPending}
            onClick={() =>
              thu.mutate(
                { id: ve.id, phuongThuc, khoa },
                {
                  onSuccess: () => {
                    setMo(null);
                    setKhoa(khoaChongLap());
                  },
                },
              )
            }
          >
            {thu.isPending ? t('state.dangLuu') : t('veTraiNghiem.xacNhanThu', { soTien: money(ve.conPhaiThu) })}
          </Button>
        </div>
      ) : null}

      {mo === 'huy' ? (
        <div className="mt-2 flex flex-wrap items-center gap-2">
          <input
            className="field h-8 min-w-0 flex-1 py-0 text-sm"
            placeholder={t('veTraiNghiem.lyDoHuy')}
            aria-label={t('veTraiNghiem.lyDoHuy')}
            value={lyDo}
            onChange={(e) => setLyDo(e.target.value)}
          />
          <Button
            size="sm"
            variant="danger"
            disabled={!lyDo.trim() || huy.isPending}
            onClick={() => huy.mutate({ id: ve.id, lyDo: lyDo.trim() }, { onSuccess: () => setMo(null) })}
          >
            {t('veTraiNghiem.xacNhanHuy')}
          </Button>
        </div>
      ) : null}
    </div>
  );
}
