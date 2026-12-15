'use client';

import Link from 'next/link';
import {
  Activity,
  BarChart3,
  CalendarCheck,
  CalendarClock,
  CalendarDays,
  ChevronRight,
  ClipboardCheck,
  ClipboardList,
  Clock,
  FileText,
  ScanFace,
  Target,
  UserRound,
  Users,
  type LucideIcon,
} from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { visibleNav } from '@/components/shell/navigation';
import { PushToggle } from '@/features/push';
import { TodaySessions } from './TodaySessions';

/** One shortcut. `gate` is the menu entry the person must be allowed to see (same rules as the menu); none = everyone. */
interface Tile {
  href: string;
  gate?: string;
  labelKey: string;
  hintKey: string;
  icon: LucideIcon;
}

interface Group {
  titleKey: string;
  tiles: readonly Tile[];
}

/* Home of the Mobile (PWA) version for staff and coaches, laid out like THE A WORKFORCE home in ERP colours:
   a greeting header, one large "clock in" button, then shortcuts grouped as Của tôi / Quản lý & HR / Điều hành.
   Every tile opens an existing ERP screen, so permissions and data are those of the ERP account; a tile shows
   only when the menu would show its screen, and an empty group is hidden. */
const CLOCK_IN: Tile = {
  href: '/me?tab=attendance',
  gate: '/me',
  labelKey: 'mobile.clockIn',
  hintKey: 'mobile.clockInHint',
  icon: Clock,
};

const GROUPS: readonly Group[] = [
  {
    titleKey: 'mobile.group.mine',
    tiles: [
      /* Every employee keeps a daily plan and log, so it follows the same gate as "Của tôi". */
      { href: '/m/work-log', gate: '/me', labelKey: 'mobile.tile.workLog', hintKey: 'mobile.tile.workLogHint', icon: ClipboardList },
      { href: '/me?tab=schedule', gate: '/me', labelKey: 'mobile.tile.shift', hintKey: 'mobile.tile.shiftHint', icon: CalendarClock },
      { href: '/lich-pt/hom-nay', gate: '/lich-pt', labelKey: 'mobile.tile.today', hintKey: 'mobile.tile.todayHint', icon: CalendarCheck },
      { href: '/lich-pt', gate: '/lich-pt', labelKey: 'nav.lichPt', hintKey: 'mobile.tile.schedulePtHint', icon: CalendarDays },
      { href: '/lop-nhom', gate: '/lop-nhom', labelKey: 'nav.lopNhom', hintKey: 'mobile.tile.classesHint', icon: Users },
      { href: '/lead/cua-toi', gate: '/lead/cua-toi', labelKey: 'mobile.tile.myLeads', hintKey: 'mobile.tile.myLeadsHint', icon: Target },
      { href: '/ban-hang/hop-dong', gate: '/ban-hang/hop-dong', labelKey: 'mobile.tile.contracts', hintKey: 'mobile.tile.contractsHint', icon: FileText },
      { href: '/tai-khoan-cua-toi', labelKey: 'mobile.tile.account', hintKey: 'mobile.tile.accountHint', icon: UserRound },
    ],
  },
  {
    titleKey: 'mobile.group.manage',
    tiles: [
      { href: '/work-log/team', gate: '/work-log/team', labelKey: 'nav.workLogTeam', hintKey: 'mobile.tile.workLogTeamHint', icon: ClipboardCheck },
      { href: '/nhan-vien?khu=cham-cong', gate: '/nhan-vien', labelKey: 'mobile.tile.teamAttendance', hintKey: 'mobile.tile.teamAttendanceHint', icon: ScanFace },
    ],
  },
  {
    titleKey: 'mobile.group.exec',
    tiles: [
      { href: '/tong-quan', gate: '/tong-quan', labelKey: 'nav.tongQuan', hintKey: 'mobile.tile.overviewHint', icon: BarChart3 },
      { href: '/bao-cao-ngay', gate: '/bao-cao-ngay', labelKey: 'nav.baoCaoNgay', hintKey: 'mobile.tile.dailyReportHint', icon: FileText },
    ],
  },
];

export function MobileHomeScreen() {
  const t = useT();
  const user = useSession();
  const allowed = new Set(visibleNav(user).map((item) => item.href));
  const can = (tile: Tile) => !tile.gate || allowed.has(tile.gate);
  const groups = GROUPS.map((g) => ({ ...g, tiles: g.tiles.filter(can) })).filter((g) => g.tiles.length > 0);

  return (
    <div className="space-y-5">
      <header className="rounded-card bg-brand-ink px-5 py-7 text-center text-white shadow-card">
        <p className="flex items-center justify-center gap-2 text-xs font-bold uppercase tracking-[0.2em] text-white/80">
          <Activity className="h-4 w-4" aria-hidden />
          {t('mobile.brand')}
        </p>
        <h1 className="mt-3 text-2xl font-bold">{t('mobile.hello', { ten: user.fullName ?? user.login })}</h1>
        <p className="mt-1 text-sm text-white/80">{t('mobile.pick')}</p>
      </header>

      {can(CLOCK_IN) ? (
        <Link
          href={CLOCK_IN.href}
          className="flex min-h-20 items-center gap-4 rounded-card bg-brand p-5 text-white shadow-card hover:bg-brand-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand"
        >
          <span className="flex h-12 w-12 shrink-0 items-center justify-center rounded-control bg-white/15">
            <CLOCK_IN.icon className="h-6 w-6" aria-hidden />
          </span>
          <span className="min-w-0 flex-1">
            <span className="block text-lg font-bold">{t(CLOCK_IN.labelKey)}</span>
            <span className="block text-sm text-white/85">{t(CLOCK_IN.hintKey)}</span>
          </span>
          <ChevronRight className="h-5 w-5 shrink-0" aria-hidden />
        </Link>
      ) : null}

      <PushToggle />
      {allowed.has('/lich-pt') ? <TodaySessions /> : null}

      {groups.length === 0 ? (
        <p className="rounded-control border border-line bg-surface p-4 text-sm text-muted">{t('mobile.noTiles')}</p>
      ) : (
        groups.map((g) => (
          <section key={g.titleKey} aria-labelledby={g.titleKey} className="space-y-2">
            <h2 id={g.titleKey} className="text-xs font-bold uppercase tracking-[0.15em] text-brand">
              {t(g.titleKey)}
            </h2>
            <ul className="grid grid-cols-2 gap-3 max-md:grid-cols-1">
              {g.tiles.map(({ href, labelKey, hintKey, icon: Icon }) => (
                <li key={href}>
                  <Link
                    href={href}
                    className="flex min-h-20 items-center gap-3 rounded-card border border-line bg-surface p-4 hover:bg-brand-soft focus-visible:outline focus-visible:outline-2 focus-visible:outline-brand"
                  >
                    <span className="flex h-11 w-11 shrink-0 items-center justify-center rounded-control bg-brand-tint text-brand">
                      <Icon className="h-5 w-5" aria-hidden />
                    </span>
                    <span className="min-w-0">
                      <span className="block text-base font-bold text-ink">{t(labelKey)}</span>
                      <span className="block text-sm text-muted">{t(hintKey)}</span>
                    </span>
                  </Link>
                </li>
              ))}
            </ul>
          </section>
        ))
      )}
    </div>
  );
}
