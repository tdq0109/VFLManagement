'use client';

import { useEffect, useRef, useState } from 'react';
import { Camera, CameraOff, RefreshCw, ScanFace } from 'lucide-react';
import { Button, Card, HopThoai } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { cn } from '@/lib/utils';
import { FACE_URL, NHIP_KHUNG_MS, chupKhung, dichVuChay, khuonMatApi, useCamera, type KhungKetQua } from '../khuonMat';
import { DangKyKhuonMat } from './DangKyKhuonMat';

/* Quét khuôn mặt tại quầy (chạy thử): bật camera một lần rồi để đó, khách chỉ cần nhìn vào 1–2 giây.
   Nhận ra thì báo id khách lên màn quầy — từ đó đi đúng luồng tự vào như quét QR, backend vẫn quyết
   định cho vào hay từ chối. Không nhận ra thì không ghi gì: người đi ngang qua không phải một lượt. */

const GIU_KET_QUA_MS = 3000;
const CHO_THU_LAI_MS = 2000;

const cho = (ms: number) => new Promise((ok) => setTimeout(ok, ms));

interface KetQua {
  tone: 'ok' | 'warn' | 'bad';
  text: string;
}

const MAU_KET_QUA: Record<KetQua['tone'], string> = {
  ok: 'bg-pill-ok-bg text-pill-ok-fg',
  warn: 'bg-pill-warn-bg text-pill-warn-fg',
  bad: 'bg-pill-bad-bg text-pill-bad-fg',
};

export function QuetKhuonMat({ locationId, onNhanRa }: { locationId: string; onNhanRa: (khachId: string) => void }) {
  const t = useT();
  const [bat, setBat] = useState(false);
  const [moDangKy, setMoDangKy] = useState(false);
  const { video, sanSang, loi: loiCamera } = useCamera(bat);
  const phu = useRef<HTMLCanvasElement>(null);
  const [thongDiep, setThongDiep] = useState<string | null>(null);
  const [ketQua, setKetQua] = useState<KetQua | null>(null);
  const [loi, setLoi] = useState<string | null>(null);
  const goiLai = useRef(onNhanRa);
  /* null = đang hỏi; false = máy này chưa chạy dịch vụ nhận diện → khung vẫn hiện, kèm cách bật. */
  const [coDichVu, setCoDichVu] = useState<boolean | null>(null);
  const [lanHoi, setLanHoi] = useState(0);

  useEffect(() => {
    let huy = false;
    void dichVuChay().then((ok) => {
      if (!huy) setCoDichVu(ok);
    });
    return () => {
      huy = true;
    };
  }, [lanHoi]);

  useEffect(() => {
    goiLai.current = onNhanRa;
  }, [onNhanRa]);

  useEffect(() => {
    if (!sanSang) return;
    let dung = false;
    const may = document.createElement('canvas');

    const veHop = (hop: KhungKetQua['hop'], mau: string) => {
      const c = phu.current;
      const v = video.current;
      const g = c?.getContext('2d');
      if (!c || !v || !g) return;
      c.width = v.videoWidth;
      c.height = v.videoHeight;
      g.clearRect(0, 0, c.width, c.height);
      if (!hop) return;
      g.strokeStyle = mau;
      g.lineWidth = 4;
      g.strokeRect(hop[0], hop[1], hop[2], hop[3]);
    };

    const baoKetThuc = (k: KhungKetQua): KetQua => {
      if (k.buoc !== 'xong') {
        return { tone: 'bad', text: t(`checkIn.khuonMat.lyDo.${k.lyDo ?? 'khong-nhan-ra'}`) };
      }
      const hv = k.hoiVien;
      if (!hv?.khachIdErp) return { tone: 'warn', text: t('checkIn.khuonMat.chuaNoiKhach', { ten: hv?.hoTen ?? '' }) };
      if (k.lapLai) return { tone: 'warn', text: t('checkIn.khuonMat.lapLai', { ten: hv.hoTen }) };
      goiLai.current(hv.khachIdErp);
      return { tone: 'ok', text: t('checkIn.khuonMat.daNhanRa', { ten: hv.hoTen }) };
    };

    async function motPhien() {
      const phien = await khuonMatApi.moPhien();
      setThongDiep(phien.thongDiep);
      while (!dung) {
        const v = video.current;
        if (!v) return;
        const k = await khuonMatApi.guiKhung(phien.id, chupKhung(v, may));
        if (dung) return;
        setLoi(null);
        if (k.thongDiep) setThongDiep(k.thongDiep);
        const xong = k.buoc === 'xong' || k.buoc === 'that-bai';
        veHop(k.hop, k.buoc === 'that-bai' ? '#ef4444' : k.buoc === 'xong' ? '#22c55e' : '#3b82f6');
        if (xong) {
          setKetQua(baoKetThuc(k));
          await cho(GIU_KET_QUA_MS);
          if (!dung) setKetQua(null);
          return;
        }
        await cho(NHIP_KHUNG_MS);
      }
    }

    async function quet() {
      while (!dung) {
        try {
          await motPhien();
        } catch (e) {
          if (dung) return;
          setLoi(e instanceof TypeError ? t('checkIn.khuonMat.khongKetNoi', { url: FACE_URL }) : (e as Error).message);
          await cho(CHO_THU_LAI_MS);
        }
      }
    }

    void quet();
    return () => {
      dung = true;
    };
  }, [sanSang, t, video]);

  const doiCamera = (mo: boolean) => {
    setBat(mo);
    setThongDiep(null);
    setKetQua(null);
    setLoi(null);
  };

  return (
    <Card className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="flex items-center gap-2 text-sm font-semibold text-ink">
          <ScanFace className="h-4 w-4" aria-hidden />
          {t('checkIn.khuonMat.tieuDe')}
        </h3>
        <div className="flex gap-2">
          <Button
            variant="ghost"
            disabled={!coDichVu}
            onClick={() => {
              /* Hộp thoại đăng ký dùng camera riêng; tắt quét để khách đang đăng ký không bị ghi lượt. */
              doiCamera(false);
              setMoDangKy(true);
            }}
          >
            {t('checkIn.khuonMat.dangKy')}
          </Button>
          <Button variant={bat ? 'ghost' : undefined} disabled={!coDichVu && !bat} onClick={() => doiCamera(!bat)}>
            {bat ? <CameraOff className="h-4 w-4" aria-hidden /> : <Camera className="h-4 w-4" aria-hidden />}
            {bat ? t('checkIn.khuonMat.tat') : t('checkIn.khuonMat.bat')}
          </Button>
        </div>
      </div>

      {coDichVu === false ? (
        <div className="space-y-2 rounded-control bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">
          <p className="font-semibold">{t('checkIn.khuonMat.chuaChay', { url: FACE_URL })}</p>
          <p className="text-xs">{t('checkIn.khuonMat.cachBat')}</p>
          <Button variant="ghost" size="sm" onClick={() => setLanHoi((n) => n + 1)}>
            <RefreshCw className="h-3.5 w-3.5" aria-hidden />
            {t('checkIn.khuonMat.thuLai')}
          </Button>
        </div>
      ) : null}

      {bat ? (
        loiCamera ? (
          <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">{t(loiCamera)}</p>
        ) : (
          <>
            <div className="relative aspect-[4/3] overflow-hidden rounded-control bg-ink">
              <video ref={video} className="absolute inset-0 h-full w-full -scale-x-100 object-cover" muted playsInline />
              <canvas ref={phu} className="absolute inset-0 h-full w-full -scale-x-100 object-cover" />
            </div>
            {thongDiep ? <p className="text-sm font-medium text-ink">{thongDiep}</p> : null}
          </>
        )
      ) : (
        <p className="text-xs text-muted">{t('checkIn.khuonMat.huongDan')}</p>
      )}

      {ketQua ? <p className={cn('rounded-control px-3 py-2 text-sm', MAU_KET_QUA[ketQua.tone])}>{ketQua.text}</p> : null}
      {loi ? <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">{loi}</p> : null}

      <HopThoai
        open={moDangKy}
        onOpenChange={setMoDangKy}
        title={t('checkIn.khuonMat.dangKy')}
        description={t('checkIn.khuonMat.dangKyMoTa')}
      >
        {moDangKy ? <DangKyKhuonMat locationId={locationId} /> : null}
      </HopThoai>
    </Card>
  );
}
