'use client';

import { useId, useState } from 'react';
import { Button, FormField, MoneyInput, MultiSelect } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api/types';
import { money } from '@/lib/format';
import { giaGomVat } from '../gia';
import {
  THUE_SUAT_MAC_DINH,
  LOAI_HINH_KHOA,
  LOAI_HINH_ORDER,
  LOAI_SAN_PHAM_KHOA,
  LOAI_SAN_PHAM_ORDER,
  NHOM_PT_KHOA,
  NHOM_PT_ORDER,
  type LoaiHinhTap,
  type LoaiSanPham,
  type NhomPt,
  type SanPhamInput,
} from '../types';

/* Form thêm / sửa sản phẩm. Giá sàn không ở đây — nó có khối riêng
   (GiaSanPanel) vì chỉ Giám đốc trở lên đặt được.

   Ô nhập đổi theo LOẠI THẺ, không hiện tất cả rồi để người dùng tự bỏ qua: thẻ
   hội viên cần kỳ hạn tháng và loại hình tập, gói PT cần số buổi và nhóm, hàng
   bán lẻ thì gần như không cần gì. Hiện đủ mọi ô cho mọi loại là cách nhanh
   nhất để có dữ liệu rác.

   Giá nhập vào là giá CHƯA VAT, đúng như bảng giá chuẩn; số khách trả hiện ngay
   dưới ô để người nhập đối chiếu với tờ bảng giá in ra. */

interface Props {
  defaultValue?: Partial<SanPhamInput>;
  /** Giá sàn hiện tại, chỉ để cảnh báo khi nhập giá niêm yết thấp hơn. */
  giaSanHienTai?: number;
  locations: Location[];
  fieldErrors?: Record<string, string>;
  submitting?: boolean;
  /** Bỏ trống thì dùng "Lưu". */
  submitLabel?: string;
  onSubmit: (input: SanPhamInput) => void;
  onCancel: () => void;
}

export function SanPhamForm({
  defaultValue,
  giaSanHienTai,
  locations,
  fieldErrors = {},
  submitting = false,
  submitLabel,
  onSubmit,
  onCancel,
}: Props) {
  const t = useT();
  const uid = useId();
  const [v, setV] = useState<SanPhamInput>({
    ten: defaultValue?.ten ?? '',
    loai: defaultValue?.loai ?? 'mbs',
    moTa: defaultValue?.moTa ?? '',
    giaNiemYet: defaultValue?.giaNiemYet ?? 0,
    thueSuat: defaultValue?.thueSuat ?? THUE_SUAT_MAC_DINH,
    uuDaiToiDa: defaultValue?.uuDaiToiDa,
    loaiHinh: defaultValue?.loaiHinh ?? 'gym-class',
    nhomPt: defaultValue?.nhomPt ?? 'pt-1-1',
    soThang: defaultValue?.soThang,
    thoiHanNgay: defaultValue?.thoiHanNgay,
    soBuoi: defaultValue?.soBuoi,
    soNguoi: defaultValue?.soNguoi,
    gioiHanMoiNguoi: defaultValue?.gioiHanMoiNguoi,
    locationIds: defaultValue?.locationIds ?? [],
  });

  function set<K extends keyof SanPhamInput>(key: K, value: SanPhamInput[K]) {
    setV((prev) => ({ ...prev, [key]: value }));
  }

  const laMbs = v.loai === 'mbs';
  const laPt = v.loai === 'pt';

  /* Cảnh báo tại chỗ: hạ giá niêm yết xuống dưới giá sàn thì không bán được.
     Chỉ nhắc, không chặn — backend mới là nơi quyết. */
  const duoiGiaSan =
    giaSanHienTai !== undefined && v.giaNiemYet > 0 && v.giaNiemYet < giaSanHienTai;

  function handleSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    onSubmit({
      ten: v.ten.trim(),
      loai: v.loai,
      moTa: v.moTa?.trim() || undefined,
      giaNiemYet: v.giaNiemYet,
      thueSuat: v.thueSuat,
      uuDaiToiDa: v.uuDaiToiDa || undefined,
      /* Chỉ gửi trường thuộc về loại đang chọn: đổi từ MBS sang Bán lẻ mà vẫn
         gửi kèm `soThang` là sinh ra thẻ hội viên đội lốt vé ngày. */
      loaiHinh: laMbs ? v.loaiHinh : undefined,
      nhomPt: laPt ? v.nhomPt : undefined,
      soThang: laMbs ? v.soThang : undefined,
      soBuoi: laMbs ? undefined : v.soBuoi,
      thoiHanNgay: v.thoiHanNgay,
      soNguoi: laMbs ? v.soNguoi : undefined,
      gioiHanMoiNguoi: v.gioiHanMoiNguoi,
      locationIds: v.locationIds && v.locationIds.length > 0 ? v.locationIds : undefined,
    });
  }

  return (
    <form onSubmit={handleSubmit} className="space-y-4" noValidate>
      <FormField
        label={t('sanPham.tenSanPham')}
        htmlFor={`${uid}-ten`}
        error={fieldErrors.ten}
        required
      >
        <input
          id={`${uid}-ten`}
          className="field"
          value={v.ten}
          onChange={(e) => set('ten', e.target.value)}
          required
        />
      </FormField>

      <div className="grid grid-cols-2 gap-3">
        <FormField label={t('sanPham.loaiThe')} htmlFor={`${uid}-loai`} error={fieldErrors.loai} required>
          <select
            id={`${uid}-loai`}
            className="field"
            value={v.loai}
            onChange={(e) => set('loai', e.target.value as LoaiSanPham)}
          >
            {LOAI_SAN_PHAM_ORDER.map((l) => (
              <option key={l} value={l}>
                {t(LOAI_SAN_PHAM_KHOA[l])}
              </option>
            ))}
          </select>
        </FormField>

        {laMbs ? (
          <FormField label={t('sanPham.loaiHinh.nhan')} htmlFor={`${uid}-lh`} error={fieldErrors.loaiHinh}>
            <select
              id={`${uid}-lh`}
              className="field"
              value={v.loaiHinh ?? 'gym-class'}
              onChange={(e) => set('loaiHinh', e.target.value as LoaiHinhTap)}
            >
              {LOAI_HINH_ORDER.map((l) => (
                <option key={l} value={l}>
                  {t(LOAI_HINH_KHOA[l])}
                </option>
              ))}
            </select>
          </FormField>
        ) : null}

        {laPt ? (
          <FormField label={t('sanPham.nhomPt.nhan')} htmlFor={`${uid}-npt`} error={fieldErrors.nhomPt}>
            <select
              id={`${uid}-npt`}
              className="field"
              value={v.nhomPt ?? 'pt-1-1'}
              onChange={(e) => set('nhomPt', e.target.value as NhomPt)}
            >
              {NHOM_PT_ORDER.map((n) => (
                <option key={n} value={n}>
                  {t(NHOM_PT_KHOA[n])}
                </option>
              ))}
            </select>
          </FormField>
        ) : null}
      </div>

      <div className="grid grid-cols-2 gap-3">
        <FormField
          label={t('sanPham.giaNiemYetChuaVat')}
          htmlFor={`${uid}-gia`}
          error={fieldErrors.giaNiemYet}
          hint={
            duoiGiaSan
              ? undefined
              : t('sanPham.khachTraLa', {
                  soTien: money(giaGomVat(v.giaNiemYet, v.thueSuat ?? 0)),
                })
          }
          required
        >
          <MoneyInput
            id={`${uid}-gia`}
            value={v.giaNiemYet}
            onValueChange={(n) => set('giaNiemYet', n)}
          />
        </FormField>

        <FormField label={t('sanPham.thueSuat')} htmlFor={`${uid}-thue`} error={fieldErrors.thueSuat}>
          <select
            id={`${uid}-thue`}
            className="field"
            value={String(v.thueSuat ?? 0)}
            onChange={(e) => set('thueSuat', Number(e.target.value))}
          >
            <option value="0.08">{t('sanPham.vatTamPhanTram')}</option>
            <option value="0">{t('sanPham.khongChiuThue')}</option>
          </select>
        </FormField>
      </div>

      {duoiGiaSan ? (
        <p className="rounded-control bg-pill-warn-bg px-3 py-2 text-xs text-pill-warn-fg">
          {t('sanPham.duoiGiaSanCanhBao', { soTien: money(giaSanHienTai ?? 0) })}
        </p>
      ) : null}

      <FormField
        label={t('sanPham.uuDaiToiDa')}
        htmlFor={`${uid}-uu`}
        error={fieldErrors.uuDaiToiDa}
        hint={t('sanPham.uuDaiToiDaGoiY')}
      >
        <div className="flex items-center gap-2">
          <input
            id={`${uid}-uu`}
            type="number"
            min={0}
            max={100}
            className="field w-28 text-right tabular-nums"
            value={v.uuDaiToiDa !== undefined ? Math.round(v.uuDaiToiDa * 100) : ''}
            onChange={(e) =>
              set('uuDaiToiDa', e.target.value ? Number(e.target.value) / 100 : undefined)
            }
          />
          <span className="text-sm text-muted">%</span>
        </div>
      </FormField>

      <div className="grid grid-cols-2 gap-3">
        {laMbs ? (
          <FormField label={t('sanPham.soThang')} htmlFor={`${uid}-thang`} error={fieldErrors.soThang}>
            <input
              id={`${uid}-thang`}
              type="number"
              min={0}
              className="field"
              value={v.soThang ?? ''}
              onChange={(e) => set('soThang', e.target.value ? Number(e.target.value) : undefined)}
            />
          </FormField>
        ) : (
          <FormField label={t('sanPham.soBuoi')} htmlFor={`${uid}-buoi`} error={fieldErrors.soBuoi}>
            <input
              id={`${uid}-buoi`}
              type="number"
              min={0}
              className="field"
              value={v.soBuoi ?? ''}
              onChange={(e) => set('soBuoi', e.target.value ? Number(e.target.value) : undefined)}
            />
          </FormField>
        )}

        <FormField label={t('sanPham.hanDung')} htmlFor={`${uid}-han`} error={fieldErrors.thoiHanNgay}>
          <input
            id={`${uid}-han`}
            type="number"
            min={0}
            className="field"
            value={v.thoiHanNgay ?? ''}
            onChange={(e) => set('thoiHanNgay', e.target.value ? Number(e.target.value) : undefined)}
          />
        </FormField>
      </div>

      <div className="grid grid-cols-2 gap-3">
        {laMbs ? (
          <FormField
            label={t('sanPham.soNguoi')}
            htmlFor={`${uid}-nguoi`}
            error={fieldErrors.soNguoi}
            hint={t('sanPham.soNguoiGoiY')}
          >
            <input
              id={`${uid}-nguoi`}
              type="number"
              min={1}
              className="field"
              value={v.soNguoi ?? ''}
              onChange={(e) => set('soNguoi', e.target.value ? Number(e.target.value) : undefined)}
            />
          </FormField>
        ) : null}

        <FormField
          label={t('sanPham.gioiHanMua')}
          htmlFor={`${uid}-gh`}
          error={fieldErrors.gioiHanMoiNguoi}
          hint={t('sanPham.gioiHanMuaGoiY')}
        >
          <input
            id={`${uid}-gh`}
            type="number"
            min={0}
            className="field"
            value={v.gioiHanMoiNguoi ?? ''}
            onChange={(e) =>
              set('gioiHanMoiNguoi', e.target.value ? Number(e.target.value) : undefined)
            }
          />
        </FormField>
      </div>

      <FormField
        label={t('chung.cauLacBo')}
        error={fieldErrors.locationIds}
        hint={t('sanPham.boTrongMoiClb')}
      >
        {/* TÍCH CHỌN, không phải chọn một: bảng giá thật có thẻ dùng chung ba
            CLB, mô hình một-CLB buộc phải tách thành ba sản phẩm rời. */}
        <MultiSelect<string>
          nhan={t('chung.cauLacBo')}
          nhanTatCa={t('chung.moiClb')}
          muc={locations.map((l) => ({ giaTri: l.id, nhan: l.name, phu: l.shortName }))}
          giaTri={v.locationIds ?? []}
          onChange={(ids) => set('locationIds', ids)}
        />
      </FormField>

      <FormField label={t('chung.moTa')} htmlFor={`${uid}-mota`} error={fieldErrors.moTa}>
        <textarea
          id={`${uid}-mota`}
          className="field min-h-20"
          value={v.moTa ?? ''}
          onChange={(e) => set('moTa', e.target.value)}
        />
      </FormField>

      <div className="flex justify-end gap-2 pt-2">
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
