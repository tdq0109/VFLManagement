'use client';

import { useMemo } from 'react';
import { Download, Info } from 'lucide-react';
import { Button, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate, money, toIsoDate } from '@/lib/format';
import { bangThanhSheet, taiVeXlsx } from '@/packages/xlsx-writer';
import { dongBangGia, giaBanCua, giaGomVat, khuyenMaiDangChay, moTaQuaTang } from '../gia';
import { LOAI_SAN_PHAM_KHOA, type KhuyenMai, type SanPham } from '../types';
import { NhomCon, PhamViClb } from './NhanSanPham';

/* BẢNG GIÁ — một mặt giấy trả lời đúng câu hỏi của tư vấn viên khi ngồi trước
   khách: món này giá niêm yết bao nhiêu, và mỗi chương trình đang chạy ra còn
   bao nhiêu.

   Mỗi chương trình khuyến mãi ĐANG CHẠY là một cột: ô trống nghĩa là chương
   trình đó không áp cho món này.

   Bảng luôn tính theo ngày hôm nay; chương trình sắp tới chưa có mặt ở đây. */

interface Props {
  sanPhams: SanPham[];
  khuyenMai: KhuyenMai[];
  isLoading: boolean;
  isError: boolean;
  error: unknown;
  onRetry: () => void;
  hienClb: boolean;
}

export function BangGiaTab({ sanPhams, khuyenMai, isLoading, isError, error, onRetry, hienClb }: Props) {
  const t = useT();

  const dangChay = useMemo(() => khuyenMaiDangChay(khuyenMai), [khuyenMai]);
  const dong = useMemo(
    () => sanPhams.map((sp) => dongBangGia(sp, khuyenMai)),
    [sanPhams, khuyenMai],
  );

  /* Tra nhanh giá của một sản phẩm theo từng chương trình, tránh quét lại danh
     sách `ap` ở mỗi ô. */
  const theoKm = useMemo(
    () =>
      new Map(
        dong.map((d) => [d.sanPham.id, new Map(d.ap.map((x) => [x.khuyenMai.id, x]))]),
      ),
    [dong],
  );

  function xuatExcel() {
    const tieuDe = [
      t('chung.ma'),
      t('sanPham.tenSanPham'),
      t('sanPham.loaiThe'),
      t('sanPham.nhomCon'),
      t('sanPham.quyCach'),
      t('sanPham.giaNiemYetChuaVat'),
      t('sanPham.giaBan'),
      ...dangChay.map((km) => km.ma),
    ];

    const bang = [
      tieuDe,
      ...dong.map((d) => {
        const sp = d.sanPham;
        const thue = sp.thueSuat ?? 0;
        const quyCach = [
          sp.soThang ? t('sanPham.soThangGiaTri', { so: sp.soThang }) : '',
          sp.soBuoi ? t('sanPham.soBuoiGiaTri', { so: sp.soBuoi }) : '',
          sp.soNguoi && sp.soNguoi > 1 ? t('sanPham.soNguoiGiaTri', { so: sp.soNguoi }) : '',
        ]
          .filter(Boolean)
          .join(' · ');
        const nhomCon = sp.loaiHinh
          ? t(`sanPham.loaiHinh.${sp.loaiHinh}`)
          : sp.nhomPt
            ? t(`sanPham.nhomPt.${sp.nhomPt}`)
            : '';

        return [
          sp.maSanPham,
          sp.ten,
          t(LOAI_SAN_PHAM_KHOA[sp.loai]),
          nhomCon,
          quyCach,
          sp.giaNiemYet,
          giaGomVat(sp.giaNiemYet, thue),
          /* Xuất GIÁ KHÁCH TRẢ, cùng con số hiện trên màn. */
          ...dangChay.map((km) => {
            const x = theoKm.get(sp.id)?.get(km.id);
            return x ? giaGomVat(x.giaSauGiam, thue) : '';
          }),
        ];
      }),
    ];

    const rong = [14, 38, 12, 16, 18, 16, 16, ...dangChay.map(() => 16)];
    taiVeXlsx([bangThanhSheet(t('sanPham.bangGia'), bang, rong)], `bang-gia-${toIsoDate(new Date())}.xlsx`);
  }

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="flex items-center gap-1.5 text-sm text-muted">
          <Info className="h-4 w-4 text-brand" aria-hidden />
          {t('sanPham.bangGiaMoTa', { ngay: fmtDate(toIsoDate(new Date())), so: dangChay.length })}
        </p>
        <Button variant="ghost" size="sm" disabled={dong.length === 0} onClick={xuatExcel}>
          <Download className="h-4 w-4" aria-hidden />
          {t('sanPham.xuatExcel')}
        </Button>
      </div>

      <div className="overflow-hidden rounded-card border border-line bg-surface shadow-card">
        <QueryState
          isLoading={isLoading}
          isError={isError}
          error={error}
          onRetry={onRetry}
          isEmpty={dong.length === 0}
          emptyText={t('sanPham.bangGiaTrong')}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('sanPham.tenSanPham')}</Th>
                <Th>{t('sanPham.nhomCon')}</Th>
                {hienClb ? <Th>{t('chung.clb')}</Th> : null}
                <Th align="right">{t('sanPham.giaBan')}</Th>
                {dangChay.map((km) => (
                  <Th key={km.id} align="right" title={km.ten}>
                    <span className="block font-mono normal-case">{km.ma}</span>
                    <span className="block text-[10px] font-normal normal-case text-muted">
                      {km.loaiGiam === 'phan-tram'
                        ? `-${km.giaTri}%`
                        : km.loaiGiam === 'so-tien'
                          ? `-${money(km.giaTri)}`
                          : moTaQuaTang(km, t)}
                    </span>
                  </Th>
                ))}
              </tr>
            </thead>
            <tbody>
              {dong.map((d) => {
                const sp = d.sanPham;
                return (
                  <tr key={sp.id}>
                    <Td>
                      <span className="block font-medium text-ink">{sp.ten}</span>
                      <span className="font-mono text-xs text-muted">{sp.maSanPham}</span>
                    </Td>
                    <Td className="whitespace-nowrap text-xs">
                      <NhomCon sanPham={sp} />
                    </Td>
                    {hienClb ? (
                      <Td className="whitespace-nowrap text-xs">
                        <PhamViClb sanPham={sp} />
                      </Td>
                    ) : null}
                    <Td align="right">
                      {/* Giá khách trả ở trên, giá chưa thuế ở dưới — tư vấn
                          viên đọc số trên, kế toán đọc số dưới. */}
                      <span className="inline-flex flex-col items-end leading-tight">
                        <span className="font-semibold tabular-nums text-ink">{money(giaBanCua(sp))}</span>
                        <span className="text-[11px] text-muted">
                          {t('sanPham.chuaVatLa', { soTien: money(sp.giaNiemYet) })}
                        </span>
                      </span>
                    </Td>
                    {dangChay.map((km) => {
                      const x = theoKm.get(sp.id)?.get(km.id);
                      return (
                        <Td key={km.id} align="right">
                          {x ? (
                            <span className="font-medium text-ink">
                              {money(giaGomVat(x.giaSauGiam, sp.thueSuat ?? 0))}
                            </span>
                          ) : (
                            <span className="text-muted">—</span>
                          )}
                        </Td>
                      );
                    })}
                  </tr>
                );
              })}
            </tbody>
          </Table>
        </QueryState>
      </div>
    </div>
  );
}
