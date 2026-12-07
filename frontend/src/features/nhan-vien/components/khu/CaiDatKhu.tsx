'use client';

import { HrParametersPanel } from '@/features/hr-settings';
import { useState, type FormEvent, type ReactNode } from 'react';
import { Plus, Trash2 } from 'lucide-react';
import { Button, Card, MoneyInput, Pill, QueryState } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { hasMinRole, ROLE_KHOA, ROLE_ORDER } from '@/lib/auth/permissions';
import { cn } from '@/lib/utils';
import { useDanhMucNhanVien } from '../../hooks/useNhanVienDetail';
import { useCaiDatHr } from '../../hooks/useNhanSu';
import { useLuuCaiDat, useSuaBoPhan, useTaoBoPhan } from '../../hooks/useNhanSuMutations';
import { HANG_HLV, type CaiDatHr, type GiaTheoHang, type HangHlv, type LoaiHlv } from '../../nhanSuTypes';

/* Khu "Cài đặt" của màn Nhân sự (Quản lý CLB trở lên xem).

   Gom các danh mục mà console để rải ở Cài đặt / Nhân sự / Tính lương vào một
   chỗ, mỗi thẻ lưu riêng:
     Bộ phận              Quản lý CLB thêm bộ phận của CLB mình; bộ phận toàn công ty: Giám đốc / CEO
     Bảo hiểm (P1)        mức đóng BH theo cấp — tỉ lệ đóng theo luật, cố định
     Hoa hồng bán hàng    % theo chức vụ
     Đơn giá theo hạng    Junior / Senior / Master × lớp 60′ / SGT
     Danh mục loại HLV    loại + thẻ chuyên sâu gợi ý cho Pro Skill
     HR parameters        leave rules, attendance window, thresholds by effective date (S-06, features/hr-settings)
   Bốn thẻ sau chỉ Giám đốc / CEO sửa (backend chặn thật); người khác xem. */

export function CaiDatKhu() {
  const t = useT();
  const q = useCaiDatHr();
  return (
    <div className="grid gap-4 xl:grid-cols-2">
      <BoPhanThe />
      <HrParametersPanel />
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {q.data ? (
          <>
            {!q.data.suaDuoc ? <p className="text-xs text-muted xl:col-span-2">{t('nhanSu.cd.chiXem')}</p> : null}
            <BaoHiemThe key={`bh-${q.dataUpdatedAt}`} cd={q.data} />
            <HoaHongThe key={`hh-${q.dataUpdatedAt}`} cd={q.data} />
            <GiaHangThe key={`gh-${q.dataUpdatedAt}`} cd={q.data} />
            <LoaiHlvThe key={`lh-${q.dataUpdatedAt}`} cd={q.data} />
          </>
        ) : null}
      </QueryState>
    </div>
  );
}

function The({ tieuDe, moTa, children, className }: { tieuDe: string; moTa?: string; children: ReactNode; className?: string }) {
  return (
    <Card className={cn('space-y-3', className)}>
      <div>
        <h3 className="text-sm font-bold text-ink">{tieuDe}</h3>
        {moTa ? <p className="text-xs text-muted">{moTa}</p> : null}
      </div>
      {children}
    </Card>
  );
}

/* ─────────── Bộ phận ─────────── */

function BoPhanThe() {
  const t = useT();
  const actor = useSession();
  const { options: clb } = useLocationScope();
  const dm = useDanhMucNhanVien();
  const tao = useTaoBoPhan();
  const sua = useSuaBoPhan();
  const laGiamDoc = hasMinRole(actor, 'director');
  const [ten, setTen] = useState('');
  const [locationId, setLocationId] = useState(laGiamDoc ? '' : (clb[0]?.id ?? ''));
  const [dangSua, setDangSua] = useState<{ id: string; ten: string } | null>(null);
  const loi = tao.error instanceof ApiError ? tao.error : null;

  function them(e: FormEvent) {
    e.preventDefault();
    if (!ten.trim()) return;
    tao.mutate({ ten: ten.trim(), locationId: locationId || undefined }, { onSuccess: () => setTen('') });
  }

  function doiTen() {
    if (!dangSua?.ten.trim()) return;
    sua.mutate({ id: dangSua.id, input: { ten: dangSua.ten.trim() } }, { onSuccess: () => setDangSua(null) });
  }

  const ds = dm.data?.boPhan ?? [];
  return (
    <The tieuDe={t('nhanSu.cd.boPhan')} moTa={t('nhanSu.cd.boPhanMoTa')} className="xl:row-span-2">
      <form onSubmit={them} className="flex flex-wrap items-start gap-2">
        <div className="min-w-[180px] flex-1">
          <input
            aria-label={t('nhanSu.cd.tenBoPhan')}
            className="field"
            placeholder={t('nhanSu.cd.tenBoPhanPh')}
            value={ten}
            onChange={(e) => setTen(e.target.value)}
          />
          {loi?.fieldError('ten') ? <p className="mt-1 text-xs text-bad">{loi.fieldError('ten')}</p> : null}
        </div>
        <select
          aria-label={t('nhanSu.cd.phamVi')}
          className="field w-48"
          value={locationId}
          onChange={(e) => setLocationId(e.target.value)}
        >
          {laGiamDoc ? <option value="">{t('nhanSu.cd.toanCongTy')}</option> : null}
          {clb.map((l) => (
            <option key={l.id} value={l.id}>
              {l.name}
            </option>
          ))}
        </select>
        <Button type="submit" disabled={!ten.trim() || tao.isPending}>
          <Plus className="h-4 w-4" aria-hidden />
          {t('nhanSu.cd.themBoPhan')}
        </Button>
      </form>
      <QueryState
        isLoading={dm.isLoading}
        isError={dm.isError}
        error={dm.error}
        onRetry={() => void dm.refetch()}
        isEmpty={ds.length === 0}
        emptyText={t('nhanSu.cd.chuaCoBoPhan')}
      >
        <ul className="divide-y divide-line rounded-control border border-line">
          {ds.map((b) => (
            <li key={b.id} className={cn('flex flex-wrap items-center gap-2 px-3 py-2 text-sm', !b.dangDung && 'opacity-60')}>
              <div className="min-w-0 flex-1">
                {dangSua?.id === b.id ? (
                  <input
                    aria-label={t('nhanSu.cd.tenBoPhan')}
                    className="field h-8 py-1 text-sm"
                    value={dangSua.ten}
                    onChange={(e) => setDangSua({ id: b.id, ten: e.target.value })}
                    onBlur={() => setDangSua(null)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter') {
                        e.preventDefault();
                        doiTen();
                      } else if (e.key === 'Escape') {
                        setDangSua(null);
                      }
                    }}
                  />
                ) : (
                  <Button variant="link" className="min-h-0 px-0 text-ink"
                    title={t('nhanSu.cd.doiTen')}
                    onClick={() => setDangSua({ id: b.id, ten: b.ten })}
                  >
                    {b.ten}
                  </Button>
                )}
                <p className="text-xs text-muted">
                  {b.locationName ?? t('nhanSu.cd.toanCongTy')} · {t('nhanSu.chung.nguoi', { so: b.soNguoi })}
                </p>
              </div>
              {b.dangDung ? <Pill tone="ok">{t('nhanSu.cd.dangDung')}</Pill> : <Pill>{t('nhanSu.cd.daTat')}</Pill>}
              <Button
                size="sm"
                variant="ghost"
                disabled={sua.isPending}
                onClick={() => sua.mutate({ id: b.id, input: { dangDung: !b.dangDung } })}
              >
                {b.dangDung ? t('nhanSu.cd.tat') : t('nhanSu.cd.batLai')}
              </Button>
            </li>
          ))}
        </ul>
      </QueryState>
    </The>
  );
}

/* ─────────── Bảo hiểm ─────────── */

function BaoHiemThe({ cd }: { cd: CaiDatHr }) {
  const t = useT();
  const luu = useLuuCaiDat();
  const [nv, setNv] = useState<number | null>(cd.mucDongBhNhanVien);
  const [ql, setQl] = useState<number | null>(cd.mucDongBhQuanLy);
  const doi = nv !== cd.mucDongBhNhanVien || ql !== cd.mucDongBhQuanLy;
  return (
    <The tieuDe={t('nhanSu.cd.baoHiem')} moTa={t('nhanSu.cd.baoHiemMoTa', { dn: cd.tyLeDnDong, nld: cd.tyLeNldDong })}>
      <div className="grid gap-3 sm:grid-cols-2">
        <div className="space-y-1 text-sm">
          <label htmlFor="cd-bh-nv" className="font-medium text-ink">
            {t('nhanSu.cd.mucNhanVien')}
          </label>
          <MoneyInput id="cd-bh-nv" value={nv} onValueChange={(v) => setNv(v)} disabled={!cd.suaDuoc} />
        </div>
        <div className="space-y-1 text-sm">
          <label htmlFor="cd-bh-ql" className="font-medium text-ink">
            {t('nhanSu.cd.mucQuanLy')}
          </label>
          <MoneyInput id="cd-bh-ql" value={ql} onValueChange={(v) => setQl(v)} disabled={!cd.suaDuoc} />
        </div>
      </div>
      <p className="text-xs text-muted">{t('nhanSu.cd.baoHiemGhiChu')}</p>
      {cd.suaDuoc ? (
        <div className="flex justify-end">
          <Button
            size="sm"
            disabled={!doi || luu.isPending}
            onClick={() => luu.mutate({ mucDongBhNhanVien: nv ?? 0, mucDongBhQuanLy: ql ?? 0 })}
          >
            {t('action.luu')}
          </Button>
        </div>
      ) : null}
    </The>
  );
}

/* ─────────── Hoa hồng ─────────── */

function HoaHongThe({ cd }: { cd: CaiDatHr }) {
  const t = useT();
  const luu = useLuuCaiDat();
  const [pt, setPt] = useState<Record<string, string>>(() =>
    Object.fromEntries(ROLE_ORDER.map((r) => [r, String(cd.hoaHongTheoVaiTro[r] ?? 0)])),
  );
  const sai = Object.values(pt).some((v) => v.trim() === '' || Number.isNaN(Number(v)) || Number(v) < 0 || Number(v) > 100);
  const doi = ROLE_ORDER.some((r) => Number(pt[r]) !== (cd.hoaHongTheoVaiTro[r] ?? 0));
  return (
    <The tieuDe={t('nhanSu.cd.hoaHong')} moTa={t('nhanSu.cd.hoaHongMoTa')}>
      <div className="grid grid-cols-2 gap-x-4 gap-y-1.5 sm:grid-cols-4">
        {ROLE_ORDER.map((r) => (
          <div key={r} className="space-y-0.5 text-xs">
            <label htmlFor={`cd-hh-${r}`} className="text-muted">
              {t(ROLE_KHOA[r])}
            </label>
            <span className="flex items-center gap-1">
              <input
                id={`cd-hh-${r}`}
                className="field h-8 py-1 text-right text-sm tabular-nums"
                inputMode="decimal"
                value={pt[r] ?? ''}
                disabled={!cd.suaDuoc}
                onChange={(e) => setPt({ ...pt, [r]: e.target.value.replace(',', '.') })}
              />
              <span className="text-muted">%</span>
            </span>
          </div>
        ))}
      </div>
      {sai ? <p className="text-xs text-bad">{t('nhanSu.cd.hoaHongSai')}</p> : null}
      {cd.suaDuoc ? (
        <div className="flex justify-end">
          <Button
            size="sm"
            disabled={!doi || sai || luu.isPending}
            onClick={() => luu.mutate({ hoaHongTheoVaiTro: Object.fromEntries(ROLE_ORDER.map((r) => [r, Number(pt[r])])) })}
          >
            {t('action.luu')}
          </Button>
        </div>
      ) : null}
    </The>
  );
}

/* ─────────── Đơn giá theo hạng ─────────── */

function GiaHangThe({ cd }: { cd: CaiDatHr }) {
  const t = useT();
  const luu = useLuuCaiDat();
  const [gia, setGia] = useState<Record<HangHlv, GiaTheoHang>>(() => ({ ...cd.giaTheoHang }));
  const doi = HANG_HLV.some(
    (h) =>
      (gia[h]?.lop60 ?? null) !== (cd.giaTheoHang[h]?.lop60 ?? null) ||
      (gia[h]?.sgt ?? null) !== (cd.giaTheoHang[h]?.sgt ?? null),
  );
  const dat = (h: HangHlv, k: keyof GiaTheoHang, v: number | null) => setGia({ ...gia, [h]: { ...gia[h], [k]: v } });
  return (
    <The tieuDe={t('nhanSu.cd.giaHang')} moTa={t('nhanSu.cd.giaHangMoTa')}>
      <table className="w-full text-sm">
        <thead>
          <tr className="text-left text-xs text-muted">
            <th className="py-1 font-medium">{t('nhanSu.cd.hang')}</th>
            <th className="py-1 font-medium">{t('nhanSu.cd.lop60')}</th>
            <th className="py-1 font-medium">{t('nhanSu.cd.sgt')}</th>
          </tr>
        </thead>
        <tbody>
          {HANG_HLV.map((h) => (
            <tr key={h} className="border-t border-line">
              <th scope="row" className="py-1.5 pr-2 text-left font-semibold text-ink">
                {h}
              </th>
              <td className="py-1.5 pr-2">
                <MoneyInput
                  aria-label={`${h} · ${t('nhanSu.cd.lop60')}`}
                  value={gia[h]?.lop60 ?? null}
                  disabled={!cd.suaDuoc}
                  onValueChange={(v) => dat(h, 'lop60', v > 0 ? v : null)}
                />
              </td>
              <td className="py-1.5">
                <MoneyInput
                  aria-label={`${h} · ${t('nhanSu.cd.sgt')}`}
                  value={gia[h]?.sgt ?? null}
                  disabled={!cd.suaDuoc}
                  onValueChange={(v) => dat(h, 'sgt', v > 0 ? v : null)}
                />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="text-xs text-muted">{t('nhanSu.cd.giaHangGhiChu')}</p>
      {cd.suaDuoc ? (
        <div className="flex justify-end">
          <Button size="sm" disabled={!doi || luu.isPending} onClick={() => luu.mutate({ giaTheoHang: gia })}>
            {t('action.luu')}
          </Button>
        </div>
      ) : null}
    </The>
  );
}

/* ─────────── Danh mục loại HLV ─────────── */

type DongLoai = LoaiHlv & { chuyenSauChu: string; moi?: boolean };

function LoaiHlvThe({ cd }: { cd: CaiDatHr }) {
  const t = useT();
  const luu = useLuuCaiDat();
  const [ds, setDs] = useState<DongLoai[]>(() => cd.loaiHlv.map((l) => ({ ...l, chuyenSauChu: l.chuyenSau.join(', ') })));
  const loi = luu.error instanceof ApiError ? luu.error : null;
  const dat = (i: number, v: Partial<DongLoai>) => setDs(ds.map((x, j) => (j === i ? { ...x, ...v } : x)));

  function luuDs() {
    luu.mutate({
      loaiHlv: ds.map((l) => ({
        ma: l.ma.trim(),
        ten: l.ten.trim(),
        chuyenSau: l.chuyenSauChu
          .split(',')
          .map((x) => x.trim())
          .filter(Boolean),
      })),
    });
  }

  return (
    <The tieuDe={t('nhanSu.cd.loaiHlv')} moTa={t('nhanSu.cd.loaiHlvMoTa')} className="xl:col-span-2">
      <div className="space-y-2">
        {ds.map((l, i) => {
          const loiDong = loi?.fieldError(`loaiHlv.${i}.ma`) ?? loi?.fieldError(`loaiHlv.${i}.ten`);
          return (
            <div key={i} className="grid gap-2 rounded-control border border-line p-2 md:grid-cols-[160px_220px_minmax(0,1fr)_auto]">
              <input
                aria-label={t('nhanSu.cd.maLoai')}
                className="field h-9 py-1.5 font-mono text-xs"
                value={l.ma}
                disabled={!cd.suaDuoc || !l.moi}
                placeholder="kids_coach"
                onChange={(e) => dat(i, { ma: e.target.value.toLowerCase() })}
              />
              <input
                aria-label={t('nhanSu.cd.tenLoai')}
                className="field h-9 py-1.5 text-sm"
                value={l.ten}
                disabled={!cd.suaDuoc}
                onChange={(e) => dat(i, { ten: e.target.value })}
              />
              <input
                aria-label={t('nhanSu.cd.chuyenSau')}
                className="field h-9 py-1.5 text-sm"
                value={l.chuyenSauChu}
                disabled={!cd.suaDuoc}
                placeholder={t('nhanSu.cd.chuyenSauPh')}
                onChange={(e) => dat(i, { chuyenSauChu: e.target.value })}
              />
              {cd.suaDuoc && l.moi ? (
                <Button variant="ghost" size="icon" className="h-9 w-9 border-0 text-muted hover:bg-pill-bad-bg hover:text-bad"
                  aria-label={t('nhanSu.cd.xoaLoai')}
                  onClick={() => setDs(ds.filter((_, j) => j !== i))}
                >
                  <Trash2 className="h-4 w-4" aria-hidden />
                </Button>
              ) : (
                <span />
              )}
              {loiDong ? <p className="text-xs text-bad md:col-span-4">{loiDong}</p> : null}
            </div>
          );
        })}
      </div>
      <p className="text-xs text-muted">{t('nhanSu.cd.loaiHlvGhiChu')}</p>
      {cd.suaDuoc ? (
        <div className="flex justify-between gap-2">
          <Button
            size="sm"
            variant="ghost"
            onClick={() => setDs([...ds, { ma: '', ten: '', chuyenSau: [], chuyenSauChu: '', moi: true }])}
          >
            <Plus className="h-3.5 w-3.5" aria-hidden />
            {t('nhanSu.cd.themLoai')}
          </Button>
          <Button size="sm" disabled={luu.isPending} onClick={luuDs}>
            {t('action.luu')}
          </Button>
        </div>
      ) : null}
    </The>
  );
}
