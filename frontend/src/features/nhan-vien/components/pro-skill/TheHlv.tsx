'use client';

import { Award, GraduationCap } from 'lucide-react';
import { Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { money } from '@/lib/format';
import type { ProSkill } from '../../nhanSuTypes';
import { AnhHlv } from './AnhHlv';

/* Thẻ một HLV trong lưới Pro Skill: ảnh, tên + biệt danh, hạng, loại HLV,
   tối đa 4 thẻ chuyên sâu, số bằng cấp, đơn giá 60′ (nếu được xem). */

export function TheHlv({ p, tenLoai, onMo }: { p: ProSkill; tenLoai: Map<string, string>; onMo: () => void }) {
  const t = useT();
  const cs = p.chuyenSau.slice(0, 4);
  return (
    <button
      type="button"
      onClick={onMo}
      className="flex h-full w-full flex-col gap-3 rounded-card border border-line bg-surface p-3 text-left shadow-card transition-colors hover:border-brand/50"
    >
      <div className="flex items-center gap-3">
        <AnhHlv url={p.anhUrl} ten={p.nhanVien.hoTen} className="h-12 w-12 text-base" />
        <div className="min-w-0 flex-1">
          <p className="truncate font-semibold text-ink">
            {p.nhanVien.hoTen}
            {p.nhanVien.bietDanh ? <span className="font-normal text-muted"> “{p.nhanVien.bietDanh}”</span> : null}
          </p>
          <p className="truncate text-xs text-muted">
            {p.nhanVien.maNhanVien}
            {p.gioiThieu?.chucDanh ? ` · ${p.gioiThieu.chucDanh}` : ''}
          </p>
        </div>
        {p.hang ? <Pill tone="ok">{p.hang}</Pill> : <Pill>{t('nhanSu.ps.chuaXepHang')}</Pill>}
      </div>
      <div className="flex flex-wrap gap-1">
        {p.loaiHlv.length ? (
          p.loaiHlv.map((l) => (
            <span key={l} className="rounded-full bg-brand-tint px-2 py-0.5 text-[11px] font-semibold text-brand-ink">
              {tenLoai.get(l) ?? l}
            </span>
          ))
        ) : (
          <span className="text-xs text-warn">{t('nhanSu.ps.chuaChonLoai')}</span>
        )}
      </div>
      {cs.length ? (
        <p className="text-xs text-muted">
          {cs.join(' · ')}
          {p.chuyenSau.length > cs.length ? ` +${p.chuyenSau.length - cs.length}` : ''}
        </p>
      ) : null}
      <div className="mt-auto flex items-center justify-between border-t border-line pt-2 text-xs text-muted">
        <span className="inline-flex items-center gap-1">
          <GraduationCap className="h-3.5 w-3.5" aria-hidden />
          {t('nhanSu.ps.soBangCap', { so: p.bangCap.length })}
        </span>
        {p.donGiaLop !== undefined ? (
          <span className="inline-flex items-center gap-1 tabular-nums">
            <Award className="h-3.5 w-3.5" aria-hidden />
            {t('nhanSu.ps.gia60', { gia: money(p.donGiaLop) })}
          </span>
        ) : null}
      </div>
    </button>
  );
}
