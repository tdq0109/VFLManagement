import { useEffect, useRef, useState } from 'react';

/* Nối màn check-in với dịch vụ nhận diện khuôn mặt của POC (poc/face-checkin) để chạy thử tại quầy.

   Dịch vụ chạy trên chính máy quầy (127.0.0.1, không đăng nhập) nên trình duyệt gọi thẳng, không qua
   backend. Dịch vụ chỉ trả lời "đây là khách nào"; ghi lượt vẫn đi đúng luồng tự vào của màn quầy.

   03/11: khung khuôn mặt LUÔN hiện trên màn check-in (kể cả bản build CI — NEXT_PUBLIC_* gắn cứng lúc
   build nên trước đây ảnh Docker không bao giờ có). Không đặt NEXT_PUBLIC_FACE_URL thì gọi cổng mặc định
   của POC trên máy quầy; máy chưa chạy dịch vụ thì khung báo cách bật, không tắt hẳn. */

export const FACE_URL = (process.env.NEXT_PUBLIC_FACE_URL || 'http://localhost:8100').replace(/\/$/, '');

export const NHIP_KHUNG_MS = 120;
export const SO_ANH_DANG_KY = 5;
export const NHIP_ANH_DANG_KY_MS = 400;

export interface KhungKetQua {
  buoc: string;
  thongDiep: string;
  lyDo: string | null;
  /** x, y, rộng, cao trên ảnh chưa lật gương. */
  hop: [number, number, number, number] | null;
  hoiVien?: { ma: string; hoTen: string; khachIdErp: string | null };
  /** Cùng người vừa được nhận ra cách đây ít lâu: không ghi thêm lượt. */
  lapLai?: boolean;
}

export interface HoiVienKhuonMat {
  ma: string;
  hoTen: string;
  khachIdErp: string | null;
  soMau: number;
  dongYLuc: string;
}

export interface SoDoAnh {
  anh: number;
  diemThat?: number;
  huong?: number;
  mat?: string;
  doSang?: number;
}

export interface KetQuaDangKy {
  ma: string;
  soMau: number;
  boQua: string[];
  soDo: SoDoAnh[];
}

export class LoiKhuonMat extends Error {
  constructor(
    message: string,
    readonly soDo: SoDoAnh[] = [],
  ) {
    super(message);
  }
}

async function goi<T>(duong: string, init?: { method: string; body?: unknown }): Promise<T> {
  const r = await fetch(`${FACE_URL}/api${duong}`, {
    method: init?.method ?? 'GET',
    headers: init?.body ? { 'Content-Type': 'application/json' } : undefined,
    body: init?.body ? JSON.stringify(init.body) : undefined,
  });
  const j = await r.json().catch(() => null);
  if (!r.ok) {
    const d = j?.detail;
    throw new LoiKhuonMat(typeof d === 'string' ? d : (d?.thongBao ?? `HTTP ${r.status}`), d?.soDo ?? []);
  }
  return j as T;
}

/** Dịch vụ nhận diện trên máy này có chạy không — hỏi nhanh, không treo màn khi máy chưa cài. */
export async function dichVuChay(): Promise<boolean> {
  const ngat = new AbortController();
  const hen = setTimeout(() => ngat.abort(), 2500);
  try {
    const r = await fetch(`${FACE_URL}/api/trang-thai`, { signal: ngat.signal });
    return r.ok;
  } catch {
    return false;
  } finally {
    clearTimeout(hen);
  }
}

export const khuonMatApi = {
  moPhien: () => goi<{ id: string; thongDiep: string }>('/phien', { method: 'POST' }),
  guiKhung: (phienId: string, anh: string) =>
    goi<KhungKetQua>(`/phien/${phienId}/khung`, { method: 'POST', body: { anh } }),
  danhSach: () => goi<HoiVienKhuonMat[]>('/hoi-vien'),
  /** `ma` là id khách ERP: đăng ký lại cùng khách thì thay dữ liệu cũ. */
  dangKy: (khachId: string, hoTen: string, anh: string[]) =>
    goi<KetQuaDangKy>('/dang-ky', {
      method: 'POST',
      body: { ma: khachId, hoTen, khachIdErp: khachId, dongY: true, anh },
    }),
  xoa: (khachId: string) => goi<unknown>(`/hoi-vien/${encodeURIComponent(khachId)}`, { method: 'DELETE' }),
};

/** Khung gửi đi KHÔNG lật gương: dịch vụ tính hướng đầu trên ảnh thật, chỉ phần hiển thị mới lật. */
export function chupKhung(v: HTMLVideoElement, canvas: HTMLCanvasElement): string {
  canvas.width = v.videoWidth;
  canvas.height = v.videoHeight;
  canvas.getContext('2d')?.drawImage(v, 0, 0);
  return canvas.toDataURL('image/jpeg', 0.85);
}

/** Mở camera trước khi `bat`; tắt là tắt hẳn (đèn camera còn sáng là lỗi người ở quầy thấy ngay). */
export function useCamera(bat: boolean) {
  const video = useRef<HTMLVideoElement>(null);
  const [sanSang, setSanSang] = useState(false);
  /** Khoá i18n của lỗi camera. */
  const [loi, setLoi] = useState<string | null>(null);

  useEffect(() => {
    if (!bat) return;
    let dung = false;
    let luong: MediaStream | null = null;

    async function mo() {
      if (!navigator.mediaDevices?.getUserMedia) {
        setLoi('checkIn.qr.khongHoTro');
        return;
      }
      try {
        luong = await navigator.mediaDevices.getUserMedia({
          video: { width: { ideal: 640 }, height: { ideal: 480 }, facingMode: 'user' },
          audio: false,
        });
      } catch (e) {
        if (!dung) {
          setLoi(e instanceof DOMException && e.name === 'NotAllowedError' ? 'checkIn.qr.biChan' : 'checkIn.qr.khongMoDuoc');
        }
        return;
      }
      const v = video.current;
      if (dung || !v) {
        luong.getTracks().forEach((tr) => tr.stop());
        return;
      }
      v.srcObject = luong;
      await v.play().catch(() => undefined);
      if (!dung) setSanSang(true);
    }

    void mo();
    return () => {
      dung = true;
      luong?.getTracks().forEach((tr) => tr.stop());
      setSanSang(false);
      setLoi(null);
    };
  }, [bat]);

  return { video, sanSang, loi };
}
