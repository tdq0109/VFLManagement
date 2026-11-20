'use client';

import { useEffect, useId, useMemo, useState } from 'react';
import { useRouter } from 'next/navigation';
import { Search } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { Button, HopThoai } from '@/components/ui';
import { normalize } from '@/lib/format';
import { cn } from '@/lib/utils';
import { NHOM_NAV, visibleNav } from './navigation';
import { useT } from './NgonNguProvider';

/* Tìm màn theo tên (M6): Ctrl+K / ⌘K ở bất kỳ đâu, hoặc nút kính lúp trên thanh trên.
   Chỉ liệt kê màn người dùng thấy trên menu (visibleNav — cùng luật quyền). Gõ không dấu được,
   ↑/↓ chọn, Enter mở. Mẫu combobox + listbox của WAI-ARIA. */
export function TimMan() {
  const t = useT();
  const user = useSession();
  const router = useRouter();
  const uid = useId();
  const [mo, setMo] = useState(false);
  const [chu, setChu] = useState('');
  const [dang, setDang] = useState(0);

  useEffect(() => {
    function phim(e: KeyboardEvent) {
      if ((e.ctrlKey || e.metaKey) && !e.altKey && !e.shiftKey && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setMo(true);
      }
    }
    window.addEventListener('keydown', phim);
    return () => window.removeEventListener('keydown', phim);
  }, []);

  const tatCa = useMemo(
    () =>
      visibleNav(user).map((m) => {
        const ten = t(m.labelKey);
        const nhom = m.nhom ? t(NHOM_NAV[m.nhom].labelKey) : '';
        return { href: m.href, ten, nhom, khoa: normalize(`${ten} ${nhom}`) };
      }),
    [user, t],
  );
  const tu = normalize(chu).split(/\s+/).filter(Boolean);
  const ds = tu.length ? tatCa.filter((m) => tu.every((x) => m.khoa.includes(x))) : tatCa;
  const chon = Math.min(dang, Math.max(ds.length - 1, 0));

  function dong(o: boolean) {
    setMo(o);
    if (!o) {
      setChu('');
      setDang(0);
    }
  }

  function di(href: string) {
    dong(false);
    router.push(href);
  }

  return (
    <>
      <Button variant="ghost" size="icon" className="border-0" aria-label={t('timMan.mo')} onClick={() => setMo(true)}>
        <Search className="h-4 w-4" aria-hidden />
      </Button>
      <HopThoai open={mo} onOpenChange={dong} title={t('timMan.tieuDe')} description={t('timMan.moTa')} focusODau>
        <div className="space-y-2">
          <input
            type="search"
            role="combobox"
            aria-expanded
            aria-controls={`${uid}-ds`}
            aria-activedescendant={ds[chon] ? `${uid}-${chon}` : undefined}
            aria-label={t('timMan.tieuDe')}
            data-enter="rieng"
            className="field"
            placeholder={t('timMan.goiY')}
            value={chu}
            onChange={(e) => {
              setChu(e.target.value);
              setDang(0);
            }}
            onKeyDown={(e) => {
              if (e.key === 'ArrowDown') {
                e.preventDefault();
                setDang(Math.min(chon + 1, ds.length - 1));
              } else if (e.key === 'ArrowUp') {
                e.preventDefault();
                setDang(Math.max(chon - 1, 0));
              } else if (e.key === 'Enter' && !e.nativeEvent.isComposing && ds[chon]) {
                e.preventDefault();
                di(ds[chon].href);
              }
            }}
          />
          <ul id={`${uid}-ds`} role="listbox" aria-label={t('timMan.tieuDe')} className="max-h-80 overflow-y-auto">
            {ds.length === 0 ? <li className="px-3 py-2 text-sm text-muted">{t('timMan.khongThay')}</li> : null}
            {ds.map((m, i) => (
              <li
                key={m.href}
                id={`${uid}-${i}`}
                role="option"
                aria-selected={i === chon}
                onMouseEnter={() => setDang(i)}
                onClick={() => di(m.href)}
                className={cn(
                  'flex cursor-pointer items-center justify-between gap-3 rounded-control px-3 py-2 text-sm max-xl:min-h-11',
                  i === chon ? 'bg-brand-soft text-brand-ink' : 'text-ink',
                )}
              >
                <span className="font-medium">{m.ten}</span>
                {m.nhom ? <span className="text-xs text-muted">{m.nhom}</span> : null}
              </li>
            ))}
          </ul>
        </div>
      </HopThoai>
    </>
  );
}
