'use client';

import { useMemo, useState } from 'react';
import { Card, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useHoaHong } from '../../hooks/useNhanSu';
import { soNgay, xuatCsv } from '../../nhanSu';
import type { DongHoaHong } from '../../nhanSuTypes';
import { DaiSo, GhiChuCachTinh } from '../nhan-su/BangSo';
import { ChonNho, HangKhongKhop, TenNguoi, khopNguoi, tenFile, tong, type DungCongCu } from './chung';

/* Mục Hoa hồng & lương tổng. Một nguồn số (useHoaHong) nhưng ba góc nhìn —
   Bán hàng / Giảng dạy / Lương tổng — chọn bằng nút bật nhỏ thay vì một bảng
   11 cột phải cuộn ngang. Nút "Xuất CSV" xuất đúng góc nhìn đang mở. */

type GocNhin = 'ban' | 'day' | 'tong';

interface Cot {
  khoa: string;
  lay: (r: DongHoaHong) => number | undefined;
  tien?: boolean;
  dam?: boolean;
  /** Có hàng tổng. */
  cong?: boolean;
}

const COT: Record<GocNhin, readonly Cot[]> = {
  ban: [
    { khoa: 'nhanSu.hh.doanhSo', lay: (r) => r.doanhSoXacMinh, tien: true, cong: true },
    { khoa: 'nhanSu.hh.chiTieu', lay: (r) => r.chiTieu, tien: true, cong: true },
    { khoa: 'nhanSu.hh.phanTramDat', lay: (r) => r.phanTramDat },
    { khoa: 'nhanSu.hh.tyLe', lay: (r) => r.tyLeHoaHong },
    { khoa: 'nhanSu.hh.hoaHongBan', lay: (r) => r.hoaHongBan, tien: true, dam: true, cong: true },
  ],
  day: [
    { khoa: 'nhanSu.hh.buoiLop', lay: (r) => r.buoiLop, cong: true },
    { khoa: 'nhanSu.hh.buoiSgt', lay: (r) => r.buoiSgt, cong: true },
    { khoa: 'nhanSu.hh.luongDay', lay: (r) => r.luongDay, tien: true, dam: true, cong: true },
  ],
  tong: [
    { khoa: 'nhanSu.hh.luongThucTe', lay: (r) => r.luongThucTe, tien: true, cong: true },
    { khoa: 'nhanSu.hh.hoaHongBan', lay: (r) => r.hoaHongBan, tien: true, cong: true },
    { khoa: 'nhanSu.hh.luongDay', lay: (r) => r.luongDay, tien: true, cong: true },
    { khoa: 'nhanSu.hh.tongNhan', lay: (r) => r.tongNhan, tien: true, dam: true, cong: true },
  ],
};

function mauDat(p: number): string {
  if (p >= 100) return 'text-ok font-semibold';
  if (p >= 70) return 'text-ink';
  return 'text-warn font-semibold';
}

interface Props {
  thang: string;
  locationId?: string;
  tim: string;
  congCu: DungCongCu;
}

export function HoaHongTab({ thang, locationId, tim, congCu }: Props) {
  const t = useT();
  const [goc, setGoc] = useState<GocNhin>('ban');
  const q = useHoaHong({ thang, locationId });
  const d = q.data;
  const dong = useMemo(() => (d?.dong ?? []).filter((r) => khopNguoi(tim, r.nhanVien)), [d, tim]);
  const cot = COT[goc];

  const oSo = (c: Cot, r: DongHoaHong) => {
    const v = c.lay(r);
    if (v === undefined || v === null) return '—';
    if (c.tien) return money(v);
    if (c.khoa === 'nhanSu.hh.phanTramDat' || c.khoa === 'nhanSu.hh.tyLe') return `${soNgay(v)}%`;
    return String(v);
  };

  const xuat = () => {
    if (!d) return;
    xuatCsv(
      tenFile(`hoa-hong-${goc}`, d.thang, locationId),
      [t('nhanSu.luong.cot.maNv'), t('nhanSu.luong.cot.nhanVien'), ...cot.map((c) => t(c.khoa))],
      dong.map((r) => [r.nhanVien.maNhanVien, r.nhanVien.hoTen, ...cot.map((c) => c.lay(r))]),
    );
  };

  const chonGoc = (
    <ChonNho<GocNhin>
      ariaLabel={t('nhanSu.hh.gocNhin')}
      chon={goc}
      onChon={setGoc}
      muc={[
        { id: 'ban', nhan: t('nhanSu.hh.ban') },
        { id: 'day', nhan: t('nhanSu.hh.day') },
        { id: 'tong', nhan: t('nhanSu.hh.tong') },
      ]}
    />
  );

  return (
    <div className="space-y-3">
      {congCu({ onXuat: xuat, coTheXuat: dong.length > 0, them: chonGoc })}
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => q.refetch()}>
        {d ? (
          <>
            <DaiSo
              o={[
                { nhan: t('nhanSu.hh.tongDoanhSo'), giaTri: money(d.tongDoanhSo) },
                { nhan: t('nhanSu.hh.tongHoaHong'), giaTri: money(d.tongHoaHong) },
                { nhan: t('nhanSu.hh.tongLuongDay'), giaTri: money(d.tongLuongDay) },
                { nhan: t('nhanSu.hh.tongNhan'), giaTri: money(d.tongNhan), noiBat: true },
              ]}
            />
            <Card className="p-0">
              {d.dong.length === 0 ? (
                <p className="py-10 text-center text-sm text-muted">{t('nhanSu.chung.khongCoDuLieu')}</p>
              ) : (
                <Table dinhTieuDe dinhCotDau>
                  <thead>
                    <tr>
                      <Th>{t('nhanSu.luong.cot.nhanVien')}</Th>
                      <Th>{t('nhanSu.luong.cot.maNv')}</Th>
                      {cot.map((c) => (
                        <Th key={c.khoa} align="right">
                          {t(c.khoa)}
                        </Th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {dong.length === 0 ? <HangKhongKhop cot={cot.length + 2} /> : null}
                    {dong.map((r) => (
                      <tr key={r.nhanVien.id}>
                        <Td>
                          <TenNguoi nv={r.nhanVien} />
                        </Td>
                        <Td className="whitespace-nowrap text-muted">{r.nhanVien.maNhanVien}</Td>
                        {cot.map((c) => (
                          <Td
                            key={c.khoa}
                            align="right"
                            className={cn(
                              c.dam && 'font-bold',
                              c.khoa === 'nhanSu.hh.phanTramDat' && r.phanTramDat != null && mauDat(r.phanTramDat),
                            )}
                          >
                            {oSo(c, r)}
                          </Td>
                        ))}
                      </tr>
                    ))}
                  </tbody>
                  {dong.length > 0 ? (
                    <tfoot>
                      <tr className="bg-brand-tint font-bold">
                        <Td colSpan={2}>{t('nhanSu.chung.tong')}</Td>
                        {cot.map((c) => (
                          <Td key={c.khoa} align="right">
                            {c.cong ? (c.tien ? money(tong(dong, (r) => c.lay(r) ?? 0)) : tong(dong, (r) => c.lay(r) ?? 0)) : ''}
                          </Td>
                        ))}
                      </tr>
                    </tfoot>
                  ) : null}
                </Table>
              )}
            </Card>
            <GhiChuCachTinh>{t('nhanSu.hh.ghiChu')}</GhiChuCachTinh>
          </>
        ) : null}
      </QueryState>
    </div>
  );
}
