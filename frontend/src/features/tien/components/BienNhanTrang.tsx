'use client';

import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime } from '@/lib/format';
import { tienApi } from '../api';
import type { BienNhan } from '../types';

/* Trang in biên nhận (PAY-08) — mở ở tab riêng, không có khung app.

   Mở trang = MỘT lần in: gọi POST …/bien-nhan/in đúng một lần (đếm print_count, ghi nhật ký), rồi
   hộp in của trình duyệt bật lên. Lần đầu là bản chính; mở lại lần sau backend trả banSao = true và
   trang ghi "BẢN SAO". Khoá bằng ref để StrictMode (dựng hai lần ở dev) không đếm thành hai lần in.
   Không có quyền RECEIPT_PRINT / khoản thu đã huỷ / chưa xác nhận: hiện câu lỗi của backend. */

export interface BienNhanTrangProps {
  phieuThuId: string;
}

export function BienNhanTrang({ phieuThuId }: BienNhanTrangProps) {
  const t = useT();
  const daGoi = useRef(false);
  const [bn, setBn] = useState<BienNhan | null>(null);
  const [loi, setLoi] = useState<string | null>(null);

  useEffect(() => {
    if (daGoi.current) return;
    daGoi.current = true;
    tienApi
      .inBienNhan(phieuThuId)
      .then((kq) => {
        setBn(kq);
        /* Chờ một khung hình cho DOM vẽ xong rồi mới mở hộp in. */
        requestAnimationFrame(() => window.print());
      })
      .catch((e: unknown) =>
        setLoi(e instanceof ApiError ? (e.khoaThongDiep ? t(e.khoaThongDiep, { ma: e.status }) : e.message) : String(e)),
      );
  }, [phieuThuId, t]);

  async function taiPdf() {
    const blob = await tienApi.pdfBienNhan(phieuThuId);
    const url = URL.createObjectURL(blob);
    window.open(url, '_blank', 'noopener');
    setTimeout(() => URL.revokeObjectURL(url), 60_000);
  }

  if (loi) return <p className="p-6 text-sm text-bad">{loi}</p>;
  if (!bn) return <p className="p-6 text-sm text-muted">{t('state.dangTai')}</p>;

  /* 03/11 — bố cục theo mẫu biên nhận giấy của The A (song ngữ Việt / Anh như mẫu, nên chữ của mẫu nằm
     ngay ở đây chứ không qua i18n). Giữ số biên nhận BN- của hệ thống; logo và logo mờ lấy từ /brand. */
  const ht = bn.phuongThuc;
  const loai = bn.loaiThanhToan ?? null;
  const vat = bn.thue
    .filter((m) => m.tienThue > 0)
    .map((m) => `VAT ${Math.round(m.thueSuat * 100)}%: ${vnd(m.tienThue)}`)
    .join('; ');

  return (
    <div
      className="relative mx-auto max-w-[148mm] bg-white bg-no-repeat p-6 text-[13px] text-black print:p-0"
      style={{
        backgroundImage: "url('/brand/the-a-chu-chim.jpg')",
        backgroundSize: '100mm auto',
        backgroundPosition: 'center 45mm',
      }}
    >
      <div className="mb-4 flex justify-end gap-2 print:hidden">
        <Button variant="ghost" size="sm" onClick={() => void taiPdf()}>
          {t('dcTien.bienNhan.taiPdf')}
        </Button>
        <Button size="sm" onClick={() => window.print()}>
          {t('dcTien.bienNhan.inLai')}
        </Button>
      </div>

      <header className="flex items-center justify-between">
        {/* eslint-disable-next-line @next/next/no-img-element -- trang in, ảnh tĩnh, không cần tối ưu */}
        <img src="/brand/the-a-logo-ngang.jpg" alt={bn.congTy.ten} className="h-[17mm] w-auto" />
        <div className="text-right text-[15px] leading-tight">
          <div>BIÊN NHẬN</div>
          <div className="font-semibold">{bn.soBienNhan}</div>
        </div>
      </header>

      {bn.banSao ? (
        <div className="my-3 border-2 border-red-700 py-1 text-center font-bold tracking-widest text-red-700">
          {t('dcTien.bienNhan.banSao')}
        </div>
      ) : null}

      <h1 className="mt-3 text-center font-serif text-[28px] font-bold leading-none">BIÊN NHẬN</h1>
      <p className="text-center font-serif text-[17px]">OFFICIAL RECEIPT</p>
      <p className="mb-3 text-center">Ngày / date: {fmtDateTime(bn.lucThu)}</p>
      {bn.daHuy ? <p className="text-center font-bold text-red-700">KHOẢN THU ĐÃ HUỶ</p> : null}

      <dl className="space-y-1">
        <DongMau nhan="TÊN HỘI VIÊN" en="Customer Name" giaTri={bn.nguoiTraTen} />
        <DongMau nhan="LOẠI THẺ" en="Membership Type" giaTri={bn.noiDung.join('; ')} />
        <DongMau nhan="SỐ ĐIỆN THOẠI" en="Phone No" giaTri={bn.sdt ?? ''} />
        <DongMau nhan="TÊN NHÂN VIÊN" en="Staff’s name" giaTri={bn.nhanVienTen ?? bn.nguoiThuTen} />
        <DongMau nhan="THEO HĐ SỐ" giaTri={bn.maHopDong ?? bn.maDon} />
      </dl>

      <div className="mt-3 grid grid-cols-[27%_1fr_1fr_1fr] items-center gap-y-2 text-[12px]">
        <div className="row-span-2">
          <b>Hình thức thanh toán</b>:
          <br />
          Payment methods:
        </div>
        <OTich chon={ht === 'tien-mat'} vi="Tiền mặt" en="Cash" />
        <OTich chon={ht === 'chuyen-khoan'} vi="Chuyển khoản" en="Bank transfer" />
        <OTich chon={ht === 'the'} vi="Visa/Master" en="POS" />
        <OTich chon={loai === 'dat-coc'} vi="Đặt cọc" en="Deposit" />
        <OTich chon={loai === 'du'} vi="Thanh toán đủ" en="Pay in full" />
        <OTich chon={loai === 'phan-thieu'} vi="TT phần thiếu" en="Pay Balance" />
      </div>
      {bn.maGiaoDich ? <p className="mt-1 text-[11px]">Mã giao dịch: {bn.maGiaoDich}</p> : null}

      <table className="mt-3 w-full border-collapse">
        <tbody>
          <DongTien vi="Phí hội viên" en="Membership Fee" soTien={bn.phiHoiVien} />
          <DongTien vi="Huấn luyện viên riêng" en="Personal trainer program" soTien={bn.phiPt} />
          <DongTien vi="Phí khác" en="Other" soTien={bn.phiKhac} />
          <DongTien vi="Tổng cộng" en="Total" soTien={bn.soTien} dam />
        </tbody>
      </table>
      <p className="mt-1 text-[11px]">
        Tổng cộng đã gồm thuế GTGT{vat ? ` (${vat})` : ''}. {t('dcTien.bienNhan.phieuThu')} {bn.soPhieuThu}.
      </p>

      <p className="mt-3 text-[12px]">* Lưu ý: Các khoản thanh toán sẽ không được hoàn trả / Payment non - Refundable</p>

      <div className="mt-4 grid grid-cols-2 text-center font-bold">
        <div>
          Nhân viên thu ngân
          <div className="mt-14 font-normal">{bn.nguoiThuTen}</div>
        </div>
        <div>Chữ kí khách hàng</div>
      </div>

      <p className="mt-6 text-center text-[11px]">
        {t('dcTien.bienNhan.khongThayHoaDon')}
        {bn.banSao ? ` ${t('dcTien.bienNhan.lanIn', { lan: bn.soLanIn })}` : ''}
      </p>
    </div>
  );
}

function vnd(v: number): string {
  return `${new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 0 }).format(Math.round(v))} VND`;
}

function DongMau({ nhan, en, giaTri }: { nhan: string; en?: string; giaTri: string }) {
  return (
    <div className="flex gap-1">
      <dt className="shrink-0">
        <b>{nhan}</b>
        {en ? ` (${en})` : ''}:
      </dt>
      <dd className="min-w-0 flex-1 border-b border-dotted border-black">{giaTri}</dd>
    </div>
  );
}

function OTich({ chon, vi, en }: { chon: boolean; vi: string; en: string }) {
  return (
    <div className="flex items-center gap-1.5">
      <span
        aria-hidden
        className={`inline-block h-4 w-4 shrink-0 border-2 border-black ${chon ? 'bg-[#1aa8e0]' : ''}`}
      />
      <span className="leading-tight">
        <b>{vi}</b>
        <br />
        {en}
        {chon ? <span className="sr-only"> (đã chọn)</span> : null}
      </span>
    </div>
  );
}

function DongTien({ vi, en, soTien, dam }: { vi: string; en: string; soTien?: number; dam?: boolean }) {
  return (
    <tr className={dam ? 'font-bold' : undefined}>
      <td className="w-[45%] border border-black px-2 py-1">
        {vi}
        <br />
        {en}
      </td>
      <td className="border border-black px-2 py-1 text-right align-bottom">{soTien ? vnd(soTien) : '—'}</td>
    </tr>
  );
}
