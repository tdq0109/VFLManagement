'use client';

import { useId, useState } from 'react';
import { Plus } from 'lucide-react';
import { Button, FormField, MoneyInput, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import {
  PHUONG_THUC_KHOA,
  PHUONG_THUC_ORDER,
  type PhuongThuc,
} from '@/features/ban-hang-quay/types';
import { KhoiChuyenKhoan } from '@/packages/vietqr';
import { money } from '@/lib/format';
import type { TaiKhoanNhanTien } from '@/lib/api/types';
import { BienNhanNut } from '@/features/tien';
import { useCongNoHopDong } from '@/features/tien/hooks/useTien';
import { ChonAnhBill, OSoBienNhan, useKiemSoBienNhan } from '@/features/phieu-thu/components';
import { OnlinePaymentPanel } from './OnlinePaymentPanel';
import { coTheThuTien, conPhaiThu } from '../hop-dong';
import { lyDoThanhChu } from '../lyDo';
import type { HopDong, LyDoChan, ThanhToanInput } from '../types';

/* Ghi phiếu thu cho hợp đồng. Mặc định điền đúng phần còn phải thu vì thu một
   lần đủ là trường hợp thường gặp nhất. Thu từng phần vẫn gõ được.

   Đợt C (c_tien):
   - "Còn phải thu" lấy từ API công nợ (PAY-12, v_cong_no_don) — còn phải trả trừ phần đang chờ
     xác minh, đúng con số backend dùng để cắt phiếu — thay cho tự cộng ở FE. Khi API chưa trả
     (đang tải / không có quyền xem) mới lùi về cách tính cũ.
   - Số tiền bị giới hạn theo dư nợ hợp đồng ở cả giao diện và backend; không tự tách phần dư
     thành yêu cầu hoàn.
   - Sau khi thu, phiếu đã xác nhận mới nhất có nút "In biên nhận" (PAY-08).

   Phản hồi 29/10:
   - "Số biên nhận" mẫu cố định BN-<mã CLB>-0001, để trống thì hệ thống cấp số kế tiếp, gõ số theo
     cuống giấy thì báo trùng ngay (OSoBienNhan). Thay cho việc ghi số phiếu vào ô ghi chú.
   - Chuyển khoản / thẻ: đính kèm ảnh bill (tuỳ chọn) thay cho gõ mã giao dịch.

   04/11 — mỗi lần thu là MỘT phiên: ghi xong (danh sách thanh toán dài thêm) thì phiên đóng lại, hiện
   "Đã ghi phiếu thu …" + nút "Tạo phiếu thu mới"; bấm mới mở form trắng với khoá chống lặp mới. Hợp đồng
   đã có phiếu thu thì mở ra ở trạng thái đóng (thu kỳ tiếp phải bấm tạo phiếu mới). */

interface Props {
  hopDong: HopDong;
  /** Tài khoản của CLB BÁN hợp đồng này — KHÔNG phải CLB đang chọn trên thanh
      trên. Người có cờ toàn hệ thống mở hợp đồng của CLB khác là hai thứ đó
      khác nhau, và tiền sẽ về nhầm CLB. Chỗ tra nằm ở `HopDongScreen`. */
  taiKhoanNhanTien?: TaiKhoanNhanTien;
  fieldErrors?: Record<string, string>;
  submitting?: boolean;
  onSubmit: (input: ThanhToanInput, khoaLanThu: string) => void;
}

function khoaMoi(): string {
  return globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

export function ThuTienForm({
  hopDong,
  taiKhoanNhanTien,
  fieldErrors = {},
  submitting,
  onSubmit,
}: Props) {
  /* Xem ghi chú cùng loại ở `HopDongDetail`. */
  const t = useT();
  const uid = useId();
  const congNo = useCongNoHopDong(hopDong.id).data;
  const con = congNo && congNo.tinhTrang !== 'khong-tinh' ? congNo.conThuDuoc : conPhaiThu(hopDong);
  /* null = chưa gõ: theo số còn phải thu (kể cả khi API công nợ về sau lần vẽ đầu). */
  const [soTienNhap, setSoTien] = useState<number | null>(null);
  const soTien = soTienNhap ?? con;
  const [phuongThuc, setPhuongThuc] = useState<PhuongThuc>('tien-mat');
  const [ghiChu, setGhiChu] = useState('');
  const [soBienNhan, setSoBienNhan] = useState('');
  const [anhBill, setAnhBill] = useState<string | null>(null);
  const kiemSo = useKiemSoBienNhan(hopDong.locationId, soBienNhan);
  /* Lỗi số biên nhận từ backend chỉ đúng cho số đã gửi; gõ số khác thì thôi hiện. */
  const [soDaGui, setSoDaGui] = useState<string | null>(null);

  /* Phiên thu: khoá chống lặp giữ nguyên khi bấm lại sau lỗi, đổi khi tạo phiếu mới. */
  const [khoaLanThu, setKhoaLanThu] = useState(khoaMoi);
  const [moPhien, setMoPhien] = useState(hopDong.thanhToan.length === 0);
  /* Vừa ghi xong một lần thu (danh sách thanh toán dài thêm): đóng phiên, xoá số / ảnh của lần trước.
     Chỉnh state ngay lúc vẽ, không qua effect. */
  const [soLanThu, setSoLanThu] = useState(hopDong.thanhToan.length);
  if (soLanThu !== hopDong.thanhToan.length) {
    setSoLanThu(hopDong.thanhToan.length);
    setMoPhien(false);
  }
  function taoPhieuMoi() {
    setSoTien(null);
    setPhuongThuc('tien-mat');
    setSoBienNhan('');
    setAnhBill(null);
    setGhiChu('');
    setSoDaGui(null);
    setKhoaLanThu(khoaMoi());
    setMoPhien(true);
  }
  const coBill = phuongThuc === 'chuyen-khoan' || phuongThuc === 'the';

  const lyDo = viSaoKhongThu(hopDong.trangThai, soTien, con);
  const phieuMoiNhat = [...hopDong.thanhToan].reverse().find((p) => p.daXacMinh && !p.daHuy);

  const dongPhieuMoiNhat = phieuMoiNhat ? (
    <div className="flex items-center justify-between gap-2 text-xs text-muted">
      <span>{t('dcTien.bienNhan.phieuVuaThu', { soTien: money(phieuMoiNhat.soTien) })}</span>
      <span className="flex items-center gap-3">
        <a className="font-medium text-brand hover:underline" href={`/ban-hang/phieu-thu?q=${encodeURIComponent(hopDong.maHopDong)}&tuNgay=`}>
          {t('phieuThu.xemPhieuCuaHopDong')}
        </a>
        <BienNhanNut phieuThuId={phieuMoiNhat.id} nhanDai />
      </span>
    </div>
  ) : null;

  if (!moPhien) {
    return (
      <div className="space-y-2.5 rounded-control border border-line p-3">
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          <h3 className="text-sm font-bold text-ink">{t('hopDong.ghiPhieuThu')}</h3>
          <span className="text-sm text-muted">
            {t('hopDong.conPhaiThu')}{' '}
            <span className="font-bold tabular-nums text-bad">{money(con)}</span>
          </span>
        </div>
        {phieuMoiNhat ? (
          <p className="rounded-control bg-pill-ok-bg px-3 py-2 text-sm text-pill-ok-fg">
            {t('hopDong.phienThuDaXong', { soTien: money(phieuMoiNhat.soTien) })}
          </p>
        ) : null}
        <Button className="w-full" disabled={con <= 0} onClick={taoPhieuMoi}>
          <Plus className="h-4 w-4" aria-hidden />
          {t('hopDong.taoPhieuThuMoi')}
        </Button>
        {dongPhieuMoiNhat}
      </div>
    );
  }

  return (
    <VungNhap className="space-y-3 rounded-control border border-line p-3">
      <div className="flex items-baseline justify-between gap-2">
        <h3 className="text-sm font-bold text-ink">{t('hopDong.ghiPhieuThu')}</h3>
        <span className="text-sm text-muted">
          {t('hopDong.conPhaiThu')}{' '}
          <span className="font-bold tabular-nums text-bad">{money(con)}</span>
        </span>
      </div>

      <div className="grid grid-cols-1 gap-2.5 md:grid-cols-2">
        <FormField
          label={t('chung.soTien')}
          htmlFor={`${uid}-tien`}
          error={fieldErrors.soTien}
          required
        >
          <MoneyInput
            id={`${uid}-tien`}
            value={soTien}
            onValueChange={setSoTien}
            placeholder="0"
          />
        </FormField>

        <FormField
          label={t('hopDong.phuongThuc')}
          htmlFor={`${uid}-pt`}
          error={fieldErrors.phuongThuc}
          required
        >
          <select
            id={`${uid}-pt`}
            className="field"
            value={phuongThuc}
            onChange={(e) => setPhuongThuc(e.target.value as PhuongThuc)}
          >
            {PHUONG_THUC_ORDER.map((p) => (
              <option key={p} value={p}>
                {t(PHUONG_THUC_KHOA[p])}
              </option>
            ))}
          </select>
        </FormField>
      </div>

      <div className="grid grid-cols-1 gap-2.5 md:grid-cols-2">
        <OSoBienNhan
          value={soBienNhan}
          onChange={setSoBienNhan}
          kiem={kiemSo}
          error={soDaGui === soBienNhan ? fieldErrors.soBienNhan : undefined}
          disabled={submitting}
        />
        <FormField label={t('chung.ghiChu')} htmlFor={`${uid}-gc`} error={fieldErrors.ghiChu}>
          <input
            id={`${uid}-gc`}
            className="field"
            value={ghiChu}
            onChange={(e) => setGhiChu(e.target.value)}
            placeholder={t('hopDong.ghiChuLanThu')}
          />
        </FormField>
      </div>

      {/* Chỉ hiện khi đang thu bằng chuyển khoản. Mã QR mang ĐÚNG số tiền đang
          gõ ở trên, nên sửa số là mã đổi theo — khách quét ra đúng số phải trả,
          không phải tự gõ. Số tiền không hợp lệ thì `KhoiChuyenKhoan` tự nói lý
          do thay vì vẽ một mã sai. */}
      {phuongThuc === 'chuyen-khoan' ? (
        <KhoiChuyenKhoan
          taiKhoan={taiKhoanNhanTien}
          soTien={soTien > 0 ? soTien : undefined}
          noiDung={hopDong.maHopDong}
        />
      ) : null}

      {coBill ? (
        <ChonAnhBill value={anhBill} onChange={setAnhBill} error={fieldErrors.anhBill} disabled={submitting} />
      ) : null}

      {/* V81: khách trả qua VNPAY / MoMo — tiền về thì phiếu thu tự ghi, không cần bấm nút bên dưới. */}
      <OnlinePaymentPanel contractId={hopDong.id} amount={soTien} blocked={lyDo !== null} />

      {/* `lyDo` là LÝ DO (khoá + tham số) do `viSaoKhongThu()` trả về. */}
      {lyDo ? <p className="text-xs text-warn">{lyDoThanhChu(t, lyDo)}</p> : null}

      <Button
        data-nut-luu
        className="w-full"
        disabled={lyDo !== null || submitting || kiemSo.chan}
        onClick={() => {
          setSoDaGui(soBienNhan);
          onSubmit(
            {
              soTien,
              phuongThuc,
              ghiChu: ghiChu.trim() || undefined,
              soBienNhan: soBienNhan.trim() || undefined,
              anhBill: coBill && anhBill ? anhBill : undefined,
            },
            khoaLanThu,
          );
        }}
      >
        {submitting ? t('hopDong.dangGhi') : t('hopDong.ghiNhanSoTien', { soTien: money(soTien) })}
      </Button>

      {/* SRS v2.2 (sau demo): mỗi lần thu sinh một phiếu thu BN- và người thu xác nhận ngay, không chờ kế toán. */}
      <p className="text-xs text-muted">{t('phieuThu.thuTienHopDong')}</p>

      {dongPhieuMoiNhat}
    </VungNhap>
  );
}

/** Vì sao chưa ghi phiếu được. Số tiền không được vượt dư nợ hợp đồng. */
function viSaoKhongThu(trangThai: HopDong['trangThai'], soTien: number, con: number): LyDoChan | null {
  if (!coTheThuTien({ trangThai })) return { khoa: 'hopDong.chanThu.saiBuoc' };
  if (!Number.isFinite(soTien) || soTien <= 0) return { khoa: 'hopDong.chanThu.soTienPhaiLonHon0' };
  if (con <= 0) return { khoa: 'hopDong.chanThu.daThuDu' };
  if (soTien > con) {
    return { khoa: 'hopDong.chanThu.vuotQuaConPhaiThu', thamSo: { soTien: money(con) } };
  }
  return null;
}
