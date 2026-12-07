'use client';

import { useMemo, useState } from 'react';
import { Download, Search, X } from 'lucide-react';
import { Button, Card, ConfirmDialog, Pill, QueryState, Table, Td, Th, NgayInput } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate, fmtDateTime } from '@/lib/format';
import { useDonNghi } from '../../hooks/useNhanSu';
import { useHuyDon } from '../../hooks/useNhanSuMutations';
import { homNay, khopTim, soNgay, xuatCsv } from '../../nhanSu';
import { TRANG_THAI_DON, type DonNghi, type LoaiNghi, type TrangThaiDon } from '../../nhanSuTypes';
import { LOAI_NGHI, TONE_DON } from './nghiPhep';
import { KhoangNgay, NguoiO } from './phan';

/* Đơn nghỉ — sổ mọi đơn trong phạm vi người xem, mới nhất trước.

   Trạng thái và khoảng ngày lọc ở backend (đổi là tải lại); loại và ô tìm lọc
   ngay trên máy vì chỉ là thu hẹp danh sách đã có. Huỷ đơn qua hộp xác nhận —
   nút chỉ hiện khi backend báo huyDuoc (đơn chờ: người xin hoặc cấp trên; đơn
   đã duyệt: chỉ cấp trên). CSV xuất đúng những dòng đang thấy. */

export function DonNghiMuc({ locationId }: { locationId?: string }) {
  const t = useT();
  const [trangThai, setTrangThai] = useState<TrangThaiDon | ''>('');
  const [tuNgay, setTuNgay] = useState('');
  const [denNgay, setDenNgay] = useState('');
  const [loai, setLoai] = useState<LoaiNghi | ''>('');
  const [tim, setTim] = useState('');
  const [dangHuy, setDangHuy] = useState<DonNghi | null>(null);

  const q = useDonNghi({
    trangThai: trangThai || undefined,
    tuNgay: tuNgay || undefined,
    denNgay: denNgay || undefined,
    locationId,
  });
  const huy = useHuyDon();

  const ds = useMemo(
    () =>
      (q.data ?? []).filter(
        (d) => (!loai || d.loai === loai) && khopTim(tim, d.nhanVien.hoTen, d.nhanVien.bietDanh, d.nhanVien.maNhanVien),
      ),
    [q.data, loai, tim],
  );
  const dangLoc = Boolean(trangThai || tuNgay || denNgay || loai || tim);

  const xoaLoc = () => {
    setTrangThai('');
    setTuNgay('');
    setDenNgay('');
    setLoai('');
    setTim('');
  };

  const xuat = () =>
    xuatCsv(
      `don-nghi-${homNay()}`,
      [
        t('chung.ma'),
        t('chung.hoTen'),
        t('chung.clb'),
        t('chung.loai'),
        t('chung.tuNgay'),
        t('chung.denNgay'),
        t('nhanSu.nghi.cot.soNgay'),
        t('nhanSu.nghi.cot.coLuong'),
        t('chung.trangThai'),
        t('nhanSu.nghi.lyDo'),
        t('nhanSu.nghi.cot.nguoiGui'),
        t('nhanSu.nghi.cot.nguoiDuyet'),
        t('nhanSu.nghi.cot.ghiChuDuyet'),
      ],
      ds.map((d) => [
        d.nhanVien.maNhanVien,
        d.nhanVien.hoTen,
        d.nhanVien.locationName,
        t(`nhanSu.loaiNghi.${d.loai}`),
        fmtDate(d.tuNgay),
        fmtDate(d.denNgay),
        d.soNgay,
        d.coLuong ? t('nhanSu.nghi.co') : t('nhanSu.nghi.khong'),
        t(`nhanSu.trangThaiDon.${d.trangThai}`),
        d.lyDo,
        d.nguoiTao,
        d.nguoiDuyet,
        d.ghiChuDuyet,
      ]),
    );

  const xacNhanHuy = () => {
    if (!dangHuy) return;
    huy.mutate(dangHuy.id, { onSuccess: () => setDangHuy(null) });
  };

  return (
    <div className="space-y-3">
      <div role="group" aria-label={t('nhanSu.nghi.don.boLoc')} className="flex flex-wrap items-end gap-2">
        <label className="relative min-w-[180px] flex-[2_1_220px]">
          <span className="sr-only">{t('nhanSu.nghi.tim')}</span>
          <Search className="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-muted" aria-hidden />
          <input
            type="search"
            className="field h-9 py-1.5 pl-8 text-sm"
            value={tim}
            onChange={(e) => setTim(e.target.value)}
            placeholder={t('nhanSu.nghi.tim')}
          />
        </label>
        <label className="flex-[1_1_150px]">
          <span className="sr-only">{t('chung.trangThai')}</span>
          <select
            className="field h-9 py-1.5 text-sm"
            value={trangThai}
            onChange={(e) => setTrangThai(e.target.value as TrangThaiDon | '')}
          >
            <option value="">{t('chung.moiTrangThai')}</option>
            {TRANG_THAI_DON.map((s) => (
              <option key={s} value={s}>
                {t(`nhanSu.trangThaiDon.${s}`)}
              </option>
            ))}
          </select>
        </label>
        <label className="flex-[1_1_170px]">
          <span className="sr-only">{t('chung.loai')}</span>
          <select className="field h-9 py-1.5 text-sm" value={loai} onChange={(e) => setLoai(e.target.value as LoaiNghi | '')}>
            <option value="">{t('chung.moiLoai')}</option>
            {LOAI_NGHI.map((l) => (
              <option key={l} value={l}>
                {t(`nhanSu.loaiNghi.${l}`)}
              </option>
            ))}
          </select>
        </label>
        <label className="flex flex-[1_1_150px] flex-col gap-0.5">
          <span className="text-xs font-medium text-muted">{t('chung.tuNgay')}</span>
          <NgayInput className="field h-9 py-1.5 text-sm" value={tuNgay} max={denNgay || undefined} onChange={(e) => setTuNgay(e.target.value)} />
        </label>
        <label className="flex flex-[1_1_150px] flex-col gap-0.5">
          <span className="text-xs font-medium text-muted">{t('chung.denNgay')}</span>
          <NgayInput className="field h-9 py-1.5 text-sm" value={denNgay} min={tuNgay || undefined} onChange={(e) => setDenNgay(e.target.value)} />
        </label>
        {dangLoc ? (
          <Button variant="ghost" size="sm" className="h-9" onClick={xoaLoc}>
            <X className="h-3.5 w-3.5" aria-hidden />
            {t('nhanSu.nghi.xoaLoc')}
          </Button>
        ) : null}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-xs text-muted" aria-live="polite">
          {t('nhanSu.nghi.don.soDon', { so: ds.length })}
        </p>
        <Button variant="ghost" size="sm" onClick={xuat} disabled={ds.length === 0}>
          <Download className="h-3.5 w-3.5" aria-hidden />
          {t('nhanSu.chung.xuatCsv')}
        </Button>
      </div>

      <Card className="p-0">
        <QueryState
          isLoading={q.isLoading}
          isError={q.isError}
          error={q.error}
          onRetry={() => q.refetch()}
          isEmpty={ds.length === 0}
          emptyText={dangLoc ? t('nhanSu.nghi.don.trongLoc') : t('nhanSu.chung.khongCoDuLieu')}
        >
          <Table className="min-w-[860px]">
            <thead>
              <tr>
                <Th>{t('nhanSu.nghi.cot.nhanVien')}</Th>
                <Th>{t('chung.loai')}</Th>
                <Th>{t('nhanSu.nghi.cot.ngay')}</Th>
                <Th align="right">{t('nhanSu.nghi.cot.soNgay')}</Th>
                <Th align="center">{t('nhanSu.nghi.cot.coLuong')}</Th>
                <Th>{t('chung.trangThai')}</Th>
                <Th>{t('nhanSu.nghi.cot.nguoiDuyet')}</Th>
                <Th>
                  <span className="sr-only">{t('nhanSu.nghi.cot.thaoTac')}</span>
                </Th>
              </tr>
            </thead>
            <tbody>
              {ds.map((d) => (
                <tr key={d.id} className="hover:bg-bg/60">
                  <Td className="max-w-[220px]">
                    <NguoiO nguoi={d.nhanVien} />
                  </Td>
                  <Td className="max-w-[240px]">
                    <p>{t(`nhanSu.loaiNghi.${d.loai}`)}</p>
                    {d.lyDo ? (
                      <p className="line-clamp-2 text-xs text-muted" title={d.lyDo}>
                        {d.lyDo}
                      </p>
                    ) : null}
                  </Td>
                  <Td>
                    <KhoangNgay tu={d.tuNgay} den={d.denNgay} coThu={d.loai === 'weekly_off'} dayPart={d.dayPart} />
                  </Td>
                  <Td align="right">{soNgay(d.soNgay)}</Td>
                  <Td align="center" className="text-xs">
                    {d.coLuong ? t('nhanSu.nghi.co') : <span className="text-muted">{t('nhanSu.nghi.khong')}</span>}
                  </Td>
                  <Td>
                    <Pill tone={TONE_DON[d.trangThai]}>{t(`nhanSu.trangThaiDon.${d.trangThai}`)}</Pill>
                  </Td>
                  <Td className="max-w-[240px] text-xs">
                    {d.nguoiDuyet ? (
                      <>
                        <p className="text-ink">{d.nguoiDuyet}</p>
                        {d.duyetLuc ? <p className="text-muted">{fmtDateTime(d.duyetLuc)}</p> : null}
                      </>
                    ) : (
                      <span className="text-muted">—</span>
                    )}
                    {d.ghiChuDuyet ? (
                      <p className="line-clamp-2 italic text-muted" title={d.ghiChuDuyet}>
                        {d.ghiChuDuyet}
                      </p>
                    ) : null}
                  </Td>
                  <Td align="right">
                    {d.huyDuoc ? (
                      <Button variant="ghost" size="sm" onClick={() => setDangHuy(d)}>
                        {t('nhanSu.nghi.don.huy')}
                      </Button>
                    ) : null}
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </Card>

      <ConfirmDialog
        open={dangHuy !== null}
        onOpenChange={(mo) => {
          if (!mo) setDangHuy(null);
        }}
        title={t('nhanSu.nghi.don.huyTieuDe')}
        description={
          dangHuy
            ? t(dangHuy.trangThai === 'approved' ? 'nhanSu.nghi.don.huyMoTaDaDuyet' : 'nhanSu.nghi.don.huyMoTa', {
                ten: dangHuy.nhanVien.hoTen,
                loai: t(`nhanSu.loaiNghi.${dangHuy.loai}`),
                ngay:
                  dangHuy.tuNgay === dangHuy.denNgay
                    ? fmtDate(dangHuy.tuNgay)
                    : `${fmtDate(dangHuy.tuNgay)} – ${fmtDate(dangHuy.denNgay)}`,
              })
            : undefined
        }
        confirmLabel={t('nhanSu.nghi.don.huy')}
        cancelLabel={t('nhanSu.nghi.don.giu')}
        danger
        pending={huy.isPending}
        onConfirm={xacNhanHuy}
      />
    </div>
  );
}
