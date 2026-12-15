'use client';

import { useState, type ReactNode } from 'react';
import Link from 'next/link';
import { ExternalLink, Loader2 } from 'lucide-react';
import { Button, Chip, FormField, MoneyInput, NgayGioInput, NgayInput } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useLocationScope, ALL_LOCATIONS } from '@/components/shell/LocationProvider';
import { useHopDongChoChot } from '../../hooks/useLead';
import { HopDongForm } from '@/features/hop-dong/components/HopDongForm';
import { nguoiTuVanTuDanhMuc } from '@/features/hop-dong/components/SaleBanChon';
import { useCreateHopDong } from '@/features/hop-dong/hooks/useHopDongMutations';
import { useKhuyenMaiDangChay } from '@/features/hop-dong/hooks/useNguonChon';
import type { HopDong } from '@/features/hop-dong/types';
import { hrefHopDong } from '@/features/hop-dong/duongDan';
import { useQueryClient } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import {
  useCapNhatLichHen,
  useChotDangKy,
  useChuyenGiaiDoan,
  useDatLichHen,
  useDatTapThu,
  useDongLead,
  useGhiNhanDen,
  useKetQuaTapThu,
  useThuTienHopDong,
} from '../../hooks/useLeadMutations';
import { bayGioODatetime, sangODatetime, tuODatetime, tuODatetimeHoacBayGio } from '../../thoiGian';
import { giaiDoanChuyenTay } from '../../flow';
import { moTaLoaiVe, useVeCuaLead } from '@/features/ve-trai-nghiem';

/* Khoá chống lặp cho một lần thu: sinh MỘT lần cho mỗi lượt điền form, giữ nguyên khi bấm lại
   (mạng chập chờn, lỗi giữa chừng) để backend nhận ra đó là cùng một lần thu, không ghi hai
   phiếu. Backend bắt buộc có khoá và không tự sinh (LeadHopDongService.ghiPhieuThu). */
function khoaChongLap(): string {
  return globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}
import type {
  DanhMucLead,
  HopDongRutGon,
  KetQuaTapThu,
  LeadChiTiet,
  LeadStage,
  LichHen,
  LoaiTapThu,
  PhuongThucThu,
  BuoiTapThu,
} from '../../types';

/** Hình thức thu tiền, cùng thứ tự với màn Bán hàng quầy. */
const PHUONG_THUC_THU: PhuongThucThu[] = ['tien-mat', 'chuyen-khoan', 'the'];

/* Các form chuyển bước. Mỗi form = một lệnh ở useLeadMutations, gọi xong thì
   onXong() để panel thu form lại. Lỗi field của backend gắn vào đúng ô. */

interface FormProps {
  lead: LeadChiTiet;
  danhMuc?: DanhMucLead;
  onXong: () => void;
}

/** Thân form trong hộp thoại thao tác. Tiêu đề do hộp thoại hiện (HopThaoTac),
    nên `tieuDe` ở đây chỉ còn làm nhãn cho trình đọc màn hình. */
function KhungForm({ tieuDe, children }: { tieuDe: string; children: ReactNode }) {
  return (
    <div className="space-y-3" aria-label={tieuDe} role="group">
      {children}
    </div>
  );
}

function NutForm({ pending, nhan, onHuy, danger }: { pending: boolean; nhan: string; onHuy: () => void; danger?: boolean }) {
  const t = useT();
  return (
    <div className="flex justify-end gap-2 border-t border-line pt-3">
      <Button variant="ghost" onClick={onHuy}>
        {t('action.huy')}
      </Button>
      <Button type="submit" variant={danger ? 'danger' : 'primary'} disabled={pending}>
        {pending ? t('state.dangLuu') : nhan}
      </Button>
    </div>
  );
}

function loiCua(err: unknown, field: string): string | undefined {
  return err instanceof ApiError ? err.fieldError(field) : undefined;
}

/* CLB diễn ra bước hẹn / đến / tập thử. Lead chưa gắn CLB thì người dùng chọn;
   mặc định CLB của lead, rồi CLB đang chọn trên thanh trên, rồi CLB duy nhất. */
function useClbThaoTac(lead: LeadChiTiet) {
  const { current, options } = useLocationScope();
  const macDinh =
    lead.locationId ??
    (current !== ALL_LOCATIONS ? current : undefined) ??
    (options.length === 1 ? (options[0]?.id ?? '') : '');
  const [clb, setClb] = useState(macDinh);
  return { clb, setClb, options };
}

function ChonClb({
  id,
  clb,
  setClb,
  options,
  loi,
  nhan,
}: {
  id: string;
  clb: string;
  setClb: (v: string) => void;
  options: { id: string; name: string }[];
  loi?: string;
  /** Mặc định "CLB diễn ra"; bước chốt gọi nó là "CLB ký hợp đồng". */
  nhan?: string;
}) {
  const t = useT();
  if (options.length <= 1 && clb) return null;
  return (
    <FormField label={nhan ?? t('lead.hanhDong.clbDienRa')} htmlFor={id} required error={loi}>
      <select id={id} className="field text-sm" value={clb} onChange={(e) => setClb(e.target.value)} required>
        <option value="">{t('lead.chuaChon')}</option>
        {options.map((o) => (
          <option key={o.id} value={o.id}>
            {o.name}
          </option>
        ))}
      </select>
    </FormField>
  );
}

/* ---------------- Bước 2 → 3: đặt lịch hẹn tư vấn ---------------- */

export function LichHenForm({ lead, danhMuc, onXong }: FormProps) {
  const t = useT();
  const dat = useDatLichHen();
  /* Sau demo 24/10: thời điểm liên hệ mặc định là lúc này, không phải +24 giờ. */
  const [macDinh] = useState(bayGioODatetime);
  const [batDau, setBatDau] = useState(macDinh);
  const [thoiLuong, setThoiLuong] = useState(45);
  const [nhanVienId, setNhanVienId] = useState(lead.saleId ?? '');
  const [ghiChu, setGhiChu] = useState('');
  const { clb, setClb, options } = useClbThaoTac(lead);
  const sale = danhMuc?.sale.filter((s) => s.locationId === clb) ?? [];

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        const iso = tuODatetimeHoacBayGio(batDau, macDinh);
        if (!iso || !clb) return;
        dat.mutate(
          { id: lead.id, input: { batDau: iso, thoiLuongPhut: thoiLuong, nhanVienId, ghiChu, locationId: clb } },
          { onSuccess: onXong },
        );
      }}
    >
      <KhungForm tieuDe={t('lead.hanhDong.datHen')}>
        <ChonClb id="lh-clb" clb={clb} setClb={setClb} options={options} loi={loiCua(dat.error, 'locationId')} />
        <div className="grid grid-cols-2 gap-2">
          <FormField label={t('lead.truong.gioHen')} htmlFor="lh-bd" required error={loiCua(dat.error, 'batDau')}>
            <NgayGioInput id="lh-bd" className="field text-sm" value={batDau} onChange={(e) => setBatDau(e.target.value)} required />
          </FormField>
          <FormField label={t('lead.truong.thoiLuong')} htmlFor="lh-tl">
            <select id="lh-tl" className="field text-sm" value={thoiLuong} onChange={(e) => setThoiLuong(Number(e.target.value))}>
              {[30, 45, 60, 90].map((p) => (
                <option key={p} value={p}>
                  {t('lead.phut', { so: p })}
                </option>
              ))}
            </select>
          </FormField>
        </div>
        <FormField label={t('lead.truong.tuVanVien')} htmlFor="lh-nv" required error={loiCua(dat.error, 'nhanVienId')}>
          <select id="lh-nv" className="field text-sm" value={nhanVienId} onChange={(e) => setNhanVienId(e.target.value)} required>
            <option value="">{t('lead.chuaChon')}</option>
            {sale.map((s) => (
              <option key={s.id} value={s.id}>
                {s.hoTen}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('lead.truong.ghiChu')} htmlFor="lh-gc">
          <input id="lh-gc" className="field text-sm" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} placeholder={t('lead.hanhDong.datHenGoiY')} />
        </FormField>
        <NutForm pending={dat.isPending} nhan={t('lead.hanhDong.datHenNut')} onHuy={onXong} />
      </KhungForm>
    </form>
  );
}

/* ---------------- Bước 3: dời / vắng / huỷ hẹn ---------------- */

export function CapNhatHenForm({
  lead,
  lichHen,
  ketQua,
  onXong,
}: FormProps & { lichHen: LichHen; ketQua: 'reschedule' | 'no_show' | 'cancelled' }) {
  const t = useT();
  const cn2 = useCapNhatLichHen();
  const [batDauMoi, setBatDauMoi] = useState(sangODatetime(new Date(Date.parse(lichHen.batDau) + 24 * 3600_000)));
  const [ghiChu, setGhiChu] = useState('');

  const tieuDe =
    ketQua === 'reschedule' ? t('lead.hanhDong.doiHen') : ketQua === 'no_show' ? t('lead.hanhDong.vangHen') : t('lead.hanhDong.huyHen');

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        cn2.mutate(
          {
            id: lead.id,
            lichHenId: lichHen.id,
            input: { ketQua, batDauMoi: ketQua === 'reschedule' ? tuODatetime(batDauMoi) : undefined, ghiChu: ghiChu.trim() || undefined },
          },
          { onSuccess: onXong },
        );
      }}
    >
      <KhungForm tieuDe={tieuDe}>
        {ketQua === 'reschedule' ? (
          <FormField label={t('lead.truong.gioMoi')} htmlFor="ch-bd" required error={loiCua(cn2.error, 'batDauMoi')}>
            <NgayGioInput id="ch-bd" className="field text-sm" value={batDauMoi} onChange={(e) => setBatDauMoi(e.target.value)} required />
          </FormField>
        ) : (
          <p className="text-xs text-muted">{t('lead.hanhDong.veChamSocGoiY')}</p>
        )}
        <FormField label={t('lead.truong.ghiChu')} htmlFor="ch-gc">
          <input id="ch-gc" className="field text-sm" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} />
        </FormField>
        <NutForm pending={cn2.isPending} nhan={t('chung.xacNhan')} onHuy={onXong} danger={ketQua !== 'reschedule'} />
      </KhungForm>
    </form>
  );
}

/* ---------------- Bước 4: khách lên CLB ---------------- */

export function DenClbForm({ lead, danhMuc, onXong }: FormProps) {
  const t = useT();
  const ghi = useGhiNhanDen();
  const [denLuc, setDenLuc] = useState(sangODatetime(new Date()));
  const [saleId, setSaleId] = useState(lead.saleId ?? '');
  const [ptId, setPtId] = useState('');
  const [ghiChu, setGhiChu] = useState('');
  const { clb, setClb, options } = useClbThaoTac(lead);
  const sale = danhMuc?.sale.filter((s) => s.locationId === clb) ?? [];
  const hlv = danhMuc?.hlv.filter((s) => s.locationId === clb) ?? [];

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        if (!clb) return;
        ghi.mutate(
          {
            id: lead.id,
            input: {
              locationId: clb,
              denLuc: tuODatetime(denLuc) ?? new Date().toISOString(),
              saleId: saleId || undefined,
              ptId: ptId || undefined,
              ghiChu: ghiChu.trim() || undefined,
            },
          },
          { onSuccess: onXong },
        );
      }}
    >
      <KhungForm tieuDe={lead.lichHen?.trangThai === 'scheduled' ? t('lead.hanhDong.daDen') : t('lead.hanhDong.walkIn')}>
        <ChonClb id="dc-clb" clb={clb} setClb={setClb} options={options} loi={loiCua(ghi.error, 'locationId')} />
        <FormField label={t('lead.truong.denLuc')} htmlFor="dc-luc">
          <NgayGioInput id="dc-luc" className="field text-sm" value={denLuc} onChange={(e) => setDenLuc(e.target.value)} />
        </FormField>
        <div className="grid grid-cols-2 gap-2">
          <FormField label={t('lead.truong.saleTiep')} htmlFor="dc-sale">
            <select id="dc-sale" className="field text-sm" value={saleId} onChange={(e) => setSaleId(e.target.value)}>
              <option value="">{t('lead.chuaChon')}</option>
              {sale.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.hoTen}
                </option>
              ))}
            </select>
          </FormField>
          <FormField label={t('lead.truong.ptTiep')} htmlFor="dc-pt">
            <select id="dc-pt" className="field text-sm" value={ptId} onChange={(e) => setPtId(e.target.value)}>
              <option value="">{t('lead.chuaChon')}</option>
              {hlv.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.hoTen}
                </option>
              ))}
            </select>
          </FormField>
        </div>
        <FormField label={t('lead.truong.ketQuaGap')} htmlFor="dc-kq">
          <input id="dc-kq" className="field text-sm" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} placeholder={t('lead.hanhDong.denGoiY')} />
        </FormField>
        <NutForm pending={ghi.isPending} nhan={t('lead.hanhDong.xacNhanDen')} onHuy={onXong} />
      </KhungForm>
    </form>
  );
}

/* ---------------- Bước 5: đặt buổi tập thử ---------------- */

export function TapThuForm({ lead, danhMuc, onXong, coDinh }: FormProps & { coDinh?: LoaiTapThu }) {
  const t = useT();
  const dat = useDatTapThu();
  const [loai, setLoai] = useState<LoaiTapThu>(coDinh ?? 'club');
  const [macDinh] = useState(bayGioODatetime);
  const [batDau, setBatDau] = useState(macDinh);
  const [hlvId, setHlvId] = useState('');
  const { clb, setClb, options } = useClbThaoTac(lead);
  const hlv = danhMuc?.hlv.filter((s) => s.locationId === clb) ?? [];
  /* CRM-08: buổi thử có lịch đặt bằng vé PT (buổi PT) hoặc vé lớp / MBS (buổi Club). */
  const dsVe = (useVeCuaLead(lead.id).data ?? []).filter(
    (v) => v.trangThai === 'con-hieu-luc' && (loai === 'pt' ? v.dichVu === 'pt' : v.dichVu !== 'pt'),
  );
  const [veId, setVeId] = useState('');
  const veChon = dsVe.some((v) => v.id === veId) ? veId : '';

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        const iso = tuODatetimeHoacBayGio(batDau, macDinh);
        if (!iso || !clb) return;
        dat.mutate(
          {
            id: lead.id,
            input: { loai, batDau: iso, hlvId: hlvId || undefined, locationId: clb, veTraiNghiemId: veChon || undefined },
          },
          { onSuccess: onXong },
        );
      }}
    >
      <KhungForm tieuDe={t('lead.hanhDong.datTapThu')}>
        <ChonClb id="tt-clb" clb={clb} setClb={setClb} options={options} loi={loiCua(dat.error, 'locationId')} />
        {coDinh ? null : (
          <div className="grid grid-cols-2 gap-2" role="radiogroup" aria-label={t('lead.truong.loaiTapThu')}>
            {(['club', 'pt'] as const).map((l) => (
              <button
                key={l}
                type="button"
                role="radio"
                aria-checked={loai === l}
                onClick={() => setLoai(l)}
                className={cn(
                  'rounded-control border px-2 py-2 text-left text-sm transition-colors',
                  loai === l ? 'border-brand bg-surface ring-1 ring-brand' : 'border-line bg-surface hover:border-brand/50',
                )}
              >
                <span className="block font-semibold text-ink">{t(`lead.stage.trial_${l}`)}</span>
                <span className="block text-xs text-muted">{t(`lead.hanhDong.tapThu.${l}`)}</span>
              </button>
            ))}
          </div>
        )}
        <div className="grid grid-cols-2 gap-2">
          <FormField label={t('lead.truong.gioTap')} htmlFor="tt-bd" required error={loiCua(dat.error, 'batDau')}>
            <NgayGioInput id="tt-bd" className="field text-sm" value={batDau} onChange={(e) => setBatDau(e.target.value)} required />
          </FormField>
          <FormField label={t('lead.truong.hlv')} htmlFor="tt-hlv" required={loai === 'pt'} error={loiCua(dat.error, 'hlvId')}>
            <select id="tt-hlv" className="field text-sm" value={hlvId} onChange={(e) => setHlvId(e.target.value)} required={loai === 'pt'}>
              <option value="">{t('lead.chuaChon')}</option>
              {hlv.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.hoTen}
                </option>
              ))}
            </select>
          </FormField>
        </div>
        {dsVe.length > 0 ? (
          <FormField label={t('veTraiNghiem.dungVe')} htmlFor="tt-ve" error={loiCua(dat.error, 'veTraiNghiemId')}>
            <select id="tt-ve" className="field text-sm" value={veChon} onChange={(e) => setVeId(e.target.value)}>
              <option value="">{t('veTraiNghiem.khongDungVe')}</option>
              {dsVe.map((v) => (
                <option key={v.id} value={v.id}>
                  {v.ma} · {v.tenLoai} · {moTaLoaiVe(t, v)}
                </option>
              ))}
            </select>
          </FormField>
        ) : null}
        <p className="text-xs text-muted">{t('lead.hanhDong.tapThuGoiY', { stage: t(`lead.stage.trial_${loai}`) })}</p>
        <NutForm pending={dat.isPending} nhan={t('lead.hanhDong.datTapThuNut')} onHuy={onXong} />
      </KhungForm>
    </form>
  );
}

/* ---------------- Bước 5: kết quả buổi tập thử ---------------- */

export function KetQuaTapThuForm({ lead, tapThu, onXong }: FormProps & { tapThu: BuoiTapThu }) {
  const t = useT();
  const ghi = useKetQuaTapThu();
  const [daTap, setDaTap] = useState(true);
  const [ketQua, setKetQua] = useState<KetQuaTapThu>('hai-long');

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        ghi.mutate(
          {
            id: lead.id,
            tapThuId: tapThu.id,
            input: { trangThai: daTap ? 'completed' : 'no_show', ketQua: daTap ? ketQua : undefined },
          },
          { onSuccess: onXong },
        );
      }}
    >
      <KhungForm tieuDe={t('lead.hanhDong.ketQuaTapThu')}>
        <div className="flex gap-3 text-sm">
          <label className="flex items-center gap-1.5">
            <input type="radio" className="accent-brand" checked={daTap} onChange={() => setDaTap(true)} />
            {t('lead.tapThu.completed')}
          </label>
          <label className="flex items-center gap-1.5">
            <input type="radio" className="accent-brand" checked={!daTap} onChange={() => setDaTap(false)} />
            {t('lead.tapThu.no_show')}
          </label>
        </div>
        {daTap ? (
          <FormField label={t('lead.truong.danhGia')} htmlFor="kq-dg">
            <select id="kq-dg" className="field text-sm" value={ketQua} onChange={(e) => setKetQua(e.target.value as KetQuaTapThu)}>
              {(['hai-long', 'can-nhac', 'khong-phu-hop'] as const).map((k) => (
                <option key={k} value={k}>
                  {t(`lead.ketQuaTapThu.${k}`)}
                </option>
              ))}
            </select>
          </FormField>
        ) : null}
        <NutForm pending={ghi.isPending} nhan={t('action.luu')} onHuy={onXong} />
      </KhungForm>
    </form>
  );
}

/* ---------------- Bước 6: chốt đăng ký (Done MBS/PT) ---------------- */

/* Lập hợp đồng TỪ màn Lead — dùng CHÍNH form của màn Hợp đồng.

   Trước đây Lead có form riêng: tự tính tổng ở frontend, không có khuyến mãi / giảm giá, không
   có người dùng chung gói Family, và đi đường ghi riêng (LeadHopDongService) bỏ qua quy trình
   báo giá → phát hành → ký → thu → xác nhận. Nay cùng một form, cùng bộ tính giá của backend
   (preview + quoteDigest), cùng lệnh tạo POST /v1/contracts — chỉ khác: khách cố định là khách
   của lead, và `leadId` đi kèm để backend gắn đơn vào lead (kiểm lead cùng khách, còn mở; lead
   chưa có CLB nhận CLB bán). Xác nhận thanh toán ở màn Hợp đồng tự chuyển lead sang Won. */
function LapHopDongForm({
  lead,
  danhMuc,
  onXong,
  onHuy,
}: {
  lead: LeadChiTiet;
  danhMuc?: DanhMucLead;
  onXong: (hopDong: HopDong) => void;
  onHuy: () => void;
}) {
  const t = useT();
  const { clb, options } = useClbThaoTac(lead);
  /* Mốc của lần mở form: bấm Lưu hai lần là MỘT hợp đồng, mở form mới là hợp đồng khác
     (xem HopDongScreen.moPhienSoan). */
  const [phien] = useState(khoaChongLap);
  const khuyenMaiChon = useKhuyenMaiDangChay(true);
  const tao = useCreateHopDong();

  return (
    <div className="space-y-2 rounded-control border border-line bg-surface p-3">
      <p className="text-sm font-semibold text-ink">{t('lead.hanhDong.lapHopDong')}</p>
      <HopDongForm
        hoiVienSearch=""
        onHoiVienSearchChange={() => {}}
        khachHangOptions={[]}
        khachCoDinh={{
          id: lead.khachHang.id,
          hoTen: lead.khachHang.hoTen,
          soDienThoai: lead.khachHang.soDienThoai ?? null,
        }}
        khuyenMai={khuyenMaiChon.data ?? []}
        locations={options}
        locationMacDinh={clb || undefined}
        /* 30/10: nhân viên tư vấn (Sale hoặc PT) — người phụ trách lead đứng đầu, thêm được 1 người (chia đều). */
        saleOptions={nguoiTuVanTuDanhMuc(danhMuc)}
        saleChinh={lead.saleId ? { id: lead.saleId, hoTen: lead.saleTen ?? lead.saleId } : undefined}
        /* 15/12/2026: the lead's owner is pre-filled, not required; the contract may have no seller. */
        nguoiBanTuyChon
        fieldErrors={tao.error instanceof ApiError ? tao.error.fieldErrors : undefined}
        loiLuu={tao.error}
        submitting={tao.isPending}
        onSubmit={(input) => {
          tao.reset();
          tao.mutate({ input: { ...input, leadId: lead.id }, phien }, { onSuccess: onXong });
        }}
        onCancel={onHuy}
      />
    </div>
  );
}

/* Thu tiền cho hợp đồng đã lập nhưng chưa có phiếu thu — không có nó thì một
   hợp đồng lỡ bỏ qua bước thu sẽ mắc kẹt, vì màn Hợp đồng không mở được cho
   khách chưa là hội viên. */
function ThuTienNhanh({ lead, hopDong }: { lead: LeadChiTiet; hopDong: HopDongRutGon }) {
  const t = useT();
  const thu = useThuTienHopDong();
  const [mo, setMo] = useState(false);
  const con = Math.max(0, hopDong.tongTien - hopDong.daThu);
  const [soTien, setSoTien] = useState<number | null>(null);
  const [phuongThuc, setPhuongThuc] = useState<PhuongThucThu>('tien-mat');
  const tien = soTien ?? con;
  /* Đổi khoá sau mỗi lần thu thành công; giữ nguyên khi bấm lại sau lỗi. */
  const [khoaThu, setKhoaThu] = useState(khoaChongLap);

  if (!mo) {
    return (
      <Button variant="link" className="min-h-0 px-0 text-xs"
        onClick={() => setMo(true)}
      >
        {t('lead.hopDong.thuTienNut')}
      </Button>
    );
  }
  return (
    <form
      className="flex w-full flex-wrap items-end gap-2 rounded-control border border-line bg-surface p-2"
      onSubmit={(e) => {
        e.preventDefault();
        if (tien <= 0 || tien > con) return;
        thu.mutate(
          { id: lead.id, hopDongId: hopDong.id, input: { soTien: tien, phuongThuc, idempotencyKey: khoaThu } },
          {
            onSuccess: () => {
              setMo(false);
              setKhoaThu(khoaChongLap());
            },
          },
        );
      }}
    >
      <label className="min-w-0 flex-1 text-xs text-muted">
        {t('lead.hopDong.soTien')}
        <MoneyInput className="mt-0.5 text-sm" value={tien} onValueChange={setSoTien} />
      </label>
      <label className="text-xs text-muted">
        {t('lead.hopDong.phuongThuc')}
        <select
          className="field mt-0.5 text-sm"
          value={phuongThuc}
          onChange={(e) => setPhuongThuc(e.target.value as PhuongThucThu)}
        >
          {PHUONG_THUC_THU.map((x) => (
            <option key={x} value={x}>
              {t(`quay.phuongThuc.${x}`)}
            </option>
          ))}
        </select>
      </label>
      <Button size="sm" type="submit" disabled={tien <= 0 || tien > con || thu.isPending}>
        {thu.isPending ? t('state.dangLuu') : t('lead.hopDong.thuTienNut')}
      </Button>
      <Button size="sm" variant="ghost" onClick={() => setMo(false)}>
        {t('action.huy')}
      </Button>
    </form>
  );
}

/** `lapNgay`: mở thẳng form lập hợp đồng (nút "Lập hợp đồng ngay" — 30/10). */
export function ChotForm({ lead, danhMuc, onXong, lapNgay }: FormProps & { lapNgay?: boolean }) {
  const t = useT();
  const chot = useChotDangKy();
  const ds = useHopDongChoChot(lead.id, true);
  const [hopDongId, setHopDongId] = useState('');
  const [dangLap, setDangLap] = useState(!!lapNgay);
  const queryClient = useQueryClient();
  const { options } = useLocationScope();
  const tenClb = (id: string) => options.find((o) => o.id === id)?.name ?? id;
  const danhSach = ds.data ?? [];

  /* Không phải <form>: bên trong đã có form lập hợp đồng, mà form lồng form là
     HTML không hợp lệ (trình duyệt tự gỡ cái trong). */
  return (
    <KhungForm tieuDe={t('lead.hanhDong.chot')}>
      <p className="text-xs text-muted">{t('lead.hanhDong.chotGoiY')}</p>
      {ds.isLoading ? (
        <p className="flex items-center gap-2 text-sm text-muted">
          <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
          {t('state.dangTai')}
        </p>
      ) : danhSach.length === 0 ? (
        <p className="rounded-control border border-dashed border-line bg-surface p-3 text-sm text-muted">
          {t('lead.hanhDong.chuaCoHopDong')}
        </p>
      ) : (
        <ul className="space-y-1.5" role="radiogroup" aria-label={t('lead.truong.hopDong')}>
          {danhSach.map((h) => {
            /* Chốt ở CLB nào thì lead thuộc CLB đó (backend gắn theo hợp đồng). */
            const doiClb = h.locationId !== lead.locationId;
            const chuaThu = h.daThu <= 0 || !h.phieuThuId;
            const khoa = chuaThu;
            /* A quote (draft) cannot take money: the backend refuses with 409. */
            const isQuote = h.status === 'draft';
            return (
              <li key={h.id}>
                <label
                  className={cn(
                    'flex items-start gap-2 rounded-control border bg-surface p-2.5 text-sm',
                    khoa ? 'cursor-not-allowed border-line opacity-70' : 'cursor-pointer',
                    hopDongId === h.id ? 'border-brand ring-1 ring-brand' : 'border-line',
                  )}
                >
                  <input
                    type="radio"
                    name="hop-dong"
                    className="mt-1 accent-brand"
                    disabled={khoa}
                    checked={hopDongId === h.id}
                    onChange={() => setHopDongId(h.id)}
                  />
                  <span className="min-w-0 flex-1">
                    <span className="flex flex-wrap items-baseline justify-between gap-1">
                      <span className="font-semibold text-ink">
                        {h.maHopDong} · {h.tenGoi}
                      </span>
                      <span className="tabular-nums text-ink">{money(h.tongTien)}</span>
                    </span>
                    <span className="block text-xs text-muted">
                      {t('lead.hopDong.daThu', { tien: money(h.daThu), phieu: h.maPhieuThu ?? '—' })}
                    </span>
                    {doiClb ? (
                      <span className="block text-xs text-muted">{t('lead.hopDong.seGanClb', { clb: tenClb(h.locationId) })}</span>
                    ) : null}
                    {chuaThu ? <span className="block text-xs font-medium text-bad">{t('lead.hopDong.chuaThu')}</span> : null}
                    {chuaThu && isQuote ? (
                      <span className="block text-xs text-muted">{t('lead.hopDong.chotBanTruoc')}</span>
                    ) : null}
                  </span>
                </label>
                <div className="mt-1 flex flex-wrap items-center gap-x-4 gap-y-1">
                  {chuaThu && !isQuote ? <ThuTienNhanh lead={lead} hopDong={h} /> : null}
                  {/* 03/11: phát hành, ký, thu nốt và xác nhận làm ở màn Hợp đồng — một bấm là tới đúng hợp đồng. */}
                  <Link
                    href={hrefHopDong(h.id)}
                    className="inline-flex items-center gap-1 text-xs font-semibold text-brand hover:underline"
                  >
                    <ExternalLink className="h-3.5 w-3.5" aria-hidden />
                    {t('lead.hopDong.moManHopDong')}
                  </Link>
                </div>
              </li>
            );
          })}
        </ul>
      )}

      {dangLap ? (
        <LapHopDongForm
          lead={lead}
          danhMuc={danhMuc}
          onHuy={() => setDangLap(false)}
          onXong={() => {
            /* Hợp đồng vừa lập là báo giá: phát hành, ký, thu và xác nhận ở màn Hợp đồng. Làm mới
               danh sách hợp đồng của lead để nó hiện ngay ở đây. */
            void queryClient.invalidateQueries({ queryKey: keys.lead.hopDongChoChot(lead.id) });
            void queryClient.invalidateQueries({ queryKey: keys.lead.all });
            setDangLap(false);
          }}
        />
      ) : (
        <Button variant="link" className="min-h-0 px-0 text-xs"
          onClick={() => setDangLap(true)}
        >
          + {t('lead.hanhDong.lapHopDong')}
        </Button>
      )}

      <p className="text-xs text-muted">{t('lead.hanhDong.chotMbsGoiY')}</p>
      <div className="flex justify-end gap-2 border-t border-line pt-3">
        <Button variant="ghost" onClick={onXong}>
          {t('action.huy')}
        </Button>
        <Button
          type="button"
          disabled={!hopDongId || chot.isPending}
          onClick={() => {
            if (!hopDongId) return;
            chot.mutate({ id: lead.id, input: { hopDongId } }, { onSuccess: onXong });
          }}
        >
          {chot.isPending ? t('state.dangLuu') : t('lead.hanhDong.chotNut')}
        </Button>
      </div>
    </KhungForm>
  );
}

/* ---------------- Bước 6: không đăng ký ---------------- */

export function DongLeadForm({ lead, danhMuc, onXong }: FormProps) {
  const t = useT();
  const dong = useDongLead();
  const [chon, setChon] = useState('');
  const [khac, setKhac] = useState('');
  const lyDo = chon === '__khac' ? khac : chon;

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        if (!lyDo.trim()) return;
        dong.mutate({ id: lead.id, input: { lyDo } }, { onSuccess: onXong });
      }}
    >
      <div className="space-y-3">
        <p className="text-sm text-muted">{t('lead.hanhDong.dongGoiY')}</p>
        <div className="flex flex-wrap gap-1.5">
          {[...(danhMuc?.lyDoKhongDangKy ?? []), '__khac'].map((l) => (
            <Chip key={l} tone="bad" chon={chon === l} onClick={() => setChon(l)}
              className={chon === l ? undefined : 'border-line bg-surface text-ink'}>
              {l === '__khac' ? t('lead.hanhDong.lyDoKhac') : l}
            </Chip>
          ))}
        </div>
        {chon === '__khac' ? (
          <input
            aria-label={t('lead.hanhDong.lyDoKhac')}
            className="field text-sm"
            value={khac}
            onChange={(e) => setKhac(e.target.value)}
            autoFocus
          />
        ) : null}
        {loiCua(dong.error, 'lyDo') ? <p className="text-xs text-bad">{loiCua(dong.error, 'lyDo')}</p> : null}
        <div className="flex justify-end gap-2 border-t border-line pt-3">
          <Button variant="ghost" onClick={onXong}>
            {t('action.huy')}
          </Button>
          <Button type="submit" variant="danger" disabled={!lyDo.trim() || dong.isPending}>
            {dong.isPending ? t('state.dangLuu') : t('lead.hanhDong.dongNut')}
          </Button>
        </div>
      </div>
    </form>
  );
}

/* ---------------- CRM-10: sale chuyển giai đoạn ---------------- */

/** Chỉ tiến tới giai đoạn chưa đóng phía sau. Thành công do hệ thống đặt khi khoản thu đầu
    tiên được xác nhận; Không thành công có thao tác riêng vì cần lý do. */
export function ChuyenGiaiDoanForm({ lead, onXong }: FormProps) {
  const t = useT();
  const chuyen = useChuyenGiaiDoan();
  const chon = giaiDoanChuyenTay(lead.stage);
  const [giaiDoan, setGiaiDoan] = useState<LeadStage | ''>(chon[0] ?? '');
  const [giaTri, setGiaTri] = useState<number | null>(lead.giaTriDuKien ?? null);
  const [ngay, setNgay] = useState(lead.ngayDuKienChot ?? '');
  const [lyDo, setLyDo] = useState('');

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        if (!giaiDoan) return;
        chuyen.mutate(
          {
            id: lead.id,
            input: {
              giaiDoan,
              lyDo: lyDo.trim() || undefined,
              giaTriDuKien: giaTri ?? undefined,
              ngayDuKienChot: ngay || undefined,
            },
          },
          { onSuccess: onXong },
        );
      }}
    >
      <KhungForm tieuDe={t('lead.hanhDong.chuyenGiaiDoan')}>
        <p className="text-sm text-muted">{t('lead.giaiDoan.goiY')}</p>
        <FormField label={t('lead.giaiDoan.moi')} htmlFor="gd-moi" required error={loiCua(chuyen.error, 'giaiDoan')}>
          <select
            id="gd-moi"
            className="field text-sm"
            value={giaiDoan}
            onChange={(e) => setGiaiDoan(e.target.value as LeadStage)}
            required
          >
            {chon.map((s) => (
              <option key={s} value={s}>
                {t(`lead.stage.${s}`)}
              </option>
            ))}
          </select>
        </FormField>
        <div className="grid grid-cols-2 gap-2">
          <FormField label={t('lead.giaiDoan.giaTri')} htmlFor="gd-gt" error={loiCua(chuyen.error, 'giaTriDuKien')}>
            <MoneyInput id="gd-gt" className="text-sm" value={giaTri} onValueChange={setGiaTri} />
          </FormField>
          <FormField label={t('lead.giaiDoan.ngay')} htmlFor="gd-ng" error={loiCua(chuyen.error, 'ngayDuKienChot')}>
            <NgayInput id="gd-ng" className="field text-sm" value={ngay} onChange={(e) => setNgay(e.target.value)} />
          </FormField>
        </div>
        <FormField label={t('lead.truong.ghiChu')} htmlFor="gd-gc">
          <input id="gd-gc" className="field text-sm" value={lyDo} onChange={(e) => setLyDo(e.target.value)} />
        </FormField>
        <NutForm pending={chuyen.isPending} nhan={t('lead.giaiDoan.nut')} onHuy={onXong} />
      </KhungForm>
    </form>
  );
}
