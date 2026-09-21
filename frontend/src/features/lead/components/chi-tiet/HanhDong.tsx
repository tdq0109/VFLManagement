'use client';

import { useState, type ReactNode } from 'react';
import { Loader2 } from 'lucide-react';
import { Button, FormField, MoneyInput } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { useSession } from '@/components/auth/SessionProvider';
import { ApiError } from '@/lib/api';
import { hasMinRole } from '@/lib/auth/permissions';
import { money } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useLocationScope, ALL_LOCATIONS } from '@/components/shell/LocationProvider';
import { useHopDongChoChot, useSanPhamBanDuoc } from '../../hooks/useLead';
import {
  useCapNhatLichHen,
  useChotDangKy,
  useDatLichHen,
  useDatTapThu,
  useDongLead,
  useGhiNhanDen,
  useKetQuaTapThu,
  useLapHopDong,
  useThuTienHopDong,
} from '../../hooks/useLeadMutations';
import { mocGoiY, sangODatetime, tuODatetime } from '../../thoiGian';
import type {
  DanhMucLead,
  HopDongRutGon,
  KetQuaTapThu,
  LeadChiTiet,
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

function KhungForm({ tieuDe, children }: { tieuDe: string; children: ReactNode }) {
  return (
    <div className="space-y-3 rounded-control border border-brand/30 bg-brand-tint/60 p-3">
      <p className="text-sm font-semibold text-ink">{tieuDe}</p>
      {children}
    </div>
  );
}

function NutForm({ pending, nhan, onHuy, danger }: { pending: boolean; nhan: string; onHuy: () => void; danger?: boolean }) {
  const t = useT();
  return (
    <div className="flex justify-end gap-2">
      <Button size="sm" variant="ghost" onClick={onHuy}>
        {t('action.huy')}
      </Button>
      <Button size="sm" type="submit" variant={danger ? 'danger' : 'primary'} disabled={pending}>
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
  const [batDau, setBatDau] = useState(mocGoiY(24 * 60));
  const [thoiLuong, setThoiLuong] = useState(45);
  const [nhanVienId, setNhanVienId] = useState(lead.saleId ?? '');
  const [ghiChu, setGhiChu] = useState('');
  const { clb, setClb, options } = useClbThaoTac(lead);
  const sale = danhMuc?.sale.filter((s) => s.locationId === clb) ?? [];

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        const iso = tuODatetime(batDau);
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
            <input id="lh-bd" type="datetime-local" className="field text-sm" value={batDau} onChange={(e) => setBatDau(e.target.value)} required />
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
            <input id="ch-bd" type="datetime-local" className="field text-sm" value={batDauMoi} onChange={(e) => setBatDauMoi(e.target.value)} required />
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
      <KhungForm tieuDe={lead.stage === 'booked' ? t('lead.hanhDong.daDen') : t('lead.hanhDong.walkIn')}>
        <ChonClb id="dc-clb" clb={clb} setClb={setClb} options={options} loi={loiCua(ghi.error, 'locationId')} />
        <FormField label={t('lead.truong.denLuc')} htmlFor="dc-luc">
          <input id="dc-luc" type="datetime-local" className="field text-sm" value={denLuc} onChange={(e) => setDenLuc(e.target.value)} />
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
  const [batDau, setBatDau] = useState(mocGoiY(24 * 60));
  const [hlvId, setHlvId] = useState('');
  const { clb, setClb, options } = useClbThaoTac(lead);
  const hlv = danhMuc?.hlv.filter((s) => s.locationId === clb) ?? [];

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        const iso = tuODatetime(batDau);
        if (!iso || !clb) return;
        dat.mutate(
          { id: lead.id, input: { loai, batDau: iso, hlvId: hlvId || undefined, locationId: clb } },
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
                <span className="block text-[11px] text-muted">{t(`lead.hanhDong.tapThu.${l}`)}</span>
              </button>
            ))}
          </div>
        )}
        <div className="grid grid-cols-2 gap-2">
          <FormField label={t('lead.truong.gioTap')} htmlFor="tt-bd" required error={loiCua(dat.error, 'batDau')}>
            <input id="tt-bd" type="datetime-local" className="field text-sm" value={batDau} onChange={(e) => setBatDau(e.target.value)} required />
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
        <p className="text-[11px] text-muted">{t('lead.hanhDong.tapThuGoiY', { stage: t(`lead.stage.trial_${loai}`) })}</p>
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

/** Một dòng sản phẩm đang soạn. `donGia` là giá bán một đơn vị, CHƯA VAT.

    `key` là khoá React ổn định: MoneyInput giữ vị trí con trỏ bằng ref, khoá
    theo chỉ số thì xoá một dòng ở giữa sẽ làm con trỏ nhảy sang dòng khác. */
interface DongSoan {
  key: number;
  sanPhamId: string;
  soLuong: number;
  donGia: number;
}

let dongKeTiep = 0;
const dongTrong = (): DongSoan => ({ key: (dongKeTiep += 1), sanPhamId: '', soLuong: 1, donGia: 0 });

/* Lập hợp đồng NGAY TẠI màn Lead.

   Màn Hợp đồng (/ban-hang/hop-dong) chọn người mua từ danh sách HỘI VIÊN, mà
   khách của một lead new_sale chưa phải hội viên — hội viên chỉ sinh ra sau khi
   chốt (đổ về MBS). Nên đây là chỗ duy nhất lập được hợp đồng cho họ.

   Mọi kiểm tra ở đây chỉ để chặn sớm và hiện lý do; backend kiểm lại hết. */
function LapHopDongForm({
  lead,
  onXong,
  onHuy,
}: {
  lead: LeadChiTiet;
  onXong: (hopDong: HopDongRutGon) => void;
  onHuy: () => void;
}) {
  const t = useT();
  const actor = useSession();
  const lap = useLapHopDong();
  const bangGia = useSanPhamBanDuoc(true);
  const { clb, setClb, options } = useClbThaoTac(lead);
  const [dong, setDong] = useState<DongSoan[]>(() => [dongTrong()]);
  const [ghiChu, setGhiChu] = useState('');
  const [thuNgay, setThuNgay] = useState(true);
  /* null = chưa ai sửa, số tiền thu bám theo tổng hợp đồng. */
  const [soTien, setSoTien] = useState<number | null>(null);
  const [phuongThuc, setPhuongThuc] = useState<PhuongThucThu>('tien-mat');
  const [duyetPhaSan, setDuyetPhaSan] = useState(false);

  const ds = bangGia.data ?? [];
  const spCua = (id: string) => ds.find((s) => s.id === id);
  const dongDay = dong.filter((d) => d.sanPhamId && d.soLuong > 0 && d.donGia > 0);
  const tong = dongDay.reduce((s, d) => s + d.donGia * d.soLuong, 0);
  const vat = dongDay.reduce((s, d) => s + d.donGia * d.soLuong * (spCua(d.sanPhamId)?.thueSuat ?? 0), 0);
  /* Giá sàn = mức bán thấp nhất được phép. Dưới sàn thì phải có Giám đốc duyệt. */
  const phaSan = dongDay.filter((d) => {
    const san = spCua(d.sanPhamId)?.giaSan;
    return san !== undefined && d.donGia < san;
  });
  const duocDuyet = hasMinRole(actor, 'director');
  const tienThu = soTien ?? tong;
  const chanGui =
    dongDay.length === 0 ||
    (phaSan.length > 0 && (!duocDuyet || !duyetPhaSan)) ||
    (thuNgay && (tienThu <= 0 || tienThu > tong));

  const suaDong = (i: number, thay: Partial<DongSoan>) =>
    setDong((truoc) => truoc.map((d, j) => (j === i ? { ...d, ...thay } : d)));

  return (
    <form
      className="space-y-3 rounded-control border border-line bg-surface p-3"
      onSubmit={(e) => {
        e.preventDefault();
        if (chanGui) return;
        lap.mutate(
          {
            id: lead.id,
            input: {
              locationId: clb || undefined,
              dong: dongDay.map((d) => ({
                sanPhamId: d.sanPhamId,
                soLuong: d.soLuong,
                donGia: d.donGia,
              })),
              ghiChu: ghiChu.trim() || undefined,
              duyetPhaSan: phaSan.length > 0 ? duyetPhaSan : undefined,
              thuTien: thuNgay && tienThu > 0 ? { soTien: tienThu, phuongThuc } : undefined,
            },
          },
          { onSuccess: (kq) => onXong(kq.hopDong) },
        );
      }}
    >
      <p className="text-sm font-semibold text-ink">{t('lead.hanhDong.lapHopDong')}</p>
      <p className="text-xs text-muted">{t('lead.hanhDong.lapHopDongGoiY')}</p>

      <ChonClb
        id="hd-clb"
        nhan={t('lead.hanhDong.clbKyHopDong')}
        clb={clb}
        setClb={setClb}
        options={options}
        loi={loiCua(lap.error, 'locationId')}
      />

      {bangGia.isLoading ? (
        <p className="flex items-center gap-2 text-sm text-muted">
          <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
          {t('state.dangTai')}
        </p>
      ) : (
        <ul className="space-y-2">
          {dong.map((d, i) => {
            const sp = spCua(d.sanPhamId);
            const duoiSan = sp?.giaSan !== undefined && d.donGia > 0 && d.donGia < sp.giaSan;
            return (
              <li key={d.key} className="space-y-1 rounded-control border border-line p-2">
                <div className="flex items-start gap-2">
                  <select
                    aria-label={t('lead.hopDong.sanPham')}
                    className="field min-w-0 flex-1 text-sm"
                    value={d.sanPhamId}
                    onChange={(e) => {
                      const moi = spCua(e.target.value);
                      /* Đổi sản phẩm thì kéo lại giá niêm yết — giữ giá cũ của
                         sản phẩm khác là cách âm thầm bán sai giá. */
                      suaDong(i, { sanPhamId: e.target.value, donGia: moi?.giaNiemYet ?? 0 });
                    }}
                  >
                    <option value="">{t('lead.hopDong.chonSanPham')}</option>
                    {ds.map((s) => (
                      <option key={s.id} value={s.id}>
                        {s.ten}
                      </option>
                    ))}
                  </select>
                  {dong.length > 1 ? (
                    <button
                      type="button"
                      className="mt-1 text-xs font-semibold text-muted hover:text-bad"
                      onClick={() => setDong((truoc) => truoc.filter((_, j) => j !== i))}
                    >
                      {t('lead.hopDong.boDong')}
                    </button>
                  ) : null}
                </div>
                {sp ? (
                  <>
                    <div className="flex items-end gap-2">
                      <label className="w-16 shrink-0 text-xs text-muted">
                        {t('lead.hopDong.soLuong')}
                        <input
                          type="number"
                          min={1}
                          className="field mt-0.5 text-sm"
                          value={d.soLuong}
                          onChange={(e) => suaDong(i, { soLuong: Math.max(1, Number(e.target.value) || 1) })}
                        />
                      </label>
                      <label className="min-w-0 flex-1 text-xs text-muted">
                        {t('lead.hopDong.donGia')}
                        <MoneyInput
                          className="mt-0.5 text-sm"
                          value={d.donGia}
                          onValueChange={(v) => suaDong(i, { donGia: v })}
                        />
                      </label>
                    </div>
                    <p className={cn('text-xs', duoiSan ? 'font-medium text-bad' : 'text-muted')}>
                      {t('lead.hopDong.giaNiemYet', { tien: money(sp.giaNiemYet) })}
                      {' · '}
                      {sp.giaSan === undefined
                        ? t('lead.hopDong.chuaCoGiaSan')
                        : duoiSan
                          ? t('lead.hopDong.duoiGiaSan', { tien: money(sp.giaSan) })
                          : t('lead.hopDong.giaSan', { tien: money(sp.giaSan) })}
                    </p>
                  </>
                ) : null}
              </li>
            );
          })}
        </ul>
      )}

      <button
        type="button"
        className="text-xs font-semibold text-brand hover:underline"
        onClick={() => setDong((truoc) => [...truoc, dongTrong()])}
      >
        + {t('lead.hopDong.themDong')}
      </button>

      <div className="flex items-baseline justify-between border-t border-line pt-2 text-sm">
        <span className="font-medium text-ink">{t('lead.hopDong.tong')}</span>
        <span className="text-right">
          <span className="block font-semibold tabular-nums text-ink">{money(tong)}</span>
          {vat > 0 ? (
            <span className="block text-xs text-muted">
              {t('lead.hopDong.gomVat', { tien: money(Math.round(tong + vat)) })}
            </span>
          ) : null}
        </span>
      </div>

      {phaSan.length > 0 ? (
        duocDuyet ? (
          <label className="flex items-start gap-2 rounded-control border border-bad/40 bg-bad/5 p-2 text-xs text-ink">
            <input
              type="checkbox"
              className="mt-0.5 accent-brand"
              checked={duyetPhaSan}
              onChange={(e) => setDuyetPhaSan(e.target.checked)}
            />
            {t('lead.hopDong.duyetPhaSan', { so: phaSan.length })}
          </label>
        ) : (
          <p className="rounded-control border border-bad/40 bg-bad/5 p-2 text-xs font-medium text-bad">
            {t('lead.hopDong.canGiamDoc')}
          </p>
        )
      ) : null}

      <label className="flex items-center gap-2 text-sm text-ink">
        <input
          type="checkbox"
          className="accent-brand"
          checked={thuNgay}
          onChange={(e) => setThuNgay(e.target.checked)}
        />
        {t('lead.hopDong.thuNgay')}
      </label>

      {thuNgay ? (
        <div className="grid gap-2 sm:grid-cols-2">
          <FormField
            label={t('lead.hopDong.soTien')}
            htmlFor="hd-tien"
            error={loiCua(lap.error, 'soTien')}
          >
            <MoneyInput
              id="hd-tien"
              className="text-sm"
              value={tienThu}
              onValueChange={(v) => setSoTien(v)}
            />
          </FormField>
          <FormField
            label={t('lead.hopDong.phuongThuc')}
            htmlFor="hd-pt"
            error={loiCua(lap.error, 'phuongThuc')}
          >
            <select
              id="hd-pt"
              className="field text-sm"
              value={phuongThuc}
              onChange={(e) => setPhuongThuc(e.target.value as PhuongThucThu)}
            >
              {PHUONG_THUC_THU.map((p) => (
                <option key={p} value={p}>
                  {t(`quay.phuongThuc.${p}`)}
                </option>
              ))}
            </select>
          </FormField>
        </div>
      ) : (
        /* Hợp đồng chưa thu tiền thì chốt không được — nói ngay, đừng để người
           dùng bấm Chốt Done rồi mới gặp nút xám. */
        <p className="text-xs text-muted">{t('lead.hopDong.chuaThuThiChuaChot')}</p>
      )}

      <FormField label={t('lead.hopDong.ghiChu')} htmlFor="hd-gc" error={loiCua(lap.error, 'dong')}>
        <input
          id="hd-gc"
          className="field text-sm"
          value={ghiChu}
          onChange={(e) => setGhiChu(e.target.value)}
        />
      </FormField>

      <div className="flex justify-end gap-2">
        <Button size="sm" variant="ghost" type="button" onClick={onHuy}>
          {t('action.huy')}
        </Button>
        <Button size="sm" type="submit" disabled={chanGui || lap.isPending}>
          {lap.isPending ? t('state.dangLuu') : t('lead.hopDong.luuNut')}
        </Button>
      </div>
    </form>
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

  if (!mo) {
    return (
      <button
        type="button"
        className="mt-1 text-xs font-semibold text-brand hover:underline"
        onClick={() => setMo(true)}
      >
        {t('lead.hopDong.thuTienNut')}
      </button>
    );
  }
  return (
    <form
      className="mt-1 flex flex-wrap items-end gap-2 rounded-control border border-line bg-surface p-2"
      onSubmit={(e) => {
        e.preventDefault();
        if (tien <= 0 || tien > con) return;
        thu.mutate(
          { id: lead.id, hopDongId: hopDong.id, input: { soTien: tien, phuongThuc } },
          { onSuccess: () => setMo(false) },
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

export function ChotForm({ lead, onXong }: FormProps) {
  const t = useT();
  const chot = useChotDangKy();
  const ds = useHopDongChoChot(lead.id, true);
  const [hopDongId, setHopDongId] = useState('');
  const [dangLap, setDangLap] = useState(false);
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
                  </span>
                </label>
                {chuaThu ? <ThuTienNhanh lead={lead} hopDong={h} /> : null}
              </li>
            );
          })}
        </ul>
      )}

      {dangLap ? (
        <LapHopDongForm
          lead={lead}
          onHuy={() => setDangLap(false)}
          onXong={(hd) => {
            /* Chưa có phiếu thu thì radio đang khoá — chọn sẵn chỉ làm nút Chốt
               sáng lên rồi backend từ chối. */
            if (hd.phieuThuId) setHopDongId(hd.id);
            setDangLap(false);
          }}
        />
      ) : (
        <button
          type="button"
          className="text-xs font-semibold text-brand hover:underline"
          onClick={() => setDangLap(true)}
        >
          + {t('lead.hanhDong.lapHopDong')}
        </button>
      )}

      <p className="text-[11px] text-muted">{t('lead.hanhDong.chotMbsGoiY')}</p>
      <div className="flex justify-end gap-2">
        <Button size="sm" variant="ghost" onClick={onXong}>
          {t('action.huy')}
        </Button>
        <Button
          size="sm"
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
      <div className="space-y-3 rounded-control border border-bad/30 bg-pill-bad-bg/40 p-3">
        <p className="text-sm font-semibold text-ink">{t('lead.hanhDong.dong')}</p>
        <div className="flex flex-wrap gap-1.5">
          {[...(danhMuc?.lyDoKhongDangKy ?? []), '__khac'].map((l) => (
            <button
              key={l}
              type="button"
              aria-pressed={chon === l}
              onClick={() => setChon(l)}
              className={cn(
                'rounded-full border px-2.5 py-1 text-xs transition-colors',
                chon === l ? 'border-bad bg-bad text-white' : 'border-line bg-surface text-ink hover:border-bad/50',
              )}
            >
              {l === '__khac' ? t('lead.hanhDong.lyDoKhac') : l}
            </button>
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
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="ghost" onClick={onXong}>
            {t('action.huy')}
          </Button>
          <Button size="sm" type="submit" variant="danger" disabled={!lyDo.trim() || dong.isPending}>
            {dong.isPending ? t('state.dangLuu') : t('lead.hanhDong.dongNut')}
          </Button>
        </div>
      </div>
    </form>
  );
}
