import { Button, Pill, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate } from '@/lib/format';
import type { HoiVien, LanTakeCareGanNhat } from '../types';
import { TrangThaiPill } from './TrangThaiPill';

/* Thuần trình bày: nhận hàng và hàm bấm-hàng.

   Thứ tự dòng do backend quyết (còn hạn — hạn gần trước, rồi hết hạn, rồi chưa có gói).
   Bốn cột take care đứng cuối, ngoài khung nhìn ban đầu: kéo ngang (hoặc nút "Xem take care"
   trên màn) mới thấy — người dùng muốn bảng chính gọn. */
interface Props {
  rows: HoiVien[];
  onRowClick: (id: string) => void;
  /** Mở hồ sơ ở tab Gói: lối xem đủ danh sách khi cột gói rút gọn "+n". */
  onXemGoi: (id: string) => void;
}

/** Số gói hiện thẳng trong ô; còn lại gom thành "+n". */
const GOI_HIEN = 2;

export function HoiVienTable({ rows, onRowClick, onXemGoi }: Props) {
  const t = useT();
  return (
    <Table dinhTieuDe dinhCotDau className="[&_td]:whitespace-nowrap">
      <thead>
        <tr>
          <Th>{t('hoiVien.maHV')}</Th>
          <Th tieuDeThe>{t('chung.hoTen')}</Th>
          <Th>{t('chung.dienThoai')}</Th>
          <Th>{t('chung.clb')}</Th>
          <Th>{t('chung.trangThai')}</Th>
          <Th>{t('hoiVien.goiSanPham')}</Th>
          <Th align="right">{t('hoiVien.ngayHetHan')}</Th>
          <Th className="whitespace-nowrap">{t('hoiVien.takeCare.sale')}</Th>
          <Th className="whitespace-nowrap">{t('hoiVien.takeCare.saleGanNhat')}</Th>
          <Th className="whitespace-nowrap">{t('hoiVien.takeCare.pt')}</Th>
          <Th className="whitespace-nowrap">{t('hoiVien.takeCare.ptGanNhat')}</Th>
        </tr>
      </thead>
      <tbody>
        {rows.map((hv) => {
          const hien = hv.goiConHan.slice(0, GOI_HIEN);
          const them = hv.goiConHan.length - hien.length;
          return (
            <tr
              key={hv.id}
              onClick={() => onRowClick(hv.id)}
              className="cursor-pointer hover:bg-brand-tint"
            >
              <Td className="font-medium text-ink">{hv.maHoiVien}</Td>
              <Td>{hv.hoTen}</Td>
              <Td>{hv.soDienThoai}</Td>
              <Td>{hv.locationName ?? '—'}</Td>
              <Td>
                <TrangThaiPill status={hv.trangThai} />
              </Td>
              <Td>
                {hien.length > 0 ? (
                  <div className="w-52 whitespace-normal">
                    {hien.map((g) => g.ten).join(', ')}
                    {them > 0 ? (
                      <Button
                        variant="link"
                        aria-label={t('hoiVien.xemDuGoi', { n: hv.goiConHan.length })}
                        title={hv.goiConHan.map((g) => g.ten).join(', ')}
                        onClick={(e) => {
                          e.stopPropagation();
                          onXemGoi(hv.id);
                        }}
                      >
                        +{them}
                      </Button>
                    ) : null}
                  </div>
                ) : hv.chuaCoGoi ? (
                  <Pill tone="warn">{t('hoiVien.chuaCoGoi')}</Pill>
                ) : (
                  <span className="text-muted">{t('hoiVien.khongConGoiConHan')}</span>
                )}
              </Td>
              <Td align="right">{hv.ngayHetHan ? fmtDate(hv.ngayHetHan) : '—'}</Td>
              <Td>{hv.saleTakeCareTen ?? '—'}</Td>
              <Td><LanGanNhat lan={hv.saleTakeCare} /></Td>
              <Td>{hv.ptTakeCareTen ?? '—'}</Td>
              <Td><LanGanNhat lan={hv.ptTakeCare} /></Td>
            </tr>
          );
        })}
      </tbody>
    </Table>
  );
}

/** Ngày + ghi chú cắt ngắn một dòng. Ghi chú đầy đủ xem ở tab Take care của hồ sơ; `title` chỉ bổ sung. */
function LanGanNhat({ lan }: { lan?: LanTakeCareGanNhat }) {
  if (!lan) return <span className="text-muted">—</span>;
  return (
    <div className="w-56">
      <div className="tabular-nums">{fmtDate(lan.luc)}</div>
      <div className="truncate text-xs text-muted" title={lan.ghiChu}>
        {lan.ghiChu}
      </div>
    </div>
  );
}
