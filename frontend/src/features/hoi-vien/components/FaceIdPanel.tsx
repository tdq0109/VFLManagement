'use client';

import { useState } from 'react';
import { ScanFace } from 'lucide-react';
import { Button, HopThoai, Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { AnhHoSo, FormDangKyKhuonMat, useHoSo } from '@/features/thiet-bi-khuon-mat';
import { fmtDateTime } from '@/lib/format';

/* Vùng ảnh Face ID trong hồ sơ hội viên (S-10F). Chụp / tải lên / xoá dùng đúng form chung và API hồ sơ
   khuôn mặt (V62) của màn Check-in: một hồ sơ cho mỗi khách, ảnh đẩy xuống máy cửa và webcam quầy. */
interface Props {
  customerId: string;
  hoTen: string;
  maHoiVien: string;
  locationId: string;
}

export function FaceIdPanel({ customerId, hoTen, maHoiVien, locationId }: Props) {
  const t = useT();
  const [mo, setMo] = useState(false);
  const hoSo = useHoSo({ khachId: customerId, doiTuong: 'hoi-vien' });
  const hienCo = hoSo.data?.find((h) => h.trangThai === 'active');

  return (
    <div className="space-y-2">
      <p className="text-sm font-medium text-ink">{t('hoiVien.faceId.tieuDe')}</p>
      <div className="flex items-center gap-3">
        <AnhHoSo hoSoId={hienCo?.id ?? ''} co={!!hienCo} />
        <div className="min-w-0 flex-1 text-sm">
          {hienCo ? (
            <>
              <Pill tone="ok">{t('hoiVien.faceId.daCo', { so: hienCo.soAnh })}</Pill>
              <div className="mt-0.5 text-xs text-muted">{t('hoiVien.faceId.dongYLuc', { luc: fmtDateTime(hienCo.dongYLuc) })}</div>
            </>
          ) : (
            <span className="text-muted">{t('hoiVien.faceId.chuaCo')}</span>
          )}
        </div>
        <Button size="sm" variant="ghost" onClick={() => setMo(true)}>
          <ScanFace className="h-4 w-4" aria-hidden />
          {t(hienCo ? 'hoiVien.faceId.capNhat' : 'hoiVien.faceId.dangKy')}
        </Button>
      </div>
      {mo ? (
        <HopThoai open onOpenChange={setMo} title={t('khuonMat.dangKyMat')} description={t('khuonMat.hs.hopMoTa')} size="lg">
          <FormDangKyKhuonMat
            nguoi={{ loai: 'khach', id: customerId, ten: hoTen, phu: maHoiVien }}
            locationId={locationId}
            onCaptured={() => setMo(false)}
          />
        </HopThoai>
      ) : null}
    </div>
  );
}
