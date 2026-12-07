'use client';

import { useMemo, useRef, useState } from 'react';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { Link2, Link2Off, Plus, RefreshCw, ScanFace, Search, Settings2, Upload, Wifi, WifiOff, X } from 'lucide-react';
import { Button, Card, ConfirmDialog, FormField, HopThoai, NgayInput, NhomChon, Pagination, Pill, QueryState, Table, Td, Th, ThanhTab, toast, VungNhap } from '@/components/ui';
import type { PillProps } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useSession } from '@/components/auth/SessionProvider';
import { coQuyenBatKy, coQuyenTaiClb } from '@/lib/auth/capabilities';
import { fmtDateTime } from '@/lib/format';
import { cn } from '@/lib/utils';
import {
  useBoGhep,
  useDangKy,
  useDayHoSo,
  useGhep,
  useHoSo,
  useHuyDangKy,
  useLuuThietBi,
  useNguoiTrenMay,
  useSuKien,
  useThietBi,
  useUngVien,
  useXuLyLai,
} from './hooks';
import {
  DEVICE_MODELS,
  TRANG_THAI_SU_KIEN,
  type DoiTuongKhuonMat,
  type LoaiNguoiLoc,
  type HoSoKhuonMat,
  type LenhDangKy,
  type LocSuKien,
  type MucDichMay,
  type NguoiTrenMay,
  type SuKien,
  type ThietBi,
  type TrangThaiDangKy,
  type TrangThaiSuKien,
} from './types';
import { AnhHoSo, HopDangKyKhuonMat, TrangThaiTrenMay, type NguoiDangKy } from './DangKyKhuonMatChung';

/* Máy chấm công khuôn mặt (Dahahi DAH1017 → face-bridge → CRM, V60).

   Máy tự mở cửa khi nhận ra người trong danh sách trắng; CRM nhận sự kiện SAU đó qua webhook và:
   hội viên → ghi lượt vào cửa theo luật check-in quầy; nhân viên → chấm công (lần đầu trong ngày là
   giờ vào, lần sau là giờ ra). MỌI sự kiện nằm trong nhật ký, kể cả chưa ghép người / bị từ chối.

   Máy phục vụ HAI việc nên màn tách theo người dùng (chốt 17/11/2026):
     · Hội viên → Check-in: tab Đăng ký khuôn mặt + Nhật ký vào cửa (HoSoKhuonMatTab / NhatKyKhuonMat
       với đối tượng hội viên — lễ tân có CHECKIN_PERFORM dùng được);
     · Nhân sự → Nhân viên → Chấm công: tab Đăng ký khuôn mặt + Nhật ký chấm công (đối tượng nhân viên);
     · Cài đặt → Máy khuôn mặt (màn này, quyền FACE_DEVICE_MANAGE): Thiết bị · Người trên máy (ghép tay
       người máy nhận ra mà CRM chưa biết là ai) · Nhật ký đầy đủ (mọi loại, gồm lỗi / bị từ chối). */

type Tab = 'may' | 'nguoi' | 'nhat-ky';

const TONE: Record<TrangThaiSuKien, PillProps['tone']> = {
  processed: 'ok',
  denied: 'bad',
  error: 'bad',
  duplicate: 'default',
  unmapped: 'warn',
  stale: 'warn',
  ignored: 'default',
  received: 'default',
};

const homNay = () => new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Ho_Chi_Minh' });

export function ManThietBiKhuonMat() {
  const t = useT();
  const user = useSession();
  const { current } = useLocationScope();
  const locationId = current !== ALL_LOCATIONS ? current : undefined;
  /* Tab trên URL (?tab=) — F5 / gửi đường dẫn giữ đúng tab. */
  const router = useRouter();
  const pathname = usePathname();
  const tabUrl = useSearchParams().get('tab');
  const tab: Tab = tabUrl === 'nguoi' || tabUrl === 'nhat-ky' ? tabUrl : 'may';
  const setTab = (x: Tab) => router.replace(x === 'may' ? pathname : `${pathname}?tab=${x}`, { scroll: false });
  const quanLy = locationId
    ? coQuyenTaiClb(user, 'FACE_DEVICE_MANAGE', locationId)
    : coQuyenBatKy(user, 'FACE_DEVICE_MANAGE');
  const duocGhep = locationId
    ? coQuyenTaiClb(user, 'FACE_PERSON_MAP', locationId) || quanLy
    : coQuyenBatKy(user, 'FACE_PERSON_MAP') || quanLy;

  const tabs: Tab[] = ['may', 'nguoi', 'nhat-ky'];
  return (
    <div className="space-y-4">
      <ThanhTab
        aria-label={t('nav.khuonMat')}
        value={tab}
        onChange={setTab}
        items={tabs.map((x) => ({ id: x, label: t(`khuonMat.tab.${x}`) }))}
      />
      {tab === 'nhat-ky' ? <NhatKy key={locationId ?? 'all'} locationId={locationId} quanLy={quanLy} /> : null}
      {tab === 'nguoi' ? <NguoiTab key={locationId ?? 'all'} locationId={locationId} duocGhep={duocGhep} /> : null}
      {tab === 'may' ? <MayTab key={locationId ?? 'all'} locationId={locationId} quanLy={quanLy} /> : null}
    </div>
  );
}

/* ═══════════════════════════════ Nhật ký ═══════════════════════════════ */

/** Nhật ký sự kiện máy. `loai` cố định → chỉ người loại đó, ẩn ô chọn loại (dùng ở Check-in / Chấm công). */
function NhatKy({ locationId, quanLy, loai }: { locationId?: string; quanLy: boolean; loai?: 'khach' | 'nhan-vien' }) {
  const t = useT();
  const [hoiCu, setHoiCu] = useState<SuKien | null>(null);
  const [loc, setLoc] = useState<LocSuKien>({
    locationId,
    tuNgay: homNay(),
    denNgay: homNay(),
    trangThai: '',
    loaiNguoi: loai ?? '',
    q: '',
    trang: 0,
    kichThuoc: 50,
  });
  const [o, setO] = useState('');
  /* Gõ là lọc, 300ms sau khi dừng gõ (CHUAN_UI §5); đổi chữ tìm thì về trang đầu. */
  const tim = useDebouncedValue(o.trim(), 300);
  if (tim !== loc.q) setLoc((c) => ({ ...c, q: tim, trang: 0 }));
  const khung = useRef<HTMLDivElement>(null);
  const ds = useSuKien(loc);
  const xuLyLai = useXuLyLai();
  const doi = (p: Partial<LocSuKien>) => setLoc((c) => ({ ...c, ...p, trang: p.trang ?? 0 }));
  const dem = ds.data?.demTheoTrangThai ?? {};
  const soTrang = ds.data ? Math.max(1, Math.ceil(ds.data.tong / ds.data.kichThuoc)) : 1;

  const lai = (s: SuKien, boQuaCu: boolean) =>
    xuLyLai.mutate(
      { suKienId: s.id, boQuaCu },
      {
        onSuccess: (kq) => {
          const ra = Object.entries(kq)
            .map(([k, v]) => `${t(`khuonMat.trangThai.${k}`)}: ${v}`)
            .join(', ');
          toast.ok(t('khuonMat.daXuLyLai', { ketQua: ra || '—' }));
        },
      },
    );

  return (
    <Card className="space-y-3">
      <div className="flex flex-wrap items-end gap-2">
        <label className="text-xs text-muted">
          {t('khuonMat.tuNgay')}
          <NgayInput className="field mt-1 h-9 w-36" value={loc.tuNgay ?? ''} onChange={(e) => doi({ tuNgay: e.target.value })} />
        </label>
        <label className="text-xs text-muted">
          {t('khuonMat.denNgay')}
          <NgayInput className="field mt-1 h-9 w-36" value={loc.denNgay ?? ''} onChange={(e) => doi({ denNgay: e.target.value })} />
        </label>
        {loai ? null : (
        <label className="text-xs text-muted">
          {t('khuonMat.loaiNguoi')}
          <select
            className="field mt-1 block h-9 w-auto py-0 text-sm"
            value={loc.loaiNguoi}
            onChange={(e) => doi({ loaiNguoi: e.target.value as LoaiNguoiLoc })}
          >
            {(['', 'khach', 'nhan-vien', 'chua-ghep'] as const).map((x) => (
              <option key={x} value={x}>
                {t(`khuonMat.locNguoi.${x || 'tatCa'}`)}
              </option>
            ))}
          </select>
        </label>
        )}
        <input
          type="search"
          className="field h-9 min-w-48 flex-1"
          value={o}
          onChange={(e) => setO(e.target.value)}
          placeholder={t('khuonMat.timPlaceholder')}
          aria-label={t('khuonMat.timPlaceholder')}
        />
      </div>

      <NhomChon
        aria-label={t('khuonMat.locTrangThai')}
        value={loc.trangThai ?? ''}
        onChange={(v) => doi({ trangThai: v })}
        className="flex-wrap"
        options={[
          { value: '', label: `${t('khuonMat.tatCa')} · ${Object.values(dem).reduce((a, b) => a + (b ?? 0), 0)}` },
          ...TRANG_THAI_SU_KIEN.filter((x) => (dem[x] ?? 0) > 0 || loc.trangThai === x).map((x) => ({
            value: x,
            label: `${t(`khuonMat.trangThai.${x}`)} · ${dem[x] ?? 0}`,
          })),
        ]}
      />

      <QueryState
        isLoading={ds.isLoading}
        isError={ds.isError}
        error={ds.error}
        onRetry={() => void ds.refetch()}
        isEmpty={(ds.data?.items.length ?? 0) === 0}
        emptyText={t('khuonMat.nhatKyTrong')}
      >
        <div ref={khung} className="overflow-x-auto">
          <Table>
            <thead>
              <tr>
                <Th>{t('khuonMat.cot.luc')}</Th>
                <Th>{t('khuonMat.cot.may')}</Th>
                <Th>{t('khuonMat.cot.trenMay')}</Th>
                <Th>{t('khuonMat.cot.nguoi')}</Th>
                <Th>{t('khuonMat.cot.ketQua')}</Th>
                <Th>{t('khuonMat.cot.chiTiet')}</Th>
                <Th />
              </tr>
            </thead>
            <tbody>
              {ds.data?.items.map((s) => (
                <tr key={s.id} className="align-top">
                  <Td className="whitespace-nowrap">
                    {fmtDateTime(s.luc)}
                    {s.guiBu ? <div className="text-xs text-muted">{t('khuonMat.guiBu')}</div> : null}
                  </Td>
                  <Td>
                    <div>{s.thietBi}</div>
                    <div className="text-xs text-muted">{s.clb}</div>
                  </Td>
                  <Td>
                    <div>{s.tenTrenMay ?? '—'}</div>
                    <div className="text-xs text-muted">
                      #{s.maNguoiTrenMay ?? '—'}
                      {s.tuongDong != null ? ` · ${s.tuongDong}%` : ''}
                    </div>
                  </Td>
                  <Td>
                    {s.loaiNguoi === 'customer' ? (
                      <>
                        <div>{s.khachTen}</div>
                        <div className="text-xs text-muted">
                          {t('khuonMat.hoiVien')} · {s.khachMa}
                        </div>
                      </>
                    ) : s.loaiNguoi === 'employee' ? (
                      <>
                        <div>{s.nhanVienTen}</div>
                        <div className="text-xs text-muted">
                          {t('khuonMat.nhanVien')} · {s.nhanVienMa}
                        </div>
                      </>
                    ) : (
                      <span className="text-muted">—</span>
                    )}
                  </Td>
                  <Td className="whitespace-nowrap">
                    <Pill tone={TONE[s.trangThai]}>{t(`khuonMat.trangThai.${s.trangThai}`)}</Pill>
                  </Td>
                  <Td className="max-w-md text-xs">
                    {s.chamCong ? <div>{t(`khuonMat.chamCong.${s.chamCong}`)}</div> : null}
                    {s.luotVaoId && s.trangThai === 'processed' ? <div>{t('khuonMat.daGhiLuot')}</div> : null}
                    {s.maLyDo ? <div className="font-mono">{s.maLyDo}</div> : null}
                    {s.loi ? <div className="text-muted">{s.loi}</div> : null}
                  </Td>
                  <Td className="whitespace-nowrap">
                    {quanLy && (s.trangThai === 'error' || s.trangThai === 'unmapped') ? (
                      <Button size="sm" variant="ghost" disabled={xuLyLai.isPending} onClick={() => lai(s, false)}>
                        <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                        {t('khuonMat.xuLyLai')}
                      </Button>
                    ) : null}
                    {quanLy && s.trangThai === 'stale' ? (
                      <Button
                        size="sm"
                        variant="ghost"
                        disabled={xuLyLai.isPending}
                        onClick={() => setHoiCu(s)}
                      >
                        <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                        {t('khuonMat.ghiLuotCu')}
                      </Button>
                    ) : null}
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </div>
        <Pagination
          page={(loc.trang ?? 0) + 1}
          pageCount={soTrang}
          onPageChange={(p) => doi({ trang: p - 1 })}
          tongSo={ds.data?.tong}
          kichThuoc={loc.kichThuoc}
          onKichThuoc={(n) => doi({ kichThuoc: n })}
          cuonToi={khung}
        />
      </QueryState>
      <ConfirmDialog
        open={hoiCu !== null}
        onOpenChange={(o) => !o && setHoiCu(null)}
        title={t('khuonMat.ghiLuotCu')}
        description={t('khuonMat.xacNhanSuKienCu')}
        pending={xuLyLai.isPending}
        onConfirm={() => {
          if (hoiCu) lai(hoiCu, true);
          setHoiCu(null);
        }}
      />
    </Card>
  );
}

/** Nhật ký máy khuôn mặt cho một loại người — tự lấy CLB đang chọn và quyền xử lý lại. */
export function NhatKyKhuonMat({ loai }: { loai: 'khach' | 'nhan-vien' }) {
  const user = useSession();
  const { current } = useLocationScope();
  const locationId = current !== ALL_LOCATIONS ? current : undefined;
  const quanLy = locationId
    ? coQuyenTaiClb(user, 'FACE_DEVICE_MANAGE', locationId)
    : coQuyenBatKy(user, 'FACE_DEVICE_MANAGE');
  return <NhatKy key={`${locationId ?? 'all'}-${loai}`} locationId={locationId} quanLy={quanLy} loai={loai} />;
}

/** Hồ sơ khuôn mặt (đăng ký mặt) cho một loại người — tự lấy CLB đang chọn và quyền đăng ký. */
export function HoSoKhuonMatTab({ doiTuong }: { doiTuong: DoiTuongKhuonMat }) {
  const user = useSession();
  const { current } = useLocationScope();
  const locationId = current !== ALL_LOCATIONS ? current : undefined;
  /* Hội viên: lễ tân (CHECKIN_PERFORM) cũng đăng ký được — backend kiểm cùng điều kiện (clbHoiVien). */
  const ma = doiTuong === 'hoi-vien'
    ? ['FACE_PERSON_MAP', 'FACE_DEVICE_MANAGE', 'CHECKIN_PERFORM']
    : ['FACE_PERSON_MAP', 'FACE_DEVICE_MANAGE'];
  const duocGhep = ma.some((q) => (locationId ? coQuyenTaiClb(user, q, locationId) : coQuyenBatKy(user, q)));
  return <HoSoTab key={`${locationId ?? 'all'}-${doiTuong}`} locationId={locationId} duocGhep={duocGhep} doiTuong={doiTuong} />;
}

/* ═══════════════════════════════ Người trên máy ═══════════════════════════════ */

function NguoiTab({ locationId, duocGhep }: { locationId?: string; duocGhep: boolean }) {
  const t = useT();
  const [chiChuaGhep, setChiChuaGhep] = useState(true);
  const ds = useNguoiTrenMay(locationId, chiChuaGhep);
  const [dangGhep, setDangGhep] = useState<NguoiTrenMay | null>(null);
  const boGhep = useBoGhep();
  const [hoiBoGhep, setHoiBoGhep] = useState<NguoiTrenMay | null>(null);

  return (
    <Card className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-sm text-muted">{t('khuonMat.nguoiMoTa')}</p>
        <label className="flex items-center gap-2 text-sm">
          <input type="checkbox" checked={chiChuaGhep} onChange={(e) => setChiChuaGhep(e.target.checked)} />
          {t('khuonMat.chiChuaGhep')}
        </label>
      </div>
      <QueryState
        isLoading={ds.isLoading}
        isError={ds.isError}
        error={ds.error}
        onRetry={() => void ds.refetch()}
        isEmpty={(ds.data?.length ?? 0) === 0}
        emptyText={chiChuaGhep ? t('khuonMat.khongAiChuaGhep') : t('khuonMat.chuaThayAi')}
      >
        <div className="overflow-x-auto">
          <Table>
            <thead>
              <tr>
                <Th>{t('khuonMat.cot.trenMay')}</Th>
                <Th>{t('khuonMat.cot.may')}</Th>
                <Th align="right">{t('khuonMat.cot.soLan')}</Th>
                <Th>{t('khuonMat.cot.lanCuoi')}</Th>
                <Th>{t('khuonMat.cot.ghepVoi')}</Th>
                <Th />
              </tr>
            </thead>
            <tbody>
              {ds.data?.map((n) => (
                <tr key={`${n.thietBiId}:${n.maNguoiTrenMay}`}>
                  <Td>
                    <div>{n.tenTrenMay ?? '—'}</div>
                    <div className="text-xs text-muted">
                      #{n.maNguoiTrenMay}
                      {n.customId ? ` · customId ${n.customId}` : ''}
                    </div>
                  </Td>
                  <Td>{n.thietBi}</Td>
                  <Td align="right">
                    {n.soSuKien}
                    {n.soChuaXuLy > 0 ? (
                      <div className="text-xs text-warn">{t('khuonMat.soChoXuLy', { so: n.soChuaXuLy })}</div>
                    ) : null}
                  </Td>
                  <Td className="whitespace-nowrap">{fmtDateTime(n.lanCuoi)}</Td>
                  <Td>
                    {n.loaiNguoi ? (
                      <>
                        <div>{n.loaiNguoi === 'khach' ? n.khachTen : n.nhanVienTen}</div>
                        <div className="text-xs text-muted">
                          {n.loaiNguoi === 'khach' ? t('khuonMat.hoiVien') : t('khuonMat.nhanVien')} ·{' '}
                          {n.loaiNguoi === 'khach' ? n.khachMa : n.nhanVienMa} ·{' '}
                          {t(`khuonMat.cachGhep.${n.cachGhep ?? 'manual'}`)}
                        </div>
                      </>
                    ) : (
                      <Pill tone="warn">{t('khuonMat.chuaGhep')}</Pill>
                    )}
                  </Td>
                  <Td className="whitespace-nowrap">
                    {duocGhep ? (
                      <div className="flex gap-1">
                        <Button size="sm" variant="ghost" onClick={() => setDangGhep(n)}>
                          <Link2 className="h-3.5 w-3.5" aria-hidden />
                          {n.loaiNguoi ? t('khuonMat.doiGhep') : t('khuonMat.ghep')}
                        </Button>
                        {n.loaiNguoi ? (
                          <Button
                            size="icon"
                            variant="ghost"
                            aria-label={t('khuonMat.xacNhanBoGhep')}
                            disabled={boGhep.isPending}
                            onClick={() => setHoiBoGhep(n)}
                          >
                            <Link2Off className="h-3.5 w-3.5" aria-hidden />
                          </Button>
                        ) : null}
                      </div>
                    ) : null}
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </div>
      </QueryState>
      {dangGhep ? <HopGhep nguoi={dangGhep} locationId={locationId} onDong={() => setDangGhep(null)} /> : null}
      <ConfirmDialog
        open={hoiBoGhep !== null}
        onOpenChange={(o) => !o && setHoiBoGhep(null)}
        title={t('khuonMat.xacNhanBoGhep')}
        description={hoiBoGhep ? `${hoiBoGhep.tenTrenMay ?? ''} #${hoiBoGhep.maNguoiTrenMay}` : undefined}
        danger
        pending={boGhep.isPending}
        onConfirm={() => {
          if (hoiBoGhep) boGhep.mutate({ thietBiId: hoiBoGhep.thietBiId, maNguoiTrenMay: hoiBoGhep.maNguoiTrenMay });
          setHoiBoGhep(null);
        }}
      />
    </Card>
  );
}

function HopGhep({ nguoi, locationId, onDong }: { nguoi: NguoiTrenMay; locationId?: string; onDong: () => void }) {
  const t = useT();
  const [q, setQ] = useState(nguoi.customId ?? '');
  const uv = useUngVien(q, locationId);
  const ghep = useGhep();

  return (
    <HopThoai
      open
      onOpenChange={(o) => !o && onDong()}
      title={t('khuonMat.ghepTieuDe', { ten: nguoi.tenTrenMay ?? nguoi.maNguoiTrenMay })}
      description={t('khuonMat.ghepMoTa')}
      size="lg"
      focusODau
    >
      <div className="space-y-3">
        <input
          autoFocus
          className="field w-full"
          value={q}
          onChange={(e) => setQ(e.target.value)}
          placeholder={t('khuonMat.timUngVien')}
          aria-label={t('khuonMat.timUngVien')}
        />
        <QueryState
          isLoading={uv.isLoading && q.trim().length >= 2}
          isError={uv.isError}
          error={uv.error}
          isEmpty={q.trim().length >= 2 && (uv.data?.length ?? 0) === 0}
          emptyText={t('khuonMat.khongThayUngVien')}
        >
          <ul className="divide-y divide-line">
            {uv.data?.map((x) => (
              <li key={`${x.loai}:${x.id}`} className="flex items-center justify-between gap-2 py-2">
                <div>
                  <div className="text-sm font-medium">{x.ten}</div>
                  <div className="text-xs text-muted">
                    {x.loai === 'khach' ? t('khuonMat.hoiVien') : t('khuonMat.nhanVien')} · {x.ma}
                    {x.phu ? ` · ${x.phu}` : ''}
                  </div>
                </div>
                <Button
                  size="sm"
                  disabled={ghep.isPending}
                  onClick={() =>
                    ghep.mutate(
                      {
                        thietBiId: nguoi.thietBiId,
                        maNguoiTrenMay: nguoi.maNguoiTrenMay,
                        khachId: x.loai === 'khach' ? x.id : undefined,
                        nhanVienId: x.loai === 'nhan-vien' ? x.id : undefined,
                      },
                      {
                        onSuccess: (kq) => {
                          const ra = Object.entries(kq.ketQuaXuLyLai)
                            .map(([k, v]) => `${t(`khuonMat.trangThai.${k}`)}: ${v}`)
                            .join(', ');
                          toast.ok(
                            kq.soXuLyLai > 0
                              ? t('khuonMat.daGhepXuLyLai', { so: kq.soXuLyLai, ketQua: ra })
                              : t('khuonMat.daGhep'),
                          );
                          onDong();
                        },
                      },
                    )
                  }
                >
                  {t('khuonMat.chon')}
                </Button>
              </li>
            ))}
          </ul>
        </QueryState>
      </div>
    </HopThoai>
  );
}

/* ═══════════════════════════════ Hồ sơ khuôn mặt (V61 + V62) ═══════════════════════════════ */

const TONE_DK: Record<TrangThaiDangKy, PillProps['tone']> = {
  pending: 'warn',
  sent: 'warn',
  done: 'ok',
  failed: 'bad',
  cancelled: 'default',
};

function HoSoTab({ locationId, duocGhep, doiTuong }: { locationId?: string; duocGhep: boolean; doiTuong?: DoiTuongKhuonMat }) {
  const t = useT();
  const [o, setO] = useState('');
  const [q, setQ] = useState('');
  const ds = useHoSo({ locationId, q, doiTuong });
  const [mo, setMo] = useState<NguoiDangKy | 'moi' | null>(null);

  return (
    <div className="space-y-4">
      <Card className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <p className="max-w-3xl text-sm text-muted">{t('khuonMat.hs.moTa')}</p>
          {duocGhep ? (
            <Button size="sm" onClick={() => setMo('moi')}>
              <ScanFace className="h-4 w-4" aria-hidden />
              {t('khuonMat.dangKyMat')}
            </Button>
          ) : null}
        </div>
        <form
          className="flex items-end gap-2"
          onSubmit={(e) => {
            e.preventDefault();
            setQ(o);
          }}
        >
          <input
            className="field h-9 min-w-48 flex-1"
            value={o}
            onChange={(e) => setO(e.target.value)}
            placeholder={t('khuonMat.hs.tim')}
            aria-label={t('khuonMat.hs.tim')}
          />
          <Button type="submit" variant="ghost" size="sm" className="h-9">
            <Search className="h-4 w-4" aria-hidden />
            {t('khuonMat.tim')}
          </Button>
        </form>
        <QueryState
          isLoading={ds.isLoading}
          isError={ds.isError}
          error={ds.error}
          onRetry={() => void ds.refetch()}
          isEmpty={(ds.data?.length ?? 0) === 0}
          emptyText={t('khuonMat.hs.chuaCo')}
        >
          <div className="overflow-x-auto">
            <Table>
              <thead>
                <tr>
                  <Th />
                  <Th>{t('khuonMat.cot.nguoi')}</Th>
                  <Th>{t('khuonMat.hs.cotDongY')}</Th>
                  <Th>{t('khuonMat.hs.cotTrenMay')}</Th>
                  <Th />
                </tr>
              </thead>
              <tbody>
                {ds.data?.map((h: HoSoKhuonMat) => (
                  <tr key={h.id} className="align-top">
                    <Td>
                      <AnhHoSo hoSoId={h.id} co={h.trangThai === 'active' && h.soAnh > 0} />
                    </Td>
                    <Td>
                      <div>{h.ten}</div>
                      <div className="text-xs text-muted">
                        {h.loaiNguoi === 'khach' ? t('khuonMat.hoiVien') : t('khuonMat.nhanVien')} · customId {h.ma}
                      </div>
                    </Td>
                    <Td className="text-xs">
                      {h.trangThai === 'active' ? (
                        <>
                          <div>{fmtDateTime(h.dongYLuc)}</div>
                          <div className="text-muted">
                            {h.nguoiGhiDongY} · {t('khuonMat.hs.soAnh', { so: h.soAnh })}
                          </div>
                        </>
                      ) : (
                        <Pill>{t('khuonMat.hs.daRutLuc', { luc: fmtDateTime(h.rutLuc) })}</Pill>
                      )}
                    </Td>
                    <Td>
                      <div className="flex flex-wrap gap-1">
                        {h.trenMay.length ? (
                          h.trenMay.map((m) => <TrangThaiTrenMay key={m.thietBiId} m={m} />)
                        ) : (
                          <span className="text-xs text-muted">{t('khuonMat.hs.chuaGuiMay')}</span>
                        )}
                      </div>
                    </Td>
                    <Td className="whitespace-nowrap">
                      {duocGhep ? (
                        <Button
                          size="sm"
                          variant="ghost"
                          onClick={() => setMo({ loai: h.loaiNguoi, id: h.nguoiId, ten: h.ten, ma: h.ma })}
                        >
                          <ScanFace className="h-3.5 w-3.5" aria-hidden />
                          {h.trangThai === 'active' ? t('khuonMat.hs.moHoSo') : t('khuonMat.hs.dangKyLai')}
                        </Button>
                      ) : null}
                    </Td>
                  </tr>
                ))}
              </tbody>
            </Table>
          </div>
        </QueryState>
      </Card>
      <NhatKyLenh locationId={locationId} duocGhep={duocGhep} doiTuong={doiTuong} />
      {mo ? (
        <HopDangKyKhuonMat
          locationId={locationId}
          nguoi={mo === 'moi' ? undefined : mo}
          onDong={() => setMo(null)}
          doiTuong={doiTuong}
        />
      ) : null}
    </div>
  );
}

/** Nhật ký lệnh gửi máy (đăng ký / xoá) — để lần ra lệnh nào máy chưa nhận, máy báo lỗi gì. */
function NhatKyLenh({ locationId, duocGhep, doiTuong }: { locationId?: string; duocGhep: boolean; doiTuong?: DoiTuongKhuonMat }) {
  const t = useT();
  const tatCa = useDangKy(locationId);
  const huy = useHuyDangKy();
  const loai = doiTuong === 'hoi-vien' ? 'khach' : doiTuong === 'nhan-vien' ? 'nhan-vien' : null;
  const ds = { data: tatCa.data?.filter((x) => !loai || x.loaiNguoi === loai) };
  if (!ds.data?.length) return null;
  return (
    <Card className="space-y-3">
      <h3 className="text-sm font-semibold text-ink">{t('khuonMat.hs.nhatKyLenh')}</h3>
      <div className="overflow-x-auto">
        <Table>
          <thead>
            <tr>
              <Th>{t('khuonMat.cot.guiLuc')}</Th>
              <Th>{t('khuonMat.cot.nguoi')}</Th>
              <Th>{t('khuonMat.cot.may')}</Th>
              <Th>{t('khuonMat.cot.ketQua')}</Th>
              <Th>{t('khuonMat.cot.chiTiet')}</Th>
              <Th />
            </tr>
          </thead>
          <tbody>
            {ds.data.map((x: LenhDangKy) => (
              <tr key={x.id} className="align-top">
                <Td className="whitespace-nowrap">
                  {fmtDateTime(x.taoLuc)}
                  <div className="text-xs text-muted">{x.nguoiTao}</div>
                </Td>
                <Td>
                  <div>{x.ten}</div>
                  <div className="text-xs text-muted">
                    {t(`khuonMat.hs.lenh.${x.lenh}`)} · customId {x.customId}
                  </div>
                </Td>
                <Td>
                  <div>{x.thietBi}</div>
                  <div className="text-xs text-muted">{x.clb}</div>
                </Td>
                <Td className="whitespace-nowrap">
                  <Pill tone={TONE_DK[x.trangThai]}>{t(`khuonMat.dangKyTrangThai.${x.trangThai}`)}</Pill>
                </Td>
                <Td className="max-w-md text-xs">
                  {x.maNguoiTrenMay ? <div>{t('khuonMat.personIdTrenMay', { ma: x.maNguoiTrenMay })}</div> : null}
                  {x.trangThai === 'failed' || x.trangThai === 'done' ? (
                    <div className={cn(x.trangThai === 'failed' && 'text-bad')}>
                      {x.maKetQua ? <span className="font-mono">[{x.maKetQua}] </span> : null}
                      {x.maKetQua === '464' && x.lenh === 'upsert_person' ? t('khuonMat.loi464') : x.chiTiet}
                    </div>
                  ) : x.trangThai === 'cancelled' ? (
                    <div className="text-muted">{x.chiTiet}</div>
                  ) : x.soLan > 1 ? (
                    <div className="text-muted">{t('khuonMat.dangGuiLan', { so: x.soLan })}</div>
                  ) : null}
                </Td>
                <Td className="whitespace-nowrap">
                  {duocGhep && x.trangThai === 'pending' ? (
                    <Button size="sm" variant="ghost" disabled={huy.isPending} onClick={() => huy.mutate(x.id)}>
                      <X className="h-3.5 w-3.5" aria-hidden />
                      {t('action.huy')}
                    </Button>
                  ) : null}
                </Td>
              </tr>
            ))}
          </tbody>
        </Table>
      </div>
    </Card>
  );
}

/* ═══════════════════════════════ Thiết bị ═══════════════════════════════ */

function MayTab({ locationId, quanLy }: { locationId?: string; quanLy: boolean }) {
  const t = useT();
  const ds = useThietBi(locationId);
  const day = useDayHoSo();
  const [sua, setSua] = useState<ThietBi | 'moi' | null>(null);
  const [hoiDay, setHoiDay] = useState<ThietBi | null>(null);

  return (
    <Card className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-sm text-muted">{t('khuonMat.mayMoTa')}</p>
        {quanLy ? (
          <Button size="sm" onClick={() => setSua('moi')} disabled={!locationId} title={locationId ? undefined : t('khuonMat.chonClbDeThem')}>
            <Plus className="h-4 w-4" aria-hidden />
            {t('khuonMat.themMay')}
          </Button>
        ) : null}
      </div>
      {quanLy && !locationId ? <p className="text-xs text-muted">{t('khuonMat.chonClbDeThem')}</p> : null}
      <QueryState
        isLoading={ds.isLoading}
        isError={ds.isError}
        error={ds.error}
        onRetry={() => void ds.refetch()}
        isEmpty={(ds.data?.length ?? 0) === 0}
        emptyText={t('khuonMat.chuaCoMay')}
      >
        <div className="overflow-x-auto">
          <Table>
            <thead>
              <tr>
                <Th>{t('khuonMat.cot.may')}</Th>
                <Th>{t('khuonMat.cot.mucDich')}</Th>
                <Th>{t('khuonMat.cot.ketNoi')}</Th>
                <Th>{t('khuonMat.cot.suKienCuoi')}</Th>
                <Th align="right">{t('khuonMat.cot.chuaGhep')}</Th>
                <Th>{t('khuonMat.cot.taiKhoanMay')}</Th>
                <Th />
              </tr>
            </thead>
            <tbody>
              {ds.data?.map((m) => (
                <tr key={m.id}>
                  <Td>
                    <div className="font-medium">{m.ten ?? m.sn}</div>
                    <div className="text-xs text-muted">
                      {(DEVICE_MODELS as readonly string[]).includes(m.model) ? t(`khuonMat.loaiMay.${m.model}`) : m.model} · S/N {m.sn} · {m.clb}
                    </div>
                  </Td>
                  <Td>{t(`khuonMat.mucDich.${m.mucDich}`)}</Td>
                  <Td>
                    {!m.hoatDong ? (
                      <Pill>{t('khuonMat.dangTat')}</Pill>
                    ) : m.online === false ? (
                      <Pill tone="bad">
                        <WifiOff className="mr-1 inline h-3 w-3" aria-hidden />
                        {t('khuonMat.matKetNoi')}
                      </Pill>
                    ) : m.online ? (
                      <Pill tone="ok">
                        <Wifi className="mr-1 inline h-3 w-3" aria-hidden />
                        {t('khuonMat.online')}
                      </Pill>
                    ) : (
                      <Pill>{t('khuonMat.chuaThayTinHieu')}</Pill>
                    )}
                    {m.soLoiHomNay > 0 ? (
                      <div className="mt-1 text-xs text-bad">{t('khuonMat.loiHomNay', { so: m.soLoiHomNay })}</div>
                    ) : null}
                  </Td>
                  <Td className="whitespace-nowrap">{fmtDateTime(m.lanCuoiSuKien)}</Td>
                  <Td align="right">{m.soChuaGhep}</Td>
                  <Td className="font-mono text-xs">{m.taiKhoanHeThong}</Td>
                  <Td>
                    {quanLy ? (
                      <div className="flex gap-1">
                        <Button size="sm" variant="ghost" onClick={() => setSua(m)}>
                          <Settings2 className="h-3.5 w-3.5" aria-hidden />
                          {t('khuonMat.sua')}
                        </Button>
                        <Button
                          size="sm"
                          variant="ghost"
                          disabled={day.isPending || !m.hoatDong}
                          title={t('khuonMat.hs.dayHoSoGoiY')}
                          onClick={() => setHoiDay(m)}
                        >
                          <Upload className="h-3.5 w-3.5" aria-hidden />
                          {t('khuonMat.hs.dayHoSo')}
                        </Button>
                      </div>
                    ) : null}
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </div>
      </QueryState>
      {sua ? <HopMay may={sua === 'moi' ? null : sua} locationId={locationId} onDong={() => setSua(null)} /> : null}
      <ConfirmDialog
        open={hoiDay !== null}
        onOpenChange={(o) => !o && setHoiDay(null)}
        title={t('khuonMat.hs.dayHoSo')}
        description={hoiDay ? t('khuonMat.hs.xacNhanDay', { ten: hoiDay.ten ?? hoiDay.sn }) : undefined}
        confirmLabel={t('khuonMat.hs.dayHoSo')}
        pending={day.isPending}
        onConfirm={() =>
          hoiDay &&
          day.mutate(hoiDay.id, {
            onSuccess: (kq) => {
              setHoiDay(null);
              toast.ok(t('khuonMat.hs.daDay', { so: kq.soLenh }));
            },
          })
        }
      />
    </Card>
  );
}

function HopMay({ may, locationId, onDong }: { may: ThietBi | null; locationId?: string; onDong: () => void }) {
  const t = useT();
  const { options } = useLocationScope();
  const luu = useLuuThietBi();
  const [sn, setSn] = useState(may?.sn ?? '');
  const [ten, setTen] = useState(may?.ten ?? '');
  const [model, setModel] = useState(may?.model ?? 'DAH1017');
  const [clb, setClb] = useState(may?.clbId ?? locationId ?? '');
  const [mucDich, setMucDich] = useState<MucDichMay>(may?.mucDich ?? 'both');
  const [nguong, setNguong] = useState(may?.nguongTuongDong != null ? String(may.nguongTuongDong) : '');
  const [phutCu, setPhutCu] = useState(String(Math.round((may?.giayCu ?? 600) / 60)));
  const [hoatDong, setHoatDong] = useState(may?.hoatDong ?? true);
  const loiNguong = useMemo(() => {
    if (!nguong.trim()) return undefined;
    const n = Number(nguong);
    return Number.isFinite(n) && n >= 0 && n <= 100 ? undefined : t('khuonMat.loiNguong');
  }, [nguong, t]);

  const gui = () => {
    const phut = Math.max(1, Math.min(1440, Number(phutCu) || 10));
    luu.mutate(
      {
        id: may?.id,
        input: {
          sn: may ? undefined : sn.trim(),
          model: (DEVICE_MODELS as readonly string[]).includes(model) ? model : undefined,
          ten: ten.trim() || undefined,
          locationId: clb || undefined,
          mucDich,
          nguongTuongDong: nguong.trim() ? Number(nguong) : null,
          giayCu: phut * 60,
          hoatDong,
        },
      },
      {
        onSuccess: () => {
          toast.ok(may ? t('khuonMat.daLuuMay') : t('khuonMat.daThemMay'));
          onDong();
        },
      },
    );
  };

  return (
    <HopThoai
      open
      onOpenChange={(o) => !o && onDong()}
      title={may ? t('khuonMat.suaMay', { sn: may.sn }) : t('khuonMat.themMay')}
      description={may ? undefined : t('khuonMat.themMayMoTa')}
      focusODau
    >
      <VungNhap>
      <form
        className="space-y-3"
        onSubmit={(e) => {
          e.preventDefault();
          if (!loiNguong) gui();
        }}
      >
        {!may ? (
          <FormField label={t('khuonMat.sn')} htmlFor="km-sn" required hint={t('khuonMat.snGoiY')}>
            <input id="km-sn" className="field w-full" value={sn} onChange={(e) => setSn(e.target.value)} required />
          </FormField>
        ) : null}
        <FormField label={t('khuonMat.cot.loaiMay')} htmlFor="km-model" required>
          <select id="km-model" className="field w-full" value={model} onChange={(e) => setModel(e.target.value)}>
            {!(DEVICE_MODELS as readonly string[]).includes(model) ? <option value={model}>{model}</option> : null}
            {DEVICE_MODELS.map((x) => (
              <option key={x} value={x}>
                {t(`khuonMat.loaiMay.${x}`)}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('khuonMat.tenMay')} htmlFor="km-ten">
          <input id="km-ten" className="field w-full" value={ten} onChange={(e) => setTen(e.target.value)} placeholder={t('khuonMat.tenMayGoiY')} />
        </FormField>
        <FormField label={t('chung.clb')} htmlFor="km-clb" required>
          <select id="km-clb" className="field w-full" value={clb} onChange={(e) => setClb(e.target.value)} required>
            <option value="" disabled>
              —
            </option>
            {options.map((o) => (
              <option key={o.id} value={o.id}>
                {o.name}
              </option>
            ))}
          </select>
        </FormField>
        <FormField label={t('khuonMat.cot.mucDich')} htmlFor="km-md">
          <select id="km-md" className="field w-full" value={mucDich} onChange={(e) => setMucDich(e.target.value as MucDichMay)}>
            {(['both', 'member_checkin', 'staff_attendance'] as const).map((x) => (
              <option key={x} value={x}>
                {t(`khuonMat.mucDich.${x}`)}
              </option>
            ))}
          </select>
        </FormField>
        <div className="grid grid-cols-2 gap-3">
          <FormField label={t('khuonMat.nguong')} htmlFor="km-ng" error={loiNguong} hint={t('khuonMat.nguongGoiY')}>
            <input id="km-ng" className="field w-full" inputMode="decimal" value={nguong} onChange={(e) => setNguong(e.target.value)} />
          </FormField>
          <FormField label={t('khuonMat.phutCu')} htmlFor="km-cu" hint={t('khuonMat.phutCuGoiY')}>
            <input id="km-cu" className="field w-full" inputMode="numeric" value={phutCu} onChange={(e) => setPhutCu(e.target.value)} />
          </FormField>
        </div>
        <label className="flex items-center gap-2 text-sm">
          <input type="checkbox" checked={hoatDong} onChange={(e) => setHoatDong(e.target.checked)} />
          {t('khuonMat.hoatDong')}
        </label>
        <div className="flex justify-end gap-2 pt-2">
          <Button type="button" variant="ghost" onClick={onDong}>
            {t('action.huy')}
          </Button>
          <Button type="submit" disabled={luu.isPending || (!may && !sn.trim()) || !clb}>
            {t('action.luu')}
          </Button>
        </div>
      </form>
      </VungNhap>
    </HopThoai>
  );
}
