'use client';

import type { ReactNode } from 'react';
import { useState } from 'react';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { ChevronDown } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { cn } from '@/lib/utils';
import { DaiDuLieuMau } from './DaiDuLieuMau';
import { useT } from './NgonNguProvider';
import { Topbar } from './Topbar';
import type { NavItem, NhomNav } from './navigation';
import { dongNav, manDaTat, visibleNav } from './navigation';

export function AppShell({ children }: { children: ReactNode }) {
  const user = useSession();
  const pathname = usePathname();
  const t = useT();
  const nav = visibleNav(user);
  const dong = dongNav(nav);

  const khop = (href: string) => pathname === href || pathname.startsWith(`${href}/`);
  /* Chỉ mục khớp dài nhất sáng: /lead/cua-toi không làm sáng luôn /lead. */
  const dangMo = nav
    .map((item) => item.href)
    .filter(khop)
    .sort((a, b) => b.length - a.length)[0];
  const isActive = (href: string) => href === dangMo;

  /* Nhóm đang chứa màn mở thì tự bung; người dùng bấm tiêu đề nhóm để đóng / mở tay.
     Lựa chọn tay chỉ giữ trong phiên trang, đổi màn sang nhóm khác không đóng nhóm cũ. */
  const [moTay, setMoTay] = useState<Partial<Record<NhomNav, boolean>>>({});
  const nhomMo = (nhom: NhomNav, items: readonly NavItem[]) =>
    moTay[nhom] ?? items.some((item) => isActive(item.href));

  const lienKet = (item: NavItem, con = false) => (
    <Link
      key={item.href}
      href={item.href}
      aria-current={isActive(item.href) ? 'page' : undefined}
      className={cn(
        'block rounded-control py-2 text-sm',
        con ? 'pl-6 pr-3' : 'px-3',
        isActive(item.href)
          ? 'bg-brand-soft font-semibold text-brand-ink'
          : 'text-ink hover:bg-brand-tint',
      )}
    >
      {t(con ? item.labelConKey ?? item.labelKey : item.labelKey)}
    </Link>
  );

  return (
    <div className="flex min-h-screen bg-bg">
      <aside className="hidden w-56 shrink-0 flex-col border-r border-line bg-surface md:flex">
        <div className="px-4 py-3 text-sm font-bold text-brand-ink">{t('app.name')}</div>
        <nav className="space-y-0.5 px-2 pb-4">
          {dong.map((d) => {
            if (d.loai === 'muc') return lienKet(d.item);
            const mo = nhomMo(d.nhom, d.items);
            const coMucSang = d.items.some((item) => isActive(item.href));
            const idDs = `nav-nhom-${d.nhom}`;
            return (
              <div key={d.nhom}>
                <button
                  type="button"
                  aria-expanded={mo}
                  aria-controls={idDs}
                  onClick={() => setMoTay((cu) => ({ ...cu, [d.nhom]: !mo }))}
                  className={cn(
                    'flex w-full items-center justify-between rounded-control px-3 py-2 text-left text-sm',
                    coMucSang && !mo ? 'bg-brand-soft font-semibold text-brand-ink' : 'text-ink hover:bg-brand-tint',
                    coMucSang && mo && 'font-semibold text-brand-ink',
                  )}
                >
                  <span>{t(d.labelKey)}</span>
                  <ChevronDown
                    aria-hidden
                    className={cn('h-4 w-4 shrink-0 text-muted transition-transform', mo && 'rotate-180')}
                  />
                </button>
                {mo && (
                  <div id={idDs} className="mt-0.5 space-y-0.5">
                    {d.items.map((item) => lienKet(item, true))}
                  </div>
                )}
              </div>
            );
          })}
        </nav>
      </aside>

      <div className="flex min-w-0 flex-1 flex-col">
        <Topbar />

        {/* Điều hướng gọn cho màn hẹp: một hàng cuộn ngang, mục con của nhóm hiện như mục thường. */}
        <nav className="flex gap-1 overflow-x-auto border-b border-line bg-surface px-2 py-1.5 md:hidden">
          {nav.map((item) => (
            <Link
              key={item.href}
              href={item.href}
              aria-current={isActive(item.href) ? 'page' : undefined}
              className={cn(
                'whitespace-nowrap rounded-control px-3 py-1.5 text-sm',
                isActive(item.href)
                  ? 'bg-brand-soft font-semibold text-brand-ink'
                  : 'text-muted',
              )}
            >
              {t(item.labelConKey ?? item.labelKey)}
            </Link>
          ))}
        </nav>

        <DaiDuLieuMau />

        <main className="min-h-0 flex-1 overflow-auto">
          {/* V54 — màn Admin đã tắt cho vai trò này: không mở được kể cả gõ thẳng đường dẫn. */}
          {manDaTat(user, pathname) ? (
            <div className="p-6">
              <div className="rounded-card border border-line bg-surface p-6 text-sm text-muted shadow-card">
                <p className="font-semibold text-ink">{t('manHinh.daTat.tieuDe')}</p>
                <p className="mt-1">{t('manHinh.daTat.moTa')}</p>
              </div>
            </div>
          ) : (
            children
          )}
        </main>
      </div>
    </div>
  );
}
