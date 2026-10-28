'use client';

import { useMemo } from 'react';
import { useT } from '@/components/shell/NgonNguProvider';
import { useNhanVienList } from '../../hooks/useNhanVienList';

/* Ô chọn một nhân viên (đang làm / nghỉ phép) trong phạm vi người xem. Dùng ở
   các form Nhân sự: đăng ký OFF hộ, ghi công bù, soạn phiếu lương…
   `giaTri = ''` là "chưa chọn"; `nhanTrong` là chữ của lựa chọn trống (VD:
   "Tôi"). Tải tối đa 200 người — đủ cho quy mô một tenant hiện tại. */

interface Props {
  id: string;
  giaTri: string;
  onChange: (id: string) => void;
  nhanTrong?: string;
  locationId?: string;
  disabled?: boolean;
  /** Bỏ những id này khỏi danh sách (VD: người đã có phiếu lương kỳ này). */
  loaiTru?: readonly string[];
}

export function ChonNhanVien({ id, giaTri, onChange, nhanTrong, locationId, disabled, loaiTru }: Props) {
  const t = useT();
  const q = useNhanVienList({ page: 1, pageSize: 200, locationId });
  const ds = useMemo(
    () =>
      (q.data?.items ?? [])
        .filter((nv) => nv.trangThai !== 'da-nghi' && !(loaiTru ?? []).includes(nv.id))
        .sort((a, b) => a.hoTen.localeCompare(b.hoTen, 'vi')),
    [q.data, loaiTru],
  );
  return (
    <select id={id} className="field" value={giaTri} disabled={disabled || q.isLoading} onChange={(e) => onChange(e.target.value)}>
      <option value="">{nhanTrong ?? t('nhanSu.chung.chonNhanVien')}</option>
      {ds.map((nv) => (
        <option key={nv.id} value={nv.id}>
          {nv.maNhanVien} · {nv.hoTen}
          {nv.bietDanh ? ` (${nv.bietDanh})` : ''}
        </option>
      ))}
    </select>
  );
}
