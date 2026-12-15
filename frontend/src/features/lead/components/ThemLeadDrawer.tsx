'use client';

import { useMemo, useRef, useState, type FormEvent } from 'react';
import { AlertCircle, ChevronDown, Database, MapPin, MessagesSquare, Target, UserRound } from 'lucide-react';
import { Button, ChonMot, ChonNhieuThe, Drawer, FormField, MoneyInput, NhomChon } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api/types';
import { ApiError } from '@/lib/api';
import { useChuaLuu } from '@/lib/hooks/useChuaLuu';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { cn } from '@/lib/utils';
import { chuanHoaSdt, loiLienHe, loiSdt, nguoiPhuTrachCua } from '../flow';
import { danhMucMucTieu, danhMucQuanTam, loiEmail } from '../hoSoLead';
import { O_HO_SO, laOHoSoMoRong, tinhDayDu } from '../hoSoMoRong';
import { useTimKhach } from '../hooks/useLead';
import { useTaoLead } from '../hooks/useLeadMutations';
import type { DanhMucLead, GiaTriHoSo, TaoLeadInput } from '../types';
import { MucDayDu } from './chi-tiet/HoSoXem';
import { ONhapHoSo } from './chi-tiet/ONhapHoSo';
import { StagePill } from './NhanLead';
import { NutSuaNguon } from './NutSuaNguon';

/* Tiếp nhận lead — bước 1 của flow.

   Thứ tự ô theo đúng thông tin flow yêu cầu: Nguồn (Page / Báo cáo Data) →
   Tên → Facebook → SĐT → Nhu cầu. Chỉ cần SĐT hoặc Facebook
   (ck_customers_has_contact); trạng thái "Có số / Chưa có số" tự tính.

   F13 (17/11): nhập luôn hồ sơ ngay lúc tiếp nhận — Email, Quan tâm, Mục tiêu, Ngân sách,
   Vấn đề, Thời điểm bắt đầu; nhóm "Thêm thông tin" (thu gọn) có đủ các ô hồ sơ bước 1–2,
   tức đủ ô của mốc "Đủ để báo giá". Không ô nào trong số đó bắt buộc. Thanh % chạy khi gõ.

   Trước khi tạo, dò khách cũ theo SĐT / PSID: trùng khách đang có lead mở thì
   chặn (ux_leads_one_open_per_customer) và mời mở lead đó; trùng khách không
   có lead mở thì tạo cơ hội mới trên khách cũ, không sinh customers mới. */

/* Ô hồ sơ mở rộng hiện thẳng ở nhóm Nhu cầu; các ô bước ≤ 2 khác vào nhóm "Thêm thông tin". */
const O_NHU_CAU = O_HO_SO.filter((o) => o.nhom === 'nhuCau');
const O_THEM = O_HO_SO.filter((o) => o.buoc <= 2 && o.nhom !== 'nhuCau' && o.kieu !== 'consent');
/* Ô cơ bản → id ô trong form (chip "còn thiếu" cuộn tới đúng ô). */
const ID_O_CO_BAN: Record<string, string> = {
  hoTen: 'tl-ten',
  soDienThoai: 'tl-sdt',
  email: 'tl-email',
  clb: 'tl-clb',
  quanTam: 'tl-qt',
  mucTieu: 'tl-mt',
  nganSachThang: 'tl-ns',
};

interface Props {
  open: boolean;
  onClose: () => void;
  danhMuc?: DanhMucLead;
  locations: Location[];
  /** Không dùng nữa: lead mới mặc định vào kho chung. */
  locationMacDinh?: string;
  onDaTao: (id: string) => void;
  onMoLead: (id: string) => void;
  /** Sale chọn sẵn — màn Việc của tôi điền chính người đang đăng nhập. */
  saleMacDinh?: string;
}

export function ThemLeadDrawer({ open, onClose, danhMuc, locations, onDaTao, onMoLead, saleMacDinh }: Props) {
  const t = useT();
  const tao = useTaoLead();

  const nguonFlow = danhMuc?.nguon.filter((n) => n.ma === 'PAGE' || n.ma === 'DATA_REPORT') ?? [];
  const nguonKhac = danhMuc?.nguon.filter((n) => n.ma !== 'PAGE' && n.ma !== 'DATA_REPORT') ?? [];

  const [nguonId, setNguonId] = useState('');
  const [nguonChiTietId, setNguonChiTietId] = useState('');
  const [hoTen, setHoTen] = useState('');
  const [facebookUrl, setFacebookUrl] = useState('');
  const [facebookPsid, setFacebookPsid] = useState('');
  const [soDienThoai, setSoDienThoai] = useState('');
  const [nhuCau, setNhuCau] = useState('');
  const [dichVuId, setDichVuId] = useState('');
  /* Mặc định kho chung: lead gắn CLB khi chốt hợp đồng. */
  const [locationId, setLocationId] = useState('');
  const [saleId, setSaleId] = useState(saleMacDinh ?? '');
  const [walkIn, setWalkIn] = useState(false);
  const [daGui, setDaGui] = useState(false);
  /* Hồ sơ nhập ngay lúc tiếp nhận (F13). */
  const [email, setEmail] = useState('');
  const [quanTam, setQuanTam] = useState<string[]>([]);
  const [mucTieu, setMucTieu] = useState<string[]>([]);
  const [nganSach, setNganSach] = useState<number | null>(null);
  const [gt, setGt] = useState<Record<string, string>>({});
  const [moThem, setMoThem] = useState(false);
  const qt = danhMucQuanTam(danhMuc);
  const mt = danhMucMucTieu(danhMuc);
  const doiGt = (khoa: string, v: string) => setGt((cu) => ({ ...cu, [khoa]: v }));
  const soThemDaDien = O_THEM.filter((o) => (gt[o.khoa] ?? '').trim()).length;

  const nguonChon = danhMuc?.nguon.find((n) => n.id === nguonId);
  const laPage = nguonChon?.ma === 'PAGE';
  const chiTietCuaNguon = danhMuc?.nguonChiTiet.filter((c) => c.nguonId === nguonId) ?? [];
  const nguoiCuaClb = nguoiPhuTrachCua(danhMuc).filter((s) => !locationId || s.locationId === locationId);

  /* Dò khách cũ */
  const sdtChuan = chuanHoaSdt(soDienThoai);
  const sdtDo = useDebouncedValue(sdtChuan, 350);
  const psidDo = useDebouncedValue(laPage ? facebookPsid.trim() : '', 350);
  const tim = useTimKhach({
    soDienThoai: sdtDo || undefined,
    facebookPsid: psidDo || undefined,
    locationId: locationId || undefined,
    dichVuQuanTamId: locationId ? dichVuId || undefined : undefined,
  });
  const khachCu = tim.data ?? null;
  /* SYS-01: trùng SĐT chỉ cảnh báo — người tạo chọn "đúng người này" (mặc định) hoặc "người
     khác" kèm lý do. Trùng PSID thì không có lựa chọn: PSID là của đúng một người. */
  const [nguoiKhac, setNguoiKhac] = useState(false);
  const [lyDoNguoiKhac, setLyDoNguoiKhac] = useState('');
  const trungPsid = Boolean(psidDo && khachCu?.khachHang.facebookPsid === psidDo);
  const choNguoiKhac = Boolean(khachCu && sdtDo && !trungPsid);
  const laNguoiKhac = choNguoiKhac && nguoiKhac;
  /* SRS 6.4: chỉ chặn khi lead mở trùng đúng CLB + loại nhu cầu đang chọn (máy chủ chỉ trả lead
     đó khi đã có CLB). Chưa chọn CLB thì lead mở chỉ là thông tin. */
  const biChan = Boolean(khachCu?.leadDangMo) && !laNguoiKhac && Boolean(locationId);

  /* Kiểm tra phía màn (DB kiểm lại lần nữa) */
  const loiMay = tao.error instanceof ApiError ? tao.error : null;

  /* CHUAN_UI §4: Enter chuyển ô, hỏi trước khi bỏ form đang nhập dở, lỗi thì về ô lỗi đầu. */
  const formRef = useRef<HTMLFormElement>(null);
  useEnterChuyenO(formRef, open);
  const giaTriForm = { nguonId, nguonChiTietId, hoTen, facebookUrl, facebookPsid, soDienThoai, nhuCau, dichVuId, locationId, saleId, walkIn, lyDoNguoiKhac, email, quanTam, mucTieu, nganSach, gt };
  const chuaLuu = useChuaLuu(giaTriForm, giaTriForm) && !tao.isPending;
  const [lanGuiLoi, setLanGuiLoi] = useState(0);
  useFocusLoiDau(formRef, lanGuiLoi || tao.error);
  const loi = useMemo(() => {
    const e: Record<string, string | undefined> = {};
    if (!nguonId) e.nguonId = t('lead.loi.chonNguon');
    if (!hoTen.trim()) e.hoTen = t('lead.loi.nhapTen');
    const sdt = loiSdt(soDienThoai);
    if (sdt) e.soDienThoai = t(sdt);
    const lh = loiLienHe(soDienThoai, facebookUrl, facebookPsid);
    if (lh) e.lienHe = t(lh);
    if (walkIn && !locationId) e.locationId = t('lead.loi.walkInCanClb');
    if (laNguoiKhac && !lyDoNguoiKhac.trim()) e.lyDoNguoiKhac = t('lead.them.canLyDoNguoiKhac');
    const em = loiEmail(email);
    if (em) e.email = t(em);
    return e;
  }, [nguonId, hoTen, soDienThoai, facebookUrl, facebookPsid, locationId, walkIn, laNguoiKhac, lyDoNguoiKhac, email, t]);

  /* Mức "Đủ để báo giá / tập thử" tính trên các ô đang gõ — điền tới đâu thanh chạy tới đó. */
  const dayDu = useMemo(() => {
    const giaTri: Record<string, GiaTriHoSo> = {};
    for (const [khoa, v] of Object.entries(gt)) if (v.trim()) giaTri[khoa] = v.trim();
    return tinhDayDu({
      khachHang: { hoTen: hoTen.trim(), soDienThoai: sdtChuan || undefined, email: email.trim() || undefined },
      nguon: nguonChon,
      locationId: locationId || null,
      quanTam,
      mucTieu,
      nganSachThang: nganSach,
      hoSoMoRong: { giaTri, khongApDung: {} },
    });
  }, [gt, hoTen, sdtChuan, email, nguonChon, locationId, quanTam, mucTieu, nganSach]);

  /** Chip "còn thiếu": mở nhóm chứa ô đó (nếu đang thu gọn) rồi đưa con trỏ tới ô. */
  function toiO(khoa: string, coBan: boolean) {
    if (!coBan && O_THEM.some((o) => o.khoa === khoa)) setMoThem(true);
    const id = coBan ? ID_O_CO_BAN[khoa] : laOHoSoMoRong(khoa) ? `hsmr-${khoa}` : undefined;
    requestAnimationFrame(() => {
      const o = id ? document.getElementById(id) : null;
      o?.scrollIntoView({ block: 'center' });
      o?.focus({ preventScroll: true });
    });
  }
  const hopLe = Object.values(loi).every((v) => !v);
  const hien = (k: string) => (daGui ? loi[k] : undefined) ?? loiMay?.fieldError(k);

  function gui(e: FormEvent) {
    e.preventDefault();
    setDaGui(true);
    if (!hopLe || biChan) {
      setLanGuiLoi((n) => n + 1);
      return;
    }
    const input: TaoLeadInput = {
      hoTen: hoTen.trim(),
      soDienThoai: sdtChuan || undefined,
      facebookUrl: facebookUrl.trim() || undefined,
      facebookPsid: laPage ? facebookPsid.trim() || undefined : undefined,
      nguonId,
      nguonChiTietId: nguonChiTietId || undefined,
      nhuCau: nhuCau.trim() || undefined,
      dichVuQuanTamId: dichVuId || undefined,
      locationId: locationId || undefined,
      saleId: saleId || undefined,
      walkIn,
      khachHangId: khachCu && !khachCu.leadDangMo && !laNguoiKhac ? khachCu.khachHang.id : undefined,
      nguoiKhac: laNguoiKhac || undefined,
      lyDoNguoiKhac: laNguoiKhac ? lyDoNguoiKhac.trim() : undefined,
      email: email.trim() || undefined,
      /* Danh mục Quan tâm chưa cấu hình → ô Quan tâm là danh sách dịch vụ: gửi qua Dịch vụ quan tâm. */
      quanTam: !qt.laDichVu && quanTam.length ? quanTam : undefined,
      mucTieu: mucTieu.length ? mucTieu : undefined,
      nganSachThang: nganSach ?? undefined,
      hoSoMoRong: (() => {
        const giaTri: Record<string, string> = {};
        for (const [khoa, v] of Object.entries(gt)) if (v.trim()) giaTri[khoa] = v.trim();
        return Object.keys(giaTri).length ? { giaTri } : undefined;
      })(),
    };
    if (qt.laDichVu && quanTam.length && !input.dichVuQuanTamId) input.dichVuQuanTamId = quanTam[0];
    tao.mutate(input, {
      onSuccess: (lead) => {
        onDaTao(lead.id);
        onClose();
      },
    });
  }

  const stageDuKien = walkIn ? 'visited' : saleId ? 'assigned' : 'new';

  return (
    <Drawer
      open={open}
      onOpenChange={(o) => {
        if (!o) onClose();
      }}
      title={t('lead.them.tieuDe')}
      description={t('lead.them.moTa')}
      size="xl"
      chuaLuu={chuaLuu}
      focusODau
      footer={
        <>
          <span className="mr-auto flex items-center gap-1.5 text-xs text-muted">
            {t('lead.them.seVao')} <StagePill stage={stageDuKien} />
          </span>
          <Button variant="ghost" onClick={onClose}>
            {t('action.huy')}
          </Button>
          <Button type="submit" form="them-lead-form" disabled={tao.isPending || biChan}>
            {tao.isPending ? t('state.dangLuu') : t('lead.them.tao')}
          </Button>
        </>
      }
    >
      <form id="them-lead-form" ref={formRef} onSubmit={gui} className="space-y-5" noValidate>
        <MucDayDu baoGia={dayDu.baoGia} dungThu={dayDu.dungThu} onChip={toiO} />

        {/* Nguồn */}
        <fieldset className="space-y-2">
          <legend className="text-sm font-medium text-ink">
            {t('lead.truong.nguon')} <span className="text-bad">*</span>
          </legend>
          <NhomChon
            aria-label={t('lead.truong.nguon')}
            value={nguonId}
            onChange={(v) => {
              setNguonId(v);
              setNguonChiTietId('');
            }}
            options={nguonFlow.map((n) => ({
              value: n.id,
              label: n.ma === 'PAGE' ? t('lead.nguon.page') : t('lead.nguon.data'),
              icon: n.ma === 'PAGE' ? MessagesSquare : Database,
            }))}
          />
          {nguonKhac.length ? (
            <select
              aria-label={t('lead.them.nguonKhac')}
              className={cn('field text-sm', nguonKhac.some((n) => n.id === nguonId) ? 'border-brand' : '')}
              value={nguonKhac.some((n) => n.id === nguonId) ? nguonId : ''}
              onChange={(e) => {
                setNguonId(e.target.value);
                setNguonChiTietId('');
              }}
            >
              <option value="">{t('lead.them.nguonKhac')}</option>
              {nguonKhac.map((n) => (
                <option key={n.id} value={n.id}>
                  {n.ten}
                </option>
              ))}
            </select>
          ) : null}
          {hien('nguonId') ? <p className="text-xs text-bad">{hien('nguonId')}</p> : null}
          {chiTietCuaNguon.length ? (
            <select
              aria-label={t('lead.truong.nguonChiTiet')}
              className="field text-sm"
              value={nguonChiTietId}
              onChange={(e) => setNguonChiTietId(e.target.value)}
            >
              <option value="">{t('lead.them.chonChiTiet')}</option>
              {chiTietCuaNguon.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.ten}
                </option>
              ))}
            </select>
          ) : null}
          <NutSuaNguon />
        </fieldset>

        {/* Thông tin khách */}
        <fieldset className="space-y-3">
          <legend className="mb-1 flex items-center gap-1.5 text-sm font-semibold text-ink">
            <UserRound className="h-4 w-4 text-muted" aria-hidden />
            {t('lead.them.khach')}
          </legend>
          <div className="grid gap-3 sm:grid-cols-2">
            <FormField label={t('lead.truong.hoTen')} htmlFor="tl-ten" required error={hien('hoTen')}>
              <input id="tl-ten" className="field" value={hoTen} onChange={(e) => setHoTen(e.target.value)} autoComplete="off" />
            </FormField>
            <FormField label={t('chung.email')} htmlFor="tl-email" error={hien('email')}>
              <input
                id="tl-email"
                type="email"
                inputMode="email"
                autoComplete="off"
                className="field"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
              />
            </FormField>
          </div>
          <div className="grid gap-3 sm:grid-cols-2">
            <FormField label={t('lead.truong.facebook')} htmlFor="tl-fb" error={hien('facebookUrl')}>
              <input
                id="tl-fb"
                className="field"
                value={facebookUrl}
                onChange={(e) => setFacebookUrl(e.target.value)}
                placeholder="facebook.com/…"
              />
            </FormField>
            <FormField label={t('lead.truong.sdt')} htmlFor="tl-sdt" error={hien('soDienThoai')}>
              <input
                id="tl-sdt"
                className="field tabular-nums"
                inputMode="tel"
                value={soDienThoai}
                onChange={(e) => setSoDienThoai(e.target.value)}
                placeholder="09xx xxx xxx"
              />
            </FormField>
          </div>
          {laPage ? (
            <FormField label={t('lead.truong.psid')} htmlFor="tl-psid" hint={t('lead.them.psidGoiY')} error={hien('facebookPsid')}>
              <input id="tl-psid" className="field font-mono text-sm" value={facebookPsid} onChange={(e) => setFacebookPsid(e.target.value)} />
            </FormField>
          ) : null}

          <div className="flex flex-wrap items-center gap-2 text-xs">
            <span className="text-muted">{t('lead.them.trangThaiSo')}</span>
            <span
              className={cn(
                'rounded-md px-1.5 py-0.5 font-semibold',
                sdtChuan && !loi.soDienThoai ? 'bg-pill-ok-bg text-pill-ok-fg' : 'bg-pill-warn-bg text-pill-warn-fg',
              )}
            >
              {sdtChuan && !loi.soDienThoai ? t('lead.lienHe.coSo') : t('lead.lienHe.chuaCoSo')}
            </span>
            {daGui && loi.lienHe ? <span className="text-bad">{loi.lienHe}</span> : null}
          </div>

          {khachCu ? (
            <div
              role="status"
              className={cn(
                'flex gap-2 rounded-control border p-3 text-sm',
                biChan ? 'border-bad/40 bg-pill-bad-bg text-pill-bad-fg' : 'border-info/40 bg-pill-bg text-pill-fg',
              )}
            >
              <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
              <div className="min-w-0 space-y-1">
                <p className="font-semibold">
                  {t('lead.them.khachCu', { ma: khachCu.khachHang.maKhach, ten: khachCu.khachHang.hoTen })}
                </p>
                {khachCu.daChe ? (
                  <p className="text-xs">{t('lead.them.khachClbKhac', { sdt: khachCu.khachHang.soDienThoai ?? '' })}</p>
                ) : null}
                {choNguoiKhac ? (
                  <div className="flex flex-wrap gap-3 text-xs" role="radiogroup" aria-label={t('lead.them.laAi')}>
                    <label className="flex items-center gap-1">
                      <input type="radio" checked={!nguoiKhac} onChange={() => setNguoiKhac(false)} />
                      {t('lead.them.dungNguoiNay')}
                    </label>
                    <label className="flex items-center gap-1">
                      <input type="radio" checked={nguoiKhac} onChange={() => setNguoiKhac(true)} />
                      {t('lead.them.nguoiKhac')}
                    </label>
                  </div>
                ) : null}
                {laNguoiKhac ? (
                  <FormField label={t('lead.them.lyDoNguoiKhac')} htmlFor="tl-nk" required error={hien('lyDoNguoiKhac')}>
                    <input
                      id="tl-nk"
                      className="field text-sm"
                      value={lyDoNguoiKhac}
                      onChange={(e) => setLyDoNguoiKhac(e.target.value)}
                      placeholder={t('lead.them.lyDoNguoiKhacGoiY')}
                    />
                  </FormField>
                ) : khachCu.leadDangMo ? (
                  <>
                    <p className="flex flex-wrap items-center gap-1">
                      {t('lead.them.dangCoLeadMo', { clb: khachCu.leadDangMo.locationTen ?? t('lead.chuaGanClb') })}
                      <StagePill stage={khachCu.leadDangMo.stage} />
                    </p>
                    {biChan ? <p className="text-xs">{t('lead.them.trungNhuCau')}</p> : null}
                    <Button size="sm" variant="ghost" onClick={() => onMoLead(khachCu.leadDangMo!.id)}>
                      {t('lead.them.moLeadDo')}
                    </Button>
                  </>
                ) : (
                  <p>{t('lead.them.taoTrenKhachCu')}</p>
                )}
              </div>
            </div>
          ) : null}

        </fieldset>

        {/* Thêm thông tin — đủ ô hồ sơ bước 1–2 (mốc báo giá); thu gọn để form tiếp nhận nhanh vẫn ngắn. */}
        <fieldset className="space-y-3">
          <legend className="sr-only">{t('lead.them.themThongTin')}</legend>
          <Button
            variant="ghost"
            className="w-full justify-between"
            aria-expanded={moThem}
            aria-controls="tl-them"
            onClick={() => setMoThem((m) => !m)}
          >
            <span>
              {t('lead.them.themThongTin')}
              <span className="ml-2 text-xs font-normal text-muted">
                {t('lead.them.daDien', { so: soThemDaDien, tong: O_THEM.length })}
              </span>
            </span>
            <ChevronDown className={cn('h-4 w-4 transition-transform', moThem && 'rotate-180')} aria-hidden />
          </Button>
          {moThem ? (
            <div id="tl-them" className="grid gap-3 sm:grid-cols-2">
              {O_THEM.map((o) => (
                <div key={o.khoa} className={cn(o.kieu === 'textarea' && 'sm:col-span-2')}>
                  <FormField label={t(`lead.hsmr.o.${o.khoa}`)} htmlFor={`hsmr-${o.khoa}`} error={hien(o.khoa)}>
                    <ONhapHoSo o={o} giaTri={gt[o.khoa] ?? ''} onChange={(v) => doiGt(o.khoa, v)} />
                  </FormField>
                </div>
              ))}
            </div>
          ) : null}
        </fieldset>

        {/* Nhu cầu */}
        <fieldset className="space-y-3">
          <legend className="mb-1 flex items-center gap-1.5 text-sm font-semibold text-ink">
            <Target className="h-4 w-4 text-muted" aria-hidden />
            {t('lead.hoSo.nhom.nhuCau')}
          </legend>
          <div className="grid gap-3 sm:grid-cols-2">
            {qt.laDichVu ? null : (
              <div className="sm:col-span-2">
                <FormField label={t('lead.truong.quanTam')} htmlFor="tl-qt" error={hien('quanTam')}>
                  <ChonNhieuThe
                    id="tl-qt"
                    muc={qt.muc.map((m) => ({ giaTri: m.ma, nhan: m.ten }))}
                    giaTri={quanTam}
                    onChange={setQuanTam}
                    placeholder={t('lead.hoSo.chonQuanTam')}
                  />
                </FormField>
              </div>
            )}
            <div className="sm:col-span-2">
              <FormField label={t('lead.truong.mucTieu')} htmlFor="tl-mt" error={hien('mucTieu')}>
                <ChonNhieuThe
                  id="tl-mt"
                  muc={mt.map((m) => ({ giaTri: m.ma, nhan: m.ten }))}
                  giaTri={mucTieu}
                  onChange={setMucTieu}
                  placeholder={t('lead.hoSo.chonMucTieu')}
                />
              </FormField>
            </div>
            <FormField label={t('lead.hoSo.nganSach')} htmlFor="tl-ns" error={hien('nganSachThang')}>
              <MoneyInput
                id="tl-ns"
                className="text-left"
                value={nganSach}
                onValueChange={(v) => setNganSach(v > 0 ? v : null)}
                placeholder="0"
              />
            </FormField>
            <FormField label={t('lead.truong.dichVu')} htmlFor="tl-dv">
              <select id="tl-dv" className="field" value={dichVuId} onChange={(e) => setDichVuId(e.target.value)}>
                <option value="">{t('lead.chuaChon')}</option>
                {danhMuc?.dichVu.map((d) => (
                  <option key={d.id} value={d.id}>
                    {d.ten}
                  </option>
                ))}
              </select>
            </FormField>
            {O_NHU_CAU.map((o) => (
              <FormField key={o.khoa} label={t(`lead.hsmr.o.${o.khoa}`)} htmlFor={`hsmr-${o.khoa}`} error={hien(o.khoa)}>
                <ONhapHoSo o={o} giaTri={gt[o.khoa] ?? ''} onChange={(v) => doiGt(o.khoa, v)} />
              </FormField>
            ))}
            <div className="sm:col-span-2">
              <FormField label={t('lead.truong.nhuCau')} htmlFor="tl-nc">
                <textarea
                  id="tl-nc"
                  rows={2}
                  className="field resize-none"
                  value={nhuCau}
                  onChange={(e) => setNhuCau(e.target.value)}
                  placeholder={t('lead.them.nhuCauGoiY')}
                />
              </FormField>
            </div>
          </div>
        </fieldset>

        {/* Phân bổ */}
        <fieldset className="space-y-3">
          <legend className="mb-1 flex items-center gap-1.5 text-sm font-semibold text-ink">
            <MapPin className="h-4 w-4 text-muted" aria-hidden />
            {t('lead.them.phanBo')}
          </legend>
          <div className="grid gap-3 sm:grid-cols-2">
            <FormField
              label={t('lead.truong.clb')}
              htmlFor="tl-clb"
              required={walkIn}
              error={hien('locationId')}
              hint={locationId ? undefined : t('lead.them.clbGoiY')}
            >
              <select
                id="tl-clb"
                className="field"
                value={locationId}
                onChange={(e) => {
                  setLocationId(e.target.value);
                  setSaleId('');
                }}
              >
                <option value="">{t('lead.chuaGanClb')}</option>
                {locations.map((l) => (
                  <option key={l.id} value={l.id}>
                    {l.name}
                  </option>
                ))}
              </select>
            </FormField>
            <FormField label={t('lead.truong.nguoiPhuTrach')} htmlFor="tl-sale" hint={saleId ? undefined : t('lead.them.saleGoiY')}>
              {/* Danh sách người → ô chọn có tìm (CHUAN_UI §3). Bỏ chọn = chưa giao sale. */}
              <ChonMot
                id="tl-sale"
                muc={nguoiCuaClb.map((s) => ({ giaTri: s.id, nhan: s.hoTen, phu: t(`lead.nhom.${s.nhom}`) }))}
                giaTri={saleId}
                onChange={(v) => setSaleId(v ?? '')}
                placeholder={t('lead.chuaGiaoSale')}
                coTheXoa
              />
            </FormField>
          </div>
          <label className="flex cursor-pointer items-start gap-2 rounded-control border border-line p-3 text-sm hover:bg-brand-tint">
            <input type="checkbox" className="mt-0.5 h-4 w-4 accent-brand" checked={walkIn} onChange={(e) => setWalkIn(e.target.checked)} />
            <span>
              <span className="block font-medium text-ink">{t('lead.them.walkIn')}</span>
              <span className="block text-xs text-muted">{t('lead.them.walkInGoiY')}</span>
            </span>
          </label>
        </fieldset>
      </form>
    </Drawer>
  );
}
