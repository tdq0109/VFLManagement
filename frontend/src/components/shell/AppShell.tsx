'use client';

import type { ReactNode } from 'react';
import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import {
  CalendarDays,
  ChevronDown,
  ClipboardList,
  Dumbbell,
  FileText,
  LayoutDashboard,
  Menu,
  PanelLeftClose,
  PanelLeftOpen,
  PhoneCall,
  ScanFace,
  Settings,
  ShoppingCart,
  Target,
  TrendingUp,
  UserCog,
  Users,
  Wallet,
  type LucideIcon,
} from 'lucide-react';
import { LogoutButton } from '@/components/auth/LogoutButton';
import { useSession } from '@/components/auth/SessionProvider';
import { Button, Drawer } from '@/components/ui';
import { cn } from '@/lib/utils';
import { DaiDuLieuMau } from './DaiDuLieuMau';
import { useT } from './NgonNguProvider';
import { NutDoiNgonNgu } from './NutDoiNgonNgu';
import { Topbar } from './Topbar';
import type { DongNav, NavItem, NhomNav } from './navigation';
import { dongNav, manDaTat, navThanhDuoi, visibleNav } from './navigation';

/* Khung app: menu bên trái + thanh trên + nội dung (CHUAN_UI.md §1, §7).

   - Menu đứng yên khi cuộn trang (sticky, cuộn riêng khi dài hơn màn).
   - Ba chế độ menu, nhớ trong máy: "tuDong" (mặc định — tablet <1280px chỉ còn
     icon, máy tính mở đủ), "mo" (luôn mở đủ), "thu" (luôn chỉ icon).
   - Điện thoại <768px: thanh đáy (tối đa 4 màn hay dùng theo vai trò + "Menu"); "Menu" mở
     ngăn kéo trái chứa cây menu đầy đủ, đổi ngôn ngữ, đăng xuất. Thanh trên dính đỉnh.
   - Link "Bỏ qua đến nội dung" là điểm Tab đầu tiên; đổi màn thì con trỏ về
     tiêu đề màn cho người dùng trình đọc màn hình. */

const ICON_NHOM: Record<NhomNav, LucideIcon> = {
  tongQuan: LayoutDashboard,
  khachTiemNang: Target,
  hoiVien: Users,
  banHang: ShoppingCart,
  thuChi: Wallet,
  lichLop: CalendarDays,
  nhanSu: UserCog,
  caiDat: Settings,
};

type CheDoMenu = 'tuDong' | 'mo' | 'thu';
const KHOA_CHE_DO = 'vfl.cheDoMenu';
const SU_KIEN_CHE_DO = 'vfl:cheDoMenu';

function docCheDo(): CheDoMenu {
  try {
    const v = window.localStorage.getItem(KHOA_CHE_DO);
    return v === 'mo' || v === 'thu' ? v : 'tuDong';
  } catch {
    return 'tuDong';
  }
}

function ghiCheDo(v: CheDoMenu) {
  try {
    window.localStorage.setItem(KHOA_CHE_DO, v);
  } catch {
    /* Không ghi được thì chỉ mất phần nhớ. */
  }
  window.dispatchEvent(new Event(SU_KIEN_CHE_DO));
}

function ngheCheDo(baoDoi: () => void) {
  window.addEventListener(SU_KIEN_CHE_DO, baoDoi);
  window.addEventListener('storage', baoDoi);
  return () => {
    window.removeEventListener(SU_KIEN_CHE_DO, baoDoi);
    window.removeEventListener('storage', baoDoi);
  };
}

function ngheManRong(baoDoi: () => void) {
  const mq = window.matchMedia('(min-width: 1280px)');
  mq.addEventListener('change', baoDoi);
  return () => mq.removeEventListener('change', baoDoi);
}

/** Lớp ẩn nhãn / khối con theo chế độ. Chế độ "tuDong" dùng CSS (`max-xl:`) để không chớp khi tải trang. */
function lopTheoCheDo(cheDo: CheDoMenu) {
  return {
    rong: cheDo === 'mo' ? 'w-56' : cheDo === 'thu' ? 'w-16' : 'w-16 xl:w-56',
    nhan: cheDo === 'mo' ? '' : cheDo === 'thu' ? 'sr-only' : 'max-xl:sr-only',
    khoiCon: cheDo === 'mo' ? '' : cheDo === 'thu' ? 'hidden' : 'max-xl:hidden',
    giua: cheDo === 'mo' ? '' : cheDo === 'thu' ? 'justify-center px-0' : 'max-xl:justify-center max-xl:px-0',
  };
}

interface CayMenuProps {
  dong: DongNav[];
  cheDo: CheDoMenu;
  laMucSang: (href: string) => boolean;
  /** Bấm nhóm khi menu đang chỉ có icon: mở rộng menu rồi bung nhóm. */
  onMoRongMenu: () => void;
  onChonMuc?: () => void;
}

function CayMenu({ dong, cheDo, laMucSang, onMoRongMenu, onChonMuc }: CayMenuProps) {
  const t = useT();
  const lop = lopTheoCheDo(cheDo);
  const chiIcon = cheDo !== 'mo';

  /* Nhóm chứa màn đang mở thì tự bung; bấm tiêu đề nhóm để đóng / mở tay (giữ trong phiên trang). */
  const [moTay, setMoTay] = useState<Partial<Record<NhomNav, boolean>>>({});
  const nhomMo = (nhom: NhomNav, items: readonly NavItem[]) => moTay[nhom] ?? items.some((i) => laMucSang(i.href));

  const lienKet = (item: NavItem, con: boolean, Icon?: LucideIcon) => {
    const ten = t(con ? item.labelConKey ?? item.labelKey : item.labelKey);
    const sang = laMucSang(item.href);
    return (
      <Link
        key={item.href}
        href={item.href}
        onClick={onChonMuc}
        aria-current={sang ? 'page' : undefined}
        title={chiIcon && Icon ? ten : undefined}
        className={cn(
          'flex items-center gap-2.5 rounded-control py-2 text-sm max-xl:min-h-10',
          con ? 'pl-9 pr-3' : 'px-3',
          !con && lop.giua,
          sang ? 'bg-brand-soft font-semibold text-brand-ink' : 'text-ink hover:bg-brand-tint',
        )}
      >
        {Icon ? <Icon className="h-4 w-4 shrink-0" aria-hidden /> : null}
        <span className={cn('min-w-0 truncate', Icon && lop.nhan)}>{ten}</span>
      </Link>
    );
  };

  return (
    <ul className="space-y-0.5">
      {dong.map((d) => {
        if (d.loai === 'muc') {
          return <li key={d.item.href}>{lienKet(d.item, false, d.nhom ? ICON_NHOM[d.nhom] : undefined)}</li>;
        }
        const Icon = ICON_NHOM[d.nhom];
        const mo = nhomMo(d.nhom, d.items);
        const coMucSang = d.items.some((i) => laMucSang(i.href));
        const ten = t(d.labelKey);
        const idDs = `nav-nhom-${d.nhom}`;
        return (
          <li key={d.nhom}>
            <button
              type="button"
              aria-expanded={mo}
              aria-controls={idDs}
              title={chiIcon ? ten : undefined}
              onClick={() => {
                /* Menu đang chỉ có icon (thu gọn hoặc tablet): bấm nhóm là mở rộng menu để thấy mục con. */
                if (chiIcon && (cheDo === 'thu' || !window.matchMedia('(min-width: 1280px)').matches)) {
                  setMoTay((cu) => ({ ...cu, [d.nhom]: true }));
                  onMoRongMenu();
                  return;
                }
                setMoTay((cu) => ({ ...cu, [d.nhom]: !mo }));
              }}
              className={cn(
                'flex w-full items-center gap-2.5 rounded-control px-3 py-2 text-left text-sm max-xl:min-h-10',
                lop.giua,
                coMucSang && (!mo || chiIcon) ? 'bg-brand-soft font-semibold text-brand-ink' : 'text-ink hover:bg-brand-tint',
                coMucSang && mo && 'font-semibold text-brand-ink',
              )}
            >
              <Icon className="h-4 w-4 shrink-0" aria-hidden />
              <span className={cn('min-w-0 flex-1 truncate', lop.nhan)}>{ten}</span>
              <ChevronDown
                aria-hidden
                className={cn('h-4 w-4 shrink-0 text-muted transition-transform', mo && 'rotate-180', lop.khoiCon)}
              />
            </button>
            {mo ? (
              <ul id={idDs} className={cn('mt-0.5 space-y-0.5', lop.khoiCon)}>
                {d.items.map((item) => (
                  <li key={item.href}>{lienKet(item, true)}</li>
                ))}
              </ul>
            ) : null}
          </li>
        );
      })}
    </ul>
  );
}

/* Icon riêng cho mục thanh đáy — hai mục cùng nhóm (Lead · Màn làm việc) không được trùng icon.
   Mục không có ở đây dùng icon nhóm. */
const ICON_THANH_DUOI: Readonly<Record<string, LucideIcon>> = {
  '/lead/cua-toi/lam-viec': PhoneCall,
  '/lead/cua-toi': TrendingUp,
  '/lead/van-hanh': ClipboardList,
  '/check-in': ScanFace,
  '/ban-hang/hop-dong': FileText,
  '/lop-nhom': Dumbbell,
};

const COT_THANH_DUOI = ['grid-cols-1', 'grid-cols-2', 'grid-cols-3', 'grid-cols-4', 'grid-cols-5'] as const;

interface ThanhDuoiProps {
  items: NavItem[];
  laMucSang: (href: string) => boolean;
  /** Màn đang mở không nằm trên thanh: nút Menu sáng thay. */
  menuSang: boolean;
  menuMo: boolean;
  onMoMenu: () => void;
}

/** Thanh điều hướng đáy — chỉ điện thoại (<768px). Ô cao 56px, icon + nhãn (CHUAN_UI.md §7). */
function ThanhDuoi({ items, laMucSang, menuSang, menuMo, onMoMenu }: ThanhDuoiProps) {
  const t = useT();
  const o = (sang: boolean) =>
    cn(
      'flex min-h-14 w-full flex-col items-center justify-center gap-0.5 px-1 py-1.5 text-xs',
      sang ? 'font-semibold text-brand-ink' : 'text-muted hover:text-ink',
    );
  const bieuTuong = (Icon: LucideIcon, sang: boolean) => (
    <span className={cn('grid h-7 w-12 place-items-center rounded-full', sang && 'bg-brand-soft')}>
      <Icon className="h-5 w-5" aria-hidden />
    </span>
  );

  return (
    <nav
      aria-label={t('nav.thanhDuoi')}
      data-menu-chinh
      className="fixed inset-x-0 bottom-0 z-30 border-t border-line bg-surface pb-[env(safe-area-inset-bottom)] md:hidden"
    >
      <ul className={cn('grid', COT_THANH_DUOI[items.length])}>
        {items.map((item) => {
          const sang = laMucSang(item.href);
          const Icon = ICON_THANH_DUOI[item.href] ?? (item.nhom ? ICON_NHOM[item.nhom] : LayoutDashboard);
          return (
            <li key={item.href}>
              <Link href={item.href} aria-current={sang ? 'page' : undefined} className={o(sang)}>
                {bieuTuong(Icon, sang)}
                <span className="max-w-full truncate">{t(item.labelNganKey ?? item.labelKey)}</span>
              </Link>
            </li>
          );
        })}
        <li>
          {/* Ô hai dòng (icon + nhãn) — ngoại lệ tự dựng <button> của CHUAN_UI.md §3. */}
          <button type="button" aria-expanded={menuMo} onClick={onMoMenu} className={o(menuSang)}>
            {bieuTuong(Menu, menuSang)}
            <span>{t('nav.menu')}</span>
          </button>
        </li>
      </ul>
    </nav>
  );
}

export function AppShell({ children }: { children: ReactNode }) {
  const user = useSession();
  const pathname = usePathname();
  const t = useT();
  const nav = visibleNav(user);
  const dong = dongNav(nav);

  const cheDo = useSyncExternalStore(ngheCheDo, docCheDo, () => 'tuDong' as CheDoMenu);
  const manRong = useSyncExternalStore(ngheManRong, () => window.matchMedia('(min-width: 1280px)').matches, () => true);
  const dangMoRong = cheDo === 'mo' || (cheDo === 'tuDong' && manRong);
  const [moNganKeo, setMoNganKeo] = useState(false);

  const khop = (href: string) => pathname === href || pathname.startsWith(`${href}/`);
  /* Chỉ mục khớp dài nhất sáng: /lead/cua-toi không làm sáng luôn /lead. */
  const dangMo = nav
    .map((item) => item.href)
    .filter(khop)
    .sort((a, b) => b.length - a.length)[0];
  const laMucSang = (href: string) => href === dangMo;
  const thanhDuoi = navThanhDuoi(user);

  /* Đổi màn → con trỏ về tiêu đề màn (focus-on-route-change). Chỉ khi con trỏ đang ở menu hoặc
     chưa ở đâu — màn nào tự đặt con trỏ vào ô tìm kiếm thì không giành lại. */
  const mainRef = useRef<HTMLElement>(null);
  const duongDanTruoc = useRef(pathname);
  useEffect(() => {
    if (duongDanTruoc.current === pathname) return;
    duongDanTruoc.current = pathname;
    const id = requestAnimationFrame(() => {
      const dang = document.activeElement;
      const tuMenu = !dang || dang === document.body || !!dang.closest('[data-menu-chinh]');
      if (!tuMenu) return;
      const dich = mainRef.current?.querySelector<HTMLElement>('h1') ?? mainRef.current;
      if (!dich) return;
      if (!dich.hasAttribute('tabindex')) dich.setAttribute('tabindex', '-1');
      dich.focus({ preventScroll: true });
    });
    return () => cancelAnimationFrame(id);
  }, [pathname]);

  const lop = lopTheoCheDo(cheDo);

  return (
    <div className="flex min-h-dvh bg-bg">
      <a
        href="#noi-dung"
        className="sr-only focus:not-sr-only focus:fixed focus:left-3 focus:top-3 focus:z-[60] focus:rounded-control focus:bg-surface focus:px-3 focus:py-2 focus:text-sm focus:font-semibold focus:text-brand-ink focus:shadow-menu"
      >
        {t('nen.boQuaNoiDung')}
      </a>

      <aside
        data-menu-chinh
        className={cn(
          'sticky top-0 hidden h-dvh shrink-0 flex-col self-start border-r border-line bg-surface md:flex',
          lop.rong,
        )}
      >
        <div className={cn('flex items-center justify-between gap-2 px-3 py-2', lop.giua)}>
          <span className={cn('truncate px-1 text-sm font-bold text-brand-ink', lop.nhan)}>{t('app.name')}</span>
          <Button
            variant="ghost"
            size="icon"
            className="border-0"
            aria-label={dangMoRong ? t('nav.thuGonMenu') : t('nav.moRongMenu')}
            aria-expanded={dangMoRong}
            onClick={() => ghiCheDo(dangMoRong ? 'thu' : 'mo')}
          >
            {dangMoRong ? <PanelLeftClose className="h-4 w-4" aria-hidden /> : <PanelLeftOpen className="h-4 w-4" aria-hidden />}
          </Button>
        </div>
        <nav aria-label={t('nav.menu')} className="min-h-0 flex-1 overflow-y-auto px-2 pb-4">
          <CayMenu dong={dong} cheDo={cheDo} laMucSang={laMucSang} onMoRongMenu={() => ghiCheDo('mo')} />
        </nav>
      </aside>

      <div className="flex min-w-0 flex-1 flex-col">
        <Topbar />

        {/* Điện thoại: cùng cây menu trong ngăn kéo bên trái, kèm đổi ngôn ngữ / đăng xuất (thanh trên đã bỏ). */}
        <Drawer
          open={moNganKeo}
          onOpenChange={setMoNganKeo}
          title={t('nav.menu')}
          phia="trai"
          className="md:hidden"
          footer={
            <div className="flex w-full items-center justify-between gap-2">
              <NutDoiNgonNgu />
              <LogoutButton />
            </div>
          }
        >
          <nav aria-label={t('nav.menu')} data-menu-chinh>
            <CayMenu
              dong={dong}
              cheDo="mo"
              laMucSang={laMucSang}
              onMoRongMenu={() => undefined}
              onChonMuc={() => setMoNganKeo(false)}
            />
          </nav>
        </Drawer>

        <DaiDuLieuMau />

        {/* Điện thoại: chừa chỗ cho thanh đáy (56px + vùng thanh vuốt) để dòng cuối không bị che;
            lề trang `p-6` của các màn thu về 16px (một chỗ, không phải sửa từng page.tsx). */}
        <main
          id="noi-dung"
          ref={mainRef}
          tabIndex={-1}
          className="min-h-0 flex-1 overflow-auto focus:outline-none max-md:pb-[calc(3.5rem+env(safe-area-inset-bottom))] max-md:[&>.p-6]:p-4"
        >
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

      <ThanhDuoi
        items={thanhDuoi}
        laMucSang={laMucSang}
        menuSang={!thanhDuoi.some((item) => laMucSang(item.href))}
        menuMo={moNganKeo}
        onMoMenu={() => setMoNganKeo(true)}
      />
    </div>
  );
}
