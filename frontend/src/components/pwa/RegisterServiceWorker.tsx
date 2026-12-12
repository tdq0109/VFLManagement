'use client';

import { useEffect } from 'react';

/** Registers `/sw.js` (production only) so the app can be installed to the home screen. Renders nothing. */
export function RegisterServiceWorker() {
  useEffect(() => {
    if (process.env.NODE_ENV !== 'production' || !('serviceWorker' in navigator)) return;
    navigator.serviceWorker.register('/sw.js').catch(() => {
      /* Không đăng ký được thì chỉ mất tính năng cài app; web vẫn chạy bình thường. */
    });
  }, []);
  return null;
}
