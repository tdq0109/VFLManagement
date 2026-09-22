'use client';

import { useState, type FormEvent } from 'react';
import { Button, FormField } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime } from '@/lib/format';
import { chuanHoaSdt, loiLienHe, loiSdt } from '../../flow';
import { useCapNhatHoSo } from '../../hooks/useLeadMutations';
import type { DanhMucLead, LeadChiTiet } from '../../types';

/* Hồ sơ khách + thông tin lead: Tên, Facebook, SĐT, Ghi chú khách, Nhu cầu,
   nguồn. Bổ sung SĐT cho khách "Chưa có số" làm has_phone tự bật.

   Hai ô ghi chú khác nhau: "Ghi chú khách" là customers.notes — theo khách,
   còn lại sau khi lead đóng; "Nhu cầu" là leads.need_note — theo từng cơ hội.

   Xoá trắng ô "Ghi chú khách" rồi lưu thì backend giữ nguyên ghi chú cũ (nguồn
   khác cũng ghi vào cột này), nên ô tự điền lại giá trị cũ khi gửi. */

interface Props {
  lead: LeadChiTiet;
  danhMuc?: DanhMucLead;
}

export function HoSoKhach({ lead, danhMuc }: Props) {
  const t = useT();
  const luu = useCapNhatHoSo();
  const k = lead.khachHang;

  const [hoTen, setHoTen] = useState(k.hoTen);
  const [soDienThoai, setSoDienThoai] = useState(k.soDienThoai ?? '');
  const [facebookUrl, setFacebookUrl] = useState(k.facebookUrl ?? '');
  const [ghiChuKhach, setGhiChuKhach] = useState(k.ghiChu ?? '');
  const [nhuCau, setNhuCau] = useState(lead.nhuCau ?? '');
  const [dichVuId, setDichVuId] = useState(lead.dichVuQuanTamId ?? '');
  const [nguonId, setNguonId] = useState(lead.nguon?.id ?? '');
  const [nguonChiTietId, setNguonChiTietId] = useState(lead.nguonChiTiet?.id ?? '');
  const [loi, setLoi] = useState<Record<string, string>>({});

  const loiMay = luu.error instanceof ApiError ? luu.error : null;
  const hien = (f: string) => loi[f] ?? loiMay?.fieldError(f);
  const chiTiet = danhMuc?.nguonChiTiet.filter((c) => c.nguonId === nguonId) ?? [];

  const doi =
    hoTen !== k.hoTen ||
    soDienThoai !== (k.soDienThoai ?? '') ||
    facebookUrl !== (k.facebookUrl ?? '') ||
    (ghiChuKhach.trim() !== '' && ghiChuKhach !== (k.ghiChu ?? '')) ||
    nhuCau !== (lead.nhuCau ?? '') ||
    dichVuId !== (lead.dichVuQuanTamId ?? '') ||
    nguonId !== (lead.nguon?.id ?? '') ||
    nguonChiTietId !== (lead.nguonChiTiet?.id ?? '');

  function gui(e: FormEvent) {
    e.preventDefault();
    const moi: Record<string, string> = {};
    if (!hoTen.trim()) moi.hoTen = t('lead.loi.nhapTen');
    const s = loiSdt(soDienThoai);
    if (s) moi.soDienThoai = t(s);
    const lh = loiLienHe(soDienThoai, facebookUrl, k.facebookPsid);
    if (lh) moi.soDienThoai = t(lh);
    setLoi(moi);
    if (Object.keys(moi).length) return;
    // Bỏ trống = giữ nguyên: trả ô về giá trị cũ để người dùng thấy ngay.
    if (!ghiChuKhach.trim()) setGhiChuKhach(k.ghiChu ?? '');
    luu.mutate({
      id: lead.id,
      input: {
        hoTen: hoTen.trim(),
        soDienThoai: chuanHoaSdt(soDienThoai) || undefined,
        facebookUrl: facebookUrl.trim() || undefined,
        ghiChuKhach: ghiChuKhach.trim() || undefined,
        nhuCau: nhuCau.trim() || undefined,
        dichVuQuanTamId: dichVuId || undefined,
        nguonId: nguonId || undefined,
        nguonChiTietId: nguonChiTietId || undefined,
      },
    });
  }

  return (
    <form onSubmit={gui} className="space-y-4" noValidate>
      <dl className="grid grid-cols-2 gap-x-4 gap-y-1 rounded-control bg-bg px-3 py-2 text-xs sm:grid-cols-4">
        <div>
          <dt className="text-muted">{t('lead.truong.maKhach')}</dt>
          <dd className="font-semibold text-ink">{k.maKhach}</dd>
        </div>
        <div>
          <dt className="text-muted">{t('lead.truong.clb')}</dt>
          <dd className={lead.locationTen ? 'font-semibold text-ink' : 'text-muted'}>{lead.locationTen ?? t('lead.chuaGanClb')}</dd>
        </div>
        <div>
          <dt className="text-muted">{t('lead.truong.loaiCoHoi')}</dt>
          <dd className="font-semibold text-ink">{t(`lead.coHoi.${lead.loaiCoHoi}`)}</dd>
        </div>
        <div>
          <dt className="text-muted">{t('lead.truong.taoLuc')}</dt>
          <dd className="font-semibold text-ink">{fmtDateTime(lead.taoLuc)}</dd>
        </div>
        {k.facebookPsid ? (
          <div className="col-span-2">
            <dt className="text-muted">{t('lead.truong.psid')}</dt>
            <dd className="font-mono text-ink">{k.facebookPsid}</dd>
          </div>
        ) : null}
      </dl>

      <FormField label={t('lead.truong.hoTen')} htmlFor="hs-ten" required error={hien('hoTen')}>
        <input id="hs-ten" className="field" value={hoTen} onChange={(e) => setHoTen(e.target.value)} />
      </FormField>
      <div className="grid gap-3 sm:grid-cols-2">
        <FormField
          label={t('lead.truong.sdt')}
          htmlFor="hs-sdt"
          error={hien('soDienThoai')}
          hint={k.coSo ? undefined : t('lead.hoSo.boSungSoGoiY')}
        >
          <input
            id="hs-sdt"
            className="field tabular-nums"
            inputMode="tel"
            value={soDienThoai}
            onChange={(e) => setSoDienThoai(e.target.value)}
          />
        </FormField>
        <FormField label={t('lead.truong.facebook')} htmlFor="hs-fb" error={hien('facebookUrl')}>
          <input id="hs-fb" className="field" value={facebookUrl} onChange={(e) => setFacebookUrl(e.target.value)} />
        </FormField>
      </div>
      <FormField
        label={t('lead.truong.ghiChuKhach')}
        htmlFor="hs-gck"
        hint={t('lead.hoSo.ghiChuKhachGoiY')}
      >
        <textarea
          id="hs-gck"
          rows={2}
          className="field resize-none"
          value={ghiChuKhach}
          onChange={(e) => setGhiChuKhach(e.target.value)}
        />
      </FormField>
      <FormField label={t('lead.truong.nhuCau')} htmlFor="hs-nc">
        <textarea id="hs-nc" rows={3} className="field resize-none" value={nhuCau} onChange={(e) => setNhuCau(e.target.value)} />
      </FormField>
      <div className="grid gap-3 sm:grid-cols-3">
        <FormField label={t('lead.truong.dichVu')} htmlFor="hs-dv">
          <select id="hs-dv" className="field" value={dichVuId} onChange={(e) => setDichVuId(e.target.value)}>
            <option value="">{t('lead.chuaChon')}</option>
            {danhMuc?.dichVu.map((d) => (
              <option key={d.id} value={d.id}>
                {d.ten}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('lead.truong.nguon')} htmlFor="hs-nguon">
          <select
            id="hs-nguon"
            className="field"
            value={nguonId}
            onChange={(e) => {
              setNguonId(e.target.value);
              setNguonChiTietId('');
            }}
          >
            {danhMuc?.nguon.map((n) => (
              <option key={n.id} value={n.id}>
                {n.ma === 'PAGE' ? t('lead.nguon.page') : n.ma === 'DATA_REPORT' ? t('lead.nguon.data') : n.ten}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('lead.truong.nguonChiTiet')} htmlFor="hs-ct">
          <select
            id="hs-ct"
            className="field"
            value={nguonChiTietId}
            onChange={(e) => setNguonChiTietId(e.target.value)}
            disabled={chiTiet.length === 0}
          >
            <option value="">{t('lead.chuaChon')}</option>
            {chiTiet.map((c) => (
              <option key={c.id} value={c.id}>
                {c.ten}
              </option>
            ))}
          </select>
        </FormField>
      </div>
      <div className="flex justify-end">
        <Button type="submit" disabled={!doi || luu.isPending}>
          {luu.isPending ? t('state.dangLuu') : t('lead.hoSo.luu')}
        </Button>
      </div>
    </form>
  );
}
