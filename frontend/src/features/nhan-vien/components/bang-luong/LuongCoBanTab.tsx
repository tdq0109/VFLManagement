'use client';

import { useMemo } from 'react';
import { Card, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { useLuongCoBan } from '../../hooks/useNhanSu';
import { soNgay, xuatCsv } from '../../nhanSu';
import { DaiSo, GhiChuCachTinh } from '../nhan-su/BangSo';
import { HangKhongKhop, TenNguoi, khopNguoi, tenFile, tong, type DungCongCu } from './chung';

/* Mục Lương cơ bản theo tháng: chi phí lương = lương tổng ÷ công chuẩn × (công
   thực tế + phép có lương). Dòng chưa có chấm công gắn nhãn "ước tính" ngay ở
   ô công thực tế để người đọc biết số đó chưa chốt. */

interface Props {
  thang: string;
  locationId?: string;
  tim: string;
  congCu: DungCongCu;
}

export function LuongCoBanTab({ thang, locationId, tim, congCu }: Props) {
  const t = useT();
  const q = useLuongCoBan({ thang, locationId });
  const d = q.data;
  const dong = useMemo(() => (d?.dong ?? []).filter((r) => khopNguoi(tim, r.nhanVien)), [d, tim]);

  const xuat = () => {
    if (!d) return;
    xuatCsv(
      tenFile('luong-co-ban', d.thang, locationId),
      [
        t('nhanSu.luong.cot.maNv'),
        t('chung.hoTen'),
        t('nhanSu.coBan.luongTong'),
        t('nhanSu.coBan.congChuan'),
        t('nhanSu.coBan.congThucTe'),
        t('nhanSu.coBan.uocTinh'),
        t('nhanSu.coBan.phepCoLuong'),
        t('nhanSu.coBan.khongLuong'),
        t('nhanSu.coBan.phepNamCon'),
        t('nhanSu.coBan.chiPhi'),
      ],
      dong.map((r) => [
        r.nhanVien.maNhanVien,
        r.nhanVien.hoTen,
        r.luongTong,
        r.congChuan,
        r.congThucTe,
        r.uocTinh ? 'x' : '',
        r.phepCoLuong,
        r.khongLuong,
        r.phepNamConLai,
        r.chiPhiLuong,
      ]),
    );
  };

  return (
    <div className="space-y-3">
      {congCu({ onXuat: xuat, coTheXuat: dong.length > 0 })}
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => q.refetch()}>
        {d ? (
          <>
            <DaiSo
              o={[
                { nhan: t('nhanSu.coBan.soNguoi'), giaTri: String(d.dong.length) },
                { nhan: t('nhanSu.coBan.tongLuongTong'), giaTri: money(d.tongLuong) },
                { nhan: t('nhanSu.coBan.tongChiPhi'), giaTri: money(d.tongChiPhi), noiBat: true },
                { nhan: t('nhanSu.coBan.thangCo', { thang: d.thang }), giaTri: t('nhanSu.chung.ngay', { so: d.soNgayThang }) },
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
                      <Th align="right">{t('nhanSu.coBan.luongTong')}</Th>
                      <Th align="right">{t('nhanSu.coBan.congChuan')}</Th>
                      <Th align="right">{t('nhanSu.coBan.congThucTe')}</Th>
                      <Th align="right">{t('nhanSu.coBan.phepCoLuong')}</Th>
                      <Th align="right">{t('nhanSu.coBan.khongLuong')}</Th>
                      <Th align="right">{t('nhanSu.coBan.phepNamCon')}</Th>
                      <Th align="right">{t('nhanSu.coBan.chiPhi')}</Th>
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
                        <Td align="right">{r.luongTong ? money(r.luongTong) : '—'}</Td>
                        <Td align="right">{soNgay(r.congChuan)}</Td>
                        <Td align="right" className="whitespace-nowrap">
                          {r.uocTinh ? (
                            <Pill tone="warn" className="mr-1.5 px-1.5 py-0 text-2xs" title={t('nhanSu.coBan.uocTinhGoiY')}>
                              {t('nhanSu.coBan.uocTinh')}
                            </Pill>
                          ) : null}
                          {soNgay(r.congThucTe)}
                        </Td>
                        <Td align="right">{soNgay(r.phepCoLuong)}</Td>
                        <Td align="right" className={r.khongLuong > 0 ? 'text-warn' : undefined}>
                          {soNgay(r.khongLuong)}
                        </Td>
                        <Td align="right">{soNgay(r.phepNamConLai)}</Td>
                        <Td align="right" className="font-semibold">
                          {money(r.chiPhiLuong)}
                        </Td>
                      </tr>
                    ))}
                  </tbody>
                  {dong.length > 0 ? (
                    <tfoot>
                      <tr className="bg-brand-tint font-bold">
                        <Td colSpan={2}>{t('nhanSu.chung.tong')}</Td>
                        <Td align="right">{money(tong(dong, (r) => r.luongTong))}</Td>
                        <Td colSpan={5} />
                        <Td align="right">{money(tong(dong, (r) => r.chiPhiLuong))}</Td>
                      </tr>
                    </tfoot>
                  ) : null}
                </Table>
              )}
            </Card>
            <GhiChuCachTinh>{t('nhanSu.coBan.ghiChu')}</GhiChuCachTinh>
          </>
        ) : null}
      </QueryState>
    </div>
  );
}
