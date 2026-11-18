'use client';

import { useEffect, useId, useState, type ReactNode } from 'react';
import { useChuaLuu } from '@/lib/hooks/useChuaLuu';
import { Button, FormField, NgayInput } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api/types';
import { THU, thuKhoa } from '../nhanSu';
import { GIOI_TINH_NV_ORDER, type BoPhan, type GioiTinhNv, type NhanVienInput } from '../types';

/* Form thêm / sửa hồ sơ. Vai trò và cờ toàn hệ thống không ở đây — chúng có
   khối riêng (VaiTroPanel) vì chịu kiểm tra phân quyền chặt hơn.

   Ba nhóm ô, lưới 2 cột gọn: Liên hệ & công việc / Cá nhân / Bảo mật.

   - Bộ phận: chỉ bộ phận đang dùng, thuộc toàn công ty hoặc đúng CLB đang chọn
     (backend chặn bộ phận CLB khác). Bộ phận cũ đã ngừng dùng vẫn giữ được.
     Đổi CLB mà bộ phận không còn hợp thì bỏ chọn.
   - CCCD (chỉ hiện khi `hienCccd`): khi sửa, ô để TRỐNG — không gõ gì là giữ
     nguyên số cũ (gửi undefined); gõ rồi xoá hết cũng là giữ nguyên. Muốn xoá
     số đã lưu thì tích "Xoá CCCD" (gửi ''). */

interface Props {
  defaultValue?: Partial<NhanVienInput>;
  locations: Location[];
  /** Danh mục bộ phận (cả đang dùng lẫn đã ngừng). */
  boPhan?: readonly BoPhan[];
  /** Hiện nhóm Bảo mật (CCCD). */
  hienCccd?: boolean;
  /** Đang sửa người đã có CCCD — hiện ô "Xoá CCCD" và 4 số cuối để nhận ra. */
  cccdCuoi4?: string;
  fieldErrors?: Record<string, string>;
  submitting?: boolean;
  /** Bỏ trống thì dùng "Lưu". */
  submitLabel?: string;
  onSubmit: (input: NhanVienInput) => void;
  onCancel: () => void;
  /** Báo màn cha form đang sửa dở — để Drawer hỏi "Bỏ thay đổi?" khi đóng. */
  onChuaLuu?: (chuaLuu: boolean) => void;
}

function Nhom({ tieuDe, children }: { tieuDe: string; children: ReactNode }) {
  return (
    <fieldset className="rounded-card border border-line p-3">
      <legend className="px-1 text-xs font-semibold uppercase tracking-wide text-muted">{tieuDe}</legend>
      <div className="grid gap-3 sm:grid-cols-2">{children}</div>
    </fieldset>
  );
}

export function NhanVienForm({
  defaultValue,
  locations,
  boPhan = [],
  hienCccd = false,
  cccdCuoi4,
  fieldErrors = {},
  submitting = false,
  submitLabel,
  onSubmit,
  onCancel,
  onChuaLuu,
}: Props) {
  const t = useT();
  const uid = useId();
  const [v, setV] = useState<NhanVienInput>({
    hoTen: defaultValue?.hoTen ?? '',
    soDienThoai: defaultValue?.soDienThoai ?? '',
    email: defaultValue?.email ?? '',
    locationId: defaultValue?.locationId ?? locations[0]?.id ?? '',
    ngayVaoLam: defaultValue?.ngayVaoLam ?? '',
    ghiChu: defaultValue?.ghiChu ?? '',
    gioiTinh: defaultValue?.gioiTinh,
    ngaySinh: defaultValue?.ngaySinh ?? '',
    diaChi: defaultValue?.diaChi ?? '',
    nguoiLienHeKhanCap: defaultValue?.nguoiLienHeKhanCap ?? '',
    sdtLienHeKhanCap: defaultValue?.sdtLienHeKhanCap ?? '',
    bietDanh: defaultValue?.bietDanh ?? '',
    boPhanId: defaultValue?.boPhanId ?? '',
    ngayOffMacDinh: defaultValue?.ngayOffMacDinh ?? undefined,
  });
  /* CCCD tách khỏi v: luôn bắt đầu trống, không bao giờ nạp số cũ vào form. */
  const [cccd, setCccd] = useState('');
  const [xoaCccd, setXoaCccd] = useState(false);
  const hienTai = { v, cccd, xoaCccd };
  const chuaLuu = useChuaLuu(hienTai, hienTai);
  useEffect(() => {
    onChuaLuu?.(chuaLuu);
  }, [chuaLuu, onChuaLuu]);
  useEffect(() => () => onChuaLuu?.(false), [onChuaLuu]);

  const boPhanCu = defaultValue?.boPhanId;
  const boPhanHop = (b: BoPhan, clb: string) =>
    (b.dangDung || b.id === boPhanCu) && (!b.locationId || b.locationId === clb);
  const dsBoPhan = boPhan.filter((b) => boPhanHop(b, v.locationId));

  function set<K extends keyof NhanVienInput>(key: K, value: NhanVienInput[K]) {
    setV((prev) => ({ ...prev, [key]: value }));
  }

  function doiClb(locationId: string) {
    setV((prev) => {
      const bp = boPhan.find((b) => b.id === prev.boPhanId);
      return { ...prev, locationId, boPhanId: bp && !boPhanHop(bp, locationId) ? '' : prev.boPhanId };
    });
  }

  function handleSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const soCccd = cccd.trim();
    onSubmit({
      hoTen: v.hoTen.trim(),
      soDienThoai: v.soDienThoai.trim(),
      email: v.email.trim(),
      locationId: v.locationId,
      ngayVaoLam: v.ngayVaoLam || undefined,
      ghiChu: v.ghiChu?.trim() || undefined,
      gioiTinh: v.gioiTinh || undefined,
      ngaySinh: v.ngaySinh || undefined,
      diaChi: v.diaChi?.trim() || undefined,
      nguoiLienHeKhanCap: v.nguoiLienHeKhanCap?.trim() || undefined,
      sdtLienHeKhanCap: v.sdtLienHeKhanCap?.trim() || undefined,
      bietDanh: v.bietDanh?.trim() || undefined,
      boPhanId: v.boPhanId || undefined,
      ngayOffMacDinh: v.ngayOffMacDinh,
      cccd: !hienCccd ? undefined : xoaCccd ? '' : soCccd || undefined,
    });
  }

  return (
    <form onSubmit={handleSubmit} className="space-y-4" noValidate>
      <Nhom tieuDe={t('nhanSu.ds.nhomLienHe')}>
        <FormField label={t('chung.hoTen')} htmlFor={`${uid}-hoTen`} error={fieldErrors.hoTen} required>
          <input
            id={`${uid}-hoTen`}
            className="field"
            value={v.hoTen}
            onChange={(e) => set('hoTen', e.target.value)}
            required
          />
        </FormField>
        <FormField label={t('nhanSu.ds.bietDanh')} htmlFor={`${uid}-bd`} error={fieldErrors.bietDanh}>
          <input
            id={`${uid}-bd`}
            className="field"
            value={v.bietDanh ?? ''}
            maxLength={100}
            onChange={(e) => set('bietDanh', e.target.value)}
          />
        </FormField>

        <FormField label={t('chung.soDienThoai')} htmlFor={`${uid}-sdt`} error={fieldErrors.soDienThoai} required>
          <input
            id={`${uid}-sdt`}
            className="field"
            inputMode="tel"
            value={v.soDienThoai}
            onChange={(e) => set('soDienThoai', e.target.value)}
            required
          />
        </FormField>
        <FormField
          label={t('chung.email')}
          htmlFor={`${uid}-email`}
          error={fieldErrors.email}
          hint={t('nhanVien.emailLaTaiKhoan')}
          required
        >
          <input
            id={`${uid}-email`}
            type="email"
            className="field"
            value={v.email}
            onChange={(e) => set('email', e.target.value)}
            required
          />
        </FormField>

        <FormField label={t('chung.cauLacBo')} htmlFor={`${uid}-clb`} error={fieldErrors.locationId} required>
          <select
            id={`${uid}-clb`}
            className="field"
            value={v.locationId}
            onChange={(e) => doiClb(e.target.value)}
            required
          >
            {locations.map((l) => (
              <option key={l.id} value={l.id}>
                {l.name}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('nhanSu.ds.boPhan')} htmlFor={`${uid}-bp`} error={fieldErrors.boPhanId}>
          <select
            id={`${uid}-bp`}
            className="field"
            value={v.boPhanId ?? ''}
            onChange={(e) => set('boPhanId', e.target.value)}
          >
            <option value="">—</option>
            {dsBoPhan.map((b) => (
              <option key={b.id} value={b.id}>
                {b.ten}
                {b.dangDung ? '' : ` (${t('nhanSu.ds.ngungDung')})`}
              </option>
            ))}
          </select>
        </FormField>

        <FormField label={t('nhanVien.ngayVaoLam')} htmlFor={`${uid}-nvl`} error={fieldErrors.ngayVaoLam}>
          <NgayInput
            id={`${uid}-nvl`}
            className="field"
            value={v.ngayVaoLam ?? ''}
            onChange={(e) => set('ngayVaoLam', e.target.value)}
          />
        </FormField>
        <FormField label={t('nhanSu.ds.offMacDinh')} htmlFor={`${uid}-off`} error={fieldErrors.ngayOffMacDinh}>
          <select
            id={`${uid}-off`}
            className="field"
            value={v.ngayOffMacDinh ?? ''}
            onChange={(e) => set('ngayOffMacDinh', e.target.value === '' ? undefined : Number(e.target.value))}
          >
            <option value="">—</option>
            {THU.map((d) => (
              <option key={d} value={d}>
                {t(thuKhoa(d))}
              </option>
            ))}
          </select>
        </FormField>
      </Nhom>

      <Nhom tieuDe={t('nhanSu.ds.nhomCaNhan')}>
        <FormField label={t('chung.gioiTinh')} htmlFor={`${uid}-gt`} error={fieldErrors.gioiTinh}>
          <select
            id={`${uid}-gt`}
            className="field"
            value={v.gioiTinh ?? ''}
            onChange={(e) => set('gioiTinh', (e.target.value || undefined) as GioiTinhNv | undefined)}
          >
            <option value="">—</option>
            {GIOI_TINH_NV_ORDER.map((g) => (
              <option key={g} value={g}>
                {t(`hoiVien.gioiTinh.${g}`)}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('chung.ngaySinh')} htmlFor={`${uid}-ns`} error={fieldErrors.ngaySinh}>
          <NgayInput
            id={`${uid}-ns`}
            className="field"
            value={v.ngaySinh ?? ''}
            onChange={(e) => set('ngaySinh', e.target.value)}
          />
        </FormField>

        <div className="sm:col-span-2">
          <FormField label={t('nhanVien.diaChi')} htmlFor={`${uid}-dc`} error={fieldErrors.diaChi}>
            <input
              id={`${uid}-dc`}
              className="field"
              value={v.diaChi ?? ''}
              onChange={(e) => set('diaChi', e.target.value)}
            />
          </FormField>
        </div>

        <FormField label={t('nhanVien.lienHeKhanCap')} htmlFor={`${uid}-lhkc`} error={fieldErrors.nguoiLienHeKhanCap}>
          <input
            id={`${uid}-lhkc`}
            className="field"
            value={v.nguoiLienHeKhanCap ?? ''}
            onChange={(e) => set('nguoiLienHeKhanCap', e.target.value)}
          />
        </FormField>
        <FormField label={t('nhanVien.sdtKhanCap')} htmlFor={`${uid}-sdtkc`} error={fieldErrors.sdtLienHeKhanCap}>
          <input
            id={`${uid}-sdtkc`}
            className="field"
            inputMode="tel"
            value={v.sdtLienHeKhanCap ?? ''}
            onChange={(e) => set('sdtLienHeKhanCap', e.target.value)}
          />
        </FormField>

        <div className="sm:col-span-2">
          <FormField label={t('chung.ghiChu')} htmlFor={`${uid}-gc`} error={fieldErrors.ghiChu}>
            <textarea
              id={`${uid}-gc`}
              className="field min-h-16"
              value={v.ghiChu ?? ''}
              onChange={(e) => set('ghiChu', e.target.value)}
            />
          </FormField>
        </div>
      </Nhom>

      {hienCccd ? (
        <Nhom tieuDe={t('nhanSu.ds.nhomBaoMat')}>
          <FormField
            label={t('nhanSu.ds.cccd')}
            htmlFor={`${uid}-cccd`}
            error={fieldErrors.cccd}
            hint={cccdCuoi4 ? t('nhanSu.ds.cccdGiuNguyen', { so: cccdCuoi4 }) : undefined}
          >
            <input
              id={`${uid}-cccd`}
              className="field tabular-nums"
              inputMode="numeric"
              autoComplete="off"
              maxLength={16}
              placeholder={t('nhanSu.ds.cccdGoiY')}
              value={cccd}
              disabled={xoaCccd}
              onChange={(e) => setCccd(e.target.value)}
            />
          </FormField>
          {cccdCuoi4 ? (
            <label className="flex items-center gap-2 self-end pb-2 text-sm text-ink">
              <input
                type="checkbox"
                className="h-4 w-4 accent-brand"
                checked={xoaCccd}
                onChange={(e) => setXoaCccd(e.target.checked)}
              />
              {t('nhanSu.ds.xoaCccd')}
            </label>
          ) : null}
        </Nhom>
      ) : null}

      <div className="sticky bottom-0 flex justify-end gap-2 border-t border-line bg-surface py-3">
        <Button type="button" variant="ghost" onClick={onCancel}>
          {t('action.huy')}
        </Button>
        <Button type="submit" disabled={submitting}>
          {submitting ? t('state.dangLuu') : (submitLabel ?? t('action.luu'))}
        </Button>
      </div>
    </form>
  );
}
