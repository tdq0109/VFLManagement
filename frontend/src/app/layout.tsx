import type { Metadata, Viewport } from 'next';
import { Inter } from 'next/font/google';
import { RegisterServiceWorker } from '@/components/pwa/RegisterServiceWorker';
import { Toaster } from '@/components/ui';
import { ngonNguTrenServer, tTrenServer } from '@/lib/i18n/ngonNguServer';
import { Providers } from './providers';
import './globals.css';

// subset 'vietnamese' bắt buộc — thiếu nó thì chữ có dấu sẽ rơi về phông dự phòng
const inter = Inter({ subsets: ['latin', 'vietnamese'], variable: '--font-inter' });

/* `metadata` tĩnh không thấy request nào nên không dịch được; `generateMetadata()`
   chạy trong ngữ cảnh request nên đọc được cookie ngôn ngữ. Tên hệ thống là tên
   riêng, giữ nguyên ở cả hai bản. */
export async function generateMetadata(): Promise<Metadata> {
  const t = await tTrenServer();
  return {
    title: t('app.name'),
    description: t('app.tagline'),
    /* Bản Mobile (PWA): iPhone dùng các thẻ này thay cho manifest khi "Thêm vào Màn hình chính". */
    appleWebApp: { capable: true, title: 'VFL', statusBarStyle: 'default' },
    icons: { apple: '/pwa/apple-touch-icon.png' },
  };
}

/* viewportFit "cover": trang phủ cả vùng tai thỏ / thanh vuốt của điện thoại để env(safe-area-inset-*)
   có giá trị — thanh điều hướng đáy và chân sheet tự chừa phần đó (CHUAN_UI.md §1). Không khoá phóng to. */
export const viewport: Viewport = {
  width: 'device-width',
  initialScale: 1,
  viewportFit: 'cover',
  themeColor: '#0E7490', // = brand.DEFAULT
};

/* lang lấy từ cookie chứ không phải hằng "vi": trình đọc màn hình chọn giọng
   theo thuộc tính này, mà trước đây nó luôn là "vi" cho tới khi hydrate xong.
   Cùng giá trị đó truyền xuống Providers làm ảnh chụp server của kho ngôn ngữ. */
export default async function RootLayout({ children }: { children: React.ReactNode }) {
  const ngonNgu = await ngonNguTrenServer();

  return (
    <html lang={ngonNgu} className={inter.variable}>
      <body>
        <Providers ngonNgu={ngonNgu}>
          {children}
          <Toaster />
          <RegisterServiceWorker />
        </Providers>
      </body>
    </html>
  );
}
