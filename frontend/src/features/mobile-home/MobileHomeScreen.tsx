'use client';

import Link from 'next/link';
import { CalendarCheck, CalendarDays, ClipboardCheck, ClipboardList, FileText, Fingerprint, Target, Users, type LucideIcon } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { visibleNav } from '@/components/shell/navigation';
import { PushToggle } from '@/features/push';
import { TodaySessions } from './TodaySessions';

/** One shortcut: `gate` is the menu entry the person must be allowed to see (same permission rules as the menu). */
interface Tile {
  href: string;
  gate: string;
  labelKey: string;
  hintKey: string;
  icon: LucideIcon;
}

/* Home of the Mobile (PWA) version for staff and coaches. Four groups of work: PT schedule, group classes,
   attendance + "Của tôi", and the consultant's own work. Each tile opens an existing screen, so permissions
   and data are exactly those of the ERP account; a tile only shows when the menu would show its screen. */
const TILES: readonly Tile[] = [
  { href: '/lich-pt/hom-nay', gate: '/lich-pt', labelKey: 'mobile.tile.today', hintKey: 'mobile.tile.todayHint', icon: CalendarCheck },
  { href: '/lich-pt', gate: '/lich-pt', labelKey: 'nav.lichPt', hintKey: 'mobile.tile.schedulePtHint', icon: CalendarDays },
  { href: '/lop-nhom', gate: '/lop-nhom', labelKey: 'nav.lopNhom', hintKey: 'mobile.tile.classesHint', icon: Users },
  { href: '/me', gate: '/me', labelKey: 'mobile.tile.me', hintKey: 'mobile.tile.meHint', icon: Fingerprint },
  /* Every employee keeps a daily plan and log, so it follows the same gate as "Của tôi". */
  { href: '/m/work-log', gate: '/me', labelKey: 'mobile.tile.workLog', hintKey: 'mobile.tile.workLogHint', icon: ClipboardList },
  { href: '/work-log/team', gate: '/work-log/team', labelKey: 'nav.workLogTeam', hintKey: 'mobile.tile.workLogTeamHint', icon: ClipboardCheck },
  { href: '/lead/cua-toi', gate: '/lead/cua-toi', labelKey: 'mobile.tile.myLeads', hintKey: 'mobile.tile.myLeadsHint', icon: Target },
  { href: '/ban-hang/hop-dong', gate: '/ban-hang/hop-dong', labelKey: 'mobile.tile.contracts', hintKey: 'mobile.tile.contractsHint', icon: FileText },
];

export function MobileHomeScreen() {
  const t = useT();
  const user = useSession();
  const allowed = new Set(visibleNav(user).map((item) => item.href));
  const tiles = TILES.filter((tile) => allowed.has(tile.gate));

  return (
    <div className="space-y-4">
      <p className="text-sm text-muted">{t('mobile.hello', { ten: user.fullName ?? user.login })}</p>
      <PushToggle />
      {allowed.has('/lich-pt') ? <TodaySessions /> : null}
      {tiles.length === 0 ? (
        <p className="rounded-control border border-line bg-surface p-4 text-sm text-muted">{t('mobile.noTiles')}</p>
      ) : (
        <ul className="grid grid-cols-2 gap-3 max-md:grid-cols-1">
          {tiles.map(({ href, labelKey, hintKey, icon: Icon }) => (
            <li key={href}>
              <Link
                href={href}
                className="flex min-h-20 items-center gap-3 rounded-control border border-line bg-surface p-4 hover:bg-brand-soft focus-visible:outline focus-visible:outline-2 focus-visible:outline-brand"
              >
                <span className="flex h-11 w-11 shrink-0 items-center justify-center rounded-control bg-brand-tint text-brand">
                  <Icon className="h-6 w-6" aria-hidden />
                </span>
                <span className="min-w-0">
                  <span className="block text-base font-bold text-ink">{t(labelKey)}</span>
                  <span className="block text-xs text-muted">{t(hintKey)}</span>
                </span>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
