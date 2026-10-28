'use client';

import { useState, type FormEvent, type ReactNode } from 'react';
import { Eye, EyeOff, Plus, RefreshCw, Trash2 } from 'lucide-react';
import { Button, Drawer, FormField } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { cn } from '@/lib/utils';
import { useTaoTenant } from '../hooks/useTenant';
import { chuanMa, goiYMa, kiemTao, taoMatKhau } from '../tenantForm';
import type { ClbInput, TaoTenantInput, TenantChiTiet } from '../types';
import { ThongTinDangNhap } from './ThongTinDangNhap';

/* Tạo doanh nghiệp mới — một form, bốn phần từ trên xuống:
     1. Doanh nghiệp   tên (mã tự gợi ý), dùng thử bao nhiêu ngày, ghi chú
     2. CLB            ít nhất một
     3. Quản trị viên  người đăng nhập đầu tiên (email + mật khẩu)
     4. Dữ liệu ban đầu sao chép cài đặt / sản phẩm từ doanh nghiệp hiện tại
   Tạo xong, ngăn kéo đổi sang thẻ thông tin đăng nhập để chép gửi người thử. */

const SO_NGAY = [7, 14, 30, 60, 90] as const;

interface Props {
  open: boolean;
  onClose: () => void;
  onMo: (id: string) => void;
}

export function TaoTenantDrawer({ open, onClose, onMo }: Props) {
  const t = useT();
  const tao = useTaoTenant();
  const [ten, setTen] = useState('');
  const [ma, setMa] = useState('');
  const [maTuSua, setMaTuSua] = useState(false);
  const [dungThu, setDungThu] = useState(true);
  const [soNgay, setSoNgay] = useState(30);
  const [ghiChu, setGhiChu] = useState('');
  const [clb, setClb] = useState<ClbInput[]>([{ ma: 'CLB01', ten: '' }]);
  const [hoTen, setHoTen] = useState('');
  const [email, setEmail] = useState('');
  const [dienThoai, setDienThoai] = useState('');
  const [matKhau, setMatKhau] = useState(() => taoMatKhau());
  const [hienMk, setHienMk] = useState(true);
  const [caiDat, setCaiDat] = useState(true);
  const [sanPham, setSanPham] = useState(true);
  const [loi, setLoi] = useState<Record<string, string>>({});
  const [daTao, setDaTao] = useState<{ tenant: TenantChiTiet; matKhau: string } | null>(null);

  const loiMay = tao.error instanceof ApiError ? tao.error : null;
  const hien = (f: string) => (loi[f] ? t(loi[f]) : loiMay?.fieldError(f));

  function doiTen(v: string) {
    setTen(v);
    if (!maTuSua) setMa(goiYMa(v));
  }

  function suaClb(i: number, sua: Partial<ClbInput>) {
    setClb((cu) => cu.map((c, k) => (k === i ? { ...c, ...sua } : c)));
  }

  function gui(e: FormEvent) {
    e.preventDefault();
    const input: TaoTenantInput = {
      ma,
      ten: ten.trim(),
      dungThu,
      soNgayDungThu: dungThu ? soNgay : undefined,
      ghiChu: ghiChu.trim() || undefined,
      clb: clb.map((c) => ({ ...c, ten: c.ten.trim(), diaChi: c.diaChi?.trim() || undefined })),
      quanTri: { hoTen: hoTen.trim(), email: email.trim(), dienThoai: dienThoai.trim() || undefined, matKhau },
      saoChep: { caiDat, sanPham },
    };
    const moi = kiemTao(input);
    setLoi(moi);
    if (Object.keys(moi).length) return;
    tao.mutate(input, { onSuccess: (tenant) => setDaTao({ tenant, matKhau }) });
  }

  return (
    <Drawer
      open={open}
      onOpenChange={(o) => {
        if (!o) onClose();
      }}
      className="max-w-2xl"
      title={daTao ? t('tenant.tao.xongTieuDe') : t('tenant.tao.tieuDe')}
      description={daTao ? daTao.tenant.ten : t('tenant.tao.moTa')}
      footer={
        daTao ? (
          <>
            <Button variant="ghost" onClick={onClose}>
              {t('action.dong')}
            </Button>
            <Button onClick={() => onMo(daTao.tenant.id)}>{t('tenant.tao.moChiTiet')}</Button>
          </>
        ) : (
          <>
            <Button variant="ghost" onClick={onClose}>
              {t('action.huy')}
            </Button>
            <Button type="submit" form="tao-tenant" disabled={tao.isPending}>
              {tao.isPending ? t('tenant.tao.dangTao') : t('tenant.tao.nut')}
            </Button>
          </>
        )
      }
    >
      {daTao ? (
        <ThongTinDangNhap tenant={daTao.tenant} email={email.trim().toLowerCase()} matKhau={daTao.matKhau} moi />
      ) : (
        <form id="tao-tenant" onSubmit={gui} className="space-y-6" noValidate>
          {loiMay && !Object.keys(loiMay.fieldErrors).length ? (
            <p role="alert" className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">
              {loiMay.message}
            </p>
          ) : null}

          <Phan so={1} tieuDe={t('tenant.tao.phanDoanhNghiep')}>
            <div className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_200px]">
              <FormField label={t('tenant.truong.ten')} htmlFor="tt-ten" required error={hien('ten')}>
                <input
                  id="tt-ten"
                  className="field"
                  value={ten}
                  onChange={(e) => doiTen(e.target.value)}
                  placeholder={t('tenant.tao.tenGoiY')}
                  autoFocus
                />
              </FormField>
              <FormField label={t('tenant.truong.ma')} htmlFor="tt-ma" required error={hien('ma')} hint={t('tenant.tao.maGoiY')}>
                <input
                  id="tt-ma"
                  className="field font-mono uppercase"
                  value={ma}
                  onChange={(e) => {
                    setMa(chuanMa(e.target.value));
                    setMaTuSua(true);
                  }}
                />
              </FormField>
            </div>
            <div className="space-y-2">
              <label className="flex items-center gap-2 text-sm text-ink">
                <input type="checkbox" className="h-4 w-4 accent-brand" checked={dungThu} onChange={(e) => setDungThu(e.target.checked)} />
                {t('tenant.tao.laDungThu')}
              </label>
              {dungThu ? (
                <div className="flex flex-wrap items-center gap-1.5 pl-6" role="radiogroup" aria-label={t('tenant.truong.soNgay')}>
                  <span className="text-xs text-muted">{t('tenant.truong.soNgay')}:</span>
                  {SO_NGAY.map((n) => (
                    <button
                      key={n}
                      type="button"
                      role="radio"
                      aria-checked={soNgay === n}
                      onClick={() => setSoNgay(n)}
                      className={cn(
                        'rounded-full border px-3 py-1 text-xs font-medium',
                        soNgay === n ? 'border-brand bg-brand-soft text-brand-ink' : 'border-line text-ink hover:border-brand',
                      )}
                    >
                      {t('tenant.tao.nNgay', { so: n })}
                    </button>
                  ))}
                  {hien('soNgayDungThu') ? <span className="text-xs text-bad">{hien('soNgayDungThu')}</span> : null}
                </div>
              ) : (
                <p className="pl-6 text-xs text-muted">{t('tenant.tao.khongDungThuGoiY')}</p>
              )}
            </div>
            <FormField label={t('tenant.truong.ghiChu')} htmlFor="tt-gc" error={hien('ghiChu')}>
              <textarea
                id="tt-gc"
                rows={2}
                className="field resize-none"
                value={ghiChu}
                onChange={(e) => setGhiChu(e.target.value)}
                placeholder={t('tenant.tao.ghiChuGoiY')}
              />
            </FormField>
          </Phan>

          <Phan so={2} tieuDe={t('tenant.tao.phanClb')} loi={hien('clb')}>
            <div className="space-y-2">
              {clb.map((c, i) => (
                <div key={i} className="grid items-start gap-2 sm:grid-cols-[120px_minmax(0,1fr)_minmax(0,1fr)_auto]">
                  <FormField label={i === 0 ? t('tenant.truong.maClb') : <span className="sr-only">{t('tenant.truong.maClb')}</span>} htmlFor={`tt-clb-ma-${i}`} error={hien(`clb.${i}.ma`)}>
                    <input
                      id={`tt-clb-ma-${i}`}
                      className="field font-mono uppercase"
                      value={c.ma}
                      onChange={(e) => suaClb(i, { ma: chuanMa(e.target.value) })}
                    />
                  </FormField>
                  <FormField label={i === 0 ? t('tenant.truong.tenClb') : <span className="sr-only">{t('tenant.truong.tenClb')}</span>} htmlFor={`tt-clb-ten-${i}`} error={hien(`clb.${i}.ten`)}>
                    <input
                      id={`tt-clb-ten-${i}`}
                      className="field"
                      value={c.ten}
                      onChange={(e) => suaClb(i, { ten: e.target.value })}
                      placeholder={t('tenant.tao.tenClbGoiY')}
                    />
                  </FormField>
                  <FormField label={i === 0 ? t('tenant.truong.diaChi') : <span className="sr-only">{t('tenant.truong.diaChi')}</span>} htmlFor={`tt-clb-dc-${i}`}>
                    <input
                      id={`tt-clb-dc-${i}`}
                      className="field"
                      value={c.diaChi ?? ''}
                      onChange={(e) => suaClb(i, { diaChi: e.target.value })}
                    />
                  </FormField>
                  <button
                    type="button"
                    aria-label={t('tenant.tao.boClb')}
                    disabled={clb.length === 1}
                    onClick={() => setClb((cu) => cu.filter((_, k) => k !== i))}
                    className={cn(
                      'mt-0 h-10 rounded-control px-2 text-muted hover:bg-pill-bad-bg hover:text-bad disabled:invisible',
                      i === 0 && 'sm:mt-6',
                    )}
                  >
                    <Trash2 className="h-4 w-4" aria-hidden />
                  </button>
                </div>
              ))}
              <button
                type="button"
                onClick={() =>
                  setClb((cu) => [...cu, { ma: `CLB${String(cu.length + 1).padStart(2, '0')}`, ten: '' }])
                }
                className="inline-flex items-center gap-1 text-xs font-semibold text-brand hover:underline"
              >
                <Plus className="h-3.5 w-3.5" aria-hidden />
                {t('tenant.tao.themClb')}
              </button>
            </div>
          </Phan>

          <Phan so={3} tieuDe={t('tenant.tao.phanQuanTri')} moTa={t('tenant.tao.phanQuanTriMoTa')}>
            <div className="grid gap-3 sm:grid-cols-2">
              <FormField label={t('tenant.truong.hoTen')} htmlFor="tt-ht" required error={hien('quanTri.hoTen')}>
                <input id="tt-ht" className="field" value={hoTen} onChange={(e) => setHoTen(e.target.value)} />
              </FormField>
              <FormField label={t('chung.email')} htmlFor="tt-em" required error={hien('quanTri.email')} hint={t('tenant.tao.emailGoiY')}>
                <input
                  id="tt-em"
                  type="email"
                  autoComplete="off"
                  className="field"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                />
              </FormField>
              <FormField label={t('tenant.truong.dienThoai')} htmlFor="tt-dt" error={hien('quanTri.dienThoai')}>
                <input id="tt-dt" inputMode="tel" className="field" value={dienThoai} onChange={(e) => setDienThoai(e.target.value)} />
              </FormField>
              <FormField label={t('chung.matKhau')} htmlFor="tt-mk" required error={hien('quanTri.matKhau')}>
                <div className="flex gap-1.5">
                  <input
                    id="tt-mk"
                    type={hienMk ? 'text' : 'password'}
                    autoComplete="new-password"
                    className="field font-mono"
                    value={matKhau}
                    onChange={(e) => setMatKhau(e.target.value)}
                  />
                  <button
                    type="button"
                    title={hienMk ? t('tenant.tao.anMk') : t('tenant.tao.hienMk')}
                    aria-label={hienMk ? t('tenant.tao.anMk') : t('tenant.tao.hienMk')}
                    onClick={() => setHienMk((v) => !v)}
                    className="shrink-0 rounded-control border border-line px-2.5 text-muted hover:text-ink"
                  >
                    {hienMk ? <EyeOff className="h-4 w-4" aria-hidden /> : <Eye className="h-4 w-4" aria-hidden />}
                  </button>
                  <button
                    type="button"
                    title={t('tenant.tao.taoMk')}
                    aria-label={t('tenant.tao.taoMk')}
                    onClick={() => {
                      setMatKhau(taoMatKhau());
                      setHienMk(true);
                    }}
                    className="shrink-0 rounded-control border border-line px-2.5 text-muted hover:text-ink"
                  >
                    <RefreshCw className="h-4 w-4" aria-hidden />
                  </button>
                </div>
              </FormField>
            </div>
          </Phan>

          <Phan so={4} tieuDe={t('tenant.tao.phanDuLieu')}>
            <div className="space-y-2">
              <TuyChon checked={caiDat} onChange={setCaiDat} nhan={t('tenant.tao.saoCaiDat')} moTa={t('tenant.tao.saoCaiDatMoTa')} />
              <TuyChon checked={sanPham} onChange={setSanPham} nhan={t('tenant.tao.saoSanPham')} moTa={t('tenant.tao.saoSanPhamMoTa')} />
              <p className="rounded-control bg-bg px-3 py-2 text-xs text-muted">{t('tenant.tao.luonSaoChep')}</p>
            </div>
          </Phan>
        </form>
      )}
    </Drawer>
  );
}

function Phan({
  so,
  tieuDe,
  moTa,
  loi,
  children,
}: {
  so: number;
  tieuDe: string;
  moTa?: string;
  loi?: string;
  children: ReactNode;
}) {
  return (
    <section className="space-y-3">
      <div>
        <h3 className="flex items-center gap-2 text-sm font-bold text-ink">
          <span className="grid h-5 w-5 place-items-center rounded-full bg-brand-soft text-[11px] text-brand-ink">{so}</span>
          {tieuDe}
        </h3>
        {moTa ? <p className="mt-0.5 pl-7 text-xs text-muted">{moTa}</p> : null}
        {loi ? <p className="mt-0.5 pl-7 text-xs text-bad">{loi}</p> : null}
      </div>
      <div className="space-y-3 pl-7">{children}</div>
    </section>
  );
}

function TuyChon({
  checked,
  onChange,
  nhan,
  moTa,
}: {
  checked: boolean;
  onChange: (v: boolean) => void;
  nhan: string;
  moTa: string;
}) {
  return (
    <label className="flex cursor-pointer items-start gap-2.5 rounded-control border border-line p-2.5 hover:border-brand">
      <input type="checkbox" className="mt-0.5 h-4 w-4 accent-brand" checked={checked} onChange={(e) => onChange(e.target.checked)} />
      <span>
        <span className="block text-sm font-medium text-ink">{nhan}</span>
        <span className="block text-xs text-muted">{moTa}</span>
      </span>
    </label>
  );
}
