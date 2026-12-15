'use client';

import { useEffect, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Bell, BellOff } from 'lucide-react';
import { Button, Card, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { keys } from '@/lib/query/keys';
import { pushApi } from './api';

/* Turn push notifications on or off for this device (Mobile app). Shown only where the browser can do push
   and the server has VAPID keys. On iPhone, push works only in the app added to the home screen (iOS 16.4+),
   so in Safari the card says to install it first. */

type State = 'checking' | 'unsupported' | 'needs-install' | 'blocked' | 'off' | 'on';

function base64UrlToBytes(s: string): Uint8Array<ArrayBuffer> {
  const pad = '='.repeat((4 - (s.length % 4)) % 4);
  const raw = atob((s + pad).replace(/-/g, '+').replace(/_/g, '/'));
  const out = new Uint8Array(new ArrayBuffer(raw.length));
  for (let i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
  return out;
}

function isIos(): boolean {
  return /iPhone|iPad|iPod/.test(navigator.userAgent);
}

function isStandalone(): boolean {
  return window.matchMedia('(display-mode: standalone)').matches || (navigator as { standalone?: boolean }).standalone === true;
}

async function registration(): Promise<ServiceWorkerRegistration | null> {
  if (!('serviceWorker' in navigator)) return null;
  return (await navigator.serviceWorker.getRegistration()) ?? null;
}

export function PushToggle() {
  const t = useT();
  const config = useQuery({ queryKey: keys.push.config, queryFn: () => pushApi.config(), staleTime: 5 * 60_000 });
  const [state, setState] = useState<State>('checking');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      const set = (s: State) => !cancelled && setState(s);
      if (!('Notification' in window) || !('serviceWorker' in navigator) || !('PushManager' in window)) {
        set(isIos() && !isStandalone() ? 'needs-install' : 'unsupported');
        return;
      }
      if (Notification.permission === 'denied') return set('blocked');
      const reg = await registration();
      const sub = reg ? await reg.pushManager.getSubscription() : null;
      set(sub ? 'on' : 'off');
    })().catch(() => !cancelled && setState('unsupported'));
    return () => {
      cancelled = true;
    };
  }, []);

  if (!config.data?.enabled || state === 'checking' || state === 'unsupported') return null;

  const turnOn = async () => {
    setBusy(true);
    try {
      const permission = await Notification.requestPermission();
      if (permission !== 'granted') {
        setState(permission === 'denied' ? 'blocked' : 'off');
        return;
      }
      const reg = await navigator.serviceWorker.ready;
      const sub =
        (await reg.pushManager.getSubscription()) ??
        (await reg.pushManager.subscribe({
          userVisibleOnly: true,
          applicationServerKey: base64UrlToBytes(config.data!.publicKey!),
        }));
      const json = sub.toJSON();
      await pushApi.subscribe({
        endpoint: sub.endpoint,
        keys: { p256dh: json.keys?.p256dh ?? '', auth: json.keys?.auth ?? '' },
        userAgent: navigator.userAgent,
      });
      setState('on');
      toast.ok(t('push.turnedOn'));
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : t('push.failed'));
    } finally {
      setBusy(false);
    }
  };

  const turnOff = async () => {
    setBusy(true);
    try {
      const sub = await (await registration())?.pushManager.getSubscription();
      if (sub) {
        await pushApi.unsubscribe(sub.endpoint);
        await sub.unsubscribe();
      }
      setState('off');
      toast.ok(t('push.turnedOff'));
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : t('push.failed'));
    } finally {
      setBusy(false);
    }
  };

  const sendTest = async () => {
    setBusy(true);
    try {
      await pushApi.test();
      toast.ok(t('push.testSent'));
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : t('push.failed'));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Card className="flex flex-wrap items-center gap-3 p-4">
      <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-control bg-brand-tint text-brand">
        {state === 'on' ? <Bell className="h-5 w-5" aria-hidden /> : <BellOff className="h-5 w-5" aria-hidden />}
      </span>
      <div className="min-w-0 flex-1">
        <p className="text-sm font-semibold text-ink">{t(`push.state.${state}`)}</p>
        <p className="text-xs text-muted">{t(`push.hint.${state}`)}</p>
      </div>
      {state === 'off' ? (
        <Button size="sm" disabled={busy} onClick={() => void turnOn()}>
          {t('push.turnOn')}
        </Button>
      ) : null}
      {state === 'on' ? (
        <div className="flex gap-2">
          <Button size="sm" variant="ghost" disabled={busy} onClick={() => void sendTest()}>
            {t('push.test')}
          </Button>
          <Button size="sm" variant="subtle" disabled={busy} onClick={() => void turnOff()}>
            {t('push.turnOff')}
          </Button>
        </div>
      ) : null}
    </Card>
  );
}
