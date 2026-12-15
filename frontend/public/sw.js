/* Service worker của bản Mobile (PWA). Ba việc: cho cài lên màn hình chính, báo "mất mạng" khi mở trang
   lúc không có Internet, và hiện thông báo đẩy (V84). KHÔNG lưu API và không lưu trang đã đăng nhập: dữ liệu
   luôn lấy mới từ máy chủ, nên không bao giờ hiện số liệu cũ. */
const CACHE = 'vfl-pwa-v2';
const OFFLINE = '/offline.html';
const STATIC = [OFFLINE, '/pwa/icon-192.png', '/pwa/icon-512.png'];

self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(STATIC)).then(() => self.skipWaiting()));
});

self.addEventListener('activate', (e) => {
  e.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim()),
  );
});

self.addEventListener('fetch', (e) => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin || url.pathname.startsWith('/api/')) return;
  if (req.mode === 'navigate') {
    e.respondWith(fetch(req).catch(() => caches.match(OFFLINE)));
    return;
  }
  if (url.pathname.startsWith('/pwa/')) {
    e.respondWith(caches.match(req).then((hit) => hit || fetch(req)));
  }
});

/* Thông báo đẩy: máy chủ gửi {title, body, url, tag}. Bấm vào thì mở (hoặc chuyển cửa sổ đang mở) tới url. */
self.addEventListener('push', (e) => {
  let d = {};
  try {
    d = e.data ? e.data.json() : {};
  } catch (_) {
    d = { body: e.data ? e.data.text() : '' };
  }
  e.waitUntil(
    self.registration.showNotification(d.title || 'VFL', {
      body: d.body || '',
      tag: d.tag,
      data: { url: d.url || '/m' },
      icon: '/pwa/icon-192.png',
      badge: '/pwa/icon-192.png',
    }),
  );
});

self.addEventListener('notificationclick', (e) => {
  e.notification.close();
  const url = new URL((e.notification.data && e.notification.data.url) || '/m', self.location.origin);
  if (url.origin !== self.location.origin) return;
  e.waitUntil(
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((list) => {
      for (const c of list) {
        if ('focus' in c) {
          return c.navigate(url.href).then((w) => (w || c).focus()).catch(() => c.focus());
        }
      }
      return self.clients.openWindow(url.href);
    }),
  );
});
