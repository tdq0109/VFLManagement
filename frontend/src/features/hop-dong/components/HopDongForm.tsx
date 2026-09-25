'use client';

import { useId, useMemo, useState, type FormEvent } from 'react';
import { Button, FormField } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import type { KhachHang } from '@/features/khach-hang/types';
import type { KhuyenMai, SanPham } from '@/features/san-pham';
import { ApiError } from '@/lib/api';
import type { Location } from '@/lib/api/types';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { useT } from '@/components/shell/NgonNguProvider';
import type { DongHopDong, HopDong, HopDongInput, KhuyenMaiApDung } from '../types';
import { inputPreview, usePreviewGia } from '../hooks/usePreviewGia';
import { LOAI_HOP_DONG, type LoaiHopDong } from '../giaHopDong';
import { BangGiaBackend, BangPhanBoDong } from './BangGiaBackend';
import { DongSanPham } from './DongSanPham';
import { NguonGiamPanel, type ChonNguonGiam } from './NguonGiamPanel';

/* Form lập / sửa báo giá. Chỉ dùng khi hợp đồng còn ở bước bao-gia, sau đó nó
   là chứng từ và chỉ đi theo máy trạng thái. Mọi danh sách do màn truyền vào. */

interface Props {
  defaultValue?: HopDong;
  hoiVienSearch: string;
  onHoiVienSearchChange: (value: string) => void;
  /**
   * KHÁCH HÀNG để chọn, không phải hồ sơ hội viên.
   *
   * Hồ sơ hội viên là kết quả của hợp đồng; đòi nó trước khi lập hợp đồng khiến khách mới
   * không mua được gì (F-02).
   */
  khachHangOptions: KhachHang[];
  sanPham: SanPham[];
  khuyenMai: KhuyenMai[];
  locations: Location[];
  fieldErrors?: Record<string, string>;
  /**
   * Lỗi của chính lệnh lưu.
   *
   * `fieldErrors` chỉ hiện được ở những ô mà form có dựng. Backend từ chối theo khoá như
   * `items[0].productVersionId` (ví dụ: phiên bản giá hết hiệu lực) — không ô nào mang tên đó,
   * nên lỗi rơi vào khoảng không và người dùng chỉ thấy nút bấm không phản hồi (kiểm thử
   * 24/09). Nhận cả lỗi thô để hiện những gì không gắn được vào ô.
   */
  loiLuu?: unknown;
  submitting?: boolean;
  /** Bỏ trống thì dùng "Lưu báo giá". */
  submitLabel?: string;
  onSubmit: (input: HopDongInput) => void;
  onCancel: () => void;
}

function apDung(km: KhuyenMai): KhuyenMaiApDung {
  return { id: km.id, ma: km.ma, ten: km.ten, loaiGiam: km.loaiGiam, giaTri: km.giaTri };
}

export function HopDongForm({
  defaultValue,
  hoiVienSearch,
  onHoiVienSearchChange,
  khachHangOptions,
  sanPham,
  khuyenMai,
  locations,
  fieldErrors = {},
  loiLuu,
  submitting = false,
  submitLabel,
  onSubmit,
  onCancel,
}: Props) {
  const t = useT();
  const user = useSession();
  const uid = useId();

  /* Những ô mà form THẬT SỰ dựng. Lỗi theo khoá khác các tên này không có chỗ hiện, nên gom
     xuống khối cảnh báo chung thay vì để rơi mất. */
  const O_CO_TREN_FORM = ['hoiVienId', 'locationId', 'ngayBatDau', 'ngayKetThuc', 'ghiChu'];

  /* Bóc một lỗi backend thành các dòng đọc được.
  
     Dùng chung cho cả lỗi LƯU lẫn lỗi PREVIEW. Bản trước chỉ xử lý lỗi lưu, còn khối preview
     vẫn lấy mỗi `error.message` — nên "Phiên bản giá đã hết hiệu lực" (nằm trong
     `fieldErrors['lines[0]']`) không bao giờ hiện, người dùng chỉ thấy một câu chung chung. */
  function docLoi(loi: unknown): string[] {
    const ra: string[] = [];
    if (loi instanceof ApiError) {
      for (const [khoa, thongDiep] of Object.entries(loi.fieldErrors)) {
        if (!O_CO_TREN_FORM.includes(khoa)) ra.push(thongDiep);
      }
      /* Câu tổng chỉ thêm khi KHÔNG có lỗi theo trường: "Validation failed" đứng cạnh
         "Phiên bản giá đã hết hiệu lực" chỉ làm loãng câu có ích. */
      if (ra.length === 0) {
        const chinh = loi.khoaThongDiep ? t(loi.khoaThongDiep, { ma: loi.status }) : loi.message;
        if (chinh) ra.push(chinh);
      }
    } else if (loi instanceof Error) {
      ra.push(loi.message);
    }
    return Array.from(new Set(ra));
  }

  const loiChung = docLoi(loiLuu);
  const [khachHangId, setKhachHangId] = useState(defaultValue?.customerId ?? '');
  const [loaiHopDong, setLoaiHopDong] = useState<LoaiHopDong>(
    defaultValue?.loaiHopDong ?? 'new',
  );
  const [locationId, setLocationId] = useState(
    defaultValue?.locationId ?? locations[0]?.id ?? '',
  );
  const [dong, setDong] = useState<DongHopDong[]>(defaultValue?.dong ?? []);
  const [gia, setGia] = useState<ChonNguonGiam>(() => {
    if (defaultValue?.discountSource === 'manual') {
      return {
        nguon: 'manual',
        soTienGiam: defaultValue.manualAmount,
        lyDoGiam: defaultValue.manualReason,
      };
    }
    const promotionId = defaultValue?.promotionId ?? defaultValue?.khuyenMai?.id;
    return promotionId ? { nguon: 'program', khuyenMaiId: promotionId } : { nguon: 'none' };
  });
  const [ngayBatDau, setNgayBatDau] = useState(defaultValue?.ngayBatDau ?? '');
  const [ngayKetThuc, setNgayKetThuc] = useState(defaultValue?.ngayKetThuc ?? '');
  const [ghiChu, setGhiChu] = useState(defaultValue?.ghiChu ?? '');

  const kmChon = khuyenMai.find((k) => k.id === gia.khuyenMaiId);
  const km = kmChon
    ? apDung(kmChon)
    : defaultValue?.khuyenMai?.id === gia.khuyenMaiId
      ? defaultValue?.khuyenMai
      : undefined;

  const previewInput = useMemo(() => {
    const lines = dong.flatMap((d) => {
      const phienBanId = d.phienBanId ?? sanPham.find((sp) => sp.id === d.sanPhamId)?.phienBanId;
      return phienBanId
        ? [{ productVersionId: phienBanId, quantity: d.soLuong, unitPriceGross: String(d.donGia) }]
        : [];
    });
    if (lines.length !== dong.length) return null;
    return inputPreview({
      branchId: locationId,
      /* Loại hợp đồng phải đi CẢ vào preview: nó lọc phạm vi chương trình (D10), nên preview
         không biết loại sẽ tính ra một tổng khác với lệnh lưu và digest lệch. */
      contractType: loaiHopDong,
      lines,
      discountSource: gia.nguon,
      promotionId: gia.khuyenMaiId,
      manualAmount: gia.soTienGiam,
      manualReason: gia.lyDoGiam,
    });
  }, [dong, gia, locationId, loaiHopDong, sanPham]);
  const preview = usePreviewGia(previewInput);
  /* Khai sau `preview` — nó đọc `preview.error`. */
  const loiPreview = preview.isError ? docLoi(preview.error) : [];

  /* Khách đã chọn có thể không nằm trong kết quả tìm hiện tại (sửa hợp đồng cũ) — giữ lại một
     dòng để select không nhảy về rỗng. */
  const dsKhach: { id: string; hoTen: string; soDienThoai: string | null }[] =
    defaultValue?.customerId
    && !khachHangOptions.some((k) => k.id === defaultValue.customerId)
      ? [
          {
            id: defaultValue.customerId,
            hoTen: defaultValue.hoiVienTen,
            soDienThoai: defaultValue.hoiVienSdt ?? null,
          },
          ...khachHangOptions,
        ]
      : khachHangOptions;

  const ngaySai = ngayBatDau !== '' && ngayKetThuc !== '' && ngayBatDau > ngayKetThuc;

  function handleSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    onSubmit({
      /* Đơn hàng gắn vào KHÁCH HÀNG. Form chọn thẳng khách, không đi qua hồ sơ hội viên —
         hồ sơ ấy là kết quả của hợp đồng, không phải điều kiện của nó. */
      customerId: khachHangId,
      hoiVienId: defaultValue?.hoiVienId,
      locationId,
      loaiHopDong,
      dong,
      khuyenMai: gia.nguon === 'program' ? km : undefined,
      discountSource: gia.nguon,
      promotionId: gia.nguon === 'program' ? gia.khuyenMaiId : undefined,
      manualAmount: gia.nguon === 'manual' ? gia.soTienGiam : undefined,
      manualReason: gia.nguon === 'manual' ? gia.lyDoGiam?.trim() : undefined,
      quoteDigest: preview.data?.quoteDigest,
      ngayBatDau: ngayBatDau || undefined,
      ngayKetThuc: ngayKetThuc || undefined,
      ghiChu: ghiChu.trim() || undefined,
    });
  }

  const chanLuu =
    khachHangId === '' ||
    locationId === '' ||
    dong.length === 0 ||
    ngaySai ||
    previewInput === null ||
    preview.isFetching ||
    preview.isError ||
    !preview.data;

  return (
    <form onSubmit={handleSubmit} className="space-y-4" noValidate>
      <FormField label={t('hopDong.timKhachHang')} htmlFor={`${uid}-tim`}>
        <input
          id={`${uid}-tim`}
          type="search"
          className="field"
          placeholder={t('hopDong.tenHoacSdt')}
          value={hoiVienSearch}
          onChange={(e) => onHoiVienSearchChange(e.target.value)}
        />
      </FormField>

      <FormField
        label={t('chung.khachHang')}
        htmlFor={`${uid}-kh`}
        error={fieldErrors.customerId ?? fieldErrors.hoiVienId}
        required
      >
        <select
          id={`${uid}-kh`}
          className="field"
          value={khachHangId}
          onChange={(e) => setKhachHangId(e.target.value)}
        >
          <option value="">{t('hopDong.chonKhachHang')}</option>
          {dsKhach.map((k) => (
            <option key={k.id} value={k.id}>
              {k.hoTen}
              {k.soDienThoai ? ` · ${k.soDienThoai}` : ''}
            </option>
          ))}
        </select>
      </FormField>

      {/* Loại hợp đồng.

          Trước đây form không có bộ chọn nào và backend ghi cứng `new`, nên cột
          `contracts.contract_type` cùng phạm vi chương trình theo loại hợp đồng (D10) đều thành
          trang trí — bảy hợp đồng của lượt kiểm thử 25/09 đều là `new` (TYPE-05). */}
      <FormField
        label={t('hopDong.loaiHopDong')}
        htmlFor={`${uid}-loai`}
        error={fieldErrors.contractType}
        required
      >
        <select
          id={`${uid}-loai`}
          className="field"
          value={loaiHopDong}
          onChange={(e) => setLoaiHopDong(e.target.value as LoaiHopDong)}
        >
          {LOAI_HOP_DONG.map((l) => (
            <option key={l} value={l}>
              {t(`hopDong.loai.${l}`)}
            </option>
          ))}
        </select>
      </FormField>

      <FormField
        label={t('chung.cauLacBo')}
        htmlFor={`${uid}-clb`}
        error={fieldErrors.locationId}
        required
      >
        <select
          id={`${uid}-clb`}
          className="field"
          value={locationId}
          onChange={(e) => setLocationId(e.target.value)}
        >
          {locations.map((l) => (
            <option key={l.id} value={l.id}>
              {l.name}
            </option>
          ))}
        </select>
      </FormField>

      <div className="space-y-1">
        <span className="text-sm font-medium text-ink">
          {t('hopDong.dongSanPham')} <span className="text-bad">*</span>
        </span>
        <DongSanPham dong={dong} sanPham={sanPham} onChange={setDong} />
      </div>

      <NguonGiamPanel
        gia={gia}
        onChange={setGia}
        khuyenMai={khuyenMai}
        preview={preview.data}
        duocGiamTay={coQuyenTaiClb(user, 'CONTRACT_DISCOUNT_MANUAL', locationId)}
        duocApChuongTrinh={coQuyenTaiClb(user, 'PROMOTION_APPLY', locationId)}
        fieldErrors={fieldErrors}
        disabled={submitting}
      />

      <div className="grid grid-cols-1 gap-2.5 md:grid-cols-2">
        <FormField
          label={t('hopDong.ngayBatDauHieuLuc')}
          htmlFor={`${uid}-bd`}
          error={fieldErrors.ngayBatDau}
          hint={t('hopDong.batBuocTruocKichHoat')}
        >
          <input
            id={`${uid}-bd`}
            type="date"
            className="field"
            value={ngayBatDau}
            onChange={(e) => setNgayBatDau(e.target.value)}
          />
        </FormField>
        <FormField
          label={t('hopDong.ngayKetThuc')}
          htmlFor={`${uid}-kt`}
          error={ngaySai ? t('hopDong.ngaySai') : fieldErrors.ngayKetThuc}
        >
          <input
            id={`${uid}-kt`}
            type="date"
            className="field"
            value={ngayKetThuc}
            onChange={(e) => setNgayKetThuc(e.target.value)}
          />
        </FormField>
      </div>

      <FormField label={t('chung.ghiChu')} htmlFor={`${uid}-gc`} error={fieldErrors.ghiChu}>
        <textarea
          id={`${uid}-gc`}
          className="field min-h-16"
          value={ghiChu}
          onChange={(e) => setGhiChu(e.target.value)}
        />
      </FormField>

      {preview.isError ? (
        <div
          role="alert"
          className="space-y-1 rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg"
        >
          {(loiPreview.length > 0 ? loiPreview : [t('hopDong.gia.loi')]).map((dong) => (
            <p key={dong}>{dong}</p>
          ))}
        </div>
      ) : null}

      <BangGiaBackend
        preview={preview.data}
        dangTinh={preview.isFetching}
      />
      <BangPhanBoDong preview={preview.data} />

      {/* Lỗi lưu mà không ô nào nhận. Không có khối này thì một lời từ chối rõ ràng của
          backend (phiên bản giá hết hiệu lực, vượt trần, digest lệch…) biến mất hoàn toàn và
          người dùng chỉ thấy nút bấm không phản hồi. */}
      {loiChung.length > 0 ? (
        <div
          role="alert"
          className="space-y-1 rounded-control border border-bad/40 bg-pill-bad-bg px-3 py-2"
        >
          {loiChung.map((dong) => (
            <p key={dong} className="text-sm text-pill-bad-fg">
              {dong}
            </p>
          ))}
        </div>
      ) : null}

      <div className="flex justify-end gap-2">
        <Button variant="ghost" onClick={onCancel}>
          {t('action.huy')}
        </Button>
        <Button type="submit" disabled={chanLuu || submitting}>
          {submitting ? t('state.dangLuu') : (submitLabel ?? t('hopDong.luuBaoGia'))}
        </Button>
      </div>
    </form>
  );
}
