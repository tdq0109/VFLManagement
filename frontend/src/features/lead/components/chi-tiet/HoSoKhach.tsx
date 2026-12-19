'use client';

import { useEffect, useMemo, useState, type FormEvent, type ReactNode } from 'react';
import { ChevronDown } from 'lucide-react';
import { Button, ChonNhieuThe, FormField, MoneyInput, NgayInput, toast } from '@/components/ui';
import { useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { ADULT_AGE, fmtDate, isUnderAge } from '@/lib/format';
import { cn } from '@/lib/utils';
import { chuanHoaSdt, loiLienHe, loiSdt } from '../../flow';
import {
  NHOM_THU_GON,
  O_HO_SO,
  coGiaTri,
  laOHoSoMoRong,
  nhomCua,
  sangChuoi,
  tinhDayDu,
  type NhomO,
  type OHoSo,
} from '../../hoSoMoRong';
import { cungTapHop, danhMucMucTieu, danhMucQuanTam, loiEmail } from '../../hoSoLead';
import { useCapNhatHoSo } from '../../hooks/useLeadMutations';
import type { DanhMucLead, GiaTriHoSo, HoSoMoRong, HoSoMoRongInput, LeadChiTiet } from '../../types';
import { NutSuaNguon } from '../NutSuaNguon';
import { MucDayDu } from './HoSoXem';
import { ONhapHoSo as ONhap } from './ONhapHoSo';

/* Sửa hồ sơ khách — MỘT form cho cả hồ sơ cơ bản lẫn hồ sơ mở rộng, một nút
   lưu. Mở trong hộp thoại từ nút "Sửa hồ sơ" (hoặc từ chip "còn thiếu" ở tab
   Hồ sơ — khi đó `oDau` là ô cần tới, form mở đúng nhóm và cuộn tới ô đó).
   Phần XEM hồ sơ là HoSoXem.tsx.

   Từ trên xuống, việc sale cần nhất lên trước:
     Mức đầy đủ   hai thanh mảnh Báo giá / Tập thử + chip ô còn thiếu (bấm → tới ô)
     Liên hệ      tên · SĐT · email · Facebook
     Nhu cầu      quan tâm · mục tiêu · CLB · ngân sách · vấn đề · lúc bắt đầu · nhu cầu
     Nguồn        nguồn · chi tiết · ghi chú khách
     ▸ Cá nhân / ▸ Thói quen tập / ▸ Trước buổi tập thử — thu gọn, đầu nhóm ghi
       "đã điền x/y" để biết có cần mở hay không.

   Quy tắc giữ nguyên từ trước:
   - Quan tâm thay ô "Dịch vụ quan tâm" cũ: mục đầu tiên vẫn gửi kèm
     dichVuQuanTamId khi danh mục là dịch vụ thật.
   - CLB chỉ sửa được khi lead chưa chốt — sau khi chốt, CLB theo hợp đồng.
   - "Ghi chú khách" (customers.notes, theo khách) bỏ trống = giữ nguyên, vì
     nguồn khác cũng ghi vào; "Nhu cầu" (leads.need_note) theo từng cơ hội.
   - Hồ sơ mở rộng là của KHÁCH: cơ hội sau của cùng khách thấy lại.

   Lưu xong thì đóng hộp thoại; tab Hồ sơ đọc lại số liệu backend đã chuẩn hoá. */

type NhomThuGon = Exclude<NhomO, 'nhuCau'>;

/** Ô cơ bản → id ô nhập, để chip "còn thiếu" nhảy tới đúng chỗ. */
const ID_CO_BAN: Record<string, string> = {
  hoTen: 'hs-ten',
  soDienThoai: 'hs-sdt',
  email: 'hs-email',
  clb: 'hs-clb',
  quanTam: 'hs-qt',
  mucTieu: 'hs-mt',
  nganSachThang: 'hs-ns',
  nguon: 'hs-nguon',
};

const laDongY = (o: OHoSo) => o.kieu === 'consent';

/** Cuộn tới và focus một ô — chờ một khung hình để nhóm vừa mở kịp dựng. */
/* 18/12/2026: guardian of a customer under 18 — opens once the date (or year) of birth is under 18. Saved with the
   extended profile; not counted in the completeness bars. */
const GUARDIAN_KEYS = ['giamHoHoTen', 'giamHoQuanHe', 'giamHoSdt', 'giamHoCccd'] as const;

function cuonToi(khoa: string, coBan: boolean) {
  const id = coBan ? ID_CO_BAN[khoa] : `hsmr-${khoa}`;
  requestAnimationFrame(() => {
    const el = id ? document.getElementById(id) : null;
    el?.scrollIntoView({ behavior: 'smooth', block: 'center' });
    el?.focus();
  });
}

interface Props {
  lead: LeadChiTiet;
  danhMuc?: DanhMucLead;
  /** Đóng hộp thoại — gọi khi huỷ hoặc lưu xong. */
  onXong: () => void;
  /** Khoá ô cần tới ngay khi mở (ô cơ bản hoặc ô hồ sơ mở rộng). */
  oDau?: string;
}

export function HoSoKhach({ lead, danhMuc, onXong, oDau }: Props) {
  const t = useT();
  const luu = useCapNhatHoSo();
  const { options: locations } = useLocationScope();
  const k = lead.khachHang;
  const hs = useMemo<HoSoMoRong>(() => lead.hoSoMoRong ?? { giaTri: {}, khongApDung: {} }, [lead.hoSoMoRong]);
  const qt = danhMucQuanTam(danhMuc);
  const mt = danhMucMucTieu(danhMuc);
  const quanTamBanDau = lead.quanTam ?? (qt.laDichVu && lead.dichVuQuanTamId ? [lead.dichVuQuanTamId] : []);
  const mucTieuBanDau = lead.mucTieu ?? [];
  const suaDuocClb = lead.stage !== 'won';

  const [hoTen, setHoTen] = useState(k.hoTen);
  const [soDienThoai, setSoDienThoai] = useState(k.soDienThoai ?? '');
  const [email, setEmail] = useState(k.email ?? '');
  const [facebookUrl, setFacebookUrl] = useState(k.facebookUrl ?? '');
  const [diaChi, setDiaChi] = useState(k.diaChi ?? '');
  /* CCCD không hiện lại số đã lưu: ô trống = giữ nguyên, gõ số mới = thay. */
  const [cccd, setCccd] = useState('');
  const [ngayCapCccd, setNgayCapCccd] = useState(lead.ngayCapCccd ?? '');
  const [locationId, setLocationId] = useState(lead.locationId ?? '');
  const [quanTam, setQuanTam] = useState<string[]>(quanTamBanDau);
  const [mucTieu, setMucTieu] = useState<string[]>(mucTieuBanDau);
  const [nganSach, setNganSach] = useState<number | null>(lead.nganSachThang ?? null);
  const [ghiChuKhach, setGhiChuKhach] = useState(k.ghiChu ?? '');
  const [nhuCau, setNhuCau] = useState(lead.nhuCau ?? '');
  const [nguonId, setNguonId] = useState(lead.nguon?.id ?? '');
  const [nguonChiTietId, setNguonChiTietId] = useState(lead.nguonChiTiet?.id ?? '');
  /* Hồ sơ mở rộng: ô chữ / chọn / số / ngày giữ dạng chuỗi; ô đồng ý là boolean. */
  const [gt, setGt] = useState<Record<string, string>>(() =>
    Object.fromEntries(O_HO_SO.filter((o) => !laDongY(o)).map((o) => [o.khoa, sangChuoi(hs.giaTri[o.khoa])])),
  );
  const [gh, setGh] = useState<Record<string, string>>(() =>
    Object.fromEntries(GUARDIAN_KEYS.map((k) => [k, sangChuoi(hs.giaTri[k])])),
  );
  const [dy, setDy] = useState<Record<string, boolean>>(() =>
    Object.fromEntries(O_HO_SO.filter(laDongY).map((o) => [o.khoa, coGiaTri(hs.giaTri[o.khoa])])),
  );
  /* Mở từ chip "còn thiếu" vào một ô trong nhóm thu gọn → nhóm đó mở sẵn. */
  const [moNhom, setMoNhom] = useState<Set<NhomThuGon>>(() => {
    const n = oDau ? nhomCua(oDau) : undefined;
    return new Set(n && n !== 'nhuCau' ? [n] : []);
  });
  const [loi, setLoi] = useState<Record<string, string>>({});
  /* SYS-06: đổi họ tên, hoặc SĐT / email ĐANG CÓ, thì ghi lý do (họ tên khoá sau hợp đồng ký sẽ
     thành yêu cầu chờ Quản lý CLB duyệt). Điền ô đang trống không cần lý do. */
  const [lyDoSua, setLyDoSua] = useState('');
  const canLyDo =
    hoTen.trim() !== k.hoTen ||
    (Boolean(k.soDienThoai) && chuanHoaSdt(soDienThoai) !== k.soDienThoai) ||
    (Boolean(k.email) && email.trim().toLowerCase() !== (k.email ?? '').toLowerCase()) ||
    (Boolean(k.diaChi) && diaChi.trim() !== (k.diaChi ?? '')) ||
    (Boolean(lead.cccdCuoi4) && cccd.trim() !== '');

  const loiMay = luu.error instanceof ApiError ? luu.error : null;
  const hien = (f: string) => loi[f] ?? loiMay?.fieldError(f);
  const chiTiet = danhMuc?.nguonChiTiet.filter((c) => c.nguonId === nguonId) ?? [];

  /* Chỉ các ô hồ sơ mở rộng đã đổi. */
  const doiMoRong: HoSoMoRongInput | undefined = useMemo(() => {
    const giaTri: Record<string, GiaTriHoSo | boolean | null> = {};
    for (const o of O_HO_SO) {
      if (laDongY(o)) {
        const moi = dy[o.khoa] ?? false;
        if (moi !== coGiaTri(hs.giaTri[o.khoa])) giaTri[o.khoa] = moi;
        continue;
      }
      const cu = sangChuoi(hs.giaTri[o.khoa]).trim();
      const moi = (gt[o.khoa] ?? '').trim();
      if (cu !== moi) giaTri[o.khoa] = moi === '' ? null : moi;
    }
    for (const k of GUARDIAN_KEYS) {
      const cu = sangChuoi(hs.giaTri[k]).trim();
      const moi = (gh[k] ?? '').trim();
      if (cu !== moi) giaTri[k] = moi === '' ? null : moi;
    }
    return Object.keys(giaTri).length ? { giaTri } : undefined;
  }, [gt, dy, gh, hs]);

  const namSinh = Number(gt.namSinh);
  const duoi18 = (gt.ngaySinh ?? '').trim()
    ? isUnderAge(gt.ngaySinh)
    : Number.isInteger(namSinh) && namSinh > 1900 && new Date().getFullYear() - namSinh < ADULT_AGE;
  const moGiamHo = duoi18 || GUARDIAN_KEYS.some((k) => (gh[k] ?? '').trim() !== '');

  const soDoi =
    [
      hoTen !== k.hoTen,
      soDienThoai !== (k.soDienThoai ?? ''),
      email !== (k.email ?? ''),
      facebookUrl !== (k.facebookUrl ?? ''),
      diaChi !== (k.diaChi ?? ''),
      cccd.trim() !== '',
      ngayCapCccd !== (lead.ngayCapCccd ?? ''),
      locationId !== (lead.locationId ?? ''),
      !cungTapHop(quanTam, quanTamBanDau),
      !cungTapHop(mucTieu, mucTieuBanDau),
      nganSach !== (lead.nganSachThang ?? null),
      ghiChuKhach.trim() !== '' && ghiChuKhach !== (k.ghiChu ?? ''),
      nhuCau !== (lead.nhuCau ?? ''),
      nguonId !== (lead.nguon?.id ?? ''),
      nguonChiTietId !== (lead.nguonChiTiet?.id ?? ''),
    ].filter(Boolean).length + Object.keys(doiMoRong?.giaTri ?? {}).length;

  /* Mức đầy đủ tính trên bản đang sửa — điền tới đâu thanh chạy tới đó. */
  const dayDu = useMemo(() => {
    const giaTri: Record<string, GiaTriHoSo> = {};
    for (const [khoa, v] of Object.entries(gt)) if (v.trim()) giaTri[khoa] = v.trim();
    for (const [khoa, v] of Object.entries(dy)) if (v) giaTri[khoa] = 'x';
    const nguon = nguonId ? (danhMuc?.nguon.find((n) => n.id === nguonId) ?? lead.nguon) : undefined;
    return tinhDayDu({
      ...lead,
      khachHang: { ...k, hoTen, soDienThoai: soDienThoai.trim() || undefined, email: email.trim() || undefined },
      locationId: locationId || null,
      quanTam,
      mucTieu,
      nganSachThang: nganSach,
      nguon,
      hoSoMoRong: { giaTri, khongApDung: hs.khongApDung },
    });
  }, [gt, dy, nguonId, danhMuc, lead, k, hoTen, soDienThoai, email, locationId, quanTam, mucTieu, nganSach, hs]);

  function batNhom(n: NhomThuGon, mo?: boolean) {
    setMoNhom((cu) => {
      const moi = new Set(cu);
      if (mo ?? !moi.has(n)) moi.add(n);
      else moi.delete(n);
      return moi;
    });
  }

  function toiO(khoa: string, coBan: boolean) {
    const nhom = coBan ? undefined : nhomCua(khoa);
    if (nhom && nhom !== 'nhuCau') batNhom(nhom, true);
    cuonToi(khoa, coBan);
  }

  /* Mở từ chip "còn thiếu": cuộn tới ô đó (nhóm đã mở sẵn ở state đầu). */
  useEffect(() => {
    if (oDau) cuonToi(oDau, !laOHoSoMoRong(oDau));
  }, [oDau]);

  function gui(e: FormEvent) {
    e.preventDefault();
    const moi: Record<string, string> = {};
    if (!hoTen.trim()) moi.hoTen = t('lead.loi.nhapTen');
    const s = loiSdt(soDienThoai);
    if (s) moi.soDienThoai = t(s);
    const lh = loiLienHe(soDienThoai, facebookUrl, k.facebookPsid);
    if (lh) moi.soDienThoai = t(lh);
    const em = loiEmail(email);
    if (em) moi.email = t(em);
    setLoi(moi);
    if (Object.keys(moi).length) return;
    luu.mutate({
      id: lead.id,
      input: {
        hoTen: hoTen.trim(),
        soDienThoai: chuanHoaSdt(soDienThoai) || undefined,
        email: email.trim() || undefined,
        facebookUrl: facebookUrl.trim() || undefined,
        diaChi: diaChi.trim(),
        cccd: cccd.trim() || undefined,
        ngayCapCccd,
        locationId: suaDuocClb ? locationId || undefined : undefined,
        quanTam,
        mucTieu,
        nganSachThang: nganSach,
        ghiChuKhach: ghiChuKhach.trim() || undefined,
        nhuCau: nhuCau.trim() || undefined,
        dichVuQuanTamId: qt.laDichVu ? quanTam[0] : lead.dichVuQuanTamId,
        nguonId: nguonId || undefined,
        nguonChiTietId: nguonChiTietId || undefined,
        hoSoMoRong: doiMoRong,
        lyDoSua: canLyDo ? lyDoSua.trim() || undefined : undefined,
      },
    }, {
      onSuccess: (moi) => {
        if (moi.khachHang.hoTen !== hoTen.trim()) toast.info(t('lead.hoSo.daGuiYeuCauDoiTen'), 7000);
        onXong();
      },
    });
  }

  /* Một ô hồ sơ mở rộng (không phải ô đồng ý). */
  const oMoRong = (o: OHoSo) => (
    <FormField
      key={o.khoa}
      label={t(`lead.hsmr.o.${o.khoa}`)}
      htmlFor={`hsmr-${o.khoa}`}
      error={loiMay?.fieldError(o.khoa)}
    >
      <ONhap
        o={o}
        giaTri={gt[o.khoa] ?? ''}
        lyDoNa={hs.khongApDung[o.khoa]}
        onChange={(v) => setGt((cu) => ({ ...cu, [o.khoa]: v }))}
      />
    </FormField>
  );

  return (
    <form onSubmit={gui} className="space-y-4" noValidate>
      <MucDayDu baoGia={dayDu.baoGia} dungThu={dayDu.dungThu} onChip={toiO} />

      <Nhom tieuDe={t('lead.hoSo.nhom.lienHe')}>
        <FormField label={t('lead.truong.hoTen')} htmlFor="hs-ten" required error={hien('hoTen')}>
          <input id="hs-ten" className="field" value={hoTen} onChange={(e) => setHoTen(e.target.value)} />
        </FormField>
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
        <FormField label={t('chung.email')} htmlFor="hs-email" error={hien('email')}>
          <input
            id="hs-email"
            type="email"
            inputMode="email"
            autoComplete="off"
            className="field"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
          />
        </FormField>
        <FormField label={t('lead.truong.facebook')} htmlFor="hs-fb" error={hien('facebookUrl')}>
          <input id="hs-fb" className="field" value={facebookUrl} onChange={(e) => setFacebookUrl(e.target.value)} />
        </FormField>
        <div className="sm:col-span-2">
          <FormField label={t('chung.diaChi')} htmlFor="hs-dc" error={hien('diaChi')} hint={t('lead.hoSo.diaChiGoiY')}>
            <input id="hs-dc" className="field" value={diaChi} onChange={(e) => setDiaChi(e.target.value)} />
          </FormField>
        </div>
        <FormField
          label={t('chung.cccd')}
          htmlFor="hs-cccd"
          error={hien('cccd')}
          hint={lead.cccdCuoi4 ? t('chung.cccdDangLuu', { so: lead.cccdCuoi4 }) : t('lead.hoSo.diaChiGoiY')}
        >
          <input
            id="hs-cccd"
            className="field tabular-nums"
            autoComplete="off"
            maxLength={20}
            value={cccd}
            onChange={(e) => setCccd(e.target.value)}
          />
        </FormField>
        <FormField label={t('chung.ngayCapCccd')} htmlFor="hs-ngay-cap" error={hien('ngayCapCccd')}>
          <NgayInput
            id="hs-ngay-cap"
            className="field"
            value={ngayCapCccd}
            onChange={(e) => setNgayCapCccd(e.target.value)}
          />
        </FormField>
        {canLyDo ? (
          <FormField
            label={t('lead.hoSo.lyDoSua')}
            htmlFor="hs-ly-do"
            hint={t('lead.hoSo.lyDoSuaGoiY')}
            error={hien('lyDoSua')}
          >
            <input id="hs-ly-do" className="field" value={lyDoSua} onChange={(e) => setLyDoSua(e.target.value)} />
          </FormField>
        ) : null}
      </Nhom>

      <Nhom tieuDe={t('lead.hoSo.nhom.nhuCau')}>
        <div className="sm:col-span-2">
          <FormField label={t('lead.truong.quanTam')} htmlFor="hs-qt" error={hien('quanTam')}>
            <ChonNhieuThe
              id="hs-qt"
              muc={qt.muc.map((m) => ({ giaTri: m.ma, nhan: m.ten }))}
              giaTri={quanTam}
              onChange={setQuanTam}
              placeholder={t('lead.hoSo.chonQuanTam')}
            />
          </FormField>
        </div>
        <div className="sm:col-span-2">
          <FormField label={t('lead.truong.mucTieu')} htmlFor="hs-mt" error={hien('mucTieu')}>
            <ChonNhieuThe
              id="hs-mt"
              muc={mt.map((m) => ({ giaTri: m.ma, nhan: m.ten }))}
              giaTri={mucTieu}
              onChange={setMucTieu}
              placeholder={t('lead.hoSo.chonMucTieu')}
            />
          </FormField>
        </div>
        <FormField
          label={t('lead.truong.clb')}
          htmlFor="hs-clb"
          error={hien('locationId')}
          hint={suaDuocClb ? undefined : t('lead.hoSo.clbDaChot')}
        >
          <select
            id="hs-clb"
            className="field"
            value={locationId}
            onChange={(e) => setLocationId(e.target.value)}
            disabled={!suaDuocClb}
          >
            <option value="">{t('lead.chuaGanClb')}</option>
            {locations.map((l) => (
              <option key={l.id} value={l.id}>
                {l.name}
              </option>
            ))}
            {lead.locationId && !locations.some((l) => l.id === lead.locationId) ? (
              <option value={lead.locationId}>{lead.locationTen ?? lead.locationId}</option>
            ) : null}
          </select>
        </FormField>
        <FormField label={t('lead.hoSo.nganSach')} htmlFor="hs-ns" error={hien('nganSachThang')}>
          <MoneyInput
            id="hs-ns"
            className="text-left"
            value={nganSach}
            onValueChange={(v) => setNganSach(v > 0 ? v : null)}
            placeholder="0"
          />
        </FormField>
        {O_HO_SO.filter((o) => o.nhom === 'nhuCau').map(oMoRong)}
        <div className="sm:col-span-2">
          <FormField label={t('lead.truong.nhuCau')} htmlFor="hs-nc">
            <textarea
              id="hs-nc"
              rows={2}
              className="field resize-none"
              value={nhuCau}
              onChange={(e) => setNhuCau(e.target.value)}
            />
          </FormField>
        </div>
      </Nhom>

      <Nhom tieuDe={t('lead.hoSo.nhom.nguon')}>
        <FormField label={t('lead.truong.nguon')} htmlFor="hs-nguon" hint={<NutSuaNguon />}>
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
        <div className="sm:col-span-2">
          <FormField label={t('lead.truong.ghiChuKhach')} htmlFor="hs-gck">
            <textarea
              id="hs-gck"
              rows={2}
              className="field resize-none"
              placeholder={t('lead.hoSo.ghiChuKhachPh')}
              value={ghiChuKhach}
              onChange={(e) => setGhiChuKhach(e.target.value)}
            />
          </FormField>
        </div>
      </Nhom>

      {moGiamHo ? (
        <Nhom tieuDe={t('lead.hoSo.nhom.giamHo')}>
          <p className={cn('text-xs sm:col-span-2', duoi18 && !(gh.giamHoHoTen ?? '').trim() ? 'text-warn' : 'text-muted')}>
            {t('lead.hoSo.giamHoGoiY')}
          </p>
          {GUARDIAN_KEYS.map((k) => (
            <FormField key={k} label={t(`lead.hsmr.o.${k}`)} htmlFor={`hsmr-${k}`} error={loiMay?.fieldError(k)}>
              <input
                id={`hsmr-${k}`}
                className={cn('field', (k === 'giamHoSdt' || k === 'giamHoCccd') && 'tabular-nums')}
                inputMode={k === 'giamHoSdt' ? 'tel' : undefined}
                maxLength={k === 'giamHoHoTen' ? 150 : k === 'giamHoCccd' ? 20 : 30}
                placeholder={k === 'giamHoQuanHe' ? t('lead.hoSo.giamHoQuanHeGoiY') : undefined}
                value={gh[k] ?? ''}
                onFocus={(e) => {
                  /* The stored ID number shows as ••••1234: typing replaces it. */
                  if (k === 'giamHoCccd' && e.target.value.startsWith('••••')) e.target.select();
                }}
                onChange={(e) => setGh((cu) => ({ ...cu, [k]: e.target.value }))}
              />
            </FormField>
          ))}
        </Nhom>
      ) : null}

      {NHOM_THU_GON.map((n) => {
        const ds = O_HO_SO.filter((o) => o.nhom === n);
        const daDien = ds.filter((o) =>
          laDongY(o) ? dy[o.khoa] : Boolean((gt[o.khoa] ?? '').trim()) || Boolean(hs.khongApDung[o.khoa]),
        ).length;
        /* Lỗi từ backend nằm trong nhóm đang đóng thì vẫn phải thấy. */
        const coLoi = ds.some((o) => loiMay?.fieldError(o.khoa));
        const mo = moNhom.has(n) || coLoi;
        return (
          <section key={n} className="rounded-card border border-line">
            <button
              type="button"
              className="flex w-full items-center justify-between gap-2 px-3 py-2 text-left"
              aria-expanded={mo}
              onClick={() => batNhom(n)}
            >
              <span className="text-sm font-semibold text-ink">{t(`lead.hoSo.nhom.${n}`)}</span>
              <span className="flex items-center gap-2 text-xs text-muted">
                <span className={cn('tabular-nums', daDien === ds.length && 'text-ok')}>
                  {t('lead.hoSo.daDien', { so: daDien, tong: ds.length })}
                </span>
                <ChevronDown className={cn('h-4 w-4 transition-transform', mo && 'rotate-180')} aria-hidden />
              </span>
            </button>
            {mo ? (
              <div className="grid gap-3 border-t border-line p-3 sm:grid-cols-2">
                {ds
                  .filter((o) => !laDongY(o))
                  .map((o) =>
                    o.kieu === 'textarea' ? (
                      <div key={o.khoa} className="sm:col-span-2">
                        {oMoRong(o)}
                      </div>
                    ) : (
                      oMoRong(o)
                    ),
                  )}
                {ds.some(laDongY) ? (
                  <div className="space-y-1.5 sm:col-span-2">
                    {ds.filter(laDongY).map((o) => (
                      <label key={o.khoa} className="flex items-start gap-2 text-sm text-ink">
                        <input
                          id={`hsmr-${o.khoa}`}
                          type="checkbox"
                          className="mt-0.5 h-4 w-4 shrink-0 accent-brand"
                          checked={dy[o.khoa] ?? false}
                          onChange={(e) => setDy((cu) => ({ ...cu, [o.khoa]: e.target.checked }))}
                        />
                        <span>
                          {t(`lead.hsmr.o.${o.khoa}`)}
                          {dy[o.khoa] && hs.giaTri[o.khoa] ? (
                            <span className="ml-1 text-xs text-muted">· {fmtDate(String(hs.giaTri[o.khoa]))}</span>
                          ) : null}
                        </span>
                      </label>
                    ))}
                  </div>
                ) : null}
              </div>
            ) : null}
          </section>
        );
      })}

      {/* Dính đáy vùng cuộn của hộp thoại (bù phần đệm py-4 / px-5 của khung). */}
      <div className="sticky -bottom-4 -mx-5 flex items-center justify-between gap-2 border-t border-line bg-surface px-5 py-3">
        <span className="text-xs text-muted">{soDoi ? t('lead.hoSo.soDoi', { so: soDoi }) : null}</span>
        <span className="flex gap-2">
          <Button variant="ghost" onClick={onXong}>
            {t('action.huy')}
          </Button>
          <Button type="submit" disabled={!soDoi || luu.isPending}>
            {luu.isPending ? t('state.dangLuu') : t('lead.hoSo.luu')}
          </Button>
        </span>
      </div>
    </form>
  );
}

/** Nhóm luôn mở: tiêu đề nhỏ + lưới hai cột. */
function Nhom({ tieuDe, children }: { tieuDe: string; children: ReactNode }) {
  return (
    <fieldset>
      <legend className="mb-2 text-xs font-bold uppercase tracking-wide text-muted">{tieuDe}</legend>
      <div className="grid gap-3 sm:grid-cols-2">{children}</div>
    </fieldset>
  );
}
