'use client';

import { useMemo, useState, type FormEvent, type ReactNode } from 'react';
import { Briefcase, ExternalLink, Pencil, Plus, Trash2, X } from 'lucide-react';
import { Button, Chip, Drawer, FormField, Pill, QueryState, VungNhap } from '@/components/ui';
import { useQuery } from '@tanstack/react-query';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { keys } from '@/lib/query/keys';
import { useProSkill } from '../../hooks/useNhanSu';
import { useLuuProSkill, useThemProSkill } from '../../hooks/useNhanSuMutations';
import { nhanSuApi } from '../../nhanSuApi';
import { HANG_HLV, type BangCap, type Experience, type LoaiHlv, type ProSkill, type ProSkillInput } from '../../nhanSuTypes';
import { AnhHlv } from './AnhHlv';

/* Ngăn hồ sơ Pro Skill của một HLV.

   Chế độ XEM trình bày như trang profile của console (ảnh + chức danh + huy hiệu
   bên trái, giới thiệu / triết lý / chuyên môn / bằng cấp / thành tích bên phải)
   để quản lý và khách đọc nhanh. "Sửa" (chính mình, hoặc Quản lý CLB trở lên với
   cấp dưới) mở form cùng ngăn. Xếp hạng chỉ cấp trên. Ảnh và file bằng cấp
   nhận đường link — backend chưa có kho tệp.

   S-26: no teaching rates here (they are pay data, see Lương & BH / Bảng lương);
   work experience added. ProSkillPanel shows the same profile as a tab of the
   employee drawer. */

interface Props {
  nhanVienId: string | null;
  loaiHlv: readonly LoaiHlv[];
  onClose: () => void;
}

export function ProSkillDrawer({ nhanVienId, loaiHlv, onClose }: Props) {
  const t = useT();
  const q = useQuery({
    queryKey: [...keys.nhanSu.all, 'pro-skill-ct', nhanVienId ?? ''],
    queryFn: () => nhanSuApi.proSkillCua(nhanVienId as string),
    enabled: nhanVienId !== null,
  });
  const p = q.data && q.data.nhanVien.id === nhanVienId ? q.data : undefined;
  const [sua, setSua] = useState(false);

  return (
    <Drawer
      open={nhanVienId !== null}
      onOpenChange={(o) => {
        if (!o) {
          setSua(false);
          onClose();
        }
      }}
      size="xl"
      title={p ? t(sua ? 'nhanSu.ps.suaTieuDe' : 'nhanSu.ps.xemTieuDe', { ten: p.nhanVien.hoTen }) : t('nhanSu.khu.pro-skill')}
    >
      <VungNhap>
      <QueryState isLoading={!p && q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {p && !sua ? <XemProfile p={p} loaiHlv={loaiHlv} onSua={p.suaDuoc ? () => setSua(true) : undefined} /> : null}
        {p && sua ? (
          <FormProSkill key={p.capNhatLuc ?? p.nhanVien.id} p={p} loaiHlv={loaiHlv} onXong={() => setSua(false)} />
        ) : null}
      </QueryState>
      </VungNhap>
    </Drawer>
  );
}

/** Coach profile as a tab of the employee drawer (S-26F). No profile yet → offer to create one. */
export function ProSkillPanel({ nhanVienId }: { nhanVienId: string }) {
  const t = useT();
  const q = useQuery({
    queryKey: [...keys.nhanSu.all, 'pro-skill-ct', nhanVienId],
    queryFn: () => nhanSuApi.proSkillCua(nhanVienId),
    retry: (n, e) => !(e instanceof ApiError && e.status === 404) && n < 2,
  });
  /* Coach types (names, suggested specialties) come with the Pro Skill list, shared with the Pro Skill tab. */
  const ds = useProSkill(undefined);
  const them = useThemProSkill();
  const [sua, setSua] = useState(false);
  const loaiHlv = ds.data?.loaiHlv ?? [];
  const chuaCo = q.error instanceof ApiError && q.error.status === 404;

  if (chuaCo) {
    return (
      <div className="space-y-3 rounded-card border border-dashed border-line p-6 text-center">
        <p className="text-sm text-muted">{t('nhanSu.ps.chuaCoHoSo')}</p>
        <Button size="sm" onClick={() => them.mutate(nhanVienId)} disabled={them.isPending}>
          <Plus className="h-3.5 w-3.5" aria-hidden />
          {t('nhanSu.ps.taoHoSo')}
        </Button>
      </div>
    );
  }
  const p = q.data;
  return (
    <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
      {p && !sua ? <XemProfile p={p} loaiHlv={loaiHlv} onSua={p.suaDuoc ? () => setSua(true) : undefined} /> : null}
      {p && sua ? <FormProSkill key={p.capNhatLuc ?? p.nhanVien.id} p={p} loaiHlv={loaiHlv} onXong={() => setSua(false)} /> : null}
    </QueryState>
  );
}

/* ─────────────── Xem ─────────────── */

function XemProfile({ p, loaiHlv, onSua }: { p: ProSkill; loaiHlv: readonly LoaiHlv[]; onSua?: () => void }) {
  const t = useT();
  const tenLoai = new Map(loaiHlv.map((l) => [l.ma, l.ten]));
  const g = p.gioiThieu;
  const loai = p.loaiHlv.map((l) => tenLoai.get(l) ?? l);
  return (
    <div className="grid gap-5 md:grid-cols-[220px_minmax(0,1fr)]">
      <aside className="space-y-3 rounded-card bg-ink px-4 py-5 text-center text-white">
        <AnhHlv url={p.anhUrl} ten={p.nhanVien.hoTen} className="mx-auto h-28 w-28 text-3xl" />
        <div>
          <p className="text-lg font-bold">{p.nhanVien.hoTen}</p>
          {p.nhanVien.bietDanh ? <p className="text-sm opacity-80">“{p.nhanVien.bietDanh}”</p> : null}
          <p className="mt-1 text-sm opacity-90">{g?.chucDanh ?? t('nhanSu.ps.chucDanhMacDinh')}</p>
        </div>
        <div className="flex flex-wrap justify-center gap-1">
          {p.hang ? <Huy>{t('nhanSu.ps.hangCoach', { hang: p.hang.toUpperCase() })}</Huy> : null}
          {g?.namKinhNghiem ? <Huy>{t('nhanSu.ps.namKn', { so: g.namKinhNghiem })}</Huy> : null}
          {loai.map((l) => (
            <Huy key={l}>{l}</Huy>
          ))}
        </div>
        <p className="text-xs opacity-70">{t('nhanSu.ps.maNv', { ma: p.nhanVien.maNhanVien })}</p>
      </aside>

      <div className="space-y-4">
        <div className="flex items-start justify-between gap-2">
          <p className="text-sm text-ink">
            {t('nhanSu.ps.gioiThieuTuDong', {
              ten: p.nhanVien.hoTen,
              chucDanh: g?.chucDanh ?? t('nhanSu.ps.chucDanhMacDinh'),
              chuyenSau: p.chuyenSau.slice(0, 3).join(', ') || '—',
            })}
          </p>
          {onSua ? (
            <Button size="sm" variant="ghost" onClick={onSua}>
              <Pencil className="h-3.5 w-3.5" aria-hidden />
              {t('action.sua')}
            </Button>
          ) : null}
        </div>

        {g?.trietLy ? (
          <Muc tieuDe={t('nhanSu.ps.trietLy')}>
            <blockquote className="border-l-2 border-brand pl-3 text-sm italic text-ink">{g.trietLy}</blockquote>
          </Muc>
        ) : null}

        <Muc tieuDe={t('nhanSu.ps.chuyenMon')}>
          {p.chuyenSau.length ? (
            <div className="flex flex-wrap gap-1">
              {p.chuyenSau.map((c) => (
                <Pill key={c}>{c}</Pill>
              ))}
            </div>
          ) : (
            <p className="text-sm text-muted">—</p>
          )}
        </Muc>

        <Muc tieuDe={t('nhanSu.ps.bangCap')}>
          {p.bangCap.length ? (
            <ul className="grid gap-2 sm:grid-cols-2">
              {p.bangCap.map((b, i) => (
                <li key={i} className="rounded-control border border-line px-3 py-2 text-sm">
                  <p className="font-semibold text-ink">{b.ten ?? '—'}</p>
                  <p className="text-xs text-muted">{[b.toChuc, b.nam].filter(Boolean).join(' · ') || ' '}</p>
                  {b.fileUrl ? (
                    <a
                      href={b.fileUrl}
                      target="_blank"
                      rel="noreferrer"
                      className="mt-1 inline-flex items-center gap-1 text-xs font-medium text-brand hover:underline"
                    >
                      <ExternalLink className="h-3 w-3" aria-hidden />
                      {t('nhanSu.ps.xemFile')}
                    </a>
                  ) : null}
                </li>
              ))}
            </ul>
          ) : (
            <p className="text-sm text-muted">—</p>
          )}
        </Muc>

        {g?.experience?.length ? (
          <Muc tieuDe={t('nhanSu.ps.kinhNghiem')}>
            <ul className="space-y-1.5">
              {g.experience.map((x, i) => (
                <li key={i} className="flex items-start gap-2 text-sm">
                  <Briefcase className="mt-0.5 h-3.5 w-3.5 shrink-0 text-muted" aria-hidden />
                  <span>
                    <span className="font-semibold text-ink">{x.place}</span>
                    {x.role ? <span className="text-ink"> · {x.role}</span> : null}
                    {x.fromYear || x.toYear ? (
                      <span className="tabular-nums text-muted">
                        {' '}
                        ({x.fromYear ?? '?'}–{x.toYear ?? t('nhanSu.ps.hienTai')})
                      </span>
                    ) : null}
                  </span>
                </li>
              ))}
            </ul>
          </Muc>
        ) : null}

        {g?.thanhTich?.length ? (
          <Muc tieuDe={t('nhanSu.ps.thanhTich')}>
            <ul className="list-disc space-y-0.5 pl-5 text-sm text-ink">
              {g.thanhTich.map((x, i) => (
                <li key={i}>{x}</li>
              ))}
            </ul>
          </Muc>
        ) : null}

        {g?.ngonNgu || g?.soThich ? (
          <Muc tieuDe={t('nhanSu.ps.thongTinThem')}>
            <dl className="grid gap-1 text-sm sm:grid-cols-2">
              {g.ngonNgu ? (
                <div>
                  <dt className="text-xs text-muted">{t('nhanSu.ps.ngonNgu')}</dt>
                  <dd className="text-ink">{g.ngonNgu}</dd>
                </div>
              ) : null}
              {g.soThich ? (
                <div>
                  <dt className="text-xs text-muted">{t('nhanSu.ps.soThich')}</dt>
                  <dd className="text-ink">{g.soThich}</dd>
                </div>
              ) : null}
            </dl>
          </Muc>
        ) : null}
      </div>
    </div>
  );
}

function Huy({ children }: { children: ReactNode }) {
  return (
    <span className="rounded-full border border-white/30 px-2 py-0.5 text-xs font-bold uppercase tracking-wide">
      {children}
    </span>
  );
}

function Muc({ tieuDe, children }: { tieuDe: string; children: ReactNode }) {
  return (
    <section>
      <h3 className="mb-1.5 text-xs font-bold uppercase tracking-wide text-muted">{tieuDe}</h3>
      {children}
    </section>
  );
}

/* ─────────────── Sửa ─────────────── */

function FormProSkill({ p, loaiHlv, onXong }: { p: ProSkill; loaiHlv: readonly LoaiHlv[]; onXong: () => void }) {
  const t = useT();
  const luu = useLuuProSkill();
  const g = p.gioiThieu;
  const [anhUrl, setAnhUrl] = useState(p.anhUrl ?? '');
  const [bietDanh, setBietDanh] = useState(p.nhanVien.bietDanh ?? '');
  const [chucDanh, setChucDanh] = useState(g?.chucDanh ?? '');
  const [namKn, setNamKn] = useState(g?.namKinhNghiem ?? '');
  const [hang, setHang] = useState(p.hang ?? '');
  const [ngonNgu, setNgonNgu] = useState(g?.ngonNgu ?? '');
  const [soThich, setSoThich] = useState(g?.soThich ?? '');
  const [trietLy, setTrietLy] = useState(g?.trietLy ?? '');
  const [thanhTich, setThanhTich] = useState((g?.thanhTich ?? []).join('\n'));
  const [loai, setLoai] = useState<string[]>(p.loaiHlv);
  const [chuyenSau, setChuyenSau] = useState<string[]>(p.chuyenSau);
  const [theMoi, setTheMoi] = useState('');
  const [bangCap, setBangCap] = useState<BangCap[]>(p.bangCap.length ? p.bangCap : []);
  const [kinhNghiem, setKinhNghiem] = useState<Experience[]>(g?.experience ?? []);

  const loi = luu.error instanceof ApiError ? luu.error : null;

  /* Gợi ý chuyên sâu = thẻ của các loại đã chọn + thẻ tự thêm đang có. */
  const goiY = useMemo(() => {
    const s = new Set<string>();
    loaiHlv.filter((l) => loai.includes(l.ma)).forEach((l) => l.chuyenSau.forEach((c) => s.add(c)));
    chuyenSau.forEach((c) => s.add(c));
    return [...s];
  }, [loaiHlv, loai, chuyenSau]);

  const doiTrongMang = (ds: string[], x: string) => (ds.includes(x) ? ds.filter((y) => y !== x) : [...ds, x]);

  function themThe() {
    const v = theMoi.trim();
    if (v && !chuyenSau.includes(v)) setChuyenSau([...chuyenSau, v]);
    setTheMoi('');
  }

  function gui(e: FormEvent) {
    e.preventDefault();
    const input: ProSkillInput = {
      anhUrl: anhUrl.trim() || undefined,
      bietDanh: bietDanh.trim() || undefined,
      hang: hang as ProSkillInput['hang'],
      loaiHlv: loai,
      chuyenSau,
      bangCap: bangCap.filter((b) => b.ten?.trim() || b.fileUrl?.trim()),
      gioiThieu: {
        chucDanh: chucDanh.trim() || undefined,
        namKinhNghiem: namKn.trim() || undefined,
        ngonNgu: ngonNgu.trim() || undefined,
        soThich: soThich.trim() || undefined,
        trietLy: trietLy.trim() || undefined,
        thanhTich: thanhTich
          .split('\n')
          .map((x) => x.trim())
          .filter(Boolean),
        experience: kinhNghiem
          .map((x) => ({
            place: x.place?.trim() || undefined,
            role: x.role?.trim() || undefined,
            fromYear: x.fromYear?.trim() || undefined,
            toYear: x.toYear?.trim() || undefined,
          }))
          .filter((x) => x.place || x.role),
      },
    };
    luu.mutate({ nhanVienId: p.nhanVien.id, input }, { onSuccess: onXong });
  }

  return (
    <form onSubmit={gui} className="space-y-5" noValidate>
      <fieldset className="grid gap-3 sm:grid-cols-2">
        <legend className="mb-2 text-xs font-bold uppercase tracking-wide text-muted">{t('nhanSu.ps.nhomChung')}</legend>
        <div className="flex items-end gap-3 sm:col-span-2">
          <AnhHlv url={anhUrl.trim() || undefined} ten={p.nhanVien.hoTen} className="h-14 w-14 text-lg" />
          <div className="flex-1">
            <FormField label={t('nhanSu.ps.anhUrl')} htmlFor="ps-anh" error={loi?.fieldError('anhUrl')} hint={t('nhanSu.ps.anhGoiY')}>
              <input id="ps-anh" className="field" inputMode="url" value={anhUrl} onChange={(e) => setAnhUrl(e.target.value)} placeholder="https://" />
            </FormField>
          </div>
        </div>
        <FormField label={t('nhanSu.ps.bietDanh')} htmlFor="ps-nick" error={loi?.fieldError('bietDanh')}>
          <input id="ps-nick" className="field" value={bietDanh} onChange={(e) => setBietDanh(e.target.value)} placeholder={t('nhanSu.ps.bietDanhPh')} />
        </FormField>
        <FormField label={t('nhanSu.ps.chucDanh')} htmlFor="ps-cd">
          <input id="ps-cd" className="field" value={chucDanh} onChange={(e) => setChucDanh(e.target.value)} placeholder={t('nhanSu.ps.chucDanhPh')} />
        </FormField>
        <FormField label={t('nhanSu.ps.namKinhNghiem')} htmlFor="ps-nam">
          <input id="ps-nam" className="field tabular-nums" inputMode="numeric" value={namKn} onChange={(e) => setNamKn(e.target.value)} />
        </FormField>
        <FormField
          label={t('nhanSu.ps.hang')}
          htmlFor="ps-hang"
          error={loi?.fieldError('hang')}
          hint={p.xepHangDuoc ? undefined : t('nhanSu.ps.hangChiCapTren')}
        >
          <select id="ps-hang" className="field" value={hang} disabled={!p.xepHangDuoc} onChange={(e) => setHang(e.target.value)}>
            <option value="">{t('nhanSu.ps.chuaXepHang')}</option>
            {HANG_HLV.map((h) => (
              <option key={h} value={h}>
                {h}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('nhanSu.ps.ngonNgu')} htmlFor="ps-nn">
          <input id="ps-nn" className="field" value={ngonNgu} onChange={(e) => setNgonNgu(e.target.value)} placeholder="Tiếng Việt, English" />
        </FormField>
        <FormField label={t('nhanSu.ps.soThich')} htmlFor="ps-st">
          <input id="ps-st" className="field" value={soThich} onChange={(e) => setSoThich(e.target.value)} />
        </FormField>
      </fieldset>

      <fieldset className="space-y-3">
        <legend className="mb-2 text-xs font-bold uppercase tracking-wide text-muted">{t('nhanSu.ps.nhomChuyenMon')}</legend>
        <div>
          <p className="mb-1 text-sm font-medium text-ink">{t('nhanSu.ps.loaiHlv')}</p>
          <div className="flex flex-wrap gap-2">
            {loaiHlv.map((l) => (
              <label key={l.ma} className="inline-flex items-center gap-1.5 rounded-control border border-line px-2 py-1 text-sm">
                <input
                  type="checkbox"
                  className="h-4 w-4 accent-brand"
                  checked={loai.includes(l.ma)}
                  onChange={() => setLoai(doiTrongMang(loai, l.ma))}
                />
                {l.ten}
              </label>
            ))}
          </div>
          {loi?.fieldError('loaiHlv') ? <p className="mt-1 text-xs text-bad">{loi.fieldError('loaiHlv')}</p> : null}
        </div>
        <div>
          <p className="mb-1 text-sm font-medium text-ink">{t('nhanSu.ps.chuyenSau')}</p>
          {goiY.length ? (
            <div className="flex flex-wrap gap-1.5">
              {goiY.map((c) => {
                const chon = chuyenSau.includes(c);
                return (
                  <Chip key={c} chon={chon} onClick={() => setChuyenSau(doiTrongMang(chuyenSau, c))}>
                    {c}
                  </Chip>
                );
              })}
            </div>
          ) : (
            <p className="text-xs text-muted">{t('nhanSu.ps.chonLoaiTruoc')}</p>
          )}
          <div className="mt-2 flex gap-1.5">
            <input
              aria-label={t('nhanSu.ps.theMoi')}
              className="field h-9 max-w-xs py-1.5 text-sm"
              value={theMoi}
              placeholder={t('nhanSu.ps.theMoi')}
              onChange={(e) => setTheMoi(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  e.preventDefault();
                  themThe();
                }
              }}
            />
            <Button size="sm" variant="ghost" className="h-9" onClick={themThe} disabled={!theMoi.trim()}>
              <Plus className="h-3.5 w-3.5" aria-hidden />
              {t('nhanSu.ps.themThe')}
            </Button>
          </div>
        </div>
      </fieldset>

      <fieldset className="space-y-2">
        <legend className="mb-2 text-xs font-bold uppercase tracking-wide text-muted">{t('nhanSu.ps.bangCap')}</legend>
        {bangCap.map((b, i) => (
          <div key={i} className="grid gap-2 rounded-control border border-line p-2 sm:grid-cols-[1.4fr_1fr_80px_1.2fr_auto]">
            <input
              aria-label={t('nhanSu.ps.tenBang')}
              className="field h-9 py-1.5 text-sm"
              placeholder={t('nhanSu.ps.tenBang')}
              value={b.ten ?? ''}
              onChange={(e) => setBangCap(bangCap.map((x, j) => (j === i ? { ...x, ten: e.target.value } : x)))}
            />
            <input
              aria-label={t('nhanSu.ps.toChuc')}
              className="field h-9 py-1.5 text-sm"
              placeholder={t('nhanSu.ps.toChuc')}
              value={b.toChuc ?? ''}
              onChange={(e) => setBangCap(bangCap.map((x, j) => (j === i ? { ...x, toChuc: e.target.value } : x)))}
            />
            <input
              aria-label={t('nhanSu.ps.nam')}
              className="field h-9 py-1.5 text-sm tabular-nums"
              placeholder={t('nhanSu.ps.nam')}
              value={b.nam ?? ''}
              onChange={(e) => setBangCap(bangCap.map((x, j) => (j === i ? { ...x, nam: e.target.value } : x)))}
            />
            <input
              aria-label={t('nhanSu.ps.fileUrl')}
              className="field h-9 py-1.5 text-sm"
              placeholder={t('nhanSu.ps.fileUrl')}
              value={b.fileUrl ?? ''}
              onChange={(e) => setBangCap(bangCap.map((x, j) => (j === i ? { ...x, fileUrl: e.target.value } : x)))}
            />
            <Button variant="ghost" size="icon" className="h-9 w-9 border-0 text-muted hover:bg-pill-bad-bg hover:text-bad"
              aria-label={t('nhanSu.ps.xoaBang')}
              onClick={() => setBangCap(bangCap.filter((_, j) => j !== i))}
            >
              <Trash2 className="h-4 w-4" aria-hidden />
            </Button>
          </div>
        ))}
        {bangCap.some((_, i) => loi?.fieldError(`bangCap.${i}.fileUrl`)) ? (
          <p className="text-xs text-bad">{t('nhanSu.ps.fileLoi')}</p>
        ) : null}
        <Button size="sm" variant="ghost" onClick={() => setBangCap([...bangCap, {}])} disabled={bangCap.length >= 20}>
          <Plus className="h-3.5 w-3.5" aria-hidden />
          {t('nhanSu.ps.themBang')}
        </Button>
      </fieldset>

      <fieldset className="space-y-2">
        <legend className="mb-2 text-xs font-bold uppercase tracking-wide text-muted">{t('nhanSu.ps.kinhNghiem')}</legend>
        {kinhNghiem.map((x, i) => {
          const doi = (v: Partial<Experience>) => setKinhNghiem(kinhNghiem.map((y, j) => (j === i ? { ...y, ...v } : y)));
          return (
            <div key={i} className="grid gap-2 rounded-control border border-line p-2 sm:grid-cols-[1.4fr_1fr_80px_80px_auto]">
              <input
                aria-label={t('nhanSu.ps.noiLam')}
                className="field h-9 py-1.5 text-sm"
                placeholder={t('nhanSu.ps.noiLam')}
                value={x.place ?? ''}
                onChange={(e) => doi({ place: e.target.value })}
              />
              <input
                aria-label={t('nhanSu.ps.viTriLam')}
                className="field h-9 py-1.5 text-sm"
                placeholder={t('nhanSu.ps.viTriLam')}
                value={x.role ?? ''}
                onChange={(e) => doi({ role: e.target.value })}
              />
              <input
                aria-label={t('nhanSu.ps.tuNam')}
                className="field h-9 py-1.5 text-sm tabular-nums"
                inputMode="numeric"
                maxLength={4}
                placeholder={t('nhanSu.ps.tuNam')}
                value={x.fromYear ?? ''}
                onChange={(e) => doi({ fromYear: e.target.value })}
              />
              <input
                aria-label={t('nhanSu.ps.denNam')}
                title={t('nhanSu.ps.denNamGoiY')}
                className="field h-9 py-1.5 text-sm tabular-nums"
                inputMode="numeric"
                maxLength={4}
                placeholder={t('nhanSu.ps.denNam')}
                value={x.toYear ?? ''}
                onChange={(e) => doi({ toYear: e.target.value })}
              />
              <Button variant="ghost" size="icon" className="h-9 w-9 border-0 text-muted hover:bg-pill-bad-bg hover:text-bad"
                aria-label={t('nhanSu.ps.xoaKinhNghiem')}
                onClick={() => setKinhNghiem(kinhNghiem.filter((_, j) => j !== i))}
              >
                <Trash2 className="h-4 w-4" aria-hidden />
              </Button>
            </div>
          );
        })}
        {kinhNghiem.some((_, i) =>
          ['place', 'fromYear', 'toYear'].some((k) => loi?.fieldError(`gioiThieu.experience.${i}.${k}`)),
        ) || loi?.fieldError('gioiThieu.experience') ? (
          <p className="text-xs text-bad">{t('nhanSu.ps.kinhNghiemLoi')}</p>
        ) : null}
        <Button size="sm" variant="ghost" onClick={() => setKinhNghiem([...kinhNghiem, {}])} disabled={kinhNghiem.length >= 10}>
          <Plus className="h-3.5 w-3.5" aria-hidden />
          {t('nhanSu.ps.themKinhNghiem')}
        </Button>
      </fieldset>

      <fieldset className="grid gap-3">
        <legend className="mb-2 text-xs font-bold uppercase tracking-wide text-muted">{t('nhanSu.ps.nhomGioiThieu')}</legend>
        <FormField label={t('nhanSu.ps.trietLy')} htmlFor="ps-tl">
          <textarea id="ps-tl" rows={2} className="field resize-none" value={trietLy} onChange={(e) => setTrietLy(e.target.value)} />
        </FormField>
        <FormField label={t('nhanSu.ps.thanhTich')} htmlFor="ps-tt" hint={t('nhanSu.ps.thanhTichGoiY')}>
          <textarea id="ps-tt" rows={3} className="field resize-none" value={thanhTich} onChange={(e) => setThanhTich(e.target.value)} />
        </FormField>
      </fieldset>

      <div className="sticky bottom-0 flex justify-end gap-2 border-t border-line bg-surface py-3">
        <Button variant="ghost" onClick={onXong}>
          <X className="h-4 w-4" aria-hidden />
          {t('action.huy')}
        </Button>
        <Button type="submit" disabled={luu.isPending}>
          {luu.isPending ? t('state.dangLuu') : t('nhanSu.ps.luu')}
        </Button>
      </div>
    </form>
  );
}
