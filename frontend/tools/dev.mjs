/* `npm run dev` — chạy Next, và tự bật mock .NET khi cần, để không phải mở hai
   terminal.

   Quy tắc bật mock:
     · DOTNET_API_URL (lấy từ biến môi trường, rồi tới .env.local) trỏ về máy
       này (localhost / 127.0.0.1 / ::1), VÀ
     · cổng đó chưa có ai nghe (không có backend thật hay mock nào đang chạy).
   Ngược lại chỉ chạy Next — trỏ sang backend thật thì mock không bao giờ bật.

   Muốn tắt hẳn mock: đặt NO_MOCK=1, hoặc dùng `npm run dev:next`.
   Tham số thêm được chuyển thẳng cho `next dev`, ví dụ `npm run dev -- -p 3001`.
   Ctrl+C tắt cả hai. */

import { spawn } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import net from 'node:net';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const MOCK_FILE = path.join(ROOT, 'tools', 'mock-dotnet.mjs');
const MOCK_PORT = 5099;
const LOCAL_HOSTS = new Set(['localhost', '127.0.0.1', '[::1]', '::1']);

/** Đọc DOTNET_API_URL giống thứ tự ưu tiên của Next: biến môi trường trước, rồi .env.local, .env. */
function docDotnetUrl() {
  if (process.env.DOTNET_API_URL) return process.env.DOTNET_API_URL;
  for (const ten of ['.env.development.local', '.env.local', '.env.development', '.env']) {
    let noiDung;
    try {
      noiDung = readFileSync(path.join(ROOT, ten), 'utf8');
    } catch {
      continue;
    }
    const dong = noiDung
      .replace(/^﻿/, '')
      .split(/\r?\n/)
      .find((d) => /^\s*DOTNET_API_URL\s*=/.test(d));
    if (dong) {
      return dong
        .slice(dong.indexOf('=') + 1)
        .trim()
        .replace(/^(['"])(.*)\1$/, '$2');
    }
  }
  return undefined;
}

/** Có tiến trình nào đang nghe ở host:port không. */
function dangMo(host, port) {
  return new Promise((resolve) => {
    const socket = net.connect({ host, port });
    const xong = (ketQua) => {
      socket.destroy();
      resolve(ketQua);
    };
    socket.setTimeout(800);
    socket.once('connect', () => xong(true));
    socket.once('timeout', () => xong(false));
    socket.once('error', () => xong(false));
  });
}

/** Chạy tiến trình con, in đầu ra kèm tiền tố để phân biệt với log của Next. */
function chayCoTienTo(args, tienTo) {
  const con = spawn(process.execPath, args, { cwd: ROOT, stdio: ['ignore', 'pipe', 'pipe'] });
  const inRa = (luong) => (chunk) => {
    for (const dong of chunk.toString().split(/\r?\n/)) {
      if (dong) luong.write(`${tienTo} ${dong}\n`);
    }
  };
  con.stdout.on('data', inRa(process.stdout));
  con.stderr.on('data', inRa(process.stderr));
  return con;
}

async function main() {
  const tienTo = '\x1b[36m[mock]\x1b[0m';
  const url = docDotnetUrl();
  let mock;
  let dangTat = false;

  if (process.env.NO_MOCK) {
    console.log(`${tienTo} NO_MOCK được đặt — bỏ qua mock.`);
  } else if (!url) {
    console.warn(`${tienTo} Chưa có DOTNET_API_URL — chép .env.example thành .env.local. Bỏ qua mock.`);
  } else {
    let dich;
    try {
      dich = new URL(url);
    } catch {
      console.warn(`${tienTo} DOTNET_API_URL không hợp lệ (${url}). Bỏ qua mock.`);
    }
    if (dich) {
      const port = Number(dich.port || (dich.protocol === 'https:' ? 443 : 80));
      const laMayNay = LOCAL_HOSTS.has(dich.hostname);

      if (!laMayNay) {
        console.log(`${tienTo} DOTNET_API_URL trỏ ra ngoài (${dich.host}) — dùng backend thật, không bật mock.`);
      } else if (await dangMo(dich.hostname.replace(/^\[|\]$/g, ''), port)) {
        console.log(`${tienTo} Đã có backend nghe ở ${dich.host} — dùng luôn, không bật mock.`);
      } else if (port !== MOCK_PORT) {
        console.warn(
          `${tienTo} DOTNET_API_URL dùng cổng ${port} nhưng mock chỉ chạy ở ${MOCK_PORT}. ` +
            `Sửa .env.local thành http://localhost:${MOCK_PORT} hoặc bật backend thật. Bỏ qua mock.`,
        );
      } else {
        mock = chayCoTienTo([MOCK_FILE], tienTo);
        mock.on('exit', (code, signal) => {
          if (!dangTat) {
            console.warn(`${tienTo} mock đã dừng (code=${code ?? signal}). Đăng nhập sẽ lỗi cho tới khi bật lại.`);
          }
        });
      }
    }
  }

  const nextBin = createRequire(import.meta.url).resolve('next/dist/bin/next');
  const next = spawn(process.execPath, [nextBin, 'dev', ...process.argv.slice(2)], {
    cwd: ROOT,
    stdio: 'inherit',
  });

  const tatHet = () => {
    if (dangTat) return;
    dangTat = true;
    if (mock && mock.exitCode === null) mock.kill();
    if (next.exitCode === null) next.kill();
  };

  process.on('SIGINT', tatHet);
  process.on('SIGTERM', tatHet);
  next.on('exit', (code) => {
    tatHet();
    process.exitCode = code ?? 0;
  });
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
