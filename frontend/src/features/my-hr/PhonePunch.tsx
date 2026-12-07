'use client';

import { useEffect, useRef, useState } from 'react';
import { Camera, MapPin, ScanFace } from 'lucide-react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Button, Card, HopThoai, Pill, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { chupKhung, useCamera } from '@/features/check-in/khuonMat';
import { ApiError } from '@/lib/api/errors';
import { fmtTime } from '@/lib/format';
import { currentPosition, type Fix } from '@/lib/geo';
import { invalidateAffected } from '@/lib/query/keys';
import { useBaoLoiGhi } from '@/lib/query/baoLoi';
import { myHrApi } from './api';

/* Punch in / out on my own phone ("Của tôi" › Chấm công): scan my face with the front camera plus the GPS
   position. The backend checks the frames against my registered face (Nhân viên › Chấm công › Đăng ký khuôn mặt)
   and records the punch at the nearest club that has a position, only within that club's radius; the first
   punch of the day is clock-in, the latest is clock-out. */

const FRAMES = 3;
const FRAME_GAP_MS = 300;

function newKey(): string {
  return typeof crypto !== 'undefined' && 'randomUUID' in crypto
    ? crypto.randomUUID()
    : `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

export function PhonePunch() {
  const t = useT();
  const [open, setOpen] = useState(false);
  return (
    <Card className="flex flex-wrap items-center justify-between gap-3">
      <div className="min-w-0">
        <h2 className="text-sm font-semibold">{t('myHr.punch.title')}</h2>
        <p className="text-xs text-muted">{t('myHr.punch.hint')}</p>
      </div>
      <Button onClick={() => setOpen(true)}>
        <Camera className="h-4 w-4" aria-hidden />
        {t('myHr.punch.open')}
      </Button>
      {open ? <PunchDialog onClose={() => setOpen(false)} /> : null}
    </Card>
  );
}

function PunchDialog({ onClose }: { onClose: () => void }) {
  const t = useT();
  const qc = useQueryClient();
  const reportError = useBaoLoiGhi();
  const { video, sanSang, loi: cameraError } = useCamera(true);
  const canvas = useRef<HTMLCanvasElement>(null);
  const [fix, setFix] = useState<Fix | null>(null);
  const [geoError, setGeoError] = useState<string | null>(null);
  const [locating, setLocating] = useState(true);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let live = true;
    currentPosition()
      .then((f) => live && setFix(f))
      .catch((e: Error) => live && setGeoError(e.message))
      .finally(() => live && setLocating(false));
    return () => {
      live = false;
    };
  }, [attempt]);

  function locate() {
    setLocating(true);
    setGeoError(null);
    setAttempt((n) => n + 1);
  }

  const punch = useMutation({
    mutationFn: myHrApi.punch,
    onSuccess: (r) => {
      void invalidateAffected(qc, 'attendancePunched');
      const at = fmtTime(r.punchedAt);
      toast.ok(
        r.duplicate
          ? t('myHr.punch.duplicate', { time: at })
          : t('myHr.punch.done', { time: at, club: r.locationName, m: r.distanceMeters }),
      );
      onClose();
    },
    onError: reportError,
  });
  const err = punch.error instanceof ApiError ? punch.error : null;
  const fieldErr = err ? (err.fieldError('location') ?? err.fieldError('photos')) : undefined;
  const [scanning, setScanning] = useState(false);

  async function submit() {
    const v = video.current;
    const c = canvas.current;
    if (!v || !c || !fix) return;
    setScanning(true);
    const photos: string[] = [];
    for (let i = 0; i < FRAMES; i++) {
      if (i > 0) await new Promise((r) => setTimeout(r, FRAME_GAP_MS));
      photos.push(chupKhung(v, c));
    }
    setScanning(false);
    punch.mutate({
      latitude: fix.latitude,
      longitude: fix.longitude,
      accuracy: fix.accuracy,
      photos,
      idempotencyKey: newKey(),
    });
  }

  return (
    <HopThoai open onOpenChange={(o) => (!o ? onClose() : undefined)} title={t('myHr.punch.title')} size="md">
      <div className="space-y-3">
        <div className="relative overflow-hidden rounded-card bg-ink/5">
          <video ref={video} className="aspect-[4/3] w-full -scale-x-100 object-cover" muted playsInline />
          {!sanSang && !cameraError ? (
            <p className="absolute inset-0 grid place-items-center text-sm text-muted">{t('myHr.punch.cameraStarting')}</p>
          ) : null}
        </div>
        <canvas ref={canvas} className="hidden" />
        {cameraError ? <p className="text-sm text-bad">{t(cameraError)}</p> : null}
        <p className="text-xs text-muted">{t('myHr.punch.lookHint')}</p>

        <div className="flex flex-wrap items-center gap-2 text-sm">
          <MapPin className="h-4 w-4 text-muted" aria-hidden />
          {locating ? (
            <span className="text-muted">{t('myHr.punch.locating')}</span>
          ) : fix ? (
            <Pill tone={fix.accuracy <= 100 ? 'ok' : 'warn'}>{t('myHr.punch.located', { m: Math.round(fix.accuracy) })}</Pill>
          ) : geoError ? (
            <span className="text-bad">{t(geoError)}</span>
          ) : null}
          {!locating ? (
            <Button variant="link" onClick={locate}>
              {t('myHr.punch.relocate')}
            </Button>
          ) : null}
        </div>
        {fieldErr ? (
          <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">
            {err?.message ? `${err.message} ` : ''}
            {fieldErr}
          </p>
        ) : null}

        <div className="flex justify-end gap-2">
          <Button variant="ghost" onClick={onClose}>
            {t('action.huy')}
          </Button>
          <Button disabled={!sanSang || !fix || scanning || punch.isPending} onClick={() => void submit()}>
            <ScanFace className="h-4 w-4" aria-hidden />
            {scanning ? t('myHr.punch.scanning') : punch.isPending ? t('myHr.punch.sending') : t('myHr.punch.submit')}
          </Button>
        </div>
      </div>
    </HopThoai>
  );
}
