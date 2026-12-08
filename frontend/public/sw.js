/* Service worker của bản Mobile (PWA). Chỉ làm hai việc: cho cài lên màn hình chính và báo "mất mạng"
   khi mở trang lúc không có Internet. KHÔNG lưu API và không lưu trang đã đăng nhập: dữ liệu luôn lấy mới
   từ máy chủ, nên không bao giờ hiện số liệu cũ. */
const CACHE = 'vfl-pwa-v1';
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
