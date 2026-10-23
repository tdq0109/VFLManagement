import { Pill, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { GoiSapHetHan } from '@/features/tai-tuc/types';

/* Gói sắp hết hạn gấp nhất (RPT-07) — bản rút gọn của màn Tái tục, cùng nhãn
   với màn đó. Danh sách đầy đủ và thao tác nằm ở /tai-tuc. */

function tone(d: GoiSapHetHan): 'bad' | 'warn' | 'default' {
  if (d.loai === 'pt') return (d.conBuoi ?? 99) <= 1 ? 'bad' : 'warn';
  const n = d.conNgay ?? 99;
  return n <= 7 ? 'bad' : n <= 15 ? 'warn' : 'default';
}

export function BangSapHetHan({ rows }: { rows: GoiSapHetHan[] }) {
  const t = useT();
  if (rows.length === 0) {
    return <p className="py-8 text-center text-sm text-muted">{t('taiTuc.trong')}</p>;
  }

  return (
    <Table>
      <thead>
        <tr>
          <Th>{t('taiTuc.khachHang')}</Th>
          <Th>{t('taiTuc.goi')}</Th>
          <Th>{t('taiTuc.conLai')}</Th>
          <Th>{t('taiTuc.leadTaiTuc')}</Th>
        </tr>
      </thead>
      <tbody>
        {rows.map((d) => (
          <tr key={d.membershipId}>
            <Td>{d.khachHangTen}</Td>
            <Td>
              <span className="block">{d.sanPham}</span>
              <span className="block text-[11px] text-muted">{d.locationTen}</span>
            </Td>
            <Td>
              <Pill tone={tone(d)}>
                {d.loai === 'pt'
                  ? t('taiTuc.conBuoi', { so: d.conBuoi ?? 0 })
                  : t('taiTuc.conNgay', { so: d.conNgay ?? 0 })}
              </Pill>
            </Td>
            <Td>
              {d.leadId ? (
                <span className="text-sm">{d.saleTen ?? t('taiTuc.chuaGiao')}</span>
              ) : (
                <span className="text-muted">{t('taiTuc.chuaTaoLead')}</span>
              )}
            </Td>
          </tr>
        ))}
      </tbody>
    </Table>
  );
}
