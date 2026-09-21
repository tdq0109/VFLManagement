/* `npm run dev` — chạy Next kèm bộ dữ liệu mẫu, để không phải mở hai terminal.

   Mock không còn chỉ để thay backend khi chưa có gì: các màn backend Spring
   chưa làm API vẫn mở và lấy dữ liệu mẫu từ đây (xem src/lib/manHinh.ts), nên
   mock chạy KÈM backend thật chứ không thay nó. Vì vậy quy tắc bật cũng đổi:
   cứ bật, trừ khi cổng của mock đã có người nghe.

   Quy tắc bật mock:
     · MOCK_API_URL (mặc định http://localhost:5099) trỏ về máy này, VÀ
     · cổng đó chưa có ai nghe.

   Muốn tắt hẳn mock: đặt NO_MOCK=1, hoặc dùng `npm run dev:next` — khi đó các
   màn chưa nối API báo lỗi 503 kèm lời nhắc, còn màn Khách tiềm năng vẫn chạy.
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
const MOCK_MAC_DINH = 'http://localhost:5099';
const LOCAL_HOSTS = new Set(['localhost', '127.0.0.1', '[::1]', '::1']);

/** Đọc một biến giống thứ tự ưu tiên của Next: biến môi trường trước, rồi .env.local, .env. */
function docBien(tenBien) {
  if (process.env[tenBien]) return process.env[tenBien];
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
      .find((d) => new RegExp(`^\\s*${tenBien}\\s*=`).test(d));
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
function chayCoTienTo(args, tienTo, env) {
  const con = spawn(process.execPath, args, {
    cwd: ROOT,
    stdio: ['ignore', 'pipe', 'pipe'],
    env: { ...process.env, ...env },
  });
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
  const url = docBien('DOTNET_API_URL');
  const mockUrl = docBien('MOCK_API_URL') ?? MOCK_MAC_DINH;
  let mock;
  let dangTat = false;

  if (!url) {
    console.warn(`${tienTo} Chưa có DOTNET_API_URL — chép .env.example thành .env.local.`);
  }

  if (process.env.NO_MOCK) {
    console.log(`${tienTo} NO_MOCK được đặt — bỏ qua mock. Màn chưa nối API sẽ báo 503.`);
  } else {
    let dich;
    try {
      dich = new URL(mockUrl);
    } catch {
      console.warn(`${tienTo} MOCK_API_URL không hợp lệ (${mockUrl}). Bỏ qua mock.`);
    }
    if (dich) {
      const port = Number(dich.port || (dich.protocol === 'https:' ? 443 : 80));

      if (!LOCAL_HOSTS.has(dich.hostname)) {
        console.log(`${tienTo} MOCK_API_URL trỏ ra ngoài (${dich.host}) — dùng mock ở đó, không bật thêm.`);
      } else if (await dangMo(dich.hostname.replace(/^\[|\]$/g, ''), port)) {
        console.log(`${tienTo} Đã có ai nghe ở ${dich.host} — dùng luôn, không bật thêm.`);
      } else {
        mock = chayCoTienTo([MOCK_FILE], tienTo, { MOCK_PORT: String(port) });
        mock.on('exit', (code, signal) => {
          if (!dangTat) {
            console.warn(`${tienTo} mock đã dừng (code=${code ?? signal}). Màn chưa nối API sẽ báo 503 cho tới khi bật lại.`);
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
