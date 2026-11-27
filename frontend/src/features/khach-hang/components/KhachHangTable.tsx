import { Pill, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { KhachHang } from '../types';

interface Props {
  rows: KhachHang[];
  onRowClick: (id: string) => void;
}

export function KhachHangTable({ rows, onRowClick }: Props) {
  const t = useT();
  return (
    <Table>
      <thead>
        <tr>
          <Th>{t('khachHang.ma')}</Th>
          <Th tieuDeThe>{t('chung.hoTen')}</Th>
          <Th>{t('chung.dienThoai')}</Th>
          <Th>{t('chung.email')}</Th>
          <Th>{t('khachHang.nguon')}</Th>
        </tr>
      </thead>
      <tbody>
        {rows.map((kh) => (
          <tr
            key={kh.id}
            onClick={() => onRowClick(kh.id)}
            className="cursor-pointer hover:bg-brand-tint"
          >
            <Td className="font-medium text-ink">
              {kh.maKhachHang}
              {kh.ngungDung ? <Pill tone="bad" className="ml-2">{t('khachHang.srs.ngungDung')}</Pill> : null}
            </Td>
            <Td>{kh.hoTen}</Td>
            {/* Backend đã che liên hệ theo quyền người gọi; FE hiển thị nguyên
                những gì nhận được, không tự che thêm và cũng không tự bỏ che. */}
            <Td>{kh.soDienThoai ?? '—'}</Td>
            <Td>{kh.email ?? '—'}</Td>
            <Td>{kh.nguon ?? '—'}</Td>
          </tr>
        ))}
      </tbody>
    </Table>
  );
}
