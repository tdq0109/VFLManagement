'use client';

import { useId, useState } from 'react';
import { Button, FormField } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { KhachHangInput } from '../types';

/* Form thêm / sửa khách hàng. State nhập giữ tại chỗ; khi gửi gọi `onSubmit`
   với dữ liệu đã dọn. Lỗi field do màn truyền vào từ `mutation.error`. */

interface Props {
  defaultValue?: Partial<KhachHangInput>;
  fieldErrors?: Record<string, string>;
  submitting?: boolean;
  /** KHOÁ i18n của nhãn nút gửi, không phải chữ hiển thị. */
  submitLabelKhoa?: string;
  onSubmit: (input: KhachHangInput) => void;
  onCancel: () => void;
}

export function KhachHangForm({
  defaultValue,
  fieldErrors = {},
  submitting = false,
  submitLabelKhoa = 'action.luu',
  onSubmit,
  onCancel,
}: Props) {
  const t = useT();
  const uid = useId();
  const [v, setV] = useState<KhachHangInput>({
    hoTen: defaultValue?.hoTen ?? '',
    soDienThoai: defaultValue?.soDienThoai ?? '',
    email: defaultValue?.email ?? '',
    gioiTinh: defaultValue?.gioiTinh ?? '',
    ngaySinh: defaultValue?.ngaySinh ?? '',
    diaChi: defaultValue?.diaChi ?? '',
    ghiChu: defaultValue?.ghiChu ?? '',
  });

  function set<K extends keyof KhachHangInput>(key: K, value: KhachHangInput[K]) {
    setV((prev) => ({ ...prev, [key]: value }));
  }

  function handleSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    onSubmit({
      hoTen: v.hoTen.trim(),
      soDienThoai: v.soDienThoai.trim(),
      email: v.email?.trim() || undefined,
      gioiTinh: v.gioiTinh || undefined,
      ngaySinh: v.ngaySinh || undefined,
      diaChi: v.diaChi?.trim() || undefined,
      ghiChu: v.ghiChu?.trim() || undefined,
    });
  }

  return (
    <form onSubmit={handleSubmit} className="space-y-4" noValidate>
      <FormField
        label={t('chung.hoTen')}
        htmlFor={`${uid}-hoTen`}
        error={fieldErrors.fullName ?? fieldErrors.hoTen}
        required
      >
        <input
          id={`${uid}-hoTen`}
          className="field"
          value={v.hoTen}
          onChange={(e) => set('hoTen', e.target.value)}
        />
      </FormField>

      <FormField
        label={t('chung.dienThoai')}
        htmlFor={`${uid}-sdt`}
        error={fieldErrors.phone ?? fieldErrors.soDienThoai}
        /* Không đánh dấu unique: hai người có thể dùng chung một số (cha mẹ và
           con), backend cũng không đặt ràng buộc duy nhất trên cột này. Trùng
           số chỉ là cảnh báo, không phải lỗi. */
        hint={t('khachHang.sdtCoTheTrung')}
      >
        <input
          id={`${uid}-sdt`}
          className="field"
          inputMode="tel"
          value={v.soDienThoai}
          onChange={(e) => set('soDienThoai', e.target.value)}
        />
      </FormField>

      <FormField label={t('chung.email')} htmlFor={`${uid}-email`} error={fieldErrors.email}>
        <input
          id={`${uid}-email`}
          className="field"
          type="email"
          value={v.email ?? ''}
          onChange={(e) => set('email', e.target.value)}
        />
      </FormField>

      <div className="grid gap-4 sm:grid-cols-2">
        <FormField label={t('chung.gioiTinh')} htmlFor={`${uid}-gt`} error={fieldErrors.gender}>
          <select
            id={`${uid}-gt`}
            className="field"
            value={v.gioiTinh ?? ''}
            onChange={(e) => set('gioiTinh', e.target.value)}
          >
            <option value="">—</option>
            <option value="nam">{t('gioiTinh.nam')}</option>
            <option value="nu">{t('gioiTinh.nu')}</option>
            <option value="khac">{t('gioiTinh.khac')}</option>
          </select>
        </FormField>

        <FormField
          label={t('chung.ngaySinh')}
          htmlFor={`${uid}-ns`}
          error={fieldErrors.dateOfBirth ?? fieldErrors.ngaySinh}
        >
          <input
            id={`${uid}-ns`}
            className="field"
            type="date"
            value={v.ngaySinh ?? ''}
            onChange={(e) => set('ngaySinh', e.target.value)}
          />
        </FormField>
      </div>

      <FormField label={t('chung.diaChi')} htmlFor={`${uid}-dc`} error={fieldErrors.address}>
        <input
          id={`${uid}-dc`}
          className="field"
          value={v.diaChi ?? ''}
          onChange={(e) => set('diaChi', e.target.value)}
        />
      </FormField>

      <FormField label={t('chung.ghiChu')} htmlFor={`${uid}-gc`} error={fieldErrors.notes}>
        <textarea
          id={`${uid}-gc`}
          className="field"
          rows={3}
          value={v.ghiChu ?? ''}
          onChange={(e) => set('ghiChu', e.target.value)}
        />
      </FormField>

      <div className="flex justify-end gap-2 pt-2">
        <Button type="button" variant="ghost" onClick={onCancel}>
          {t('action.huy')}
        </Button>
        <Button type="submit" disabled={submitting}>
          {t(submitLabelKhoa)}
        </Button>
      </div>
    </form>
  );
}
