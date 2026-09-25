'use client';

import { CheckCircle2, Copy } from 'lucide-react';
import { Button, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDate } from '@/lib/format';
import type { TenantChiTiet } from '../types';

/* Thẻ "cách đăng nhập vào doanh nghiệp này": địa chỉ, mã doanh nghiệp, email,
   mật khẩu (chỉ khi vừa tạo / vừa đặt lại — backend không trả mật khẩu). Một
   nút chép cả khối để gửi cho người chạy thử. */

interface Props {
  tenant: Pick<TenantChiTiet, 'ma' | 'ten' | 'dungThu' | 'dungThuDen'>;
  email: string;
  matKhau?: string;
  /** Vừa tạo xong — hiện dấu tích và câu nhắc lưu mật khẩu. */
  moi?: boolean;
}

export function ThongTinDangNhap({ tenant, email, matKhau, moi }: Props) {
  const t = useT();
  /* Thẻ chỉ dựng sau thao tác của người dùng (không SSR) nên đọc window được. */
  const goc = typeof window === 'undefined' ? '' : window.location.origin;
  const diaChi = `${goc}/dang-nhap`;

  const dong: { nhan: string; gia: string; mono?: boolean }[] = [
    { nhan: t('tenant.dn.diaChi'), gia: diaChi },
    { nhan: t('tenant.truong.ma'), gia: tenant.ma, mono: true },
    { nhan: t('chung.email'), gia: email },
    ...(matKhau ? [{ nhan: t('chung.matKhau'), gia: matKhau, mono: true }] : []),
  ];

  async function chep() {
    const vanBan = [
      `${tenant.ten}${tenant.dungThu && tenant.dungThuDen ? ` — ${t('tenant.dn.dungThuDen', { ngay: fmtDate(tenant.dungThuDen) })}` : ''}`,
      ...dong.map((d) => `${d.nhan}: ${d.gia}`),
    ].join('\n');
    try {
      await navigator.clipboard.writeText(vanBan);
      toast.ok(t('tenant.dn.daChep'));
    } catch {
      toast.error(t('tenant.dn.khongChepDuoc'));
    }
  }

  return (
    <div className="space-y-4">
      {moi ? (
        <div className="flex items-start gap-2 rounded-card bg-pill-ok-bg p-3 text-pill-ok-fg">
          <CheckCircle2 className="mt-0.5 h-5 w-5 shrink-0" aria-hidden />
          <div className="text-sm">
            <p className="font-semibold">{t('tenant.dn.daTao', { ten: tenant.ten })}</p>
            <p className="text-xs">{t('tenant.dn.luuMatKhau')}</p>
          </div>
        </div>
      ) : null}

      <div className="rounded-card border border-line">
        <dl className="divide-y divide-line">
          {dong.map((d) => (
            <div key={d.nhan} className="flex items-baseline justify-between gap-3 px-3 py-2">
              <dt className="text-xs text-muted">{d.nhan}</dt>
              <dd className={d.mono ? 'break-all font-mono text-sm font-semibold text-ink' : 'break-all text-sm text-ink'}>{d.gia}</dd>
            </div>
          ))}
        </dl>
        <div className="flex justify-end border-t border-line px-3 py-2">
          <Button size="sm" variant="subtle" onClick={chep}>
            <Copy className="h-3.5 w-3.5" aria-hidden />
            {t('tenant.dn.chep')}
          </Button>
        </div>
      </div>

      <ol className="list-decimal space-y-1 pl-5 text-xs text-muted">
        <li>{t('tenant.dn.buoc1')}</li>
        <li>{t('tenant.dn.buoc2', { ma: tenant.ma })}</li>
        <li>{t('tenant.dn.buoc3')}</li>
      </ol>
    </div>
  );
}
