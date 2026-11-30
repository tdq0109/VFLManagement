// Bản chạy thật trong Zalo (zmp start / zmp deploy). zmp-vite-plugin do Zalo cung cấp.
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import zmp from 'zmp-vite-plugin'

export default defineConfig({
  root: './',
  base: '',
  plugins: [zmp(), react()],
})
