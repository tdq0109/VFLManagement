import { useEffect, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/lib/api/client';
import { ApiError } from '@/lib/api/errors';
import { keys } from '@/lib/query/keys';

/* Nối màn check-in với dịch vụ nhận diện khuôn mặt của POC (poc/face-checkin) để chạy thử tại quầy.

   Trình duyệt không gọi thẳng dịch vụ: mọi lời gọi đi qua /api/khuon-mat/* của frontend (cùng domain,
   phải đăng nhập và có quyền check-in), frontend chuyển tới FACE_URL — biến đọc lúc CHẠY ở server.
   Không đặt FACE_URL thì màn check-in giữ nguyên như cũ. Dịch vụ chỉ trả lời "đây là khách nào";
   ghi lượt vẫn đi đúng luồng tự vào của màn quầy. */

/** Có bật nhận diện khuôn mặt ở môi trường này không (FACE_URL ở server). */
export function useKhuonMatBat(): boolean {
  const q = useQuery({
    queryKey: keys.checkIn.khuonMatBat,
    queryFn: () => api.get<{ bat: boolean }>('/khuon-mat'),
    staleTime: Infinity,
    retry: false,
  });
  return q.data?.bat === true;
}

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

/* Đi qua máy khách API chung để 401 tự làm mới phiên như mọi màn khác (quầy để camera chạy cả ca).
   FastAPI của POC trả lỗi đăng ký dạng `detail: { thongBao, soDo }` — bóc ra để hiện số đo từng ảnh. */
async function goi<T>(chay: () => Promise<T>): Promise<T> {
  try {
    return await chay();
  } catch (e) {
    if (!(e instanceof ApiError)) throw e;
    const d = e.problem.detail as unknown;
    if (d && typeof d === 'object' && 'thongBao' in d) {
      const ct = d as { thongBao: string; soDo?: SoDoAnh[] };
      throw new LoiKhuonMat(ct.thongBao, ct.soDo ?? []);
    }
    throw new LoiKhuonMat(typeof d === 'string' ? d : e.message);
  }
}

const GOC = '/khuon-mat';

export const khuonMatApi = {
  moPhien: () => goi(() => api.post<{ id: string; thongDiep: string }>(`${GOC}/phien`)),
  guiKhung: (phienId: string, anh: string) =>
    goi(() => api.post<KhungKetQua>(`${GOC}/phien/${phienId}/khung`, { anh })),
  danhSach: () => goi(() => api.get<HoiVienKhuonMat[]>(`${GOC}/hoi-vien`)),
  /** `ma` là id khách ERP: đăng ký lại cùng khách thì thay dữ liệu cũ. */
  dangKy: (khachId: string, hoTen: string, anh: string[]) =>
    goi(() =>
      api.post<KetQuaDangKy>(`${GOC}/dang-ky`, { ma: khachId, hoTen, khachIdErp: khachId, dongY: true, anh }),
    ),
  xoa: (khachId: string) => goi(() => api.delete<unknown>(`${GOC}/hoi-vien/${encodeURIComponent(khachId)}`)),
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
