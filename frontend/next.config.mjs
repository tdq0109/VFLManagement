/** @type {import('next').NextConfig} */
const nextConfig = {
  // Gói server tối giản vào .next/standalone để chạy trong Docker (`node server.js`),
  // không cần node_modules đầy đủ. Không ảnh hưởng `npm run dev`.
  output: 'standalone',
};

export default nextConfig;
