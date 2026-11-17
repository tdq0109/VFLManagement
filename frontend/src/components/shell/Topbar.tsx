'use client';

import Link from 'next/link';
import { Menu } from 'lucide-react';
import { LogoutButton } from '@/components/auth/LogoutButton';
import { Button } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { fmtDate, initials } from '@/lib/format';
import { ALL_LOCATIONS, useLocationScope } from './LocationProvider';
import { useT } from './NgonNguProvider';
import { NutDoiNgonNgu } from './NutDoiNgonNgu';
import { TimMan } from './TimMan';
import { ChuongThongBao } from '@/features/thong-bao';

/** Số ngày dùng thử còn lại (làm tròn lên); null = không giới hạn. */
function soNgayCon(den: string | null | undefined): number | null {
  return den ? Math.ceil((Date.parse(den) - Date.now()) / 86_400_000) : null;
}

/** `onMoMenu`: nút ☰ (chỉ hiện <768px) mở ngăn kéo menu của AppShell. */
export function Topbar({ onMoMenu }: { onMoMenu?: () => void }) {
  const user = useSession();
  /* fullName chỉ có khi tài khoản đã gắn nhân viên; lùi về login để ô tên và
     chữ viết tắt không bao giờ rỗng. */
  const tenHienThi = user.fullName ?? user.login;
  const { current, options, setCurrent } = useLocationScope();
  const t = useT();

  /* Nhãn doanh nghiệp: luôn biết mình đang ở dữ liệu nào (dev hay bản dùng thử). */
  const conNgay = soNgayCon(user.trialEndsAt);

  return (
    <header className="flex items-center justify-between gap-3 border-b border-line bg-surface px-4 py-2">
      <div className="flex min-w-0 items-center gap-2">
        {onMoMenu ? (
          <Button variant="ghost" size="icon" className="md:hidden" aria-label={t('nav.moMenu')} onClick={onMoMenu}>
            <Menu className="h-4 w-4" aria-hidden />
          </Button>
        ) : null}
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
      </div>

      <div className="flex items-center gap-3">
        <TimMan />
        <ChuongThongBao />
        {/* Bấm tên → "Tài khoản của tôi" (xem thông tin, đổi mật khẩu). */}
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
        <NutDoiNgonNgu />
        <LogoutButton />
      </div>
    </header>
  );
}
