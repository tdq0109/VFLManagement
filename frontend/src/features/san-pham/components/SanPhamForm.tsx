'use client';

import { useEffect, useId, useRef, useState } from 'react';
import { useChuaLuu } from '@/lib/hooks/useChuaLuu';
import { useEnterChuyenO, useFocusODau } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { Button, FormField, MoneyInput, MultiSelect, NgayInput, NhomChon } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api/types';
import { money } from '@/lib/format';
import { giaGomVat, NGAY_MOI_BUOI_PT } from '../gia';
import {
  DICH_VU_VE_ORDER,
  LOAI_KHONG_HOP_DONG,
  THUE_SUAT_MAC_DINH,
  LOAI_HINH_KHOA,
  LOAI_HINH_ORDER,
  LOAI_SAN_PHAM_KHOA,
  LOAI_SAN_PHAM_ORDER,
  NHOM_PT_KHOA,
  NHOM_PT_ORDER,
  type CachTinhVe,
  type CauHinhVe,
  type DichVuVe,
  type LoaiHinhTap,
  type LoaiSanPham,
  type NhomPt,
  type SanPhamInput,
  type PhiDung,
  PHI_DUNG_ORDER,
  type TinhTuVe,
} from '../types';

/* Form thêm / sửa sản phẩm.

   Ô nhập đổi theo LOẠI THẺ, không hiện tất cả rồi để người dùng tự bỏ qua: thẻ
   hội viên cần kỳ hạn tháng và loại hình tập, gói PT cần số buổi và nhóm, hàng
   bán lẻ thì gần như không cần gì. Hiện đủ mọi ô cho mọi loại là cách nhanh
   nhất để có dữ liệu rác.

   Phí dịch vụ và vé trải nghiệm (đợt E) KHÔNG sinh gói: ẩn kỳ hạn / số buổi /
   số người của gói. Vé trải nghiệm có khối cấu hình riêng (dịch vụ, cách tính,
   số lần mỗi khách) và được phép giá 0đ.

   Giá nhập vào là giá niêm yết CHƯA VAT — giá bán duy nhất của sản phẩm, đúng
   như bảng giá chuẩn; số khách trả hiện ngay dưới ô để người nhập đối chiếu
   với tờ bảng giá in ra. */

interface Props {
  /* Nhận cả một SanPham: cấu hình vé đi kèm dưới dạng `ve`. */
  defaultValue?: Partial<SanPhamInput> & { ve?: CauHinhVe };
  /** Đang sửa sản phẩm có sẵn — cho chọn ngày áp dụng giá mới (PRD-02). */
  choLenLich?: boolean;
  locations: Location[];
  fieldErrors?: Record<string, string>;
  submitting?: boolean;
  /** Bỏ trống thì dùng "Lưu". */
  submitLabel?: string;
  onSubmit: (input: SanPhamInput) => void;
  /** Báo màn cha form đang sửa dở (để Drawer hỏi "Bỏ thay đổi?" khi đóng). */
  onChuaLuu?: (chuaLuu: boolean) => void;
  onCancel: () => void;
}

export function SanPhamForm({
  defaultValue,
  choLenLich = false,
  locations,
  fieldErrors = {},
  submitting = false,
  submitLabel,
  onSubmit,
  onChuaLuu,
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
    loaiHinh: defaultValue?.loaiHinh ?? 'gym-class',
    nhomPt: defaultValue?.nhomPt ?? 'pt-1-1',
    soThang: defaultValue?.soThang,
    thoiHanNgay: defaultValue?.thoiHanNgay,
    soBuoi: defaultValue?.soBuoi,
    soNguoi: defaultValue?.soNguoi,
    gioiHanMoiNguoi: defaultValue?.gioiHanMoiNguoi,
    thuToiThieuPhanTram: defaultValue?.thuToiThieuPhanTram ?? 100,
    activationMode: defaultValue?.activationMinAmount != null ? 'amount' : 'percent',
    activationMinAmount: defaultValue?.activationMinAmount ?? undefined,
    locationIds: defaultValue?.locationIds ?? [],
    canHopDong: defaultValue?.canHopDong,
    phiDung: defaultValue?.phiDung,
    hieuLucTu: '',
    veDichVu: defaultValue?.ve?.dichVu ?? 'mbs',
    veCachTinh: defaultValue?.ve?.cachTinh ?? 'theo-buoi',
    veSoBuoi: defaultValue?.ve?.soBuoi ?? 1,
    veSoNgay: defaultValue?.ve?.soNgay ?? 7,
    veTinhTu: defaultValue?.ve?.tinhTu ?? 'ngay-cap',
    veHanDung: defaultValue?.ve?.hanDung,
  });

  function set<K extends keyof SanPhamInput>(key: K, value: SanPhamInput[K]) {
    setV((prev) => ({ ...prev, [key]: value }));
  }

  const laMbs = v.loai === 'mbs';
  const laPt = v.loai === 'pt';
  const laVe = v.loai === 've-trai-nghiem';
  const khongSinhGoi = LOAI_KHONG_HOP_DONG.includes(v.loai);
  /* BR-51: MBS / PT mặc định cần hợp đồng; bán lẻ mặc định không. */
  const canHopDong = v.canHopDong ?? (laMbs || laPt);
  const veTheoBuoi = v.veCachTinh === 'theo-buoi';
  /** Gói PT: hạn dùng = số buổi × 4 ngày (backend `HanDungGoi`). */
  const hanDungPt = (v.soBuoi ?? 0) > 0 ? (v.soBuoi ?? 0) * NGAY_MOI_BUOI_PT : 0;

  function handleSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    onSubmit({
      ten: v.ten.trim(),
      loai: v.loai,
      moTa: v.moTa?.trim() || undefined,
      giaNiemYet: v.giaNiemYet,
      thueSuat: v.thueSuat,
      /* Chỉ gửi trường thuộc về loại đang chọn: đổi từ MBS sang Bán lẻ mà vẫn
         gửi kèm `soThang` là sinh ra thẻ hội viên đội lốt vé ngày. */
      loaiHinh: laMbs ? v.loaiHinh : undefined,
      nhomPt: laPt ? v.nhomPt : undefined,
      /* Hạn dùng: gói hội viên tính theo THÁNG (soThang → durationMonths); gói PT tính theo SỐ BUỔI —
         mỗi buổi 4 ngày (backend tự ghi durationDays = số buổi × 4, không nhận tháng); bán lẻ (vé ngày,
         combo…) theo ngày. Hợp đồng lấy đúng số này làm mốc tự tính ngày kết thúc. */
      soThang: laMbs ? v.soThang : laPt ? 0 : undefined,
      soBuoi: laMbs || khongSinhGoi ? undefined : v.soBuoi,
      thoiHanNgay: khongSinhGoi ? undefined : laMbs ? 0 : laPt ? hanDungPt : v.thoiHanNgay,
      soNguoi: laMbs ? v.soNguoi : undefined,
      gioiHanMoiNguoi: v.gioiHanMoiNguoi,
      /* S-15: either a minimum amount or a percentage; the backend clears the other one. */
      activationMode: khongSinhGoi ? undefined : v.activationMode,
      thuToiThieuPhanTram: khongSinhGoi || v.activationMode === 'amount' ? undefined : v.thuToiThieuPhanTram,
      activationMinAmount: khongSinhGoi || v.activationMode !== 'amount' ? undefined : v.activationMinAmount,
      locationIds: v.locationIds && v.locationIds.length > 0 ? v.locationIds : undefined,
      canHopDong: khongSinhGoi ? false : canHopDong,
      phiDung: v.loai === 'phi-dich-vu' ? v.phiDung : undefined,
      hieuLucTu: choLenLich && v.hieuLucTu ? v.hieuLucTu : undefined,
      ...(laVe
        ? {
            veDichVu: v.veDichVu,
            veCachTinh: v.veCachTinh,
            veSoBuoi: veTheoBuoi ? v.veSoBuoi : undefined,
            veSoNgay: veTheoBuoi ? undefined : v.veSoNgay,
            veTinhTu: veTheoBuoi ? undefined : v.veTinhTu,
            veHanDung: v.veHanDung,
          }
        : {}),
    });
  }

  /* CHUAN_UI §4: Enter chuyển ô, con trỏ vào ô đầu, lỗi máy chủ → về ô lỗi đầu, báo đang sửa dở. */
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
            laVe && v.giaNiemYet === 0
              ? t('sanPham.ve.mienPhiGoiY')
              : t('sanPham.khachTraLa', { soTien: money(giaGomVat(v.giaNiemYet, v.thueSuat ?? 0)) })
          }
          required={!laVe}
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

      {laVe ? (
        <fieldset className="space-y-3 rounded-card border border-line p-3">
          <legend className="px-1 text-xs font-semibold text-muted">{t('sanPham.ve.cauHinh')}</legend>
          <div className="grid grid-cols-2 gap-3">
            <FormField label={t('sanPham.ve.dichVu')} htmlFor={`${uid}-vdv`} error={fieldErrors.veDichVu} required>
              <select
                id={`${uid}-vdv`}
                className="field"
                value={v.veDichVu}
                onChange={(e) => set('veDichVu', e.target.value as DichVuVe)}
              >
                {DICH_VU_VE_ORDER.map((d) => (
                  <option key={d} value={d}>
                    {t(`sanPham.ve.dichVu.${d}`)}
                  </option>
                ))}
              </select>
            </FormField>
            <FormField
              label={t('sanPham.ve.cachTinh')}
              htmlFor={`${uid}-vct`}
              error={fieldErrors.veCachTinh}
              required
            >
              <select
                id={`${uid}-vct`}
                className="field"
                value={v.veCachTinh}
                onChange={(e) => set('veCachTinh', e.target.value as CachTinhVe)}
              >
                <option value="theo-buoi">{t('sanPham.ve.theoBuoi')}</option>
                <option value="theo-ngay">{t('sanPham.ve.theoNgay')}</option>
              </select>
            </FormField>
          </div>

          <div className="grid grid-cols-2 gap-3">
            {veTheoBuoi ? (
              <FormField label={t('sanPham.ve.soBuoi')} htmlFor={`${uid}-vsb`} error={fieldErrors.veSoBuoi} required>
                <input
                  id={`${uid}-vsb`}
                  type="number"
                  min={1}
                  className="field"
                  value={v.veSoBuoi ?? ''}
                  onChange={(e) => set('veSoBuoi', e.target.value ? Number(e.target.value) : undefined)}
                />
              </FormField>
            ) : (
              <>
                <FormField
                  label={t('sanPham.ve.soNgay')}
                  htmlFor={`${uid}-vsn`}
                  error={fieldErrors.veSoNgay}
                  required
                >
                  <input
                    id={`${uid}-vsn`}
                    type="number"
                    min={1}
                    className="field"
                    value={v.veSoNgay ?? ''}
                    onChange={(e) => set('veSoNgay', e.target.value ? Number(e.target.value) : undefined)}
                  />
                </FormField>
                <FormField label={t('sanPham.ve.tinhTu')} htmlFor={`${uid}-vtt`} error={fieldErrors.veTinhTu}>
                  <select
                    id={`${uid}-vtt`}
                    className="field"
                    value={v.veTinhTu}
                    onChange={(e) => set('veTinhTu', e.target.value as TinhTuVe)}
                  >
                    <option value="ngay-cap">{t('sanPham.ve.tuNgayCap')}</option>
                    <option value="lan-dau">{t('sanPham.ve.tuLanDau')}</option>
                  </select>
                </FormField>
              </>
            )}
          </div>

          <div className="grid grid-cols-2 gap-3">
            {veTheoBuoi || v.veTinhTu === 'lan-dau' ? (
              <FormField
                label={t('sanPham.ve.hanDung')}
                htmlFor={`${uid}-vhd`}
                error={fieldErrors.veHanDung}
                hint={t('sanPham.ve.hanDungGoiY')}
              >
                <input
                  id={`${uid}-vhd`}
                  type="number"
                  min={1}
                  className="field"
                  placeholder="30"
                  value={v.veHanDung ?? ''}
                  onChange={(e) => set('veHanDung', e.target.value ? Number(e.target.value) : undefined)}
                />
              </FormField>
            ) : null}
            <FormField
              label={t('sanPham.ve.soLanMoiKhach')}
              htmlFor={`${uid}-vsl`}
              error={fieldErrors.gioiHanMoiNguoi}
              hint={t('sanPham.ve.soLanMoiKhachGoiY')}
            >
              <input
                id={`${uid}-vsl`}
                type="number"
                min={1}
                className="field"
                placeholder="1"
                value={v.gioiHanMoiNguoi ?? ''}
                onChange={(e) =>
                  set('gioiHanMoiNguoi', e.target.value ? Number(e.target.value) : undefined)
                }
              />
            </FormField>
          </div>
        </fieldset>
      ) : null}

      {!khongSinhGoi ? (
        <div className="grid grid-cols-2 gap-3">
          {laMbs ? null : (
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

          {laPt ? (
            <FormField label={t('sanPham.hanDung')} htmlFor={`${uid}-han-pt`} hint={t('sanPham.hanDungPtGoiY')}>
              <p id={`${uid}-han-pt`} className="field flex items-center bg-surface text-muted">
                {hanDungPt > 0
                  ? t('sanPham.hanDungPtGiaTri', { buoi: v.soBuoi ?? 0, ngay: hanDungPt })
                  : t('sanPham.hanDungPtChuaCo')}
              </p>
            </FormField>
          ) : laMbs ? (
            <FormField
              label={t('sanPham.hanDungThang')}
              htmlFor={`${uid}-thang`}
              error={fieldErrors.soThang ?? fieldErrors.thoiHanNgay}
              hint={t('sanPham.hanDungThangGoiY')}
            >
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
          )}
        </div>
      ) : null}

      {!khongSinhGoi ? (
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

          {/* 03/11 — đặt cọc / trả góp; S-15: by minimum amount (giá sàn) or percentage. Paying this much lets the
              contract be issued, signed and activated; the rest is scheduled on the contract. */}
          <FormField label={t('sanPham.thuToiThieu')} error={fieldErrors.activationMode}>
            <NhomChon
              aria-label={t('sanPham.thuToiThieu')}
              value={v.activationMode ?? 'percent'}
              onChange={(mode) => set('activationMode', mode)}
              options={[
                { value: 'percent', label: t('sanPham.nguong.phanTram') },
                { value: 'amount', label: t('sanPham.nguong.soTien') },
              ]}
            />
          </FormField>
          {v.activationMode === 'amount' ? (
            <FormField
              label={t('sanPham.nguong.nhanSoTien')}
              htmlFor={`${uid}-ttt`}
              error={fieldErrors.activationMinAmount}
              hint={t('sanPham.nguong.goiYSoTien')}
            >
              <MoneyInput
                id={`${uid}-ttt`}
                value={v.activationMinAmount ?? null}
                onValueChange={(n) => set('activationMinAmount', n)}
              />
            </FormField>
          ) : (
            <FormField
              label={t('sanPham.nguong.nhanPhanTram')}
              htmlFor={`${uid}-ttt`}
              error={fieldErrors.thuToiThieuPhanTram}
              hint={t('sanPham.thuToiThieuGoiY')}
            >
              <input
                id={`${uid}-ttt`}
                type="number"
                min={0}
                max={100}
                className="field"
                value={v.thuToiThieuPhanTram ?? ''}
                onChange={(e) =>
                  set('thuToiThieuPhanTram', e.target.value === '' ? undefined : Number(e.target.value))
                }
              />
            </FormField>
          )}
        </div>
      ) : null}

      {v.loai === 'phi-dich-vu' ? (
        <FormField
          label={t('sanPham.phiDung.nhan')}
          htmlFor={`${uid}-pd`}
          error={fieldErrors.phiDung}
          hint={t('sanPham.phiDung.goiY')}
        >
          <select
            id={`${uid}-pd`}
            className="field"
            value={v.phiDung ?? ''}
            onChange={(e) => set('phiDung', (e.target.value || undefined) as PhiDung | undefined)}
          >
            <option value="">{t('sanPham.phiDung.khong')}</option>
            {PHI_DUNG_ORDER.map((p) => (
              <option key={p} value={p}>
                {t(`sanPham.phiDung.${p}`)}
              </option>
            ))}
          </select>
        </FormField>
      ) : null}

      {khongSinhGoi ? (
        <p className="text-xs text-muted">{t('sanPham.khongCanHopDong')}</p>
      ) : (
        <label className="flex items-start gap-2 text-sm text-ink">
          <input
            type="checkbox"
            className="mt-0.5"
            checked={canHopDong}
            onChange={(e) => set('canHopDong', e.target.checked)}
          />
          <span>
            {t('sanPham.canHopDong')}
            <span className="block text-xs text-muted">{t('sanPham.canHopDongGoiY')}</span>
          </span>
        </label>
      )}

      {choLenLich ? (
        <FormField
          label={t('sanPham.phienBan.apDungTu')}
          htmlFor={`${uid}-hl`}
          error={fieldErrors.hieuLucTu}
          hint={t('sanPham.phienBan.apDungTuGoiY')}
        >
          <NgayInput
            id={`${uid}-hl`}
            className="field"
            value={v.hieuLucTu ?? ''}
            onChange={(e) => set('hieuLucTu', e.target.value)}
          />
        </FormField>
      ) : null}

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
