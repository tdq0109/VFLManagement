'use client';

import { useEffect, useId, useRef, useState } from 'react';
import { useChuaLuu } from '@/lib/hooks/useChuaLuu';
import { useEnterChuyenO, useFocusODau } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { Button, FormField, NgayInput } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api/types';
import type { KhachHangInput } from '../types';

/* Form thêm / sửa khách hàng. State nhập giữ tại chỗ; khi gửi gọi `onSubmit`
   với dữ liệu đã dọn. Lỗi field do màn truyền vào từ `mutation.error`. */

interface Props {
  defaultValue?: Partial<KhachHangInput>;
  fieldErrors?: Record<string, string>;
  submitting?: boolean;
  /** KHOÁ i18n của nhãn nút gửi, không phải chữ hiển thị. */
  submitLabelKhoa?: string;
  /**
   * CLB được phép tạo khách (đã lọc theo quyền CUSTOMER_CREATE). Có truyền = form TẠO, hiện ô
   * chọn CLB tiếp nhận; bỏ trống = form SỬA, CLB không đổi ở đây.
   */
  locations?: Location[];
  onSubmit: (input: KhachHangInput) => void;
  /** Báo màn cha form đang sửa dở (để Drawer hỏi "Bỏ thay đổi?" khi đóng). */
  onChuaLuu?: (chuaLuu: boolean) => void;
  onCancel: () => void;
  /** Form SỬA: họ tên đã khoá vì khách có hợp đồng ký (SYS-06). */
  khoaTen?: boolean;
  /** Form SỬA: 4 số cuối CCCD đang lưu (không hiện lại số đầy đủ). */
  cccdCuoi4?: string | null;
}

export function KhachHangForm({
  defaultValue,
  fieldErrors = {},
  submitting = false,
  submitLabelKhoa = 'action.luu',
  locations,
  onSubmit,
  onChuaLuu,
  onCancel,
  khoaTen = false,
  cccdCuoi4,
}: Props) {
  const t = useT();
  const uid = useId();
  const [v, setV] = useState<KhachHangInput>({
    locationId: defaultValue?.locationId ?? (locations?.length === 1 ? locations[0]?.id : '') ?? '',
    hoTen: defaultValue?.hoTen ?? '',
    soDienThoai: defaultValue?.soDienThoai ?? '',
    email: defaultValue?.email ?? '',
    gioiTinh: defaultValue?.gioiTinh ?? '',
    ngaySinh: defaultValue?.ngaySinh ?? '',
    diaChi: defaultValue?.diaChi ?? '',
    lienHeKhanCap: defaultValue?.lienHeKhanCap ?? '',
    sdtKhanCap: defaultValue?.sdtKhanCap ?? '',
    cccd: '',
    ngayCapCccd: defaultValue?.ngayCapCccd ?? '',
    ghiChu: defaultValue?.ghiChu ?? '',
    lyDo: '',
  });
  const laSua = !locations;

  function set<K extends keyof KhachHangInput>(key: K, value: KhachHangInput[K]) {
    setV((prev) => ({ ...prev, [key]: value }));
  }

  function handleSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    onSubmit({
      locationId: locations ? v.locationId || undefined : undefined,
      hoTen: v.hoTen.trim(),
      soDienThoai: v.soDienThoai.trim(),
      email: v.email?.trim() || undefined,
      gioiTinh: v.gioiTinh || undefined,
      ngaySinh: v.ngaySinh || undefined,
      diaChi: v.diaChi?.trim() || undefined,
      lienHeKhanCap: laSua ? (v.lienHeKhanCap ?? '').trim() : undefined,
      sdtKhanCap: laSua ? (v.sdtKhanCap ?? '').trim() : undefined,
      cccd: laSua ? v.cccd?.trim() || undefined : undefined,
      ngayCapCccd: laSua ? v.ngayCapCccd ?? '' : undefined,
      ghiChu: v.ghiChu?.trim() || undefined,
      lyDo: laSua ? v.lyDo?.trim() || undefined : undefined,
    });
  }


  /* CHUAN_UI §4: Enter chuyển ô; lỗi từ máy chủ → con trỏ về ô lỗi đầu; báo đang sửa dở. */
  const formRef = useRef<HTMLFormElement>(null);
  useEnterChuyenO(formRef);
  useFocusODau(formRef);
  useFocusLoiDau(formRef, fieldErrors && Object.keys(fieldErrors).length > 0 ? fieldErrors : null);
  const chuaLuu = useChuaLuu(v, v);
  useEffect(() => {
    onChuaLuu?.(chuaLuu);
  }, [chuaLuu, onChuaLuu]);
  useEffect(() => () => onChuaLuu?.(false), [onChuaLuu]);
  return (
    <form ref={formRef} onSubmit={handleSubmit} className="space-y-4" noValidate>
      {locations ? (
        <FormField
          label={t('chung.cauLacBo')}
          htmlFor={`${uid}-clb`}
          error={fieldErrors.branchId ?? fieldErrors.locationId}
          hint={t('khachHang.clbTiepNhanGoiY')}
          required
        >
          <select
            id={`${uid}-clb`}
            className="field"
            value={v.locationId ?? ''}
            onChange={(e) => set('locationId', e.target.value)}
          >
            <option value="">{t('khachHang.chonClb')}</option>
            {locations.map((l) => (
              <option key={l.id} value={l.id}>
                {l.name}
              </option>
            ))}
          </select>
        </FormField>
      ) : null}

      <FormField
        label={t('chung.hoTen')}
        htmlFor={`${uid}-hoTen`}
        error={fieldErrors.fullName ?? fieldErrors.hoTen}
        hint={laSua && khoaTen ? t('khachHang.srs.hoTenDaKhoaGoiY') : undefined}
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
            <option value="nam">{t('hoiVien.gioiTinh.nam')}</option>
            <option value="nu">{t('hoiVien.gioiTinh.nu')}</option>
            <option value="khac">{t('hoiVien.gioiTinh.khac')}</option>
          </select>
        </FormField>

        <FormField
          label={t('chung.ngaySinh')}
          htmlFor={`${uid}-ns`}
          error={fieldErrors.dateOfBirth ?? fieldErrors.ngaySinh}
        >
          <NgayInput
            id={`${uid}-ns`}
            className="field"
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

      {laSua ? (
        <div className="grid gap-4 sm:grid-cols-2">
          <FormField
            label={t('chung.cccd')}
            htmlFor={`${uid}-cccd`}
            error={fieldErrors.cccd}
            hint={cccdCuoi4 ? t('chung.cccdDangLuu', { so: cccdCuoi4 }) : t('khachHang.choHopDongGoiY')}
          >
            <input
              id={`${uid}-cccd`}
              className="field tabular-nums"
              inputMode="numeric"
              autoComplete="off"
              maxLength={15}
              value={v.cccd ?? ''}
              onChange={(e) => set('cccd', e.target.value)}
            />
          </FormField>
          <FormField label={t('chung.ngayCapCccd')} htmlFor={`${uid}-ngaycap`} error={fieldErrors.ngayCapCccd}>
            <NgayInput
              id={`${uid}-ngaycap`}
              className="field"
              value={v.ngayCapCccd ?? ''}
              onChange={(e) => set('ngayCapCccd', e.target.value)}
            />
          </FormField>
        </div>
      ) : null}

      {laSua ? (
        <div className="grid gap-4 sm:grid-cols-2">
          <FormField
            label={t('khachHang.lienHeKhanCap')}
            htmlFor={`${uid}-lhkc`}
            error={fieldErrors.emergencyContactName}
            hint={t('khachHang.choHopDongGoiY')}
          >
            <input
              id={`${uid}-lhkc`}
              className="field"
              value={v.lienHeKhanCap ?? ''}
              onChange={(e) => set('lienHeKhanCap', e.target.value)}
            />
          </FormField>
          <FormField label={t('khachHang.sdtKhanCap')} htmlFor={`${uid}-sdtkc`} error={fieldErrors.emergencyContactPhone}>
            <input
              id={`${uid}-sdtkc`}
              className="field"
              inputMode="tel"
              value={v.sdtKhanCap ?? ''}
              onChange={(e) => set('sdtKhanCap', e.target.value)}
            />
          </FormField>
        </div>
      ) : null}

      <FormField label={t('chung.ghiChu')} htmlFor={`${uid}-gc`} error={fieldErrors.notes}>
        <textarea
          id={`${uid}-gc`}
          className="field"
          rows={3}
          value={v.ghiChu ?? ''}
          onChange={(e) => set('ghiChu', e.target.value)}
        />
      </FormField>

      {laSua ? (
        <FormField
          label={t('khachHang.srs.lyDoSua')}
          htmlFor={`${uid}-lyDo`}
          error={fieldErrors.lyDo}
          hint={t('khachHang.srs.lyDoSuaGoiY')}
        >
          <input
            id={`${uid}-lyDo`}
            className="field"
            value={v.lyDo ?? ''}
            onChange={(e) => set('lyDo', e.target.value)}
          />
        </FormField>
      ) : null}

      <div className="flex justify-end gap-2 pt-2">
        <Button type="button" variant="ghost" onClick={onCancel}>
          {t('action.huy')}
        </Button>
        <Button type="submit" disabled={submitting || (!!locations && !v.locationId)}>
          {t(submitLabelKhoa)}
        </Button>
      </div>
    </form>
  );
}
