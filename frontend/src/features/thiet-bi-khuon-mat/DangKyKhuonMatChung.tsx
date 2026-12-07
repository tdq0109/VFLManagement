'use client';

import { useEffect, useMemo, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Camera, ImagePlus, Loader2, ScanFace, Trash2, X } from 'lucide-react';
import { keys } from '@/lib/query/keys';
import { Button, ConfirmDialog, FormField, HopThoai, NhomChon, Pill, toast } from '@/components/ui';
import type { PillProps } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { fmtDateTime } from '@/lib/format';
import { cn } from '@/lib/utils';
import {
  NHIP_ANH_DANG_KY_MS,
  SO_ANH_DANG_KY,
  chupKhung,
  khuonMatApi as webcamApi,
  useCamera,
  useKhuonMatBat,
} from '@/features/check-in/khuonMat';
import { khuonMatApi } from './api';
import { useHoSo, useLuuHoSo, useRutDongY, useThietBi, useUngVien } from './hooks';
import type { HoSoKhuonMat, HoSoTrenMay, ThietBi, TrangThaiDangKy, DoiTuongKhuonMat } from './types';

/* Đăng ký khuôn mặt MỘT lần (V62), dùng chung cho màn Máy khuôn mặt và màn Check-in tại quầy.

   CRM giữ ảnh + đồng ý (hồ sơ), rồi:
     · máy cửa: backend xếp lệnh cho từng máy được chọn — face-bridge trong LAN lấy lệnh, gửi ảnh chính;
     · webcam quầy (POC, khi môi trường bật FACE_URL): màn gửi cùng bộ ảnh sang dịch vụ nhận diện.
   Lưu CRM trước (nguồn gốc), rồi mới tới webcam; kết quả từng nơi hiện riêng. Rút đồng ý xoá cả hai. */

export interface NguoiDangKy {
  loai: 'khach' | 'nhan-vien';
  /** id khách hàng (không phải id hồ sơ hội viên) hoặc id nhân viên. */
  id: string;
  ten: string;
  /** customId sẽ đặt trên máy (= mã khách / mã nhân viên). null = người này chưa có mã; undefined = màn chưa biết
      (backend tự lấy khi lưu). */
  ma?: string | null;
  /** Mã phụ để hiện (vd mã hội viên ở màn quầy). */
  phu?: string;
}

/** Ảnh tải lên: thu về JPEG, cạnh dài ≤ 640 px (máy chỉ lưu 120×160; ảnh to chỉ làm chậm). */
const CANH_DAI = 640;
const CANH_NGAN_TOI_THIEU = 200;
const TOI_THIEU_WEBCAM = 3;

const TONE: Record<TrangThaiDangKy, PillProps['tone']> = {
  pending: 'warn',
  sent: 'warn',
  done: 'ok',
  failed: 'bad',
  cancelled: 'default',
};

function veJpeg(nguon: CanvasImageSource, w: number, h: number): string {
  const k = Math.min(1, CANH_DAI / Math.max(w, h));
  const c = document.createElement('canvas');
  c.width = Math.round(w * k);
  c.height = Math.round(h * k);
  c.getContext('2d')!.drawImage(nguon, 0, 0, c.width, c.height);
  return c.toDataURL('image/jpeg', 0.9);
}

const hopMucDich = (m: ThietBi, loai: NguoiDangKy['loai']) =>
  m.hoatDong && (m.mucDich === 'both' || (loai === 'khach' ? m.mucDich === 'member_checkin' : m.mucDich === 'staff_attendance'));

/** Trạng thái hồ sơ trên một máy — dùng ở form và ở danh sách hồ sơ. */
export function TrangThaiTrenMay({ m }: { m: HoSoTrenMay }) {
  const t = useT();
  const nhan =
    m.lenh === 'capture_face' && (m.trangThai === 'pending' || m.trangThai === 'sent')
      ? t('khuonMat.hs.choChupTrenMay')
      : m.lenh === 'delete_person' && m.trangThai === 'done'
      ? t('khuonMat.hs.daXoaKhoiMay')
      : m.lenh === 'delete_person'
        ? t('khuonMat.hs.dangXoa')
        : t(`khuonMat.dangKyTrangThai.${m.trangThai}`);
  return (
    <span title={m.maKetQua === '464' ? t('khuonMat.loi464') : (m.chiTiet ?? undefined)}>
      <Pill tone={m.lenh === 'delete_person' && m.trangThai === 'done' ? 'default' : TONE[m.trangThai]}>
        {m.thietBi} · {nhan}
      </Pill>
    </span>
  );
}

interface DongKetQua {
  ok: boolean;
  text: string;
}

export function FormDangKyKhuonMat({
  nguoi,
  locationId,
  onCaptured,
}: {
  nguoi: NguoiDangKy;
  locationId?: string;
  /** Called once the door device has taken and registered the photo (e.g. to close the dialog). */
  onCaptured?: () => void;
}) {
  const t = useT();
  const webcamBat = useKhuonMatBat();
  /* Phạm vi theo loại người: hồ sơ hội viên thì lễ tân (CHECKIN_PERFORM) cũng đọc / ghi được. */
  const doiTuong: DoiTuongKhuonMat = nguoi.loai === 'khach' ? 'hoi-vien' : 'nhan-vien';
  const may = useThietBi(locationId, nguoi.loai === 'khach' ? 'hoi-vien' : undefined);
  const dsMay = (may.data ?? []).filter((m) => hopMucDich(m, nguoi.loai));
  const hoSo = useHoSo(
    nguoi.loai === 'khach' ? { khachId: nguoi.id, doiTuong } : { nhanVienId: nguoi.id, doiTuong },
  );
  const [hoiRut, setHoiRut] = useState(false);
  const hienCo: HoSoKhuonMat | undefined = hoSo.data?.find((h) => h.trangThai === 'active');
  const luu = useLuuHoSo();
  const rut = useRutDongY();

  const [anh, setAnh] = useState<string[]>([]);
  const [chinh, setChinh] = useState(0);
  const [camera, setCamera] = useState(false);
  const [dangChup, setDangChup] = useState<number | null>(null);
  const [loiAnh, setLoiAnh] = useState<string | null>(null);
  const [boMay, setBoMay] = useState<Set<string>>(new Set());
  const [boWebcam, setBoWebcam] = useState(false);
  const [dongY, setDongY] = useState(false);
  const [ketQua, setKetQua] = useState<DongKetQua[]>([]);
  const [dangGui, setDangGui] = useState(false);
  /* Photo source: browser camera / files, or the door device takes the photo itself (Hikvision over ISUP; Dahahi
     sends its own snapshot of an unknown face). FaceID comes first and is the default once a device is listed;
     null = the user has not picked yet. */
  const [pickedSource, setSource] = useState<'photos' | 'device' | null>(null);
  const [captureDevice, setCaptureDevice] = useState('');
  /* Capture sent to a door device: which device, and the timestamp of that device's previous command, so the list
     (refetched every 3 s while a command is open) is not mistaken for the result until the new command shows up. */
  const [capture, setCapture] = useState<{ deviceId: string; prevAt: string | null } | null>(null);
  const capturedFor = useRef<string | null>(null);
  const fileRef = useRef<HTMLInputElement>(null);
  const { video, sanSang, loi: loiCamera } = useCamera(camera);

  const coWebcam = webcamBat && nguoi.loai === 'khach';
  const guiWebcam = coWebcam && !boWebcam && anh.length >= TOI_THIEU_WEBCAM;
  const mayChon = dsMay.filter((m) => !boMay.has(m.id));
  const source = pickedSource ?? (dsMay.length ? 'device' : 'photos');
  const onDevice = source === 'device';
  const captureOn = dsMay.find((m) => m.id === captureDevice) ?? dsMay[0];
  const captureCmd = capture ? hienCo?.trenMay.find((m) => m.thietBiId === capture.deviceId) : undefined;
  const captureEnded =
    !!captureCmd && captureCmd.luc !== capture?.prevAt && captureCmd.trangThai !== 'pending' && captureCmd.trangThai !== 'sent';
  const waiting = capture !== null && !captureEnded;
  const captureResult: DongKetQua | null =
    captureEnded && captureCmd
      ? captureCmd.trangThai === 'done'
        ? { ok: true, text: t('khuonMat.hs.chupXong', { ten: nguoi.ten }) }
        : { ok: false, text: t('khuonMat.hs.chupLoi', { loi: captureCmd.chiTiet ?? captureCmd.maKetQua ?? '' }) }
      : null;

  /* The device took the photo: tell the user and let the caller close the dialog (once per command). */
  useEffect(() => {
    if (!captureEnded || captureCmd?.trangThai !== 'done') return;
    const key = `${captureCmd.thietBiId}@${captureCmd.luc}`;
    if (capturedFor.current === key) return;
    capturedFor.current = key;
    toast.ok(t('khuonMat.hs.chupXong', { ten: nguoi.ten }));
    onCaptured?.();
  }, [captureEnded, captureCmd, nguoi.ten, onCaptured, t]);

  const datAnh = (ds: string[]) => {
    setAnh(ds);
    setChinh(Math.floor((ds.length - 1) / 2));
    setKetQua([]);
  };

  const chup = async () => {
    const v = video.current;
    if (!v) return;
    const c = document.createElement('canvas');
    const ra: string[] = [];
    setLoiAnh(null);
    try {
      for (let i = 1; i <= SO_ANH_DANG_KY; i++) {
        setDangChup(i);
        await new Promise((ok) => setTimeout(ok, NHIP_ANH_DANG_KY_MS));
        ra.push(chupKhung(v, c));
      }
      if (Math.min(v.videoWidth, v.videoHeight) < CANH_NGAN_TOI_THIEU) {
        setLoiAnh(t('khuonMat.anhQuaNho', { px: CANH_NGAN_TOI_THIEU }));
        return;
      }
      datAnh(ra);
      setCamera(false);
    } finally {
      setDangChup(null);
    }
  };

  const chonTep = async (files: FileList | null) => {
    if (!files?.length) return;
    const ra: string[] = [];
    setLoiAnh(null);
    for (const f of Array.from(files).slice(0, SO_ANH_DANG_KY)) {
      try {
        const bmp = await createImageBitmap(f, { imageOrientation: 'from-image' });
        if (Math.min(bmp.width, bmp.height) < CANH_NGAN_TOI_THIEU) {
          setLoiAnh(t('khuonMat.anhQuaNho', { px: CANH_NGAN_TOI_THIEU }));
        } else {
          ra.push(veJpeg(bmp, bmp.width, bmp.height));
        }
        bmp.close();
      } catch {
        setLoiAnh(t('khuonMat.anhKhongDoc'));
      }
    }
    if (ra.length) datAnh(ra);
  };

  const gui = async () => {
    setDangGui(true);
    const ra: DongKetQua[] = [];
    try {
      try {
        const prevAt = onDevice ? hienCo?.trenMay.find((m) => m.thietBiId === captureOn?.id)?.luc : undefined;
        await luu.mutateAsync({
          khachId: nguoi.loai === 'khach' ? nguoi.id : undefined,
          nhanVienId: nguoi.loai === 'nhan-vien' ? nguoi.id : undefined,
          anh: onDevice ? [] : anh,
          anhChinh: onDevice ? 1 : chinh + 1,
          dongY,
          thietBiIds: onDevice ? [] : mayChon.map((m) => m.id),
          captureDeviceId: onDevice ? captureOn?.id : undefined,
        });
        if (onDevice && captureOn) setCapture({ deviceId: captureOn.id, prevAt: prevAt ?? null });
        ra.push({
          ok: true,
          text: onDevice
            ? t('khuonMat.hs.daGuiLenhChup', { ten: captureOn?.ten ?? captureOn?.sn ?? '' })
            : mayChon.length
              ? t('khuonMat.hs.daLuuGuiMay', { so: mayChon.length })
              : t('khuonMat.hs.daLuuKhongMay'),
        });
      } catch (e) {
        ra.push({ ok: false, text: t('khuonMat.hs.loiLuu', { loi: (e as Error).message }) });
        return;
      }
      if (guiWebcam && !onDevice) {
        try {
          const kq = await webcamApi.dangKy(nguoi.id, nguoi.ten, anh);
          ra.push({ ok: true, text: t('khuonMat.hs.webcamOk', { so: kq.soMau }) });
        } catch (e) {
          ra.push({
            ok: false,
            text: t('khuonMat.hs.webcamLoi', {
              loi: e instanceof TypeError ? t('checkIn.khuonMat.khongKetNoi') : (e as Error).message,
            }),
          });
        }
      }
      setDongY(false);
    } finally {
      setKetQua(ra);
      setDangGui(false);
    }
  };

  const rutDongY = () => {
    if (!hienCo) return;
    rut.mutate(hienCo.id, {
      onSuccess: () => {
        setHoiRut(false);
        if (coWebcam) void webcamApi.xoa(nguoi.id).catch(() => undefined);
        toast.ok(t('khuonMat.hs.daRut', { ten: nguoi.ten }));
      },
    });
  };

  return (
    <div className="space-y-4">
      <div>
        <div className="text-sm font-medium text-ink">{nguoi.ten}</div>
        <div className="text-xs text-muted">
          {[
            nguoi.loai === 'khach' ? t('khuonMat.hoiVien') : t('khuonMat.nhanVien'),
            nguoi.phu,
            (nguoi.ma ?? hienCo?.ma) ? `customId ${nguoi.ma ?? hienCo?.ma}` : null,
          ]
            .filter(Boolean)
            .join(' · ')}
        </div>
      </div>

      {hienCo ? (
        <div className="space-y-2 rounded-control bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span>
              {t('khuonMat.hs.daCo', {
                so: hienCo.soAnh,
                luc: fmtDateTime(hienCo.dongYLuc),
                ai: hienCo.nguoiGhiDongY,
              })}
            </span>
            <Button size="sm" variant="ghost" disabled={rut.isPending || dangGui} onClick={() => setHoiRut(true)}>
              <Trash2 className="h-3.5 w-3.5" aria-hidden />
              {t('khuonMat.hs.rutDongY')}
            </Button>
            <ConfirmDialog
              open={hoiRut}
              onOpenChange={setHoiRut}
              title={t('khuonMat.hs.rutDongY')}
              description={t('khuonMat.hs.xacNhanRut', { ten: nguoi.ten })}
              confirmLabel={t('khuonMat.hs.rutDongY')}
              danger
              pending={rut.isPending}
              onConfirm={rutDongY}
            />
          </div>
          {hienCo.trenMay.length ? (
            <div className="flex flex-wrap gap-1">
              {hienCo.trenMay.map((m) => (
                <TrangThaiTrenMay key={m.thietBiId} m={m} />
              ))}
            </div>
          ) : null}
        </div>
      ) : null}

      {dsMay.length ? (
        <NhomChon
          value={source}
          onChange={(v) => {
            setSource(v);
            setKetQua([]);
            setCapture(null);
          }}
          disabled={dangGui || waiting}
          aria-label={t('khuonMat.anhKhuonMat')}
          options={[
            { value: 'device', label: t('khuonMat.hs.nguonMay'), icon: ScanFace },
            { value: 'photos', label: t('khuonMat.hs.nguonAnh'), icon: Camera },
          ]}
        />
      ) : null}

      {onDevice ? (
        <div className="space-y-1.5">
          <FormField label={t('khuonMat.hs.mayChup')}>
            <select
              className="field"
              value={captureOn?.id ?? ''}
              onChange={(e) => setCaptureDevice(e.target.value)}
              disabled={dangGui || waiting}
            >
              {dsMay.map((m) => (
                <option key={m.id} value={m.id}>
                  {t('khuonMat.hs.mayCua', { ten: m.ten ?? m.sn, clb: m.clb })}
                </option>
              ))}
            </select>
          </FormField>
          <p className="text-xs text-muted">{t('khuonMat.hs.mayChupGoiY')}</p>
        </div>
      ) : null}

      {/* Ảnh: chụp 5 ảnh liền (đủ cho webcam quầy) hoặc chọn 1–5 ảnh có sẵn. Bấm một ảnh để chọn ảnh gửi máy cửa. */}
      <div className={cn('space-y-2', onDevice && 'hidden')}>
        <div className="text-sm font-medium text-ink">{t('khuonMat.anhKhuonMat')}</div>
        {camera ? (
          loiCamera ? (
            <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">{t(loiCamera)}</p>
          ) : (
            <div className="relative aspect-[4/3] max-w-sm overflow-hidden rounded-control bg-ink">
              <video ref={video} className="absolute inset-0 h-full w-full -scale-x-100 object-cover" muted playsInline />
            </div>
          )
        ) : null}
        {anh.length ? (
          <div className="flex flex-wrap gap-2">
            {anh.map((a, i) => (
              <button
                key={i}
                type="button"
                onClick={() => setChinh(i)}
                className={cn(
                  'relative h-24 w-20 overflow-hidden rounded-control border-2',
                  i === chinh ? 'border-brand' : 'border-transparent opacity-70 hover:opacity-100',
                )}
                aria-pressed={i === chinh}
                title={t('khuonMat.hs.chonAnhChinh')}
              >
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img src={a} alt={`${i + 1}`} className="h-full w-full object-cover" />
                {i === chinh ? (
                  <span className="absolute inset-x-0 bottom-0 bg-brand py-0.5 text-center text-2xs text-white">
                    {t('khuonMat.hs.anhGuiMay')}
                  </span>
                ) : null}
              </button>
            ))}
            <Button type="button" size="sm" variant="ghost" onClick={() => datAnh([])} disabled={dangGui}>
              <X className="h-3.5 w-3.5" aria-hidden />
              {t('khuonMat.hs.xoaAnh')}
            </Button>
          </div>
        ) : !camera ? (
          <div className="flex h-24 w-20 items-center justify-center rounded-control border border-line bg-surface-2">
            <ScanFace className="h-8 w-8 text-muted" aria-hidden />
          </div>
        ) : null}
        <div className="flex flex-wrap gap-2">
          {camera ? (
            <>
              <Button type="button" size="sm" disabled={!sanSang || dangChup !== null} onClick={() => void chup()}>
                <Camera className="h-4 w-4" aria-hidden />
                {dangChup !== null
                  ? t('checkIn.khuonMat.dangChup', { i: dangChup, tong: SO_ANH_DANG_KY })
                  : t('khuonMat.hs.chupNAnh', { so: SO_ANH_DANG_KY })}
              </Button>
              <Button type="button" size="sm" variant="ghost" disabled={dangChup !== null} onClick={() => setCamera(false)}>
                {t('action.huy')}
              </Button>
            </>
          ) : (
            <Button type="button" size="sm" variant="ghost" disabled={dangGui} onClick={() => setCamera(true)}>
              <Camera className="h-4 w-4" aria-hidden />
              {t('khuonMat.moCamera')}
            </Button>
          )}
          <input
            ref={fileRef}
            type="file"
            accept="image/*"
            multiple
            className="hidden"
            data-testid="dk-anh"
            onChange={(e) => {
              void chonTep(e.target.files);
              e.target.value = '';
            }}
          />
          <Button type="button" size="sm" variant="ghost" disabled={camera || dangGui} onClick={() => fileRef.current?.click()}>
            <ImagePlus className="h-4 w-4" aria-hidden />
            {t('khuonMat.hs.chonAnh', { so: SO_ANH_DANG_KY })}
          </Button>
        </div>
        {loiAnh ? <p className="text-xs text-bad">{loiAnh}</p> : null}
        <p className="text-xs text-muted">{t('khuonMat.anhGoiY')}</p>
      </div>

      {/* Nơi nhận */}
      <fieldset className={cn('space-y-1.5', onDevice && 'hidden')}>
        <legend className="mb-1 text-sm font-medium text-ink">{t('khuonMat.hs.noiNhan')}</legend>
        {dsMay.length === 0 ? <p className="text-xs text-muted">{t('khuonMat.hs.khongCoMayHop')}</p> : null}
        {dsMay.map((m) => (
          <label key={m.id} className="flex items-center gap-2 text-sm">
            <input
              type="checkbox"
              checked={!boMay.has(m.id)}
              onChange={(e) =>
                setBoMay((cu) => {
                  const moi = new Set(cu);
                  if (e.target.checked) moi.delete(m.id);
                  else moi.add(m.id);
                  return moi;
                })
              }
            />
            {t('khuonMat.hs.mayCua', { ten: m.ten ?? m.sn, clb: m.clb })}
          </label>
        ))}
        {coWebcam ? (
          <label className="flex items-center gap-2 text-sm">
            <input
              type="checkbox"
              checked={!boWebcam}
              disabled={anh.length > 0 && anh.length < TOI_THIEU_WEBCAM}
              onChange={(e) => setBoWebcam(!e.target.checked)}
            />
            {t('khuonMat.hs.webcamQuay')}
            {anh.length > 0 && anh.length < TOI_THIEU_WEBCAM ? (
              <span className="text-xs text-muted">{t('khuonMat.hs.webcamCanNAnh', { so: TOI_THIEU_WEBCAM })}</span>
            ) : null}
          </label>
        ) : null}
      </fieldset>

      <label className="flex items-start gap-2 text-xs text-ink">
        <input type="checkbox" className="mt-0.5" checked={dongY} onChange={(e) => setDongY(e.target.checked)} />
        <span>{t('khuonMat.hs.dongY')}</span>
      </label>

      <Button
        className="w-full"
        disabled={dangGui || waiting || !dongY || (onDevice ? !captureOn : anh.length === 0) || nguoi.ma === null}
        onClick={() => void gui()}
      >
        {hienCo ? t('khuonMat.hs.dangKyLai') : t('khuonMat.hs.luuVaGui')}
      </Button>

      {waiting ? (
        <div role="status" className="flex items-start gap-2 rounded-control bg-brand-soft px-3 py-2 text-sm text-ink">
          <Loader2 className="mt-0.5 h-4 w-4 shrink-0 animate-spin motion-reduce:animate-none" aria-hidden />
          <span>{t('khuonMat.hs.dangChoChup', { ten: captureOn?.ten ?? captureOn?.sn ?? '' })}</span>
        </div>
      ) : captureResult || ketQua.length ? (
        <ul className="space-y-1">
          {(captureResult ? [captureResult] : ketQua).map((k, i) => (
            <li
              key={i}
              className={cn(
                'rounded-control px-3 py-2 text-sm',
                k.ok ? 'bg-pill-ok-bg text-pill-ok-fg' : 'bg-pill-bad-bg text-pill-bad-fg',
              )}
            >
              {k.text}
            </li>
          ))}
        </ul>
      ) : null}
    </div>
  );
}

/** Hộp đăng ký ở màn Máy khuôn mặt: chọn khách / nhân viên (hoặc đã chọn sẵn) rồi form chung. */
export function HopDangKyKhuonMat({
  locationId,
  nguoi: coSan,
  onDong,
  doiTuong,
}: {
  locationId?: string;
  nguoi?: NguoiDangKy;
  onDong: () => void;
  /** Chỉ tìm hội viên / chỉ nhân viên (màn Check-in / Chấm công). Bỏ trống = cả hai. */
  doiTuong?: DoiTuongKhuonMat;
}) {
  const t = useT();
  const [nguoi, setNguoi] = useState<NguoiDangKy | null>(coSan ?? null);
  const [q, setQ] = useState('');
  const uv = useUngVien(q, locationId, doiTuong);

  return (
    <HopThoai open onOpenChange={(o) => !o && onDong()} title={t('khuonMat.dangKyMat')} description={t('khuonMat.hs.hopMoTa')} size="lg" focusODau>
      {nguoi ? (
        <div className="space-y-3">
          {!coSan ? (
            <div className="flex justify-end">
              <Button size="sm" variant="ghost" onClick={() => setNguoi(null)}>
                {t('checkIn.khuonMat.chonKhac')}
              </Button>
            </div>
          ) : null}
          <FormDangKyKhuonMat key={`${nguoi.loai}:${nguoi.id}`} nguoi={nguoi} locationId={locationId} onCaptured={onDong} />
        </div>
      ) : (
        <div className="space-y-2">
          <input
            autoFocus
            className="field w-full"
            value={q}
            onChange={(e) => setQ(e.target.value)}
            placeholder={t('khuonMat.timUngVien')}
            aria-label={t('khuonMat.timUngVien')}
          />
          {q.trim().length >= 2 ? (
            <ul className="max-h-64 divide-y divide-line overflow-y-auto rounded-control border border-line">
              {uv.isLoading ? <li className="px-3 py-2 text-sm text-muted">…</li> : null}
              {!uv.isLoading && (uv.data?.length ?? 0) === 0 ? (
                <li className="px-3 py-2 text-sm text-muted">{t('khuonMat.khongThayUngVien')}</li>
              ) : null}
              {uv.data?.map((x) => (
                <li key={`${x.loai}:${x.id}`}>
                  <button
                    type="button"
                    className="w-full px-3 py-2 text-left hover:bg-brand-soft disabled:opacity-50"
                    disabled={!x.ma}
                    onClick={() => setNguoi({ loai: x.loai, id: x.id, ten: x.ten, ma: x.ma })}
                  >
                    <div className="text-sm">{x.ten}</div>
                    <div className="text-xs text-muted">
                      {x.loai === 'khach' ? t('khuonMat.hoiVien') : t('khuonMat.nhanVien')} · {x.ma ?? t('khuonMat.chuaCoMa')}
                      {x.phu ? ` · ${x.phu}` : ''}
                    </div>
                  </button>
                </li>
              ))}
            </ul>
          ) : null}
        </div>
      )}
    </HopThoai>
  );
}

/** Ảnh chính của hồ sơ (tải qua API có phiên — không dùng <img src> trần). */
export function AnhHoSo({ hoSoId, co }: { hoSoId: string; co: boolean }) {
  const q = useQuery({
    queryKey: keys.thietBiKhuonMat.anhHoSo(hoSoId),
    queryFn: () => khuonMatApi.anhHoSo(hoSoId),
    enabled: co,
    staleTime: 5 * 60_000,
    retry: false,
  });
  const url = useMemo(() => (q.data ? URL.createObjectURL(q.data) : null), [q.data]);
  useEffect(() => () => (url ? URL.revokeObjectURL(url) : undefined), [url]);
  return (
    <div className="flex h-14 w-11 items-center justify-center overflow-hidden rounded-control border border-line bg-surface-2">
      {co && url ? (
        // eslint-disable-next-line @next/next/no-img-element
        <img src={url} alt="" className="h-full w-full object-cover" />
      ) : (
        <ScanFace className="h-5 w-5 text-muted" aria-hidden />
      )}
    </div>
  );
}
