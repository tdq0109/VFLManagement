/** @type {import('next').NextConfig} */
const nextConfig = {
  // Gói server tối giản vào .next/standalone để chạy trong Docker (`node server.js`),
  // không cần node_modules đầy đủ. Không ảnh hưởng `npm run dev`.
  output: 'standalone',
  // Chỉ `next dev`: cho thiết bị khác trong LAN mở dev server (vd DEV_ORIGINS=192.168.1.144). Trống = như mặc định.
  allowedDevOrigins: (process.env.DEV_ORIGINS ?? '').split(',').map((s) => s.trim()).filter(Boolean),
};

export default nextConfig;
