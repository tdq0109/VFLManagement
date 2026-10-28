'use client';

import { useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { FileText, PenLine } from 'lucide-react';
import { Button, Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ChuKyPad, type ChuKyPadHandle } from '@/packages/signature-pad';
import { viSaoKhongLuuDuocChuKy } from '@/packages/signature-pad/chu-ky';
import { ApiError } from '@/lib/api';
import { fmtDate, fmtDateTime, money } from '@/lib/format';
import { hopDongApi } from '../api';
import { moPdf } from '../moPdf';
import type { PhuLucHopDong } from '../types';

/* Phụ lục hợp đồng (gia hạn / chuyển nhượng).

   Dùng ở hai chỗ: chi tiết hợp đồng (mọi phụ lục của hợp đồng) và chi tiết yêu cầu thay đổi
   gói ở màn Hội viên (phụ lục của đúng yêu cầu đó). Phụ lục ra đời khi GỬI yêu cầu và đi theo
   quyết định trên yêu cầu; ở đây chỉ xem PDF và KÝ. Áp dụng yêu cầu bị chặn cho tới khi ký.

   PDF: trước khi ký là bản xem trước (chữ chìm, không lưu); sau khi ký, lần xem đầu tạo và lưu
   bản đã ký, các lần sau mở lại đúng tệp đó. */

interface Props {
  contractId?: string;
  changeRequestId?: string;
  /** Gọi sau khi ký xong — màn cha làm mới yêu cầu để nút "Áp dụng" phản ánh trạng thái mới. */
  onDaKy?: () => void;
}

const TONE: Record<PhuLucHopDong['trangThai'], 'ok' | 'warn' | 'bad' | 'default'> = {
  requested: 'warn',
  approved: 'warn',
  signed: 'ok',
  completed: 'ok',
  rejected: 'bad',
  void: 'default',
};

export function PhuLucPanel({ contractId, changeRequestId, onDaKy }: Props) {
  const t = useT();
  const qc = useQueryClient();
  const khoa = ['phu-luc', contractId ?? '', changeRequestId ?? ''] as const;
  const ds = useQuery({
    queryKey: khoa,
    queryFn: () => hopDongApi.phuLuc({ contractId, changeRequestId }),
    enabled: !!contractId || !!changeRequestId,
  });
  const [dangKy, setDangKy] = useState<string | null>(null);
  const [loi, setLoi] = useState<string | null>(null);
  const [dangMo, setDangMo] = useState<string | null>(null);

  const ky = useMutation({
    mutationFn: (v: { id: string; chuKy: string | null }) => hopDongApi.kyPhuLuc(v.id, v.chuKy),
    onSuccess: async () => {
      setDangKy(null);
      await qc.invalidateQueries({ queryKey: ['phu-luc'] });
      onDaKy?.();
    },
    onError: (e) => setLoi(thongDiep(e)),
  });

  function thongDiep(e: unknown): string {
    if (e instanceof ApiError && e.khoaThongDiep) return t(e.khoaThongDiep, { ma: e.status });
    return (e as Error).message;
  }

  async function xem(pl: PhuLucHopDong) {
    setLoi(null);
    setDangMo(pl.id);
    try {
      await moPdf(() => hopDongApi.pdfPhuLuc(pl.id));
      // Lần xem đầu sau khi ký vừa lưu tệp: làm mới để cờ "đã lưu" hiện đúng.
      if (!pl.coTep && (pl.trangThai === 'signed' || pl.trangThai === 'completed')) {
        await qc.invalidateQueries({ queryKey: ['phu-luc'] });
      }
    } catch (e) {
      setLoi(t('hopDong.taiLieu.loiTai', { loi: thongDiep(e) }));
    } finally {
      setDangMo(null);
    }
  }

  const items = ds.data ?? [];
  if (!ds.isLoading && items.length === 0) return null;

  return (
    <div className="space-y-2">
      <h3 className="text-sm font-bold text-ink">{t('hopDong.phuLuc.tieuDe')}</h3>
      <ul className="space-y-2 text-sm">
        {items.map((pl) => (
          <li key={pl.id} className="space-y-1 rounded-control border border-line p-2">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="font-medium text-ink">
                {pl.soPhuLuc} · {t(`hopDong.phuLuc.loai.${pl.loai}`)}
              </span>
              <Pill tone={TONE[pl.trangThai]}>{t(`hopDong.phuLuc.trangThai.${pl.trangThai}`)}</Pill>
            </div>
            <p className="text-xs text-muted">
              {pl.loai === 'chuyen-nhuong'
                ? t('hopDong.phuLuc.moTaChuyen', { tu: pl.benChuyenTen ?? '—', den: pl.benNhanTen ?? '—' })
                : t('hopDong.phuLuc.moTaGiaHan', {
                    cu: pl.hanCu ? fmtDate(pl.hanCu) : '—',
                    moi: pl.hanMoi ? fmtDate(pl.hanMoi) : '—',
                  })}
              {pl.phi > 0 ? ` · ${t('hopDong.phuLuc.phi')}: ${money(pl.phi)}` : ''}
              {pl.kyLuc ? ` · ${t('hopDong.phuLuc.daKyLuc', { luc: fmtDateTime(pl.kyLuc) })}` : ''}
            </p>
            <div className="flex flex-wrap gap-2">
              <Button variant="ghost" size="sm" disabled={dangMo !== null} onClick={() => xem(pl)}>
                <FileText className="h-4 w-4" />
                {pl.trangThai === 'signed' || pl.trangThai === 'completed'
                  ? t('hopDong.phuLuc.xem')
                  : t('hopDong.phuLuc.xemTruoc')}
              </Button>
              {pl.trangThai === 'approved' && dangKy !== pl.id ? (
                <Button size="sm" onClick={() => { setLoi(null); setDangKy(pl.id); }}>
                  <PenLine className="h-4 w-4" />
                  {t('hopDong.phuLuc.ky')}
                </Button>
              ) : null}
            </div>
            {pl.trangThai === 'approved' && dangKy === pl.id ? (
              <KyPhuLuc
                tenNguoiKy={pl.loai === 'chuyen-nhuong' ? pl.benNhanTen : undefined}
                submitting={ky.isPending}
                onHuy={() => setDangKy(null)}
                onKy={(chuKy) => ky.mutate({ id: pl.id, chuKy })}
              />
            ) : null}
            {pl.trangThai === 'requested' ? (
              <p className="text-xs text-muted">{t('hopDong.phuLuc.choDuyet')}</p>
            ) : null}
          </li>
        ))}
      </ul>
      {loi ? <p className="text-xs text-bad">{loi}</p> : null}
    </div>
  );
}

/* Ký phụ lục: ký trên màn (ảnh chữ ký của khách) hoặc ghi nhận đã ký giấy. */
function KyPhuLuc({
  tenNguoiKy,
  submitting,
  onKy,
  onHuy,
}: {
  tenNguoiKy?: string;
  submitting: boolean;
  onKy: (chuKy: string | null) => void;
  onHuy: () => void;
}) {
  const t = useT();
  const padRef = useRef<ChuKyPadHandle>(null);
  const [coChuKy, setCoChuKy] = useState(false);
  const [loi, setLoi] = useState<string | null>(null);

  function luu() {
    const anh = padRef.current?.layAnh() ?? null;
    const lyDo = viSaoKhongLuuDuocChuKy(anh);
    if (lyDo) {
      setLoi(t(lyDo.khoa, lyDo.thamSo));
      return;
    }
    onKy(anh);
  }

  return (
    <div className="space-y-2 rounded-control border border-line p-2">
      <ChuKyPad
        ref={padRef}
        label={t('hopDong.phuLuc.chuKyCua', { ten: tenNguoiKy ?? t('hopDong.phuLuc.khach') })}
        disabled={submitting}
        onChange={(co) => {
          setCoChuKy(co);
          setLoi(null);
        }}
      />
      {loi ? <p className="text-xs text-bad">{loi}</p> : null}
      <div className="flex flex-wrap justify-end gap-2">
        <Button variant="ghost" size="sm" disabled={submitting} onClick={onHuy}>
          {t('action.huy')}
        </Button>
        <Button variant="ghost" size="sm" disabled={submitting} onClick={() => onKy(null)}>
          {t('hopDong.kyGiayChiGhiNhan')}
        </Button>
        <Button size="sm" disabled={!coChuKy || submitting} onClick={luu}>
          <PenLine className="h-4 w-4" />
          {submitting ? t('state.dangLuu') : t('hopDong.luuChuKyVaGhiNhan')}
        </Button>
      </div>
    </div>
  );
}
