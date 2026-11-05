import { NextResponse } from 'next/server';

/* Màn check-in hỏi có bật nhận diện khuôn mặt (POC) không. Đọc FACE_URL lúc CHẠY — một ảnh frontend
   dùng cho mọi môi trường: bản test đặt biến, production không đặt. Chỉ trả cờ, không trả địa chỉ. */

export const dynamic = 'force-dynamic';

export function GET(): NextResponse {
  return NextResponse.json({ bat: Boolean(process.env.FACE_URL) });
}
