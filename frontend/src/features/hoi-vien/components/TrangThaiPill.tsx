import { Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { HOI_VIEN_STATUS_KHOA, type HoiVienStatus } from '../types';

const TONE: Record<HoiVienStatus, 'ok' | 'warn' | 'bad' | 'default'> = {
  'dang-hoat-dong': 'ok',
  'bi-khoa': 'bad',
  'luu-tru': 'default',
  'tam-khoa': 'warn',
  'het-han': 'default',
  'khong-xac-dinh': 'warn',
};

export function TrangThaiPill({ status }: { status: HoiVienStatus }) {
  const t = useT();
  return <Pill tone={TONE[status]}>{t(HOI_VIEN_STATUS_KHOA[status])}</Pill>;
}
