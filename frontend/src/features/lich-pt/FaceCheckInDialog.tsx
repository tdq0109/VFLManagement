'use client';

import { useEffect, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Loader2, ScanFace } from 'lucide-react';
import { Button, HopThoai, NhomChon } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { chupKhung, useCamera } from '@/features/check-in/khuonMat';
import { ApiError } from '@/lib/api/errors';
import { lichPtApi } from './api';
import { loiCua, useFaceCameraCheckInPt, useSauLenhPt } from './hooks';
import type { BuoiPt } from './types';

/* PT check-in by Face ID (sổ lỗi #8), separate from the door entry scans: the front desk opens this next to the
   manual check-in, then either waits for the customer to scan on the club's face device or scans with the camera.
   A club with no face device only gets the camera. */

type Mode = 'device' | 'camera';

const POLL_MS = 2000;
const WAIT_MS = 2 * 60_000;
const FRAMES = 3;
const FRAME_GAP_MS = 300;

export function FaceCheckInDialog({ b, onClose }: { b: BuoiPt; onClose: () => void }) {
  const t = useT();
  const opt = useQuery({
    queryKey: ['lichPt', 'faceCheckIn', b.id],
    queryFn: () => lichPtApi.faceOptions(b.id),
    gcTime: 0,
    staleTime: 0,
    retry: false,
  });
  const [chon, setChon] = useState<Mode | null>(null);
  const coMay = (opt.data?.devices.length ?? 0) > 0;
  const mode: Mode | null = chon ?? (opt.data ? (coMay ? 'device' : 'camera') : null);

  return (
    <HopThoai
      open
      onOpenChange={(o) => (!o ? onClose() : undefined)}
      title={t('lichPt.face.tieuDe')}
      description={b.khachTen}
      size="md"
    >
      <div className="space-y-3">
        {opt.isLoading ? <p className="text-sm text-muted">{t('lichPt.face.dangTai')}</p> : null}
        {opt.error ? <p className="text-sm text-bad">{loiCua(opt.error, t)}</p> : null}
        {opt.data && coMay ? (
          <NhomChon
            aria-label={t('lichPt.face.cach')}
            value={mode ?? 'device'}
            onChange={setChon}
            options={[
              { value: 'device', label: t('lichPt.face.mayFaceId') },
              { value: 'camera', label: t('lichPt.face.camera') },
            ]}
          />
        ) : null}
        {opt.data && !coMay ? <p className="text-xs text-muted">{t('lichPt.face.chuaCoMay')}</p> : null}
        {opt.data && mode === 'device' ? (
          <DeviceWait b={b} since={opt.data.since} names={opt.data.devices.map((d) => d.name)} onDone={onClose} />
        ) : null}
        {opt.data && mode === 'camera' ? (
          !opt.data.camera ? (
            <p className="text-sm text-bad">{t('lichPt.face.cameraTat')}</p>
          ) : !opt.data.hasProfile ? (
            <p className="text-sm text-bad">{t('lichPt.face.chuaDangKy')}</p>
          ) : (
            <CameraScan b={b} onDone={onClose} />
          )
        ) : null}
        <div className="flex justify-end">
          <Button variant="ghost" onClick={onClose}>
            {t('action.huy')}
          </Button>
        </div>
      </div>
    </HopThoai>
  );
}

/** Polls the backend until the customer is recognised by a club device, for at most two minutes. */
function DeviceWait({ b, since, names, onDone }: { b: BuoiPt; since: string; names: string[]; onDone: () => void }) {
  const t = useT();
  const sau = useSauLenhPt('lichPt.tb.daCheckIn');
  const [round, setRound] = useState(0);
  const [state, setState] = useState<'waiting' | 'timeout' | 'error'>('waiting');
  const [error, setError] = useState<string | null>(null);
  const done = useRef(onDone);
  const after = useRef(sau);
  useEffect(() => {
    done.current = onDone;
    after.current = sau;
  });

  useEffect(() => {
    let live = true;
    const started = Date.now();
    let timer: ReturnType<typeof setTimeout> | undefined;
    async function tick() {
      try {
        const r = await lichPtApi.faceDevice(b.id, since);
        if (!live) return;
        if (r.done && r.booking) {
          await after.current(r.booking);
          done.current();
          return;
        }
      } catch (e) {
        if (!live) return;
        setState('error');
        setError(e instanceof ApiError ? e.message : null);
        return;
      }
      if (Date.now() - started >= WAIT_MS) {
        setState('timeout');
        return;
      }
      timer = setTimeout(() => void tick(), POLL_MS);
    }
    void tick();
    return () => {
      live = false;
      if (timer) clearTimeout(timer);
    };
  }, [b.id, since, round]);

  function again() {
    setState('waiting');
    setError(null);
    setRound((n) => n + 1);
  }

  return (
    <div className="space-y-2 rounded-card border border-line bg-surface p-3 text-sm">
      {state === 'waiting' ? (
        <p className="flex items-center gap-2">
          <Loader2 className="h-4 w-4 animate-spin text-muted" aria-hidden />
          {t('lichPt.face.choQuet', { may: names.join(', ') })}
        </p>
      ) : (
        <>
          <p className="text-bad">{state === 'timeout' ? t('lichPt.face.hetGio') : (error ?? t('loi.khongLuuDuoc'))}</p>
          <Button size="sm" variant="subtle" onClick={again}>
            {t('lichPt.face.choLai')}
          </Button>
        </>
      )}
    </div>
  );
}

/** Takes a few webcam frames and sends them to be matched against the customer's registered face. */
function CameraScan({ b, onDone }: { b: BuoiPt; onDone: () => void }) {
  const t = useT();
  const { video, sanSang, loi: cameraError } = useCamera(true);
  const canvas = useRef<HTMLCanvasElement>(null);
  const [scanning, setScanning] = useState(false);
  const checkIn = useFaceCameraCheckInPt();

  async function scan() {
    const v = video.current;
    const c = canvas.current;
    if (!v || !c) return;
    setScanning(true);
    const photos: string[] = [];
    for (let i = 0; i < FRAMES; i++) {
      if (i > 0) await new Promise((r) => setTimeout(r, FRAME_GAP_MS));
      photos.push(chupKhung(v, c));
    }
    setScanning(false);
    checkIn.mutate({ id: b.id, photos }, { onSuccess: onDone });
  }

  return (
    <div className="space-y-2">
      <div className="relative overflow-hidden rounded-card bg-ink/5">
        <video ref={video} className="aspect-[4/3] w-full -scale-x-100 object-cover" muted playsInline />
        {!sanSang && !cameraError ? (
          <p className="absolute inset-0 grid place-items-center text-sm text-muted">{t('myHr.punch.cameraStarting')}</p>
        ) : null}
      </div>
      <canvas ref={canvas} className="hidden" />
      {cameraError ? <p className="text-sm text-bad">{t(cameraError)}</p> : null}
      {checkIn.error ? <p className="text-sm text-bad">{loiCua(checkIn.error, t)}</p> : null}
      <div className="flex justify-end">
        <Button disabled={!sanSang || scanning || checkIn.isPending} onClick={() => void scan()}>
          <ScanFace className="h-4 w-4" aria-hidden />
          {scanning || checkIn.isPending ? t('lichPt.face.dangQuet') : t('lichPt.face.quet')}
        </Button>
      </div>
    </div>
  );
}
