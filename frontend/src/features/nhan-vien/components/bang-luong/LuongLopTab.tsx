'use client';

import { useMemo, useState } from 'react';
import { Button, Card, MoneyInput, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime, money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useLuongLop } from '../../hooks/useNhanSu';
import { useDatDonGia } from '../../hooks/useNhanSuMutations';
import { khopTim, xuatCsv } from '../../nhanSu';
import type { BangLuongLop, BuoiDay, DongHlv } from '../../nhanSuTypes';
import { DaiSo, GhiChuCachTinh } from '../nhan-su/BangSo';
import { ChonNho, HangKhongKhop, TenNguoi, khopNguoi, tenFile, tong, type DungCongCu } from './chung';

/* Mục Lương dạy lớp. Hai góc nhìn:
   - "HLV & đơn giá": mỗi HLV một dòng; người được sửa (row.suaDuoc) sửa ngay
     đơn giá lớp 60′ và SGT trên dòng, nút "Lưu" của dòng chỉ sáng khi có đổi.
     Giá 45′ / 30′ suy ra từ 60′ theo hệ số thời lượng backend trả về.
   - "Buổi đã dạy": từng buổi lớp / SGT trong tháng; buổi không được tính lương
     ghi rõ lý do thay vì để trống. */

type GocNhin = 'hlv' | 'buoi';

interface DonGiaSua {
  lop: number | null;
  sgt: number | null;
}

interface Props {
  thang: string;
  locationId?: string;
  tim: string;
  congCu: DungCongCu;
}

export function LuongLopTab({ thang, locationId, tim, congCu }: Props) {
  const t = useT();
  const [goc, setGoc] = useState<GocNhin>('hlv');
  const q = useLuongLop({ thang, locationId });
  const d = q.data;

  const hlv = useMemo(() => (d?.hlv ?? []).filter((r) => khopNguoi(tim, r.nhanVien)), [d, tim]);
  const buoi = useMemo(() => (d?.buoi ?? []).filter((b) => khopTim(tim, b.ten, b.hlvTen)), [d, tim]);

  const xuat = () => {
    if (!d) return;
    if (goc === 'hlv') {
      xuatCsv(
        tenFile('luong-day-hlv', d.thang, locationId),
        [
          t('nhanSu.luong.cot.maNv'),
          t('nhanSu.lop.hlv'),
          t('nhanSu.lop.hang'),
          t('nhanSu.lop.monDay'),
          t('nhanSu.lop.gia60'),
          t('nhanSu.lop.gia45'),
          t('nhanSu.lop.gia30'),
          t('nhanSu.lop.giaSgt'),
          t('nhanSu.lop.buoiLop'),
          t('nhanSu.lop.buoiSgt'),
          t('nhanSu.lop.thanhTien'),
        ],
        hlv.map((r) => [
          r.nhanVien.maNhanVien,
          r.nhanVien.hoTen,
          r.hang,
          r.monDay.join('; '),
          r.donGiaLop,
          giaTheoHeSo(r.donGiaLop ?? null, d, '45'),
          giaTheoHeSo(r.donGiaLop ?? null, d, '30'),
          r.donGiaSgt,
          r.buoiLop,
          r.buoiSgt,
          r.thanhTien,
        ]),
      );
    } else {
      xuatCsv(
        tenFile('luong-day-buoi', d.thang, locationId),
        [
          t('nhanSu.lop.ngayGio'),
          t('nhanSu.lop.tenLop'),
          t('chung.loai'),
          t('nhanSu.lop.phut'),
          t('nhanSu.lop.hlv'),
          t('nhanSu.lop.soNguoi'),
          t('nhanSu.lop.heSo'),
          t('nhanSu.lop.luongBuoi'),
          t('nhanSu.lop.lyDo'),
        ],
        buoi.map((b) => [
          fmtDateTime(b.batDau),
          b.ten,
          t(`nhanSu.lop.loai.${b.loai}`),
          b.phut,
          b.hlvTen ?? '',
          b.soNguoi,
          `${Math.round(b.heSo * 100)}%`,
          b.luongBuoi,
          b.lyDoKhong ? t(`nhanSu.lop.lyDoKhong.${b.lyDoKhong}`) : '',
        ]),
      );
    }
  };

  const chonGoc = (
    <ChonNho<GocNhin>
      ariaLabel={t('nhanSu.lop.gocNhin')}
      chon={goc}
      onChon={setGoc}
      muc={[
        { id: 'hlv', nhan: t('nhanSu.lop.gocHlv') },
        { id: 'buoi', nhan: t('nhanSu.lop.gocBuoi') },
      ]}
    />
  );

  const soDong = goc === 'hlv' ? hlv.length : buoi.length;

  return (
    <div className="space-y-3">
      {congCu({ onXuat: xuat, coTheXuat: soDong > 0, them: chonGoc })}
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => q.refetch()}>
        {d ? (
          <>
            <DaiSo
              o={[
                { nhan: t('nhanSu.lop.soBuoi'), giaTri: String(d.buoi.length) },
                { nhan: t('nhanSu.lop.tongNguoi'), giaTri: String(tong(d.buoi, (b) => b.soNguoi)) },
                {
                  nhan: t('nhanSu.lop.buoiKhongTinh'),
                  giaTri: String(d.buoi.filter((b) => b.lyDoKhong).length),
                },
                { nhan: t('nhanSu.lop.tongThanhTien'), giaTri: money(d.tongThanhTien), noiBat: true },
              ]}
            />
            <Card className="p-0">
              {goc === 'hlv' ? <BangHlv d={d} dong={hlv} /> : <BangBuoi dong={buoi} coDuLieu={d.buoi.length > 0} />}
            </Card>
            <GhiChuCachTinh>{t('nhanSu.lop.ghiChu')}</GhiChuCachTinh>
          </>
        ) : null}
      </QueryState>
    </div>
  );
}

function giaTheoHeSo(gia60: number | null, d: BangLuongLop, phut: '45' | '30'): number | null {
  if (gia60 === null) return null;
  const heSo = d.heSoThoiLuong[phut] ?? (phut === '45' ? 0.8 : 0.6);
  return Math.round(gia60 * heSo);
}

function MonDay({ mon }: { mon: string[] }) {
  if (mon.length === 0) return <span className="text-muted">—</span>;
  const hien = mon.slice(0, 3).join(', ');
  const con = mon.length - 3;
  return (
    <span title={mon.join(', ')}>
      {hien}
      {con > 0 ? <span className="ml-1 text-xs font-semibold text-muted">+{con}</span> : null}
    </span>
  );
}

function BangHlv({ d, dong }: { d: BangLuongLop; dong: DongHlv[] }) {
  const t = useT();
  const datDonGia = useDatDonGia();
  const [sua, setSua] = useState<Record<string, DonGiaSua>>({});

  if (d.hlv.length === 0) {
    return <p className="py-10 text-center text-sm text-muted">{t('nhanSu.lop.chuaCoHlv')}</p>;
  }

  const giaTri = (r: DongHlv): DonGiaSua =>
    sua[r.nhanVien.id] ?? { lop: r.donGiaLop ?? null, sgt: r.donGiaSgt ?? null };
  const daDoi = (r: DongHlv) => {
    const s = sua[r.nhanVien.id];
    return s !== undefined && (s.lop !== (r.donGiaLop ?? null) || s.sgt !== (r.donGiaSgt ?? null));
  };
  const doi = (r: DongHlv, v: Partial<DonGiaSua>) => setSua((m) => ({ ...m, [r.nhanVien.id]: { ...giaTri(r), ...v } }));
  const luu = (r: DongHlv) => {
    const g = giaTri(r);
    datDonGia.mutate(
      { nhanVienId: r.nhanVien.id, input: { donGiaLop: g.lop, donGiaSgt: g.sgt } },
      {
        onSuccess: () =>
          setSua((m) => {
            const con = { ...m };
            delete con[r.nhanVien.id];
            return con;
          }),
      },
    );
  };
  const loiCua = (r: DongHlv): string | undefined => {
    const e = datDonGia.error;
    if (!(e instanceof ApiError) || datDonGia.variables?.nhanVienId !== r.nhanVien.id) return undefined;
    return e.fieldError('donGiaLop') ?? e.fieldError('donGiaSgt');
  };

  return (
    <Table dinhTieuDe dinhCotDau>
      <thead>
        <tr>
          <Th>{t('nhanSu.lop.hlv')}</Th>
          <Th>{t('nhanSu.luong.cot.maNv')}</Th>
          <Th>{t('nhanSu.lop.monDay')}</Th>
          <Th align="right">{t('nhanSu.lop.gia60')}</Th>
          <Th align="right">{t('nhanSu.lop.gia45')}</Th>
          <Th align="right">{t('nhanSu.lop.gia30')}</Th>
          <Th align="right">{t('nhanSu.lop.giaSgt')}</Th>
          <Th align="right">{t('nhanSu.lop.buoiThang')}</Th>
          <Th align="right">{t('nhanSu.lop.thanhTien')}</Th>
          <Th>
            <span className="sr-only">{t('nhanSu.lop.thaoTac')}</span>
          </Th>
        </tr>
      </thead>
      <tbody>
        {dong.length === 0 ? <HangKhongKhop cot={10} /> : null}
        {dong.map((r) => {
          const g = giaTri(r);
          const dangLuu = datDonGia.isPending && datDonGia.variables?.nhanVienId === r.nhanVien.id;
          const loi = loiCua(r);
          return (
            <tr key={r.nhanVien.id}>
              <Td>
                <TenNguoi
                  nv={r.nhanVien}
                  phu={
                    r.hang ? (
                      <Pill className="ml-1.5 px-1.5 py-0 text-2xs" tone={r.hang === 'Master' ? 'ok' : 'default'}>
                        {r.hang}
                      </Pill>
                    ) : null
                  }
                />
              </Td>
              <Td className="whitespace-nowrap text-muted">{r.nhanVien.maNhanVien}</Td>
              <Td className="max-w-[220px] text-xs">
                <MonDay mon={r.monDay} />
              </Td>
              <Td align="right">
                {r.suaDuoc ? (
                  <MoneyInput
                    aria-label={t('nhanSu.lop.gia60Cua', { ten: r.nhanVien.hoTen })}
                    aria-invalid={loi ? true : undefined}
                    className={cn('h-8 w-28 py-1 text-sm', loi && 'border-bad')}
                    value={g.lop}
                    onValueChange={(v) => doi(r, { lop: v })}
                  />
                ) : (
                  money(r.donGiaLop)
                )}
                {loi ? <p className="mt-0.5 text-xs text-bad">{loi}</p> : null}
              </Td>
              <Td align="right" className="text-muted">
                {money(giaTheoHeSo(g.lop, d, '45'))}
              </Td>
              <Td align="right" className="text-muted">
                {money(giaTheoHeSo(g.lop, d, '30'))}
              </Td>
              <Td align="right">
                {r.suaDuoc ? (
                  <MoneyInput
                    aria-label={t('nhanSu.lop.giaSgtCua', { ten: r.nhanVien.hoTen })}
                    className="h-8 w-28 py-1 text-sm"
                    value={g.sgt}
                    onValueChange={(v) => doi(r, { sgt: v })}
                  />
                ) : (
                  money(r.donGiaSgt)
                )}
              </Td>
              <Td align="right" className="whitespace-nowrap">
                {t('nhanSu.lop.buoiLopSgt', { lop: r.buoiLop, sgt: r.buoiSgt })}
              </Td>
              <Td align="right" className="font-semibold">
                {money(r.thanhTien)}
              </Td>
              <Td className="text-right">
                {r.suaDuoc ? (
                  <Button size="sm" variant="subtle" disabled={!daDoi(r) || dangLuu} onClick={() => luu(r)}>
                    {dangLuu ? t('state.dangLuu') : t('action.luu')}
                  </Button>
                ) : null}
              </Td>
            </tr>
          );
        })}
      </tbody>
      {dong.length > 0 ? (
        <tfoot>
          <tr className="bg-brand-tint font-bold">
            <Td colSpan={7}>{t('nhanSu.chung.tong')}</Td>
            <Td align="right" className="whitespace-nowrap">
              {t('nhanSu.lop.buoiLopSgt', { lop: tong(dong, (r) => r.buoiLop), sgt: tong(dong, (r) => r.buoiSgt) })}
            </Td>
            <Td align="right">{money(tong(dong, (r) => r.thanhTien))}</Td>
            <Td />
          </tr>
        </tfoot>
      ) : null}
    </Table>
  );
}

function BangBuoi({ dong, coDuLieu }: { dong: BuoiDay[]; coDuLieu: boolean }) {
  const t = useT();
  if (!coDuLieu) return <p className="py-10 text-center text-sm text-muted">{t('nhanSu.lop.chuaCoBuoi')}</p>;
  return (
    <Table>
      <thead>
        <tr>
          <Th>{t('nhanSu.lop.ngayGio')}</Th>
          <Th>{t('nhanSu.lop.tenLop')}</Th>
          <Th>{t('chung.loai')}</Th>
          <Th align="right">{t('nhanSu.lop.phut')}</Th>
          <Th>{t('nhanSu.lop.hlv')}</Th>
          <Th align="right">{t('nhanSu.lop.soNguoi')}</Th>
          <Th align="right">{t('nhanSu.lop.heSo')}</Th>
          <Th align="right">{t('nhanSu.lop.luongBuoi')}</Th>
        </tr>
      </thead>
      <tbody>
        {dong.length === 0 ? <HangKhongKhop cot={8} /> : null}
        {dong.map((b) => (
          <tr key={b.id} className={b.lyDoKhong ? 'bg-bg/60' : undefined}>
            <Td className="whitespace-nowrap text-muted">{fmtDateTime(b.batDau)}</Td>
            <Td className="font-medium">{b.ten}</Td>
            <Td>
              <Pill tone={b.loai === 'sgt' ? 'ok' : 'default'}>{t(`nhanSu.lop.loai.${b.loai}`)}</Pill>
            </Td>
            <Td align="right">{b.phut}′</Td>
            <Td className="whitespace-nowrap">
              {b.hlvTen ?? <span className="text-muted">{t('nhanSu.lop.chuaGan')}</span>}
            </Td>
            <Td align="right">{b.soNguoi}</Td>
            <Td align="right">{Math.round(b.heSo * 100)}%</Td>
            <Td align="right" className="whitespace-nowrap">
              {b.lyDoKhong ? (
                <span className="inline-flex items-center gap-1.5">
                  <span className="text-xs text-warn">{t(`nhanSu.lop.lyDoKhong.${b.lyDoKhong}`)}</span>
                  <span className="text-muted">0 ₫</span>
                </span>
              ) : (
                <span className="font-semibold">{money(b.luongBuoi)}</span>
              )}
            </Td>
          </tr>
        ))}
      </tbody>
      {dong.length > 0 ? (
        <tfoot>
          <tr className="bg-brand-tint font-bold">
            <Td colSpan={5}>{t('nhanSu.chung.tong')}</Td>
            <Td align="right">{tong(dong, (b) => b.soNguoi)}</Td>
            <Td />
            <Td align="right">{money(tong(dong, (b) => b.luongBuoi))}</Td>
          </tr>
        </tfoot>
      ) : null}
    </Table>
  );
}
