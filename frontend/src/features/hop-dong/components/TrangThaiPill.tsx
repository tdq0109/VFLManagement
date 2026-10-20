import { Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { TRANG_THAI_HIEN_THI_KHOA, type TrangThaiHienThi } from '../types';

/* Nhận trạng thái hiển thị (đã suy ra het-han) chứ không nhận trạng thái lưu —
   gọi trangThaiHienThi() trước khi truyền vào. */

const TONE: Record<TrangThaiHienThi, 'ok' | 'warn' | 'bad' | 'default'> = {
  'bao-gia': 'default',
  'cho-thu-tien': 'warn',
  'cho-xac-minh': 'warn',
  'da-phat-hanh': 'default',
  'da-ky': 'default',
  /* Cùng tông với cho-xac-minh: việc chưa xong, có người phải làm gì đó tiếp. */
  'cho-kich-hoat': 'warn',
  'da-kich-hoat': 'ok',
  'het-han': 'bad',
  'da-huy': 'bad',
  /* Mọi gói đã huỷ — kết thúc trước hạn, cùng tông với huỷ. */
  'da-cham-dut': 'bad',
  'tam-dung': 'warn',
};

export function TrangThaiPill({ status }: { status: TrangThaiHienThi }) {
  const t = useT();
  return <Pill tone={TONE[status]}>{t(TRANG_THAI_HIEN_THI_KHOA[status])}</Pill>;
}
