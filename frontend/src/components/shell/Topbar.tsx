'use client';

import Link from 'next/link';
import { LogoutButton } from '@/components/auth/LogoutButton';
import { useSession } from '@/components/auth/SessionProvider';
import { fmtDate, initials } from '@/lib/format';
import { ALL_LOCATIONS, useLocationScope } from './LocationProvider';
import { useT } from './NgonNguProvider';
import { NutDoiNgonNgu } from './NutDoiNgonNgu';
import { TimMan } from './TimMan';
import { ChuongThongBao } from '@/features/thong-bao';
import { DeskOperatorBar } from '@/features/desk';

/** Số ngày dùng thử còn lại (làm tròn lên); null = không giới hạn. */
function soNgayCon(den: string | null | undefined): number | null {
  return den ? Math.ceil((Date.parse(den) - Date.now()) / 86_400_000) : null;
}

/** Điện thoại (<768px): thanh trên dính đỉnh khi cuộn, chỉ giữ CLB · tìm màn · thông báo · tài khoản.
    Menu, đổi ngôn ngữ, đăng xuất nằm trong ngăn kéo mở từ nút "Menu" của thanh đáy (AppShell). */
export function Topbar() {
  const user = useSession();
  /* fullName chỉ có khi tài khoản đã gắn nhân viên; lùi về login để ô tên và
     chữ viết tắt không bao giờ rỗng. */
  const tenHienThi = user.fullName ?? user.login;
  const { current, options, setCurrent } = useLocationScope();
  const t = useT();

  /* Nhãn doanh nghiệp: luôn biết mình đang ở dữ liệu nào (dev hay bản dùng thử). */
  const conNgay = soNgayCon(user.trialEndsAt);

  return (
    <header className="flex items-center justify-between gap-3 border-b border-line bg-surface px-4 py-2 max-md:sticky max-md:top-0 max-md:z-30 max-md:gap-2 max-md:px-3 max-md:pt-[calc(0.5rem+env(safe-area-inset-top))]">
      <div className="flex min-w-0 items-center gap-2">
        {user.tenantName ? (
          <span
            className="hidden max-w-48 truncate text-sm font-semibold text-ink lg:inline"
            title={user.activeTenantCode ? `${user.tenantName} · ${user.activeTenantCode}` : user.tenantName}
          >
            {user.tenantName}
          </span>
        ) : null}
        {user.tenantTrial ? (
          <span
            className="shrink-0 rounded-full bg-pill-warn-bg px-2 py-0.5 text-xs font-semibold text-pill-warn-fg"
            title={user.trialEndsAt ? t('tenant.topbar.den', { ngay: fmtDate(user.trialEndsAt) }) : undefined}
          >
            {conNgay === null ? t('tenant.nhan.dungThu') : t('tenant.nhan.dungThuCon', { so: Math.max(conNgay, 0) })}
          </span>
        ) : null}
        {/* A desk account (V87) works at one club only: no club picker, its name says which club. */}
        {user.deskLocationId && options.length <= 1 ? null : (
          <select
            aria-label={t('chung.cauLacBo')}
            value={current}
            onChange={(e) => setCurrent(e.target.value)}
            className="field max-w-56"
          >
            {user.allLocations ? <option value={ALL_LOCATIONS}>{t('location.tatCa')}</option> : null}
            {options.map((o) => (
              <option key={o.id} value={o.id}>
                {o.name}
              </option>
            ))}
          </select>
        )}
        {/* V87: the club's shared desk account shows who is on duty on this computer. */}
        {user.deskLocationId ? <DeskOperatorBar /> : null}
      </div>

      <div className="flex shrink-0 items-center gap-3 max-md:gap-1">
        <TimMan />
        <ChuongThongBao />
        {/* Bấm tên → "Tài khoản của tôi" (xem thông tin, đổi mật khẩu). Tài khoản quầy dùng chung (V87)
            thì không: mật khẩu quầy do quản lý đặt ở màn Tài khoản. */}
        {user.deskLocationId ? (
          <span className="flex items-center gap-2 pr-2">
            <span className="grid h-7 w-7 place-items-center rounded-full bg-brand-soft text-xs font-semibold text-brand-ink">
              {initials(tenHienThi)}
            </span>
            <span className="hidden text-sm text-ink sm:block">{tenHienThi}</span>
          </span>
        ) : (
          <Link
            href="/tai-khoan-cua-toi"
            className="flex items-center gap-2 rounded-full pr-2 hover:bg-bg"
            title={t('taiKhoanCuaToi.mo')}
          >
            <span className="grid h-7 w-7 place-items-center rounded-full bg-brand-soft text-xs font-semibold text-brand-ink">
              {initials(tenHienThi)}
            </span>
            <span className="hidden text-sm text-ink sm:block">{tenHienThi}</span>
          </Link>
        )}
        <div className="flex items-center gap-3 max-md:hidden">
          <NutDoiNgonNgu />
          <LogoutButton />
        </div>
      </div>
    </header>
  );
}
