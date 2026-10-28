'use client';

import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime, money } from '@/lib/format';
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

  return (
    <div className="mx-auto max-w-[148mm] bg-white p-6 text-[13px] text-black print:p-0">
      <div className="mb-4 flex justify-end gap-2 print:hidden">
        <Button variant="ghost" size="sm" onClick={() => void taiPdf()}>
          {t('dcTien.bienNhan.taiPdf')}
        </Button>
        <Button size="sm" onClick={() => window.print()}>
          {t('dcTien.bienNhan.inLai')}
        </Button>
      </div>

      <header className="text-center">
        <div className="font-bold">{bn.congTy.ten}</div>
        {bn.congTy.maSoThue ? <div className="text-xs">MST: {bn.congTy.maSoThue}</div> : null}
        <div className="text-xs">
          {bn.clb.ten}
          {bn.clb.diaChi ? ` — ${bn.clb.diaChi}` : ''}
        </div>
      </header>

      {bn.banSao ? (
        <div className="my-3 border-2 border-red-700 py-1 text-center font-bold tracking-widest text-red-700">
          {t('dcTien.bienNhan.banSao')}
        </div>
      ) : null}

      <h1 className="mt-4 text-center text-lg font-bold">{t('dcTien.bienNhan.tieuDe')}</h1>
      <p className="text-center text-xs">
        {t('dcTien.bienNhan.so')}: <b>{bn.soBienNhan}</b> · {fmtDateTime(bn.lucThu)}
      </p>

      <dl className="mt-4 grid grid-cols-[38%_1fr] gap-y-1">
        <dt>{t('dcTien.bienNhan.nguoiNop')}</dt>
        <dd>{bn.nguoiTraTen}</dd>
        <dt>{t('dcTien.congNo.hopDong')}</dt>
        <dd>{bn.maHopDong ? `${bn.maHopDong} (${bn.maDon})` : bn.maDon}</dd>
        {bn.noiDung.length > 0 ? (
          <>
            <dt>{t('dcTien.bienNhan.noiDung')}</dt>
            <dd>{bn.noiDung.join('; ')}</dd>
          </>
        ) : null}
        <dt>{t('dcTien.bienNhan.phieuThu')}</dt>
        <dd>{bn.soPhieuThu}</dd>
        <dt>{t('dcTien.hoan.phuongThuc')}</dt>
        <dd>
          {t(`dcTien.phuongThuc.${bn.phuongThuc}`)}
          {bn.maGiaoDich ? ` — ${bn.maGiaoDich}` : ''}
        </dd>
        <dt>{t('dcTien.bienNhan.nguoiThu')}</dt>
        <dd>{bn.nguoiThuTen}</dd>
      </dl>

      <table className="mt-4 w-full">
        <tbody>
          {bn.thue.map((m) => (
            <tr key={m.thueSuat}>
              <td colSpan={2} className="p-0">
                <div className="flex justify-between">
                  <span>
                    {t('dcTien.bienNhan.truocThue')}
                    {bn.thue.length > 1 ? ` (${Math.round(m.thueSuat * 100)}%)` : ''}
                  </span>
                  <span>{money(m.tienTruocThue)}</span>
                </div>
                <div className="flex justify-between">
                  <span>{t('dcTien.bienNhan.vat', { muc: Math.round(m.thueSuat * 100) })}</span>
                  <span>{money(m.tienThue)}</span>
                </div>
              </td>
            </tr>
          ))}
          <tr className="border-t border-black font-bold">
            <td className="pt-1">{t('dcTien.bienNhan.tongDaThu')}</td>
            <td className="pt-1 text-right">{money(bn.soTien)}</td>
          </tr>
        </tbody>
      </table>

      <div className="mt-8 grid grid-cols-2 text-center text-xs">
        <div>
          {t('dcTien.bienNhan.nguoiNop')}
          <div className="text-[11px]">{t('dcTien.bienNhan.kyTen')}</div>
        </div>
        <div>
          {t('dcTien.bienNhan.nguoiThu')}
          <div className="text-[11px]">{t('dcTien.bienNhan.kyTen')}</div>
          <div className="mt-12">{bn.nguoiThuTen}</div>
        </div>
      </div>

      <p className="mt-6 text-center text-[11px]">
        {t('dcTien.bienNhan.khongThayHoaDon')}
        {bn.banSao ? ` ${t('dcTien.bienNhan.lanIn', { lan: bn.soLanIn })}` : ''}
      </p>
    </div>
  );
}
