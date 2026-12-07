'use client';

import { useMemo, useState } from 'react';
import { Settings2 } from 'lucide-react';
import { useSession } from '@/components/auth/SessionProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { Button, Card, FormField, HopThoai, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { hasMinRole } from '@/lib/auth/permissions';
import { fmtDateTime } from '@/lib/format';
import { cn } from '@/lib/utils';
import { ChiaBaiModal } from '../components/ChiaBaiModal';
import { nguoiPhuTrachCua } from '../flow';
import { LeadDetailDrawer } from '../components/LeadDetailDrawer';
import { StagePill } from '../components/NhanLead';
import { useDanhMucLead } from '../hooks/useLead';
import { TheDem, VanHanhDau, khoangPhut } from './chung';
import { useBangSla, useDatNguongSla } from './hooks';
import { LOAI_SLA, type CanhBaoSla, type LoaiSla, type NguongSla } from './types';

/* (13) Bảng cảnh báo SLA lead quá hạn.

   Năm loại vi phạm (backend LeadVanHanhService.sla): chưa giao sale, chưa liên hệ lần
   đầu, quá hạn chăm sóc, lịch hẹn đã qua chưa cập nhật, buổi tập thử chưa ghi kết quả.
   Ngưỡng lấy từ notification_rules theo CLB (không có thì mặc định); Quản lý trở lên
   chỉnh được ngay trên màn. Bấm một dòng mở chi tiết lead để xử lý. */

type Loc = LoaiSla | 'tat-ca';

export function SlaScreen() {
  const t = useT();
  const user = useSession();
  const { current: scope, options: locations } = useLocationScope();
  const locationId = scope === ALL_LOCATIONS ? undefined : scope;
  const q = useBangSla({ locationId });
  const danhMuc = useDanhMucLead(locationId);

  const [loc, setLoc] = useState<Loc>('tat-ca');
  const [chiNang, setChiNang] = useState(false);
  const [search, setSearch] = useState('');
  const [activeId, setActiveId] = useState<string | null>(null);
  const [moCauHinh, setMoCauHinh] = useState(false);
  /* Giao sale ngay từ cảnh báo "chưa giao": cùng hộp chia bài của màn Lead. */
  const [chiaBai, setChiaBai] = useState<{ ids: string[]; saleHienTai?: string; khoa: number } | null>(null);

  const nguong = useMemo(() => {
    const m = new Map<LoaiSla, NguongSla>();
    q.data?.nguong.forEach((n) => m.set(n.loai, n));
    return m;
  }, [q.data]);

  const items = useMemo(() => {
    const s = search.trim().toLowerCase();
    return (q.data?.items ?? []).filter(
      (i) =>
        (loc === 'tat-ca' || i.loai === loc) &&
        (!chiNang || i.mucDo === 'critical') &&
        (!s ||
          i.khachTen.toLowerCase().includes(s) ||
          (i.soDienThoai ?? '').includes(s) ||
          (i.saleTen ?? '').toLowerCase().includes(s)),
    );
  }, [q.data, loc, chiNang, search]);

  const tong = LOAI_SLA.reduce((a, k) => a + (q.data?.demTheoLoai[k] ?? 0), 0);
  const quanLy = hasMinRole(user, 'manager');
  const tenPhamVi = locationId ? locations.find((l) => l.id === locationId)?.name ?? '' : t('vanHanh.sla.chung');

  return (
    <div className="space-y-4">
      <VanHanhDau
        tieuDe={t('vanHanh.sla.tieuDe')}
        moTa={t('vanHanh.sla.moTa')}
        phai={
          quanLy ? (
            <Button variant="ghost" size="sm" onClick={() => setMoCauHinh(true)} disabled={!q.data}>
              <Settings2 className="h-4 w-4" aria-hidden />
              {t('vanHanh.sla.cauHinh')}
            </Button>
          ) : null
        }
      />

      <div className="grid grid-cols-2 gap-2 sm:grid-cols-3 xl:grid-cols-6">
        <TheDem
          nhan={t('vanHanh.sla.tatCa')}
          so={q.data ? tong : undefined}
          tone="bad"
          goiY={q.data ? t('vanHanh.sla.nghiemTrong', { so: q.data.nghiemTrong }) : undefined}
          chon={loc === 'tat-ca'}
          onClick={() => setLoc('tat-ca')}
        />
        {LOAI_SLA.map((k) => {
          const n = nguong.get(k);
          return (
            <TheDem
              key={k}
              nhan={t(`vanHanh.sla.loai.${k}`)}
              so={q.data?.demTheoLoai[k]}
              tone="warn"
              goiY={n ? t(n.macDinh ? 'vanHanh.sla.nguongMacDinh' : 'vanHanh.sla.nguong', { phut: n.phut }) : undefined}
              chon={loc === k}
              onClick={() => setLoc(k)}
            />
          );
        })}
      </div>

      <div className="flex flex-wrap items-center gap-2">
        <input
          type="search"
          className="field h-9 w-full max-w-xs py-1.5 text-sm"
          placeholder={t('vanHanh.sla.timKiem')}
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
        <label className="inline-flex items-center gap-2 text-sm text-ink">
          <input type="checkbox" checked={chiNang} onChange={(e) => setChiNang(e.target.checked)} />
          {t('vanHanh.sla.chiNghiemTrong')}
        </label>
        {q.data?.biCat ? <span className="text-xs text-warn">{t('vanHanh.sla.biCat')}</span> : null}
      </div>

      <Card className="p-0">
        <QueryState
          isLoading={q.isLoading}
          isError={q.isError}
          error={q.error}
          onRetry={() => void q.refetch()}
          isEmpty={items.length === 0}
          emptyText={t(tong === 0 ? 'vanHanh.sla.khongCo' : 'vanHanh.khongKhop')}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('vanHanh.sla.cot.mucDo')}</Th>
                <Th tieuDeThe>{t('vanHanh.cot.khach')}</Th>
                <Th>{t('vanHanh.sla.cot.viPham')}</Th>
                <Th>{t('vanHanh.cot.sale')}</Th>
                {!locationId ? <Th>{t('vanHanh.cot.clb')}</Th> : null}
                <Th>{t('vanHanh.sla.cot.han')}</Th>
                <Th align="right">{t('vanHanh.sla.cot.qua')}</Th>
              </tr>
            </thead>
            <tbody>
              {items.map((i) => (
                <DongSla key={`${i.loai}-${i.leadId}`} i={i} hienClb={!locationId} onOpen={setActiveId} />
              ))}
            </tbody>
          </Table>
        </QueryState>
      </Card>

      <LeadDetailDrawer
        leadId={activeId}
        onClose={() => setActiveId(null)}
        danhMuc={danhMuc.data}
        onGiaoSale={quanLy ? (id, saleHienTai) => setChiaBai({ ids: [id], saleHienTai, khoa: Date.now() }) : undefined}
        onMoLead={setActiveId}
      />

      {chiaBai ? (
        <ChiaBaiModal
          key={chiaBai.khoa}
          open
          onOpenChange={(o) => {
            if (!o) setChiaBai(null);
          }}
          leadIds={chiaBai.ids}
          saleHienTai={chiaBai.saleHienTai}
          nguoiNhan={nguoiPhuTrachCua(danhMuc.data)}
          onDone={() => undefined}
        />
      ) : null}

      {moCauHinh && q.data ? (
        <CauHinhNguong
          nguong={q.data.nguong}
          locationId={locationId}
          tenPhamVi={tenPhamVi}
          onClose={() => setMoCauHinh(false)}
        />
      ) : null}
    </div>
  );
}

function DongSla({ i, hienClb, onOpen }: { i: CanhBaoSla; hienClb: boolean; onOpen: (id: string) => void }) {
  const t = useT();
  return (
    <tr className="cursor-pointer hover:bg-brand-tint" onClick={() => onOpen(i.leadId)}>
      <Td>
        <Pill tone={i.mucDo === 'critical' ? 'bad' : 'warn'}>{t(`vanHanh.sla.mucDo.${i.mucDo}`)}</Pill>
      </Td>
      <Td>
        <div className="font-medium text-ink">{i.khachTen}</div>
        <div className="flex items-center gap-2 text-xs text-muted">
          <span className="tabular-nums">{i.soDienThoai ?? '—'}</span>
          <StagePill stage={i.stage} />
        </div>
      </Td>
      <Td>
        <div className="text-sm text-ink">{t(`vanHanh.sla.loai.${i.loai}`)}</div>
        {i.nguonTen ? <div className="text-xs text-muted">{i.nguonTen}</div> : null}
      </Td>
      <Td className={cn(!i.saleTen && 'text-muted')}>{i.saleTen ?? t('vanHanh.chuaGiao')}</Td>
      {hienClb ? <Td className="text-sm">{i.locationTen ?? '—'}</Td> : null}
      <Td className="whitespace-nowrap text-sm tabular-nums">{fmtDateTime(i.hanLuc)}</Td>
      <Td align="right" className={cn('whitespace-nowrap font-semibold', i.mucDo === 'critical' ? 'text-bad' : 'text-warn')}>
        {khoangPhut(i.quaPhut, t)}
      </Td>
    </tr>
  );
}

/** Đặt ngưỡng cho CLB đang chọn (hoặc chung khi xem mọi CLB). Ô trống / 0 = bỏ cấu hình. */
function CauHinhNguong({
  nguong,
  locationId,
  tenPhamVi,
  onClose,
}: {
  nguong: NguongSla[];
  locationId?: string;
  tenPhamVi: string;
  onClose: () => void;
}) {
  const t = useT();
  const dat = useDatNguongSla();
  /* Ô chỉ điền sẵn khi quy tắc thuộc ĐÚNG phạm vi đang sửa; ngưỡng thừa hưởng từ quy tắc
     chung (hoặc mặc định) hiện ở gợi ý để người dùng biết bỏ trống thì áp ngưỡng nào. */
  const [gt, setGt] = useState<Record<LoaiSla, string>>(() => {
    const out = {} as Record<LoaiSla, string>;
    for (const n of nguong) {
      const cuaPhamVi = !n.macDinh && (n.locationId ?? undefined) === locationId;
      out[n.loai] = cuaPhamVi ? String(n.phut) : '';
    }
    return out;
  });
  const [dangLuu, setDangLuu] = useState(false);

  async function luu() {
    setDangLuu(true);
    try {
      for (const n of nguong) {
        const cu = !n.macDinh && (n.locationId ?? undefined) === locationId ? n.phut : null;
        const raw = gt[n.loai].trim();
        const moi = raw === '' ? null : Number(raw);
        if (moi !== null && (!Number.isInteger(moi) || moi < 0)) continue;
        if ((moi || null) === cu) continue;
        await dat.mutateAsync({ loai: n.loai, locationId, phut: moi });
      }
      onClose();
    } catch {
      /* lỗi đã báo qua toast (useBaoLoiGhi) */
    } finally {
      setDangLuu(false);
    }
  }

  return (
    <HopThoai
      open
      onOpenChange={(o) => (!o ? onClose() : undefined)}
      title={t('vanHanh.sla.cauHinh')}
      description={t('vanHanh.sla.cauHinhMoTa', { pham: tenPhamVi })}
    >
      <form
        className="space-y-3"
        onSubmit={(e) => {
          e.preventDefault();
          void luu();
        }}
      >
        {nguong.map((n) => (
          <FormField
            key={n.loai}
            label={t(`vanHanh.sla.loai.${n.loai}`)}
            htmlFor={`ng-${n.loai}`}
            hint={t('vanHanh.sla.goiYNguong', { phut: n.phutMacDinh })}
          >
            <div className="flex items-center gap-2">
              <input
                id={`ng-${n.loai}`}
                type="number"
                min={0}
                max={43200}
                step={5}
                className="field w-32 text-sm"
                value={gt[n.loai]}
                placeholder={String(!n.macDinh && (n.locationId ?? undefined) === locationId ? n.phutMacDinh : n.phut)}
                onChange={(e) => setGt((g) => ({ ...g, [n.loai]: e.target.value }))}
              />
              <span className="text-sm text-muted">{t('vanHanh.donViPhut')}</span>
            </div>
          </FormField>
        ))}
        <div className="flex justify-end gap-2 pt-2">
          <Button type="button" variant="ghost" onClick={onClose}>
            {t('vanHanh.huy')}
          </Button>
          <Button type="submit" disabled={dangLuu}>
            {t('vanHanh.luu')}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}
