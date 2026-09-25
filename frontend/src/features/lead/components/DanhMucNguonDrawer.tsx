'use client';

import { useId, useState, type FormEvent } from 'react';
import { Check, Lock, Pencil, Plus, X } from 'lucide-react';
import { Button, Drawer, QueryState } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { hasMinRole } from '@/lib/auth/permissions';
import { cn } from '@/lib/utils';
import { useDanhMucNguon } from '../hooks/useLead';
import { useSuaChiTiet, useSuaNguon, useTaoChiTiet, useTaoNguon } from '../hooks/useBaoCaoMutations';
import type { ChiTietQuanLy, NguonQuanLy } from '../types';

/* Danh mục nguồn lead: nguồn → nguồn chi tiết.

   Không xoá, chỉ ẩn: lead cũ vẫn giữ nguồn và vẫn lên báo cáo, chỉ là không
   chọn được khi thêm lead mới. Mã không đổi sau khi tạo (báo cáo và Lead Flow
   bám theo mã); bỏ trống mã thì backend sinh từ tên. PAGE và DATA_REPORT là hai
   nguồn của Lead Flow nên khoá nút ẩn.

   Xem được với mọi người mở màn Lead; sửa chỉ Quản lý CLB trở lên (backend chặn thật). */

interface Props {
  open: boolean;
  onClose: () => void;
}

export function DanhMucNguonDrawer({ open, onClose }: Props) {
  const t = useT();
  const user = useSession();
  const duocSua = hasMinRole(user, 'manager');
  const q = useDanhMucNguon(open);
  const taoNguon = useTaoNguon();
  const dm = q.data;

  return (
    <Drawer
      open={open}
      onOpenChange={(o) => {
        if (!o) onClose();
      }}
      title={t('lead.nguonQl.tieuDe')}
      description={t('lead.nguonQl.moTa')}
      className="max-w-xl"
    >
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {dm ? (
          <div className="space-y-4">
            {duocSua ? (
              <FormThem
                nhan={t('lead.nguonQl.themNguon')}
                dangGui={taoNguon.isPending}
                loi={taoNguon.error}
                onGui={(ma, ten, xong) => taoNguon.mutate({ ma, ten }, { onSuccess: xong })}
              />
            ) : null}

            <ul className="space-y-3">
              {dm.nguon.map((n) => (
                <NguonMuc key={n.id} nguon={n} tatCa={dm.nguon} duocSua={duocSua} />
              ))}
            </ul>

            {dm.chiTietMoCoi.length ? (
              <div className="space-y-2 rounded-control border border-warn/40 bg-pill-warn-bg/40 p-3">
                <p className="text-xs font-semibold text-ink">{t('lead.nguonQl.moCoi')}</p>
                <p className="text-xs text-muted">{t('lead.nguonQl.moCoiGoiY')}</p>
                <ul className="divide-y divide-line">
                  {dm.chiTietMoCoi.map((c) => (
                    <ChiTietMuc key={c.id} chiTiet={c} tatCa={dm.nguon} duocSua={duocSua} />
                  ))}
                </ul>
              </div>
            ) : null}
          </div>
        ) : null}
      </QueryState>
    </Drawer>
  );
}

function NguonMuc({ nguon, tatCa, duocSua }: { nguon: NguonQuanLy; tatCa: NguonQuanLy[]; duocSua: boolean }) {
  const t = useT();
  const sua = useSuaNguon();
  const taoChiTiet = useTaoChiTiet();
  const [themChiTiet, setThemChiTiet] = useState(false);

  return (
    <li className={cn('rounded-control border border-line', !nguon.dangDung && 'opacity-70')}>
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-line bg-bg/60 px-3 py-2">
        <TenSuaDuoc
          ten={nguon.ten}
          ma={nguon.ma}
          duocSua={duocSua}
          dangGui={sua.isPending}
          onLuu={(ten, xong) => sua.mutate({ id: nguon.id, input: { ten } }, { onSuccess: xong })}
          dam
        />
        <div className="flex items-center gap-2 text-xs text-muted">
          <span>{t('lead.nguonQl.soLead', { so: nguon.soLead })}</span>
          <CongTac
            dangDung={nguon.dangDung}
            khoa={nguon.coDinh || !duocSua}
            goiY={nguon.coDinh ? t('lead.nguonQl.coDinh') : undefined}
            dangGui={sua.isPending}
            onDoi={(dangDung) => sua.mutate({ id: nguon.id, input: { dangDung } })}
          />
        </div>
      </div>

      <ul className="divide-y divide-line px-3">
        {nguon.chiTiet.map((c) => (
          <ChiTietMuc key={c.id} chiTiet={c} tatCa={tatCa} duocSua={duocSua} />
        ))}
        {nguon.chiTiet.length === 0 ? (
          <li className="py-2 text-xs text-muted">{t('lead.nguonQl.chuaCoChiTiet')}</li>
        ) : null}
      </ul>

      {duocSua ? (
        <div className="px-3 pb-3 pt-1">
          {themChiTiet ? (
            <FormThem
              nhan={t('lead.nguonQl.themChiTiet')}
              dangGui={taoChiTiet.isPending}
              loi={taoChiTiet.error}
              onGui={(ma, ten, xong) =>
                taoChiTiet.mutate(
                  { nguonId: nguon.id, input: { ma, ten } },
                  {
                    onSuccess: () => {
                      xong();
                      setThemChiTiet(false);
                    },
                  },
                )
              }
              onHuy={() => setThemChiTiet(false)}
            />
          ) : (
            <button
              type="button"
              onClick={() => setThemChiTiet(true)}
              className="inline-flex items-center gap-1 text-xs font-semibold text-brand hover:underline"
            >
              <Plus className="h-3.5 w-3.5" aria-hidden />
              {t('lead.nguonQl.themChiTiet')}
            </button>
          )}
        </div>
      ) : null}
    </li>
  );
}

function ChiTietMuc({ chiTiet, tatCa, duocSua }: { chiTiet: ChiTietQuanLy; tatCa: NguonQuanLy[]; duocSua: boolean }) {
  const t = useT();
  const sua = useSuaChiTiet();
  return (
    <li className={cn('flex flex-wrap items-center justify-between gap-2 py-2', !chiTiet.dangDung && 'opacity-70')}>
      <TenSuaDuoc
        ten={chiTiet.ten}
        ma={chiTiet.ma}
        duocSua={duocSua}
        dangGui={sua.isPending}
        onLuu={(ten, xong) => sua.mutate({ id: chiTiet.id, input: { ten } }, { onSuccess: xong })}
      />
      <div className="flex items-center gap-2 text-xs text-muted">
        <span>{t('lead.nguonQl.soLead', { so: chiTiet.soLead })}</span>
        {duocSua ? (
          <select
            aria-label={t('lead.nguonQl.thuocNguon')}
            className="field h-7 w-36 py-0 text-xs"
            value={chiTiet.nguonId ?? ''}
            disabled={sua.isPending}
            onChange={(e) => {
              if (e.target.value) sua.mutate({ id: chiTiet.id, input: { nguonId: e.target.value } });
            }}
          >
            {chiTiet.nguonId ? null : <option value="">{t('lead.nguonQl.chonNguonCha')}</option>}
            {tatCa.map((n) => (
              <option key={n.id} value={n.id}>
                {n.ten}
              </option>
            ))}
          </select>
        ) : null}
        <CongTac
          dangDung={chiTiet.dangDung}
          khoa={!duocSua}
          dangGui={sua.isPending}
          onDoi={(dangDung) => sua.mutate({ id: chiTiet.id, input: { dangDung } })}
        />
      </div>
    </li>
  );
}

/** Tên + mã; bấm bút chì để sửa tên tại chỗ (mã không sửa được). */
function TenSuaDuoc({
  ten,
  ma,
  duocSua,
  dangGui,
  onLuu,
  dam,
}: {
  ten: string;
  ma: string;
  duocSua: boolean;
  dangGui: boolean;
  onLuu: (ten: string, xong: () => void) => void;
  dam?: boolean;
}) {
  const t = useT();
  const [sua, setSua] = useState(false);
  const [giaTri, setGiaTri] = useState(ten);

  if (sua) {
    return (
      <form
        className="flex items-center gap-1"
        onSubmit={(e) => {
          e.preventDefault();
          if (giaTri.trim()) onLuu(giaTri.trim(), () => setSua(false));
        }}
      >
        <input
          className="field h-7 w-48 py-0 text-sm"
          value={giaTri}
          onChange={(e) => setGiaTri(e.target.value)}
          aria-label={t('chung.ten')}
          autoFocus
        />
        <button type="submit" disabled={dangGui} aria-label={t('action.luu')} className="rounded-control p-1 text-ok hover:bg-brand-tint">
          <Check className="h-3.5 w-3.5" aria-hidden />
        </button>
        <button type="button" onClick={() => setSua(false)} aria-label={t('action.huy')} className="rounded-control p-1 text-muted hover:bg-brand-tint">
          <X className="h-3.5 w-3.5" aria-hidden />
        </button>
      </form>
    );
  }
  return (
    <span className="flex min-w-0 items-center gap-2">
      <span className={cn('truncate text-sm text-ink', dam && 'font-semibold')}>{ten}</span>
      <code className="rounded bg-bg px-1 text-[10px] text-muted">{ma}</code>
      {duocSua ? (
        <button
          type="button"
          onClick={() => {
            setGiaTri(ten);
            setSua(true);
          }}
          aria-label={t('lead.nguonQl.doiTen', { ten })}
          className="rounded-control p-1 text-muted hover:bg-brand-tint hover:text-brand"
        >
          <Pencil className="h-3 w-3" aria-hidden />
        </button>
      ) : null}
    </span>
  );
}

/** Công tắc Đang dùng / Đã ẩn. */
function CongTac({
  dangDung,
  khoa,
  goiY,
  dangGui,
  onDoi,
}: {
  dangDung: boolean;
  khoa: boolean;
  goiY?: string;
  dangGui: boolean;
  onDoi: (dangDung: boolean) => void;
}) {
  const t = useT();
  return (
    <button
      type="button"
      role="switch"
      aria-checked={dangDung}
      disabled={khoa || dangGui}
      title={goiY}
      onClick={() => onDoi(!dangDung)}
      className={cn(
        'inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-[11px] font-semibold',
        dangDung ? 'bg-pill-ok-bg text-pill-ok-fg' : 'bg-bg text-muted',
        khoa ? 'cursor-default' : 'hover:brightness-95',
      )}
    >
      {goiY ? <Lock className="h-3 w-3" aria-hidden /> : null}
      {dangDung ? t('lead.nguonQl.dangDung') : t('lead.nguonQl.daAn')}
    </button>
  );
}

/** Form thêm một dòng: tên (bắt buộc) + mã (tuỳ chọn). */
function FormThem({
  nhan,
  dangGui,
  loi,
  onGui,
  onHuy,
}: {
  nhan: string;
  dangGui: boolean;
  loi: unknown;
  onGui: (ma: string | undefined, ten: string, xong: () => void) => void;
  onHuy?: () => void;
}) {
  const t = useT();
  const uid = useId();
  const [ten, setTen] = useState('');
  const [ma, setMa] = useState('');
  const loiO = loi instanceof ApiError ? loi.fieldErrors : {};

  function gui(e: FormEvent) {
    e.preventDefault();
    if (!ten.trim()) return;
    onGui(ma.trim() || undefined, ten.trim(), () => {
      setTen('');
      setMa('');
    });
  }

  return (
    <form onSubmit={gui} className="space-y-1.5 rounded-control border border-dashed border-line p-2">
      <div className="flex flex-wrap items-end gap-2">
        <label className="flex min-w-0 flex-1 flex-col gap-0.5 text-xs text-muted" htmlFor={`${uid}-ten`}>
          {nhan}
          <input
            id={`${uid}-ten`}
            className="field h-8 py-1 text-sm"
            value={ten}
            onChange={(e) => setTen(e.target.value)}
            placeholder={t('lead.nguonQl.tenGoiY')}
          />
        </label>
        <label className="flex w-36 flex-col gap-0.5 text-xs text-muted" htmlFor={`${uid}-ma`}>
          {t('lead.nguonQl.maTuyChon')}
          <input
            id={`${uid}-ma`}
            className="field h-8 py-1 text-sm uppercase"
            value={ma}
            onChange={(e) => setMa(e.target.value)}
            placeholder="VD: HOI_CHO"
          />
        </label>
        <Button type="submit" size="sm" disabled={dangGui || !ten.trim()}>
          <Plus className="h-3.5 w-3.5" aria-hidden />
          {t('action.them')}
        </Button>
        {onHuy ? (
          <Button type="button" size="sm" variant="ghost" onClick={onHuy}>
            {t('action.huy')}
          </Button>
        ) : null}
      </div>
      {loiO.ten ? <p className="text-xs text-bad">{loiO.ten}</p> : null}
      {loiO.ma ? <p className="text-xs text-bad">{loiO.ma}</p> : null}
    </form>
  );
}
