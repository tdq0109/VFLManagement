'use client';

import { useMemo } from 'react';
import { ChonMot } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useNhanVienList } from '../../hooks/useNhanVienList';

/* Ô chọn một nhân viên (đang làm / nghỉ phép) trong phạm vi người xem — ChonMot, gõ tên / mã để lọc. Dùng ở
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
    <ChonMot
      id={id}
      placeholder={nhanTrong ?? t('nhanSu.chung.chonNhanVien')}
      coTheXoa
      disabled={disabled || q.isLoading}
      giaTri={giaTri}
      onChange={(v) => onChange(v ?? '')}
      muc={ds.map((nv) => ({
        giaTri: nv.id,
        nhan: nv.bietDanh ? `${nv.hoTen} (${nv.bietDanh})` : nv.hoTen,
        phu: nv.maNhanVien,
      }))}
    />
  );
}
