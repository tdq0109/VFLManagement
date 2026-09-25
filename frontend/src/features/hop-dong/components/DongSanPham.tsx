'use client';

import { useId, useState } from 'react';
import { Plus, Trash2 } from 'lucide-react';
import { Button, Table, Td, Th } from '@/components/ui';
import type { SanPham } from '@/features/san-pham';
import { money } from '@/lib/format';
import { useT } from '@/components/shell/NgonNguProvider';
import { thanhTienDong } from '../hop-dong';
import type { DongHopDong } from '../types';

/* Chọn sản phẩm và số lượng cho hợp đồng. Toàn hệ thống bán theo MỘT giá
   niêm yết: đơn giá = giá niêm yết, chụp lại vào dòng ngay lúc thêm để bảng giá
   đổi sau đó không làm hợp đồng cũ đọc ra con số khác. Sales không sửa đơn giá;
   muốn giảm thì áp khuyến mãi / voucher cho cả hợp đồng. */

interface Props {
  dong: DongHopDong[];
  sanPham: SanPham[];
  onChange: (dong: DongHopDong[]) => void;
}

export function DongSanPham({ dong, sanPham, onChange }: Props) {
  const t = useT();
  const uid = useId();
  const [chon, setChon] = useState('');

  function them() {
    const sp = sanPham.find((s) => s.id === chon);
    if (!sp) return;
    const daCo = dong.find((d) => d.sanPhamId === sp.id);
    if (daCo) {
      onChange(dong.map((d) => (d.sanPhamId === sp.id ? { ...d, soLuong: d.soLuong + 1 } : d)));
    } else {
      onChange([
        ...dong,
        {
          sanPhamId: sp.id,
          ten: sp.ten,
          giaNiemYet: sp.giaNiemYet,
          donGia: sp.giaNiemYet,
          soLuong: 1,
        },
      ]);
    }
    setChon('');
  }

  function sua(sanPhamId: string, thayDoi: Partial<DongHopDong>) {
    onChange(dong.map((d) => (d.sanPhamId === sanPhamId ? { ...d, ...thayDoi } : d)));
  }

  return (
    <div className="space-y-2">
      <div className="flex flex-wrap items-end gap-2">
        <div className="min-w-0 flex-1">
          <label htmlFor={`${uid}-chon`} className="text-sm font-medium text-ink">
            {t('chung.sanPham')}
          </label>
          <select
            id={`${uid}-chon`}
            className="field mt-1"
            value={chon}
            onChange={(e) => setChon(e.target.value)}
          >
            <option value="">{t('hopDong.chonSanPham')}</option>
            {sanPham.map((sp) => (
              <option key={sp.id} value={sp.id}>
                {sp.ten} — {money(sp.giaNiemYet)}
              </option>
            ))}
          </select>
        </div>
        <Button variant="ghost" onClick={them} disabled={chon === ''}>
          <Plus className="h-4 w-4" />
          {t('hopDong.themDong')}
        </Button>
      </div>

      {dong.length === 0 ? (
        <p className="rounded-control border border-dashed border-line px-3 py-6 text-center text-sm text-muted">
          {t('hopDong.chuaCoDongNao')}
        </p>
      ) : (
        <Table>
          <thead>
            <tr>
              <Th>{t('chung.sanPham')}</Th>
              <Th align="right">{t('hopDong.donGia')}</Th>
              <Th align="right">{t('chung.soLuongTat')}</Th>
              <Th align="right">{t('hopDong.thanhTien')}</Th>
              <Th align="right" className="w-10">
                <span className="sr-only">{t('chung.xoa')}</span>
              </Th>
            </tr>
          </thead>
          <tbody>
            {dong.map((d) => (
              <tr key={d.sanPhamId}>
                <Td>
                  <div className="font-medium text-ink">{d.ten}</div>
                </Td>
                <Td align="right" className="tabular-nums">
                  {money(d.donGia)}
                </Td>
                <Td align="right">
                  <input
                    type="number"
                    min={1}
                    aria-label={t('hopDong.soLuongCua', { ten: d.ten })}
                    className="field w-16 text-right tabular-nums"
                    value={d.soLuong}
                    onChange={(e) => sua(d.sanPhamId, { soLuong: Number(e.target.value) })}
                  />
                </Td>
                <Td align="right" className="font-semibold">
                  {money(thanhTienDong(d))}
                </Td>
                <Td align="right">
                  <button
                    type="button"
                    aria-label={t('hopDong.xoaDong', { ten: d.ten })}
                    className="rounded-control p-1 text-muted hover:bg-pill-bad-bg hover:text-bad"
                    onClick={() => onChange(dong.filter((x) => x.sanPhamId !== d.sanPhamId))}
                  >
                    <Trash2 className="h-4 w-4" />
                  </button>
                </Td>
              </tr>
            ))}
          </tbody>
        </Table>
      )}
    </div>
  );
}
