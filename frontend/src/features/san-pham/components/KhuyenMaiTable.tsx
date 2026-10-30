'use client';

import { Button, Pill, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate, money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { coQuaTang, moTaQuaTang, soNgayConLai, trangThaiKhuyenMai } from '../gia';
import {
  KHUYEN_MAI_STATUS_KHOA,
  KHUYEN_MAI_STATUS_ORDER,
  LOAI_GIAM_KHOA,
  type KhuyenMai,
  type KhuyenMaiStatus,
  type SanPham,
} from '../types';

/* Bảng khuyến mãi. Hai thứ một chương trình phải trả lời ngay trên dòng của
   nó: giảm bao nhiêu, và còn chạy mấy ngày nữa.

   Thứ tự dòng theo trạng thái (đang chạy trước, hết hạn sau) chứ không theo thứ
   tự máy chủ trả về: cái đang ảnh hưởng tới doanh thu hôm nay phải nằm trên. */

const TONE: Record<KhuyenMaiStatus, 'ok' | 'warn' | 'bad' | 'default'> = {
  'dang-chay': 'ok',
  'sap-toi': 'default',
  'het-han': 'bad',
  'tam-dung': 'warn',
};

interface Props {
  rows: KhuyenMai[];
  /** Để đọc tên sản phẩm trong cột phạm vi. */
  sanPhams: SanPham[];
  canEdit: boolean;
  togglingId?: string;
  onEdit: (km: KhuyenMai) => void;
  onToggle: (km: KhuyenMai) => void;
}

export function KhuyenMaiTable({ rows, sanPhams, canEdit, togglingId, onEdit, onToggle }: Props) {
  const t = useT();

  const daSap = [...rows].sort((a, b) => {
    const ta = KHUYEN_MAI_STATUS_ORDER.indexOf(trangThaiKhuyenMai(a));
    const tb = KHUYEN_MAI_STATUS_ORDER.indexOf(trangThaiKhuyenMai(b));
    return ta - tb || (a.denNgay < b.denNgay ? -1 : a.denNgay > b.denNgay ? 1 : 0);
  });

  return (
    <Table>
      <thead>
        <tr>
          <Th>{t('khuyenMai.tenChuongTrinh')}</Th>
          <Th align="right">{t('khuyenMai.giam')}</Th>
          <Th>{t('khuyenMai.thoiGian')}</Th>
          <Th>{t('khuyenMai.phamVi')}</Th>
          <Th>{t('chung.trangThai')}</Th>
          <Th />
        </tr>
      </thead>
      <tbody>
        {daSap.map((km) => {
          const status = trangThaiKhuyenMai(km);
          const conLai = soNgayConLai(km.denNgay);
          const ten = (km.sanPhamIds ?? [])
            .map((id) => sanPhams.find((sp) => sp.id === id)?.ten)
            .filter(Boolean)
            .join(', ');

          return (
            <tr key={km.id} className={status === 'het-han' ? 'text-muted' : undefined}>
              <Td>
                <span className="block font-medium text-ink">{km.ten}</span>
                <span className="font-mono text-xs text-muted">{km.ma}</span>
              </Td>
              <Td align="right">
                {km.loaiGiam !== 'tang-kem' ? (
                  <span className="block font-semibold text-ink">
                    {km.loaiGiam === 'phan-tram' ? `${km.giaTri}%` : money(km.giaTri)}
                  </span>
                ) : null}
                <span className="block text-[11px] text-muted">{t(LOAI_GIAM_KHOA[km.loaiGiam])}</span>
                {/* V48: quà tặng kèm (tháng / buổi / vật phẩm). */}
                {coQuaTang(km) ? (
                  <span className="block text-[11px] font-medium text-brand-ink">{moTaQuaTang(km, t)}</span>
                ) : null}
              </Td>
              <Td className="whitespace-nowrap">
                <span className="block">
                  {fmtDate(km.tuNgay)} – {fmtDate(km.denNgay)}
                </span>
                {status === 'dang-chay' ? (
                  <span className={cn('text-[11px]', conLai <= 7 ? 'font-medium text-warn' : 'text-muted')}>
                    {conLai <= 0
                      ? t('khuyenMai.ketThucHomNay')
                      : t('khuyenMai.conLaiNgay', { so: conLai })}
                  </span>
                ) : null}
                {status === 'sap-toi' ? (
                  <span className="text-[11px] text-muted">
                    {t('khuyenMai.batDauSau', { so: Math.max(0, soNgayConLai(km.tuNgay)) })}
                  </span>
                ) : null}
              </Td>
              <Td>
                {km.sanPhamIds && km.sanPhamIds.length > 0 ? (
                  <span className="block max-w-[18rem] truncate" title={ten}>
                    {t('khuyenMai.soSanPham', { so: km.sanPhamIds.length })}
                    {ten ? <span className="text-xs text-muted"> — {ten}</span> : null}
                  </span>
                ) : (
                  <span className="font-medium text-ink">{t('khuyenMai.moiSanPham')}</span>
                )}
              </Td>
              <Td>
                <Pill tone={TONE[status]}>{t(KHUYEN_MAI_STATUS_KHOA[status])}</Pill>
              </Td>
              <Td align="right">
                {canEdit ? (
                  <div className="flex justify-end gap-1">
                    <Button size="sm" variant="ghost" onClick={() => onEdit(km)}>
                      {t('action.sua')}
                    </Button>
                    <Button
                      size="sm"
                      variant="subtle"
                      disabled={togglingId === km.id}
                      onClick={() => onToggle(km)}
                    >
                      {/* NÚT, không phải trạng thái — "Pause" chứ không "Paused". */}
                      {km.kichHoat ? t('khuyenMai.tamDungNut') : t('khuyenMai.batNut')}
                    </Button>
                  </div>
                ) : null}
              </Td>
            </tr>
          );
        })}
      </tbody>
    </Table>
  );
}
