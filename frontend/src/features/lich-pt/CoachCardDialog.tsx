'use client';

import type { ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Briefcase, GraduationCap } from 'lucide-react';
import { HopThoai, Pill, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { initials } from '@/lib/format';
import { keys } from '@/lib/query/keys';
import { lichPtApi } from './api';

/* Coach card on the PT booking grid (S-26F, GĐ-16): who the coach is, so reception can pick the right one
   with the member. Read-only, no pay data. The full profile is edited in Nhân sự › Pro Skill. */

export function CoachCardDialog({ coachId, onClose }: { coachId: string | null; onClose: () => void }) {
  const t = useT();
  const q = useQuery({
    queryKey: keys.lichPt.coachCard(coachId ?? ''),
    queryFn: () => lichPtApi.coachCard(coachId as string),
    enabled: coachId !== null,
    staleTime: 5 * 60_000,
  });
  const c = q.data && q.data.id === coachId ? q.data : undefined;

  return (
    <HopThoai
      open={coachId !== null}
      onOpenChange={(o) => {
        if (!o) onClose();
      }}
      size="lg"
      title={c ? c.fullName : t('lichPt.the.tieuDe')}
    >
      <QueryState isLoading={!c && q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
        {c ? (
          <div className="space-y-4">
            <div className="flex items-center gap-3">
              {c.photoUrl ? (
                // External link photo (no file store yet), same as the Pro Skill screen.
                // eslint-disable-next-line @next/next/no-img-element
                <img src={c.photoUrl} alt={c.fullName} className="h-16 w-16 shrink-0 rounded-full object-cover" />
              ) : (
                <span
                  aria-hidden
                  className="inline-flex h-16 w-16 shrink-0 items-center justify-center rounded-full bg-brand-soft text-lg font-bold text-brand-ink"
                >
                  {initials(c.fullName)}
                </span>
              )}
              <div className="min-w-0 flex-1">
                <p className="font-semibold text-ink">
                  {c.fullName}
                  {c.nickname ? <span className="font-normal text-muted"> “{c.nickname}”</span> : null}
                </p>
                <p className="text-sm text-muted">
                  {[c.title ?? t('nhanSu.ps.chucDanhMacDinh'), c.code].filter(Boolean).join(' · ')}
                </p>
                <div className="mt-1 flex flex-wrap gap-1">
                  {c.rank ? <Pill tone="ok">{t('nhanSu.ps.hangCoach', { hang: c.rank })}</Pill> : null}
                  {c.yearsOfExperience ? <Pill>{t('nhanSu.ps.namKn', { so: c.yearsOfExperience })}</Pill> : null}
                  {c.coachTypes.map((x) => (
                    <Pill key={x}>{x}</Pill>
                  ))}
                </div>
              </div>
            </div>

            {!c.hasProfile ? <p className="text-sm text-muted">{t('lichPt.the.chuaCoHoSo')}</p> : null}

            {c.philosophy ? (
              <blockquote className="border-l-2 border-brand pl-3 text-sm italic text-ink">{c.philosophy}</blockquote>
            ) : null}

            {c.specialties.length ? (
              <Muc tieuDe={t('nhanSu.ps.chuyenMon')}>
                <div className="flex flex-wrap gap-1">
                  {c.specialties.map((x) => (
                    <Pill key={x}>{x}</Pill>
                  ))}
                </div>
              </Muc>
            ) : null}

            {c.experience.length ? (
              <Muc tieuDe={t('nhanSu.ps.kinhNghiem')}>
                <ul className="space-y-1">
                  {c.experience.map((x, i) => (
                    <li key={i} className="flex items-start gap-2 text-sm text-ink">
                      <Briefcase className="mt-0.5 h-3.5 w-3.5 shrink-0 text-muted" aria-hidden />
                      <span>
                        <span className="font-semibold">{x.place}</span>
                        {x.role ? ` · ${x.role}` : ''}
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

            {c.certificates.length ? (
              <Muc tieuDe={t('nhanSu.ps.bangCap')}>
                <ul className="space-y-1">
                  {c.certificates.map((x, i) => (
                    <li key={i} className="flex items-start gap-2 text-sm text-ink">
                      <GraduationCap className="mt-0.5 h-3.5 w-3.5 shrink-0 text-muted" aria-hidden />
                      <span>
                        <span className="font-semibold">{x.name}</span>
                        {x.issuer || x.year ? (
                          <span className="text-muted"> · {[x.issuer, x.year].filter(Boolean).join(' · ')}</span>
                        ) : null}
                      </span>
                    </li>
                  ))}
                </ul>
              </Muc>
            ) : null}

            {c.achievements.length ? (
              <Muc tieuDe={t('nhanSu.ps.thanhTich')}>
                <ul className="list-disc space-y-0.5 pl-5 text-sm text-ink">
                  {c.achievements.map((x, i) => (
                    <li key={i}>{x}</li>
                  ))}
                </ul>
              </Muc>
            ) : null}

            {c.languages ? (
              <p className="text-sm">
                <span className="text-muted">{t('nhanSu.ps.ngonNgu')}: </span>
                <span className="text-ink">{c.languages}</span>
              </p>
            ) : null}
          </div>
        ) : null}
      </QueryState>
    </HopThoai>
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
