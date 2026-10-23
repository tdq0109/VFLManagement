'use client';

import { useEffect, useRef, useState } from 'react';
import { useT } from '@/components/shell/NgonNguProvider';

/* Quét QR bằng camera của máy quầy / máy tính bảng (quyết định 13/10: chạy thử bằng tìm SĐT + QR
   camera; đầu đọc USB để sau — đầu đọc gõ mã như bàn phím nên ô tìm kiếm đã nhận được).

   Giải mã bằng jsQR trên từng khung hình, không dựa vào BarcodeDetector: API đó chưa có trên
   Chrome Windows, mà máy quầy chạy thử là Windows. jsQR nạp động — chỉ tải khi mở camera.

   Đóng hộp thoại (unmount) là tắt camera: đèn camera còn sáng sau khi quét xong là lỗi người ở
   quầy nhìn thấy ngay. */

const NHIP_MS = 200;

export function QuetQr({ onKetQua }: { onKetQua: (ma: string) => void }) {
  const t = useT();
  const video = useRef<HTMLVideoElement>(null);
  const [loi, setLoi] = useState<string | null>(null);
  const daBao = useRef(false);
  const goiLai = useRef(onKetQua);

  useEffect(() => {
    goiLai.current = onKetQua;
  }, [onKetQua]);

  useEffect(() => {
    let dung = false;
    let luong: MediaStream | null = null;
    let hen: ReturnType<typeof setTimeout> | undefined;
    const canvas = document.createElement('canvas');
    const ctx = canvas.getContext('2d', { willReadFrequently: true });

    async function batDau() {
      if (!navigator.mediaDevices?.getUserMedia) {
        setLoi(t('checkIn.qr.khongHoTro'));
        return;
      }
      try {
        luong = await navigator.mediaDevices.getUserMedia({
          video: { facingMode: { ideal: 'environment' } },
          audio: false,
        });
      } catch (e) {
        setLoi(e instanceof DOMException && e.name === 'NotAllowedError' ? t('checkIn.qr.biChan') : t('checkIn.qr.khongMoDuoc'));
        return;
      }
      if (dung) {
        luong.getTracks().forEach((tr) => tr.stop());
        return;
      }
      const v = video.current;
      if (!v) return;
      v.srcObject = luong;
      await v.play().catch(() => undefined);
      const { default: jsQR } = await import('jsqr');

      const quet = () => {
        if (dung || !ctx) return;
        if (v.readyState >= v.HAVE_ENOUGH_DATA && v.videoWidth > 0) {
          canvas.width = v.videoWidth;
          canvas.height = v.videoHeight;
          ctx.drawImage(v, 0, 0, canvas.width, canvas.height);
          const anh = ctx.getImageData(0, 0, canvas.width, canvas.height);
          const ma = jsQR(anh.data, anh.width, anh.height, { inversionAttempts: 'dontInvert' });
          const chuoi = ma?.data?.trim();
          if (chuoi && !daBao.current) {
            daBao.current = true;
            goiLai.current(chuoi);
            return;
          }
        }
        hen = setTimeout(quet, NHIP_MS);
      };
      quet();
    }

    void batDau();
    return () => {
      dung = true;
      if (hen) clearTimeout(hen);
      luong?.getTracks().forEach((tr) => tr.stop());
    };
  }, [t]);

  return (
    <div className="space-y-2">
      {loi ? (
        <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">{loi}</p>
      ) : (
        <>
          <video ref={video} className="aspect-video w-full rounded-control bg-ink object-cover" muted playsInline />
          <p className="text-xs text-muted">{t('checkIn.qr.huongDan')}</p>
        </>
      )}
    </div>
  );
}
