'use client';

import { useMemo, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Button, FormField, Pill, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { MAN_CAU_HINH, type NavItem } from '@/components/shell/navigation';
import { hasMinRole } from '@/lib/auth/permissions';
import { keys } from '@/lib/query/keys';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { cn } from '@/lib/utils';
import { vaiTroQuyenApi } from './api';
import type { VaiTro } from './types';

/* V54 — Admin bật / tắt từng màn (mục menu) cho một vai trò và chọn màn mở ra khi đăng nhập.

   Lớp HIỂN THỊ: tắt màn thì người giữ vai trò này không thấy nó trên menu và không mở được bằng đường dẫn,
   nhưng quyền thật vẫn theo mã quyền ở tab Quyền. Người giữ nhiều vai trò thấy màn nếu ít nhất một vai trò
   của họ để màn đó hiện. Có hiệu lực khi người dùng tải lại trang. */

/** Màn quản trị không được tắt với ADMIN — tắt là tự khoá khỏi chỗ bật lại. */
const MAN_KHONG_TAT_VOI_QUAN_TRI = '/vai-tro-quyen';

/** Vai trò có đủ điều kiện quyền / cấp bậc để thấy màn này không (gần đúng — chỉ để gợi ý trên màn). */
function duQuyen(item: NavItem, vaiTro: VaiTro): boolean {
  const quyen = new Set(vaiTro.quyen);
  const role = vaiTro.ma.toLowerCase();
  if (item.minRole && !hasMinRole({ role }, item.minRole)) return false;
  if (item.anTuRole && hasMinRole({ role }, item.anTuRole)) return false;
  const can = [...(item.permissionAny ?? []), ...(item.permissionTenantAny ?? [])];
  return can.length === 0 || vaiTro.quanTri || can.some((m) => quyen.has(m));
}

export function KhoiManHinh({ vaiTro }: { vaiTro: VaiTro }) {
  const t = useT();
  const qc = useQueryClient();
  const baoLoi = useBaoLoiGhi();
  const goc = useMemo(() => new Set(vaiTro.anManHinh ?? []), [vaiTro.anManHinh]);
  const [an, setAn] = useState<Set<string>>(() => new Set(goc));
  const [moDau, setMoDau] = useState<string>(vaiTro.manMoDau ?? '');

  const coDoi =
    an.size !== goc.size || [...an].some((h) => !goc.has(h)) || moDau !== (vaiTro.manMoDau ?? '');
  const khoa = (href: string) => vaiTro.quanTri && href === MAN_KHONG_TAT_VOI_QUAN_TRI;

  const luu = useMutation({
    mutationFn: () => vaiTroQuyenApi.doiManHinh(vaiTro.id, [...an].sort(), moDau || null),
    onSuccess: (moi) => {
      qc.setQueryData(keys.vaiTroQuyen.all, moi);
      toast.ok(t('vaiTroQuyen.manHinh.daLuu', { vaiTro: vaiTro.ten }));
    },
    onError: baoLoi,
  });

  function doi(href: string, hien: boolean) {
    setAn((cu) => {
      const moi = new Set(cu);
      if (hien) moi.delete(href);
      else moi.add(href);
      return moi;
    });
    if (!hien && moDau === href) setMoDau('');
  }

  const dangHien = MAN_CAU_HINH.filter((m) => !an.has(m.href));
  const ten = (m: NavItem) => t(m.labelConKey ?? m.labelKey);

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <p className="max-w-2xl text-xs text-muted">{t('vaiTroQuyen.manHinh.moTa')}</p>
        <div className="flex flex-wrap items-center gap-2">
          {coDoi ? <Pill tone="warn">{t('vaiTroQuyen.manHinh.chuaLuu')}</Pill> : null}
          <Button
            variant="ghost"
            size="sm"
            disabled={!coDoi || luu.isPending}
            onClick={() => {
              setAn(new Set(goc));
              setMoDau(vaiTro.manMoDau ?? '');
            }}
          >
            {t('vaiTroQuyen.huyThayDoi')}
          </Button>
          <Button size="sm" disabled={!coDoi || luu.isPending} onClick={() => luu.mutate()}>
            {luu.isPending ? t('state.dangLuu') : t('vaiTroQuyen.manHinh.luu')}
          </Button>
        </div>
      </div>

      <FormField label={t('vaiTroQuyen.manHinh.moDau')} hint={t('vaiTroQuyen.manHinh.moDauGoiY')}>
        <select className="field max-w-sm" value={moDau} onChange={(e) => setMoDau(e.target.value)}>
          <option value="">{t('vaiTroQuyen.manHinh.moDauMacDinh')}</option>
          {dangHien.map((m) => (
            <option key={m.href} value={m.href}>
              {ten(m)}
            </option>
          ))}
        </select>
      </FormField>

      <ul className="grid gap-x-4 gap-y-1 md:grid-cols-2">
        {MAN_CAU_HINH.map((m) => {
          const hien = !an.has(m.href);
          const du = duQuyen(m, vaiTro);
          return (
            <li key={m.href}>
              <label
                className={cn(
                  'flex items-start gap-2 rounded-control px-2 py-1.5 text-sm',
                  khoa(m.href) ? 'cursor-not-allowed opacity-70' : 'cursor-pointer hover:bg-brand-tint',
                )}
                title={khoa(m.href) ? t('vaiTroQuyen.manHinh.khoaQuanTri') : undefined}
              >
                <input
                  type="checkbox"
                  className="mt-0.5 h-4 w-4 shrink-0 accent-brand"
                  checked={hien}
                  disabled={khoa(m.href)}
                  onChange={(e) => doi(m.href, e.target.checked)}
                />
                <span className="min-w-0">
                  <span className={cn('block', hien ? 'text-ink' : 'text-muted line-through')}>{ten(m)}</span>
                  <span className="block font-mono text-[11px] text-muted">
                    {m.href}
                    {moDau === m.href ? ` · ${t('vaiTroQuyen.manHinh.laMoDau')}` : ''}
                  </span>
                  {hien && !du ? (
                    <span className="block text-[11px] text-warn">{t('vaiTroQuyen.manHinh.thieuQuyen')}</span>
                  ) : null}
                </span>
              </label>
            </li>
          );
        })}
      </ul>
    </div>
  );
}
