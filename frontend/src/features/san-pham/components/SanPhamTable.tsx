'use client';

import { Pill, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { giaBanCua, type DongSanPhamMan } from '../gia';
import { LOAI_KHONG_HOP_DONG, SAN_PHAM_STATUS_KHOA, type SanPham } from '../types';
import { DonGiaPhu, KhuyenMaiDangAp, NhomCon, PhamViClb, QuyCach } from './NhanSanPham';

/* Bảng danh mục, mật độ cao: một dòng nói đủ giá khách trả (giá niêm yết —
   giá bán duy nhất), khuyến mãi đang áp và hàng có chạy hay không.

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
  /** S-15: row selection for bulk changes; omitted = no selection column. "Select all" covers this page only. */
  chon?: {
    ids: readonly string[];
    onChange: (ids: string[]) => void;
  };
}

/** S-15: activation threshold as the list shows it. */
function Nguong({ sanPham }: { sanPham: SanPham }) {
  const t = useT();
  if (LOAI_KHONG_HOP_DONG.includes(sanPham.loai)) return <span className="text-muted">—</span>;
  if (sanPham.activationMinAmount != null) return <span className="tabular-nums">{money(sanPham.activationMinAmount)}</span>;
  const pt = sanPham.thuToiThieuPhanTram ?? 100;
  return pt < 100 ? <span className="tabular-nums">{pt}%</span> : <span className="text-muted">{t('sanPham.nguong.thuDu')}</span>;
}

export function SanPhamTable({ rows, hienClb, activeId, onRowClick, chon }: Props) {
  const t = useT();
  const idTrang = rows.map((r) => r.sanPham.id);
  const chonHet = chon !== undefined && rows.length > 0 && idTrang.every((id) => chon.ids.includes(id));
  const chonMot = chon !== undefined && !chonHet && idTrang.some((id) => chon.ids.includes(id));

  function batTatHet(bat: boolean) {
    if (!chon) return;
    chon.onChange(
      bat ? Array.from(new Set([...chon.ids, ...idTrang])) : chon.ids.filter((id) => !idTrang.includes(id)),
    );
  }

  function batTat(id: string) {
    if (!chon) return;
    chon.onChange(chon.ids.includes(id) ? chon.ids.filter((x) => x !== id) : [...chon.ids, id]);
  }

  return (
    <Table>
      <thead>
        <tr>
          {chon ? (
            <Th className="w-10">
              <input
                type="checkbox"
                aria-label={t('sanPham.nguong.chonHetTrang')}
                checked={chonHet}
                ref={(el) => {
                  if (el) el.indeterminate = chonMot;
                }}
                onChange={(e) => batTatHet(e.target.checked)}
                className="h-4 w-4 accent-brand"
              />
            </Th>
          ) : null}
          <Th tieuDeThe={Boolean(chon)}>{t('sanPham.tenSanPham')}</Th>
          <Th>{t('sanPham.nhomCon')}</Th>
          <Th align="right">{t('sanPham.giaBan')}</Th>
          <Th>{t('sanPham.khoiKhuyenMai')}</Th>
          <Th>{t('sanPham.nguong.cot')}</Th>
          {hienClb ? <Th>{t('chung.clb')}</Th> : null}
          <Th>{t('chung.trangThai')}</Th>
        </tr>
      </thead>
      <tbody>
        {rows.map(({ sanPham: sp, ap }) => {
          const thue = sp.thueSuat ?? 0;
          const daChon = chon?.ids.includes(sp.id) ?? false;
          return (
            <tr
              key={sp.id}
              onClick={() => onRowClick(sp.id)}
              className={cn(
                'cursor-pointer hover:bg-brand-tint',
                (activeId === sp.id || daChon) && 'bg-brand-soft',
                sp.trangThai === 'ngung-ban' && 'text-muted',
              )}
            >
              {chon ? (
                <Td className="w-10" onClick={(e) => e.stopPropagation()}>
                  <input
                    type="checkbox"
                    aria-label={t('sanPham.nguong.chonSanPham', { ten: sp.ten })}
                    checked={daChon}
                    onChange={() => batTat(sp.id)}
                    className="h-4 w-4 accent-brand"
                  />
                </Td>
              ) : null}
              <Td>
                <span className="block font-medium text-ink">{sp.ten}</span>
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
                  <span className="text-xs text-muted">
                    {thue > 0
                      ? t('sanPham.chuaVatLa', { soTien: money(sp.giaNiemYet) })
                      : t('sanPham.khongChiuThue')}
                  </span>
                </span>
              </Td>
              <Td className="text-xs">
                <KhuyenMaiDangAp sanPham={sp} ap={ap} />
              </Td>
              <Td className="whitespace-nowrap text-xs">
                <Nguong sanPham={sp} />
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
