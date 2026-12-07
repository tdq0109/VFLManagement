// Bản xem thử trên trình duyệt: gộp thành MỘT file HTML, thay zmp-sdk bằng bản giả (chế độ demo).
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import { viteSingleFile } from 'vite-plugin-singlefile'
import { fileURLToPath } from 'node:url'

export default defineConfig({
  root: './',
  base: '',
  plugins: [react(), viteSingleFile()],
  resolve: {
    alias: {
      'zmp-sdk/apis': fileURLToPath(new URL('./src/lib/zmp-stub.ts', import.meta.url)),
    },
  },
  build: { outDir: 'dist-preview', assetsInlineLimit: 100_000_000 },
  define: { __PREVIEW__: 'true' },
})
