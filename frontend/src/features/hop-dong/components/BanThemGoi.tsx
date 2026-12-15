'use client';

import { useState } from 'react';
import { useRouter } from 'next/navigation';
import { Plus } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, Drawer } from '@/components/ui';
import { ApiError } from '@/lib/api';
import { coQuyenBatKy } from '@/lib/auth/capabilities';
import { useDanhMucLead } from '@/features/lead/hooks/useLead';
import { hrefHopDong } from '../duongDan';
import { useCreateHopDong } from '../hooks/useHopDongMutations';
import { useKhuyenMaiDangChay } from '../hooks/useNguonChon';
import { HopDongForm } from './HopDongForm';
import { nguoiTuVanTuDanhMuc } from './SaleBanChon';

/* "Bán thêm gói" (sổ lỗi 14/12): an existing customer / member buys another package (e.g. a PT package on top
   of the membership) without going through a lead. Same form and same POST /v1/contracts as the Lead screen,
   with the customer fixed; the backend still attaches the order to the customer's open lead if there is one.
   The saved quote opens on the Contracts screen to continue issue → sign → collect. */

const QUYEN_TAO = ['CONTRACT_CREATE', 'ORDER_CREATE'] as const;

function khoaPhien(): string {
  return globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

interface Props {
  khach: { id: string; hoTen: string; soDienThoai?: string | null };
  /** Customer's club; empty = the club picked in the top bar. */
  locationId?: string;
}

export function BanThemGoi({ khach, locationId }: Props) {
  const t = useT();
  const user = useSession();
  const [mo, setMo] = useState(false);
  const [phien, setPhien] = useState(khoaPhien);
  const [chuaLuu, setChuaLuu] = useState(false);

  if (!QUYEN_TAO.some((q) => coQuyenBatKy(user, q))) return null;

  return (
    <>
      <Button
        size="sm"
        onClick={() => {
          setPhien(khoaPhien());
          setMo(true);
        }}
      >
        <Plus className="h-4 w-4" aria-hidden />
        {t('hopDong.banThem.nut')}
      </Button>
      <Drawer
        open={mo}
        onOpenChange={setMo}
        title={t('hopDong.banThem.tieuDe', { ten: khach.hoTen })}
        size="lg"
        chuaLuu={chuaLuu}
      >
        {mo ? (
          <BanThemForm
            khach={khach}
            locationId={locationId}
            phien={phien}
            onChuaLuu={setChuaLuu}
            onHuy={() => setMo(false)}
          />
        ) : null}
      </Drawer>
    </>
  );
}

function BanThemForm({
  khach,
  locationId,
  phien,
  onChuaLuu,
  onHuy,
}: Props & { phien: string; onChuaLuu: (v: boolean) => void; onHuy: () => void }) {
  const router = useRouter();
  const { current, options } = useLocationScope();
  const clb = locationId ?? (current !== ALL_LOCATIONS ? current : undefined);
  const danhMuc = useDanhMucLead(clb);
  const khuyenMai = useKhuyenMaiDangChay(true);
  const tao = useCreateHopDong();

  return (
    <HopDongForm
      hoiVienSearch=""
      onHoiVienSearchChange={() => {}}
      khachHangOptions={[]}
      khachCoDinh={{ id: khach.id, hoTen: khach.hoTen, soDienThoai: khach.soDienThoai ?? null }}
      khuyenMai={khuyenMai.data ?? []}
      locations={options}
      locationMacDinh={clb}
      saleOptions={nguoiTuVanTuDanhMuc(danhMuc.data)}
      fieldErrors={tao.error instanceof ApiError ? tao.error.fieldErrors : undefined}
      loiLuu={tao.error}
      submitting={tao.isPending}
      onChuaLuu={onChuaLuu}
      onSubmit={(input) => {
        tao.reset();
        tao.mutate({ input, phien }, { onSuccess: (hd) => router.push(hrefHopDong(hd.id)) });
      }}
      onCancel={onHuy}
    />
  );
}
