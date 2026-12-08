import type { MetadataRoute } from 'next';

/* Bản Mobile (PWA) cho nhân viên và HLV: cài lên màn hình chính, mở thẳng trang /m, đăng nhập bằng tài khoản
   ERP như trên máy tính. Màu lấy từ token trong tailwind.config.ts (brand, bg) vì manifest không đọc được CSS. */
export default function manifest(): MetadataRoute.Manifest {
  return {
    name: 'VFL Alpha Management',
    short_name: 'VFL',
    description: 'PT schedule, group classes, attendance and daily work for staff and coaches',
    id: '/m',
    start_url: '/m',
    scope: '/',
    display: 'standalone',
    orientation: 'portrait',
    lang: 'vi',
    background_color: '#EEF5F8',
    theme_color: '#0E7490',
    icons: [
      { src: '/pwa/icon-192.png', sizes: '192x192', type: 'image/png' },
      { src: '/pwa/icon-512.png', sizes: '512x512', type: 'image/png' },
      { src: '/pwa/icon-maskable-512.png', sizes: '512x512', type: 'image/png', purpose: 'maskable' },
    ],
  };
}
