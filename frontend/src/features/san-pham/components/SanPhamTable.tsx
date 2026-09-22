'use client';

import { Pill, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { giaBanCua, type DongSanPhamMan } from '../gia';
import { SAN_PHAM_STATUS_KHOA } from '../types';
import {
  CanhBaoPills,
  DonGiaPhu,
  GiaTotNhat,
  NhomCon,
  PhamViClb,
  QuyCach,
} from './NhanSanPham';

/* Bảng danh mục, mật độ cao: một dòng nói đủ giá khách trả, mức chặn dưới,
   khuyến mãi đang kéo giá và hàng có chạy hay không.

   Cột giá hiện HAI SỐ: giá đã gồm VAT ở trên (số khách trả, số ghi trong sổ
   doanh số) và giá chưa thuế ở dưới (số của bảng giá chuẩn và mọi phép tính
   nội bộ). Chỉ hiện một trong hai là nửa số người đọc bảng hiểu sai 8%.

   KHÔNG có cột "đã bán" và "doanh thu": màn này quản danh mục và giá, còn bán
   được bao nhiêu thuộc màn Báo cáo & thống kê. Hai cột đó từng nằm ở đây rồi
   bỏ — chúng kéo theo một truy vấn doanh số cho mỗi lần đổi bộ lọc, và đặt
   người đọc vào thế so doanh thu ngay trên màn sửa giá.

   Cột CLB chỉ hiện khi đang xem toàn hệ thống — chọn một CLB rồi thì cả cột lặp
   lại đúng một giá trị. */

interface Props {
  rows: DongSanPhamMan[];
  hienClb: boolean;
  activeId?: string | null;
  onRowClick: (id: string) => void;
}

export function SanPhamTable({ rows, hienClb, activeId, onRowClick }: Props) {
  const t = useT();

  return (
    <Table>
      <thead>
        <tr>
          <Th>{t('sanPham.tenSanPham')}</Th>
          <Th>{t('sanPham.nhomCon')}</Th>
          <Th align="right">{t('sanPham.giaBan')}</Th>
          <Th align="right">{t('sanPham.uuDaiToiDa')}</Th>
          <Th align="right">{t('sanPham.giaSan')}</Th>
          <Th align="right">{t('sanPham.giaTotNhat')}</Th>
          {hienClb ? <Th>{t('chung.clb')}</Th> : null}
          <Th>{t('chung.trangThai')}</Th>
        </tr>
      </thead>
      <tbody>
        {rows.map(({ sanPham: sp, ap, giaTotNhat, canhBao }) => {
          const reNhat = ap.find((x) => !x.duoiGiaSan);
          const thue = sp.thueSuat ?? 0;
          return (
            <tr
              key={sp.id}
              onClick={() => onRowClick(sp.id)}
              className={cn(
                'cursor-pointer hover:bg-brand-tint',
                activeId === sp.id && 'bg-brand-soft',
                sp.trangThai === 'ngung-ban' && 'text-muted',
              )}
            >
              <Td>
                <span className="flex flex-wrap items-center gap-1.5">
                  <span className="font-medium text-ink">{sp.ten}</span>
                  <CanhBaoPills canhBao={canhBao} chiIcon bo={['ngung-ban']} />
                </span>
                <span className="mt-0.5 flex flex-wrap items-center gap-1.5 text-xs text-muted">
                  <span className="font-mono">{sp.maSanPham}</span>
                  <QuyCach sanPham={sp} />
                  <DonGiaPhu sanPham={sp} />
                </span>
              </Td>
              <Td className="whitespace-nowrap text-xs">
                <NhomCon sanPham={sp} />
              </Td>
              <Td align="right">
                <span className="inline-flex flex-col items-end leading-tight">
                  <span className="font-semibold tabular-nums text-ink">
                    {money(giaBanCua(sp))}
                  </span>
                  <span className="text-[11px] text-muted">
                    {thue > 0
                      ? t('sanPham.chuaVatLa', { soTien: money(sp.giaNiemYet) })
                      : t('sanPham.khongChiuThue')}
                  </span>
                </span>
              </Td>
              <Td align="right" className="text-xs">
                {sp.uuDaiToiDa ? (
                  <span className="font-medium text-ink">{Math.round(sp.uuDaiToiDa * 100)}%</span>
                ) : (
                  <span className="text-muted">—</span>
                )}
              </Td>
              <Td align="right" className={sp.giaSan > 0 ? 'text-muted' : ''}>
                {sp.giaSan > 0 ? (
                  money(sp.giaSan)
                ) : (
                  <span className="text-xs text-bad">{t('sanPham.chuaDat')}</span>
                )}
              </Td>
              <Td align="right">
                <GiaTotNhat sanPham={sp} giaTotNhat={giaTotNhat} maKhuyenMai={reNhat?.khuyenMai.ma} />
              </Td>
              {hienClb ? (
                <Td className="whitespace-nowrap text-xs">
                  <PhamViClb sanPham={sp} />
                </Td>
              ) : null}
              <Td>
                <Pill tone={sp.trangThai === 'dang-ban' ? 'ok' : 'default'}>
                  {t(SAN_PHAM_STATUS_KHOA[sp.trangThai])}
                </Pill>
              </Td>
            </tr>
          );
        })}
      </tbody>
    </Table>
  );
}
