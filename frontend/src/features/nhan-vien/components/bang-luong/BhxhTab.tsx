'use client';

import { useMemo } from 'react';
import { Card, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { useBhxh } from '../../hooks/useNhanSu';
import { soNgay, xuatCsv } from '../../nhanSu';
import { DaiSo, GhiChuCachTinh } from '../nhan-su/BangSo';
import { HangKhongKhop, TenNguoi, khopNguoi, tenFile, tong, type DungCongCu } from './chung';

/* Mục BHXH — ảnh chụp hiện tại (không theo tháng): căn cứ đóng = P1 theo chức
   vụ, CTV không đóng. Dải số ở trên là tổng toàn phạm vi; hàng tổng cuối bảng
   cộng đúng những dòng đang hiện (sau khi tìm), khớp với file CSV xuất ra. */

export function BhxhTab({ locationId, tim, congCu }: { locationId?: string; tim: string; congCu: DungCongCu }) {
  const t = useT();
  const q = useBhxh(locationId);
  const d = q.data;
  const dong = useMemo(() => (d?.dong ?? []).filter((r) => khopNguoi(tim, r.nhanVien)), [d, tim]);

  const xuat = () => {
    if (!d) return;
    xuatCsv(
      tenFile('bhxh', undefined, locationId),
      [
        t('nhanSu.luong.cot.maNv'),
        t('chung.hoTen'),
        t('chung.clb'),
        t('nhanSu.bhxh.luongP1'),
        t('nhanSu.bhxh.luongP2'),
        t('nhanSu.bhxh.tongLuong'),
        t('nhanSu.bhxh.dnDong'),
        t('nhanSu.bhxh.nldDong'),
        t('nhanSu.bhxh.tongNop'),
      ],
      dong.map((r) => [
        r.nhanVien.maNhanVien,
        r.nhanVien.hoTen,
        r.nhanVien.locationName,
        r.p1,
        r.p2,
        r.luongTong,
        r.dnDong,
        r.nldDong,
        r.tongNop,
      ]),
    );
  };

  return (
    <div className="space-y-3">
      {congCu({ anThang: true, onXuat: xuat, coTheXuat: dong.length > 0 })}
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => q.refetch()}>
        {d ? (
          <>
            <DaiSo
              o={[
                { nhan: t('nhanSu.bhxh.soNguoi'), giaTri: String(d.dong.length) },
                { nhan: t('nhanSu.bhxh.tongP1'), giaTri: money(d.tongP1) },
                { nhan: t('nhanSu.bhxh.dnDongTyLe', { so: soNgay(d.tyLeDn) }), giaTri: money(d.tongDn) },
                { nhan: t('nhanSu.bhxh.nldDongTyLe', { so: soNgay(d.tyLeNld) }), giaTri: money(d.tongNld) },
              ]}
            />
            <Card className="p-0">
              {d.dong.length === 0 ? (
                <p className="py-10 text-center text-sm text-muted">{t('nhanSu.chung.khongCoDuLieu')}</p>
              ) : (
                <Table dinhTieuDe dinhCotDau>
                  <thead>
                    <tr>
                      <Th>{t('chung.hoTen')}</Th>
                      <Th>{t('nhanSu.luong.cot.maNv')}</Th>
                      <Th>{t('chung.clb')}</Th>
                      <Th align="right">{t('nhanSu.bhxh.luongP1')}</Th>
                      <Th align="right">{t('nhanSu.bhxh.luongP2')}</Th>
                      <Th align="right">{t('nhanSu.bhxh.tongLuong')}</Th>
                      <Th align="right">{t('nhanSu.bhxh.dnDong')}</Th>
                      <Th align="right">{t('nhanSu.bhxh.nldDong')}</Th>
                      <Th align="right">{t('nhanSu.bhxh.tongNop')}</Th>
                    </tr>
                  </thead>
                  <tbody>
                    {dong.length === 0 ? <HangKhongKhop cot={9} /> : null}
                    {dong.map((r) => (
                      <tr key={r.nhanVien.id}>
                        <Td>
                          <TenNguoi nv={r.nhanVien} />
                        </Td>
                        <Td className="whitespace-nowrap text-muted">{r.nhanVien.maNhanVien}</Td>
                        <Td className="whitespace-nowrap text-muted">{r.nhanVien.locationName ?? '—'}</Td>
                        <Td align="right">{money(r.p1)}</Td>
                        <Td align="right">{money(r.p2)}</Td>
                        <Td align="right">{money(r.luongTong)}</Td>
                        <Td align="right">{money(r.dnDong)}</Td>
                        <Td align="right">{money(r.nldDong)}</Td>
                        <Td align="right" className="font-semibold">
                          {money(r.tongNop)}
                        </Td>
                      </tr>
                    ))}
                  </tbody>
                  {dong.length > 0 ? (
                    <tfoot>
                      <tr className="bg-brand-tint font-bold">
                        <Td colSpan={3}>{t('nhanSu.chung.tong')}</Td>
                        <Td align="right">{money(tong(dong, (r) => r.p1))}</Td>
                        <Td align="right">{money(tong(dong, (r) => r.p2))}</Td>
                        <Td align="right">{money(tong(dong, (r) => r.luongTong))}</Td>
                        <Td align="right">{money(tong(dong, (r) => r.dnDong))}</Td>
                        <Td align="right">{money(tong(dong, (r) => r.nldDong))}</Td>
                        <Td align="right">{money(tong(dong, (r) => r.tongNop))}</Td>
                      </tr>
                    </tfoot>
                  ) : null}
                </Table>
              )}
            </Card>
            <GhiChuCachTinh>{t('nhanSu.bhxh.ghiChu')}</GhiChuCachTinh>
          </>
        ) : null}
      </QueryState>
    </div>
  );
}
