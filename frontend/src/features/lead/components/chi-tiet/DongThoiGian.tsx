'use client';

import { useMemo, useState } from 'react';
import {
  ArrowRight,
  BadgeCheck,
  CalendarClock,
  Dumbbell,
  FileSignature,
  MapPin,
  MessageCircle,
  Pencil,
  Phone,
  StickyNote,
  UserCheck,
  Users,
  type LucideIcon,
} from 'lucide-react';
import { Button } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime } from '@/lib/format';
import { cn } from '@/lib/utils';
import { dangMo } from '../../flow';
import { useGhiHoatDong } from '../../hooks/useLeadMutations';
import { daQua, mocGoiY, sangODatetime, tuODatetime } from '../../thoiGian';
import type { KetQuaHoatDong, LeadChiTiet, LoaiHoatDong, LoaiSuKien, SuKienLead } from '../../types';
import { StagePill } from '../NhanLead';

/* Dòng thời gian của lead + ô ghi hoạt động chăm sóc (lead_activities).
   Đây là nơi sale làm việc nhiều nhất ở bước 2, nên ô ghi nằm trên cùng. */

const ICON: Record<LoaiSuKien, LucideIcon> = {
  stage: ArrowRight,
  'hoat-dong': Phone,
  'phu-trach': UserCheck,
  'lich-hen': CalendarClock,
  'den-clb': MapPin,
  'tap-thu': Dumbbell,
  'hop-dong': FileSignature,
  'hoi-vien': BadgeCheck,
  'ho-so': Pencil,
};

const ICON_HD: Record<LoaiHoatDong, LucideIcon> = {
  call: Phone,
  message: MessageCircle,
  meeting: Users,
  note: StickyNote,
};

const LOAI_HD: readonly LoaiHoatDong[] = ['call', 'message', 'meeting', 'note'];
const KET_QUA: Record<LoaiHoatDong, readonly KetQuaHoatDong[]> = {
  call: ['answered', 'no_answer', 'busy', 'callback', 'interested', 'rejected', 'wrong_number'],
  message: ['answered', 'interested', 'callback', 'rejected'],
  meeting: ['interested', 'callback', 'rejected'],
  note: [],
};

function dichThamSo(p?: Record<string, string | number>): Record<string, string | number> | undefined {
  if (!p) return p;
  const out: Record<string, string | number> = { ...p };
  if (typeof out.luc === 'string') out.luc = fmtDateTime(out.luc);
  return out;
}

export function DongThoiGian({ lead, now }: { lead: LeadChiTiet; now: Date }) {
  const t = useT();
  const [chiChamSoc, setChiChamSoc] = useState(false);

  const ds = useMemo(() => {
    const sorted = [...lead.suKien].sort((a, b) => Date.parse(b.luc) - Date.parse(a.luc));
    return chiChamSoc ? sorted.filter((e) => e.loai === 'hoat-dong') : sorted;
  }, [lead.suKien, chiChamSoc]);

  return (
    <div className="space-y-4">
      <GhiHoatDong lead={lead} />

      <div className="flex items-center justify-between">
        <h3 className="text-sm font-semibold text-ink">{t('lead.tl.tieuDe')}</h3>
        <label className="flex items-center gap-1.5 text-xs text-muted">
          <input type="checkbox" className="h-3.5 w-3.5 accent-brand" checked={chiChamSoc} onChange={(e) => setChiChamSoc(e.target.checked)} />
          {t('lead.tl.chiChamSoc')}
        </label>
      </div>

      {ds.length === 0 ? (
        <p className="py-6 text-center text-sm text-muted">{t('lead.tl.trong')}</p>
      ) : (
        <ol className="relative space-y-3 border-l border-line pl-5">
          {ds.map((e) => (
            <DongSuKien key={e.id} e={e} now={now} />
          ))}
        </ol>
      )}
    </div>
  );
}

function DongSuKien({ e, now }: { e: SuKienLead; now: Date }) {
  const t = useT();
  const Icon = e.loai === 'hoat-dong' && e.loaiHoatDong ? ICON_HD[e.loaiHoatDong] : ICON[e.loai];
  const qua = daQua(e.luc, now);
  const laStage = e.loai === 'stage';

  return (
    <li className="relative">
      <span
        className={cn(
          'absolute -left-[31px] top-0 inline-flex h-5 w-5 items-center justify-center rounded-full border bg-surface',
          laStage ? 'border-brand text-brand' : e.loai === 'hoi-vien' ? 'border-ok text-ok' : 'border-line text-muted',
        )}
      >
        <Icon className="h-3 w-3" aria-hidden />
      </span>
      <div className="flex flex-wrap items-center gap-1.5 text-sm text-ink">
        {laStage && e.denStage ? (
          e.tuStage ? (
            <>
              <StagePill stage={e.tuStage} />
              <ArrowRight className="h-3 w-3 text-muted" aria-hidden />
              <StagePill stage={e.denStage} />
            </>
          ) : (
            <>
              <span className="font-medium">{t('lead.tl.taoLead')}</span>
              <StagePill stage={e.denStage} />
            </>
          )
        ) : null}
        {e.loai === 'hoat-dong' && e.loaiHoatDong ? (
          <span className="font-medium">
            {t(`lead.hd.${e.loaiHoatDong}`)}
            {e.ketQua ? <span className="font-normal text-muted"> · {t(`lead.kq.${e.ketQua}`)}</span> : null}
          </span>
        ) : null}
        {e.moTaKhoa ? <span className={laStage ? 'text-muted' : 'font-medium'}>{t(e.moTaKhoa, dichThamSo(e.moTaThamSo))}</span> : null}
      </div>
      {e.noiDung ? (
        <p className="mt-1 whitespace-pre-line rounded-control bg-bg px-2.5 py-1.5 text-sm text-ink">{e.noiDung}</p>
      ) : null}
      <p className="mt-0.5 text-[11px] text-muted" title={fmtDateTime(e.luc)}>
        {e.nguoiThucHien ? `${e.nguoiThucHien} · ` : ''}
        {t(qua.khoa, qua.thamSo)}
      </p>
    </li>
  );
}

function GhiHoatDong({ lead }: { lead: LeadChiTiet }) {
  const t = useT();
  const ghi = useGhiHoatDong();
  const mo = dangMo(lead.stage);
  const [loai, setLoai] = useState<LoaiHoatDong>(mo ? 'call' : 'note');
  const [ketQua, setKetQua] = useState<KetQuaHoatDong | ''>('');
  const [ghiChu, setGhiChu] = useState('');
  const [henLai, setHenLai] = useState('');
  const [loiNhap, setLoiNhap] = useState<string | null>(null);
  const loiMay = ghi.error instanceof ApiError ? ghi.error.fieldError('ghiChu') : undefined;

  const loaiCho: readonly LoaiHoatDong[] = mo ? LOAI_HD : ['note'];
  /* Lead vừa đóng khi ô đang mở thì chỉ còn ghi chú. */
  const loaiHieuLuc: LoaiHoatDong = mo ? loai : 'note';

  const goiY: { nhan: string; gia: () => string }[] = [
    { nhan: t('lead.tl.sau2Gio'), gia: () => mocGoiY(120) },
    {
      nhan: t('lead.tl.sangMai'),
      gia: () => {
        const d = new Date();
        d.setDate(d.getDate() + 1);
        d.setHours(9, 0, 0, 0);
        return sangODatetime(d);
      },
    },
    { nhan: t('lead.tl.sau3Ngay'), gia: () => mocGoiY(3 * 24 * 60) },
  ];

  function gui() {
    if (!ghiChu.trim()) {
      setLoiNhap(t('lead.loi.nhapNoiDung'));
      return;
    }
    ghi.mutate(
      {
        id: lead.id,
        input: { loai: loaiHieuLuc, ketQua: ketQua || undefined, ghiChu: ghiChu.trim(), henLaiLuc: tuODatetime(henLai) },
      },
      {
        onSuccess: () => {
          setGhiChu('');
          setKetQua('');
          setHenLai('');
          setLoiNhap(null);
        },
      },
    );
  }

  return (
    <div className="rounded-card border border-line bg-surface p-3">
      <div className="flex flex-wrap items-center gap-1" role="group" aria-label={t('lead.tl.loai')}>
        {loaiCho.map((l) => {
          const Icon = ICON_HD[l];
          return (
            <button
              key={l}
              type="button"
              aria-pressed={loaiHieuLuc === l}
              onClick={() => {
                setLoai(l);
                setKetQua('');
              }}
              className={cn(
                'inline-flex h-8 items-center gap-1.5 rounded-control px-2.5 text-xs font-semibold transition-colors',
                loaiHieuLuc === l ? 'bg-brand text-white' : 'bg-brand-tint text-brand-ink hover:bg-brand-soft',
              )}
            >
              <Icon className="h-3.5 w-3.5" aria-hidden />
              {t(`lead.hd.${l}`)}
            </button>
          );
        })}
        {KET_QUA[loaiHieuLuc].length ? (
          <select
            aria-label={t('lead.tl.ketQua')}
            className="field ml-auto h-8 w-auto py-1 text-xs"
            value={ketQua}
            onChange={(e) => setKetQua(e.target.value as KetQuaHoatDong | '')}
          >
            <option value="">{t('lead.tl.ketQua')}</option>
            {KET_QUA[loaiHieuLuc].map((k) => (
              <option key={k} value={k}>
                {t(`lead.kq.${k}`)}
              </option>
            ))}
          </select>
        ) : null}
      </div>

      <textarea
        aria-label={t('lead.tl.noiDung')}
        rows={2}
        value={ghiChu}
        onChange={(e) => {
          setGhiChu(e.target.value);
          setLoiNhap(null);
        }}
        placeholder={t('lead.tl.noiDungGoiY')}
        className="field mt-2 resize-none text-sm"
      />
      {loiNhap || loiMay ? <p className="mt-1 text-xs text-bad">{loiNhap ?? loiMay}</p> : null}

      <div className="mt-2 flex flex-wrap items-center gap-1.5">
        {mo ? (
          <>
            <span className="text-xs text-muted">{t('lead.tl.henLai')}</span>
            <input
              type="datetime-local"
              aria-label={t('lead.tl.henLai')}
              value={henLai}
              onChange={(e) => setHenLai(e.target.value)}
              className="field h-8 w-auto py-1 text-xs"
            />
            {goiY.map((g) => (
              <button
                key={g.nhan}
                type="button"
                onClick={() => setHenLai(g.gia())}
                className="rounded-full border border-line px-2 py-0.5 text-[11px] text-muted hover:border-brand hover:text-brand-ink"
              >
                {g.nhan}
              </button>
            ))}
          </>
        ) : null}
        <Button size="sm" className="ml-auto" onClick={gui} disabled={ghi.isPending}>
          {ghi.isPending ? t('state.dangLuu') : t('lead.tl.ghi')}
        </Button>
      </div>
    </div>
  );
}
