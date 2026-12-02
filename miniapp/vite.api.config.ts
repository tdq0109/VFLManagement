// Chạy app trên trình duyệt, nối API thật: `npm run dev:api` (mặc định tới test.vfl.vn).
// Đi qua proxy của Vite nên không cần mở CORS trên máy chủ. Trong Zalo thì làm sau.
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import { fileURLToPath } from 'node:url'

export default defineConfig({
  root: './',
  base: '',
  plugins: [react()],
  resolve: {
    alias: {
      'zmp-sdk/apis': fileURLToPath(new URL('./src/lib/zmp-stub.ts', import.meta.url)),
    },
  },
  server: {
    proxy: {
      '/api/v1/ung-dung': {
        target: process.env.AONE_API ?? 'https://test.vfl.vn',
        changeOrigin: true,
        // Máy chủ chặn Origin lạ (CORS); gọi qua proxy thì bỏ header này.
        configure: (proxy) => proxy.on('proxyReq', (req) => req.removeHeader('origin')),
      },
    },
  },
  define: { __API__: 'true' },
})
