'use client';

import { useEffect, useRef, useState } from 'react';
import { CheckCircle2, Search, ShieldAlert, XCircle } from 'lucide-react';
import { Button, Card, HopThoai, Pagination, Pill, QueryState, Table, Td, Th, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { fmtDate, fmtDateTime, initials } from '@/lib/format';
import { cn } from '@/lib/utils';
import { useSession } from '@/components/auth/SessionProvider';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { EarlyActivateButton } from '@/features/contract-start';
import { FormDangKyKhuonMat, useHoSo } from '@/features/thiet-bi-khuon-mat';
import { khoaChongLap } from './api';
import { QuetKhuonMat } from './components/QuetKhuonMat';
import { useKhuonMatBat } from './khuonMat';
import { useHoSoVaoCua, useLuotHomNay, useNgoaiLe, useTimKhach, useVaoCua } from './hooks';
import type { GoiKhach, HoSoVaoCua, KetQuaVaoCua, KhachTim, LocLuot, Luot, QuyenVaoCua } from './types';

/* Check-in tại quầy (đợt D — SRS v2.1 L06: CHK-01…07, CHK-10, PTB-06).

   Một vòng ở quầy: tìm khách (SĐT / mã) → xem gói, hạn, CLB, số buổi còn lại và các
   quyền vào cửa theo thứ tự CHK-02. Sau demo 24/10 (SRS v2.2): không còn nút "Cho vào" — tìm ra
   đúng một người là tự ghi lượt theo quyền đề xuất. 06/12: bỏ quét QR ở quầy (khách vào bằng FaceID). Backend quyết định đạt hay không và
   ghi lượt (vào hoặc bị từ chối, có mã lý do); bị từ chối thì báo ngay bằng thông báo nổi và Quản lý
   CLB cho vào ngoại lệ, bắt buộc lý do. Mở hồ sơ từ danh sách lượt hôm nay chỉ để xem, không tự vào.

   Ô tìm kiếm giữ focus sau mỗi lượt: đầu đọc USB (để sau) gõ mã như bàn phím rồi Enter, nên khi
   cắm vào là dùng được ngay mà không phải sửa màn. */

const LOC: LocLuot[] = ['tat-ca', 'vao', 'tu-choi', 'ngoai-le'];

export function CheckInScreen() {
  const t = useT();
  const { current } = useLocationScope();
  const locationId = current !== ALL_LOCATIONS ? current : undefined;

  if (!locationId) {
    return <Card className="text-center text-sm text-muted">{t('checkIn.chonClbCuThe')}</Card>;
  }
  /* key: đổi CLB là dựng lại quầy — hồ sơ vào cửa tính theo CLB, khách đang chọn bỏ đi. */
  return <Quay key={locationId} locationId={locationId} />;
}

function Quay({ locationId }: { locationId: string }) {
  const t = useT();
  const [q, setQ] = useState('');
  const [ketQuaTim, setKetQuaTim] = useState<KhachTim[] | null>(null);
  const [khongThay, setKhongThay] = useState(false);
  const [khachId, setKhachId] = useState<string | null>(null);
  /* Mỗi lần nhận diện (quét / tìm / chọn người) là một lượt tự vào; đếm để dựng lại hồ sơ kể cả khi
     quét lại đúng người vừa vào. null = mở để xem, không tự vào. */
  const [luotTuVao, setLuotTuVao] = useState<number | null>(null);
  const o = useRef<HTMLInputElement>(null);
  const tim = useTimKhach();
  const khuonMatBat = useKhuonMatBat();

  const timKhach = (chuoi: string, quet: boolean) => {
    const s = chuoi.trim();
    if (!s) return;
    tim.mutate(
      { q: s, locationId, quet },
      {
        onSuccess: (kq) => {
          setKhongThay(kq.khach.length === 0);
          const motNguoi = kq.khach.length === 1 ? kq.khach[0] : undefined;
          if (motNguoi) {
            setKhachId(motNguoi.id);
            setLuotTuVao((n) => (n ?? 0) + 1);
            setKetQuaTim(null);
            setQ('');
          } else {
            setKhachId(null);
            setKetQuaTim(kq.khach);
          }
        },
      },
    );
  };

  const xongLuot = () => {
    setQ('');
    o.current?.focus();
  };

  return (
    <div className="grid gap-4 lg:grid-cols-[minmax(0,2fr)_minmax(0,3fr)]">
      <div className="space-y-4">
        <Card className="space-y-3">
          <form
            className="flex gap-2"
            onSubmit={(e) => {
              e.preventDefault();
              timKhach(q, false);
            }}
          >
            <input
              ref={o}
              autoFocus
              className="field flex-1"
              value={q}
              onChange={(e) => setQ(e.target.value)}
              placeholder={t('checkIn.timPlaceholder')}
              aria-label={t('checkIn.timPlaceholder')}
            />
            <Button type="submit" disabled={tim.isPending || !q.trim()}>
              <Search className="h-4 w-4" aria-hidden />
              {t('checkIn.tim')}
            </Button>
          </form>

          {khongThay ? (
            <p className="rounded-control bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">
              {t('checkIn.khongThayKhach')}
            </p>
          ) : null}

          {ketQuaTim && ketQuaTim.length > 1 ? (
            <div className="space-y-1">
              <p className="text-xs text-muted">{t('checkIn.chonNguoi', { so: ketQuaTim.length })}</p>
              <ul className="divide-y divide-line rounded-control border border-line">
                {ketQuaTim.map((k) => (
                  <li key={k.id}>
                    <button
                      type="button"
                      className="flex w-full items-center gap-3 px-3 py-2 text-left hover:bg-brand-soft"
                      onClick={() => {
                        setKhachId(k.id);
                        setLuotTuVao((n) => (n ?? 0) + 1);
                        setKetQuaTim(null);
                      }}
                    >
                      <AnhKhach ten={k.hoTen} anh={k.anh} nho />
                      <span className="min-w-0 flex-1">
                        <span className="block truncate font-medium text-ink">{k.hoTen}</span>
                        <span className="block text-xs text-muted">
                          {[k.maKhach, k.sdt, k.namSinh].filter(Boolean).join(' · ')}
                        </span>
                      </span>
                      {k.biChan ? <Pill tone="bad">{t('checkIn.biChan')}</Pill> : null}
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          ) : null}
        </Card>

        {khuonMatBat ? (
          <QuetKhuonMat
            locationId={locationId}
            onNhanRa={(id) => {
              setKhachId(id);
              setLuotTuVao((n) => (n ?? 0) + 1);
              setKetQuaTim(null);
              setKhongThay(false);
              setQ('');
            }}
          />
        ) : null}

        <LuotHomNay
          locationId={locationId}
          onChon={(id) => {
            setKhachId(id);
            setLuotTuVao(null);
          }}
        />
      </div>

      <div>
        {khachId ? (
          <HoSo
            key={`${khachId}-${luotTuVao ?? 'xem'}`}
            khachId={khachId}
            locationId={locationId}
            tuVao={luotTuVao !== null}
            onXong={xongLuot}
          />
        ) : (
          <Card className="text-center text-sm text-muted">{t('checkIn.chuaChonKhach')}</Card>
        )}
      </div>
    </div>
  );
}

/* ════════════════════════ Hồ sơ vào cửa ════════════════════════ */

function HoSo({
  khachId,
  locationId,
  tuVao,
  onXong,
}: {
  khachId: string;
  locationId: string;
  /** true = vừa nhận diện tại quầy → tự ghi lượt một lần khi hồ sơ tải xong. */
  tuVao: boolean;
  onXong: () => void;
}) {
  const t = useT();
  const hs = useHoSoVaoCua(khachId, locationId);
  const vaoCua = useVaoCua();
  const [ketQua, setKetQua] = useState<KetQuaVaoCua | null>(null);
  const [moNgoaiLe, setMoNgoaiLe] = useState(false);
  const user = useSession();
  /* Bug log row 16: after activating a waiting package, take the member's face if not enrolled yet. */
  const [moKhuonMat, setMoKhuonMat] = useState(false);
  const khuonMat = useHoSo({ khachId, locationId });
  const daCoKhuonMat = (khuonMat.data ?? []).some((h) => h.trangThai === 'active' && h.loaiNguoi === 'khach');
  /* Một khoá cho một lượt nhận diện: gửi lại sau lỗi mạng trả đúng lượt cũ thay vì tạo lượt thứ hai. */
  const [khoa] = useState(khoaChongLap);
  const daGui = useRef(false);

  const d = hs.data;
  const quyenDeXuat = d?.quyenDeXuat ?? null;
  const ghiLuot = vaoCua.mutate;

  /* Tự vào: chạy đúng một lần cho mỗi lượt nhận diện, theo quyền ưu tiên CHK-02. Không có quyền hợp lệ
     thì backend ghi lượt bị từ chối kèm mã lý do — lễ tân thấy thông báo ngay, không phải bấm gì. */
  useEffect(() => {
    if (!tuVao || !d || daGui.current) return;
    daGui.current = true;
    ghiLuot(
      { khachId, locationId, quyen: quyenDeXuat ?? undefined, idempotencyKey: khoa },
      {
        onSuccess: (kq) => {
          setKetQua(kq);
          if (kq.ketQua === 'cho-vao') {
            toast.ok(t('checkIn.tuVao.ok', { ten: d.hoTen }));
            /* 03/11: kỳ trả góp quá hạn chỉ cảnh báo — vẫn vào, lễ tân nhắc khách. */
            if (kq.canhBao) toast.info(kq.canhBao, 10_000);
          } else if (kq.ketQua === 'trung') {
            toast.info(t('checkIn.lyDo.DUPLICATE_CHECKIN'));
          } else {
            toast.error(
              t('checkIn.tuVao.loi', {
                ten: d.hoTen,
                lyDo: kq.maLyDo ? t(`checkIn.lyDo.${kq.maLyDo}`) : t('checkIn.tuChoi'),
              }),
              10_000,
            );
          }
          onXong();
        },
      },
    );
  }, [tuVao, d, quyenDeXuat, khachId, locationId, khoa, ghiLuot, t, onXong]);

  return (
    <Card className="space-y-4">
      <QueryState isLoading={hs.isLoading} isError={hs.isError} error={hs.error} onRetry={() => void hs.refetch()}>
        {d ? (
          <>
            <DauHoSo d={d} />

            {ketQua ? <BangKetQua kq={ketQua} /> : d.vuaVao ? <VuaVao luot={d.vuaVao} /> : null}

            {ketQua?.ketQua === 'tu-choi' || (!ketQua && d.maLyDo) ? (
              <div className="flex flex-wrap items-center gap-2">
                {/* Lễ tân đề nghị; Quản lý CLB duyệt ngay trong hộp thoại bằng tài khoản của mình. */}
                {ketQua?.ketQua === 'tu-choi' ? (
                  <Button variant="danger" onClick={() => setMoNgoaiLe(true)}>
                    <ShieldAlert className="h-4 w-4" aria-hidden />
                    {t('checkIn.ngoaiLe.nut')}
                  </Button>
                ) : (
                  <span className="text-xs text-muted">{t('checkIn.ngoaiLe.ghiTuChoiTruoc')}</span>
                )}
              </div>
            ) : null}

            <section className="space-y-2">
              <h3 className="text-sm font-semibold text-ink">{t('checkIn.quyenVaoCua')}</h3>
              {d.quyen.length === 0 ? (
                <p className="text-sm text-muted">{t('checkIn.khongCoQuyen')}</p>
              ) : (
                <ul className="space-y-1.5">
                  {d.quyen.map((x) => (
                    <DongQuyen
                      key={x.khoa}
                      q={x}
                      chon={x.khoa === quyenDeXuat}
                    />
                  ))}
                </ul>
              )}
              {!d.quyenDeXuat && d.maLyDo ? (
                <p className="rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">
                  {t(`checkIn.lyDo.${d.maLyDo}`)}
                  {d.lyDo ? ` — ${d.lyDo}` : ''}
                </p>
              ) : null}
            </section>

            {vaoCua.isPending ? <p className="text-xs text-muted">{t('checkIn.tuVao.dangGhi')}</p> : null}
            {!tuVao && !ketQua ? <p className="text-xs text-muted">{t('checkIn.tuVao.chiXem')}</p> : null}

            <DanhSachGoi
              goi={d.goi}
              kichHoatSom={coQuyenTaiClb(user, 'MEMBERSHIP_EARLY_ACTIVATE', locationId)}
              onKichHoat={() => {
                if (!daCoKhuonMat) setMoKhuonMat(true);
              }}
            />
            <GanDay luot={d.ganDay} />

            <HopThoai
              open={moKhuonMat}
              onOpenChange={setMoKhuonMat}
              title={t('contractStart.face.title')}
              description={t('contractStart.face.description', { ten: d.hoTen })}
              size="lg"
            >
              <FormDangKyKhuonMat
                nguoi={{ loai: 'khach', id: khachId, ten: d.hoTen, phu: d.maHoiVien ?? undefined }}
                locationId={locationId}
              />
            </HopThoai>

            <NgoaiLeForm
              open={moNgoaiLe}
              onOpenChange={setMoNgoaiLe}
              khachId={khachId}
              locationId={locationId}
              luotTuChoiId={ketQua?.ketQua === 'tu-choi' ? ketQua.luot?.id : undefined}
              onXong={(kq) => {
                setKetQua(kq);
                setMoNgoaiLe(false);
                onXong();
              }}
            />
          </>
        ) : null}
      </QueryState>
    </Card>
  );
}

function DauHoSo({ d }: { d: HoSoVaoCua }) {
  const t = useT();
  return (
    <div className="flex items-start gap-4">
      <AnhKhach ten={d.hoTen} anh={d.anh} />
      <div className="min-w-0 flex-1 space-y-1">
        <div className="flex flex-wrap items-center gap-2">
          <h2 className="text-lg font-bold text-ink">{d.hoTen}</h2>
          {d.biChan ? <Pill tone="bad">{t('checkIn.biChan')}</Pill> : null}
        </div>
        <p className="text-sm text-muted">
          {[d.maKhach, d.maHoiVien, d.sdt, d.namSinh ? t('checkIn.namSinh', { nam: d.namSinh }) : null]
            .filter(Boolean)
            .join(' · ')}
        </p>
      </div>
    </div>
  );
}

function AnhKhach({ ten, anh, nho }: { ten: string; anh: string | null; nho?: boolean }) {
  const kichThuoc = nho ? 'h-9 w-9 text-xs' : 'h-20 w-20 text-xl';
  if (anh) {
    return (
      // eslint-disable-next-line @next/next/no-img-element
      <img src={anh} alt={ten} className={cn('shrink-0 rounded-full object-cover', kichThuoc)} />
    );
  }
  return (
    <span
      aria-hidden
      className={cn('flex shrink-0 items-center justify-center rounded-full bg-brand-tint font-bold text-brand-ink', kichThuoc)}
    >
      {initials(ten)}
    </span>
  );
}

/* Chỉ hiển thị: quyền được dùng là quyền đề xuất theo thứ tự CHK-02 (không còn chọn tay). */
function DongQuyen({ q, chon }: { q: QuyenVaoCua; chon: boolean }) {
  const t = useT();
  return (
    <li>
      <div
        className={cn(
          'flex items-start gap-3 rounded-control border px-3 py-2',
          chon ? 'border-brand bg-brand-soft' : 'border-line',
        )}
      >
        <span className="min-w-0 flex-1">
          <span className="flex flex-wrap items-center gap-2">
            <span className="font-medium text-ink">{t(`checkIn.loaiQuyen.${q.loai}`)}</span>
            <span className="text-sm text-ink">{q.ten}</span>
            {q.ma ? <span className="font-mono text-xs text-muted">{q.ma}</span> : null}
          </span>
          <span className="block text-xs text-muted">
            {q.loai === 'lich-pt'
              ? t('checkIn.khungLich', { tu: gio(q.batDau), den: gio(q.ketThuc), clb: q.clb ?? '' })
              : [
                  q.hetHan ? t('checkIn.hetHan', { ngay: fmtDate(q.hetHan) }) : t('checkIn.khongThoiHan'),
                  q.conLai !== null ? t('checkIn.conLai', { so: q.conLai }) : null,
                ]
                  .filter(Boolean)
                  .join(' · ')}
          </span>
          {q.hopLe && q.canhBao ? <span className="block text-xs font-medium text-warn">{q.canhBao}</span> : null}
          {!q.hopLe && q.maLyDo ? (
            <span className="block text-xs text-bad">
              {t(`checkIn.lyDo.${q.maLyDo}`)}
              {q.lyDo ? ` — ${q.lyDo}` : ''}
            </span>
          ) : null}
        </span>
        <Pill tone={q.hopLe ? 'ok' : 'bad'}>{q.hopLe ? t('checkIn.hopLe') : t('checkIn.khongHopLe')}</Pill>
      </div>
    </li>
  );
}

function BangKetQua({ kq }: { kq: KetQuaVaoCua }) {
  const t = useT();
  if (kq.ketQua === 'cho-vao') {
    const ngoaiLe = kq.luot?.kieu === 'exception';
    return (
      <div className="flex items-start gap-2 rounded-control bg-pill-ok-bg px-3 py-2 text-sm text-pill-ok-fg">
        <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
        <span>
          <span className="block font-semibold">
            {ngoaiLe ? t('checkIn.daVaoNgoaiLe') : t('checkIn.daVao', { gio: gio(kq.luot?.luc ?? null) })}
          </span>
          {kq.truLuot > 0 ? (
            <span className="block">
              {kq.conLai !== null
                ? t('checkIn.daTruConLai', { tru: kq.truLuot, so: kq.conLai })
                : t('checkIn.daTru', { tru: kq.truLuot })}
            </span>
          ) : null}
          {kq.lichPtCheckIn ? <span className="block">{t('checkIn.daCheckInLichPt')}</span> : null}
          {kq.canhBao ? <span className="block font-semibold text-pill-warn-fg">{kq.canhBao}</span> : null}
        </span>
      </div>
    );
  }
  if (kq.ketQua === 'trung') {
    return (
      <p className="rounded-control bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">
        {t('checkIn.lyDo.DUPLICATE_CHECKIN')}
        {kq.lyDo ? ` — ${kq.lyDo}` : ''}
      </p>
    );
  }
  return (
    <div className="flex items-start gap-2 rounded-control bg-pill-bad-bg px-3 py-2 text-sm text-pill-bad-fg">
      <XCircle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
      <span>
        <span className="block font-semibold">
          {t('checkIn.tuChoi')}: {kq.maLyDo ? t(`checkIn.lyDo.${kq.maLyDo}`) : ''}
        </span>
        {kq.lyDo ? <span className="block">{kq.lyDo}</span> : null}
        <span className="block text-xs">{t('checkIn.daLuuTuChoi')}</span>
      </span>
    </div>
  );
}

function VuaVao({ luot }: { luot: Luot }) {
  const t = useT();
  return (
    <p className="rounded-control bg-pill-warn-bg px-3 py-2 text-sm text-pill-warn-fg">
      {t('checkIn.vuaVao', { gio: gio(luot.luc) })}
    </p>
  );
}

function DanhSachGoi({
  goi,
  kichHoatSom,
  onKichHoat,
}: {
  goi: GoiKhach[];
  /** Caller holds MEMBERSHIP_EARLY_ACTIVATE at this club. */
  kichHoatSom: boolean;
  onKichHoat: () => void;
}) {
  const t = useT();
  if (goi.length === 0) return null;
  return (
    <section className="space-y-2">
      <h3 className="text-sm font-semibold text-ink">{t('checkIn.goiCuaKhach')}</h3>
      <ul className="space-y-1.5">
        {goi.map((g) => (
          <li key={`${g.loai}-${g.id}`} className="rounded-control border border-line px-3 py-2 text-sm">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-medium text-ink">{g.ten}</span>
              {g.ma ? <span className="font-mono text-xs text-muted">{g.ma}</span> : null}
              <Pill tone={toneTrangThai(g.trangThai)}>{t(`checkIn.trangThai.${g.trangThai}`)}</Pill>
            </div>
            <div className="text-xs text-muted">
              {[
                g.hetHan ? t('checkIn.hetHan', { ngay: fmtDate(g.hetHan) }) : null,
                g.clb.length > 0 ? t('checkIn.clbDuocDung', { clb: g.clb.join(', ') }) : null,
                ...g.quyenLoi.map((ql) =>
                  ql.conLai === null
                    ? t(`checkIn.quyenLoi.${ql.loai}`)
                    : `${t(`checkIn.quyenLoi.${ql.loai}`)}: ${t('checkIn.conTren', { so: ql.conLai, tong: ql.tong ?? '—' })}`,
                ),
              ]
                .filter(Boolean)
                .join(' · ')}
            </div>
            {kichHoatSom && g.loai === 'goi' && g.earlyActivation ? (
              <div className="mt-2">
                <EarlyActivateButton membershipId={g.id} packageName={g.ten} onDone={onKichHoat} />
              </div>
            ) : null}
          </li>
        ))}
      </ul>
    </section>
  );
}

function GanDay({ luot }: { luot: Luot[] }) {
  const t = useT();
  if (luot.length === 0) return null;
  return (
    <section className="space-y-2">
      <h3 className="text-sm font-semibold text-ink">{t('checkIn.lichSuKhach')}</h3>
      <ul className="divide-y divide-line text-sm">
        {luot.map((l) => (
          <li key={`${l.loai}-${l.id}`} className="flex flex-wrap items-center gap-2 py-1.5">
            <span className="w-32 shrink-0 text-xs text-muted">{fmtDateTime(l.luc)}</span>
            <NhanLuot l={l} />
            <span className="text-xs text-muted">{l.clb}</span>
            {l.ghiChu ? <span className="text-xs text-muted">— {l.ghiChu}</span> : null}
          </li>
        ))}
      </ul>
    </section>
  );
}

function NhanLuot({ l }: { l: Luot }) {
  const t = useT();
  if (l.loai === 'tu-choi') {
    return <Pill tone="bad">{l.maLyDo ? t(`checkIn.lyDo.${l.maLyDo}`) : t('checkIn.tuChoi')}</Pill>;
  }
  return (
    <Pill tone={l.kieu === 'exception' ? 'warn' : 'ok'}>
      {t(`checkIn.kieu.${l.kieu ?? 'package'}`)}
      {l.truLuot > 0 ? ` · −${l.truLuot}` : ''}
    </Pill>
  );
}

/* ════════════════════════ CHK-07 — Cho vào ngoại lệ ════════════════════════ */

function NgoaiLeForm({
  open,
  onOpenChange,
  khachId,
  locationId,
  luotTuChoiId,
  onXong,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  khachId: string;
  locationId: string;
  luotTuChoiId?: string;
  onXong: (kq: KetQuaVaoCua) => void;
}) {
  const t = useT();
  const ngoaiLe = useNgoaiLe();
  const [lyDo, setLyDo] = useState('');
  const [quanLy, setQuanLy] = useState('');
  /* Mật khẩu quản lý chỉ sống trong ô nhập tới lúc gửi: xoá ngay sau mỗi lần gửi (đúng hay sai) và khi
     đóng hộp thoại — máy quầy là máy dùng chung. Không lưu, không đưa vào URL. */
  const [matKhau, setMatKhau] = useState('');
  const [loi, setLoi] = useState<string | null>(null);

  const doiMo = (mo: boolean) => {
    if (!mo) {
      setMatKhau('');
      setQuanLy('');
    }
    onOpenChange(mo);
  };

  return (
    <HopThoai open={open} onOpenChange={doiMo} title={t('checkIn.ngoaiLe.tieuDe')} description={t('checkIn.ngoaiLe.moTa')}>
      <form
        className="space-y-3"
        autoComplete="off"
        onSubmit={(e) => {
          e.preventDefault();
          if (!lyDo.trim()) {
            setLoi(t('checkIn.ngoaiLe.canLyDo'));
            return;
          }
          if (!quanLy.trim() || !matKhau) {
            setLoi(t('checkIn.ngoaiLe.canQuanLy'));
            return;
          }
          const mk = matKhau;
          setMatKhau('');
          ngoaiLe.mutate(
            { khachId, locationId, lyDo: lyDo.trim(), luotTuChoiId, quanLy: quanLy.trim(), matKhau: mk },
            {
              onSuccess: (kq) => {
                setLyDo('');
                setQuanLy('');
                setLoi(null);
                onXong(kq);
              },
            },
          );
        }}
      >
        <label className="block space-y-1 text-sm">
          <span className="font-medium text-ink">
            {t('checkIn.ngoaiLe.lyDo')} <span className="text-bad">*</span>
          </span>
          <textarea
            className="field min-h-24"
            value={lyDo}
            onChange={(e) => {
              setLyDo(e.target.value);
              setLoi(null);
            }}
            placeholder={t('checkIn.ngoaiLe.goiY')}
          />
        </label>
        <fieldset className="space-y-2 rounded-control border border-line px-3 py-2">
          <legend className="px-1 text-xs text-muted">{t('checkIn.ngoaiLe.duyet')}</legend>
          <label className="block space-y-1 text-sm">
            <span className="font-medium text-ink">{t('checkIn.ngoaiLe.taiKhoan')}</span>
            <input
              className="field"
              value={quanLy}
              autoComplete="off"
              onChange={(e) => {
                setQuanLy(e.target.value);
                setLoi(null);
              }}
            />
          </label>
          <label className="block space-y-1 text-sm">
            <span className="font-medium text-ink">{t('checkIn.ngoaiLe.matKhau')}</span>
            <input
              className="field"
              type="password"
              value={matKhau}
              autoComplete="new-password"
              onChange={(e) => {
                setMatKhau(e.target.value);
                setLoi(null);
              }}
            />
          </label>
        </fieldset>
        {loi ? <p className="text-xs text-bad">{loi}</p> : null}
        <div className="flex justify-end gap-2">
          <Button variant="ghost" onClick={() => doiMo(false)}>
            {t('action.huy')}
          </Button>
          <Button type="submit" variant="danger" disabled={ngoaiLe.isPending}>
            {t('checkIn.ngoaiLe.xacNhan')}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}

/* ════════════════════════ Lượt hôm nay tại CLB ════════════════════════ */

function LuotHomNay({ locationId, onChon }: { locationId: string; onChon: (khachId: string) => void }) {
  const t = useT();
  const [chi, setChiGoc] = useState<LocLuot>('tat-ca');
  /* Khung nhỏ trong màn quầy → trang giữ tại chỗ, không đưa lên URL (URL của màn đã có ?tab=). */
  const [trang, setTrang] = useState(1);
  const [soDong, setSoDong] = useState(20);
  const setChi = (v: LocLuot) => {
    setChiGoc(v);
    setTrang(1);
  };
  const ds = useLuotHomNay(locationId, chi, trang, soDong);
  const khung = useRef<HTMLDivElement>(null);
  /* Số cả ngày do server đếm — không phụ thuộc trang đang xem. */
  const dem = { vao: ds.data?.soVao ?? 0, tuChoi: ds.data?.soTuChoi ?? 0 };

  return (
    <Card className="space-y-3">
      <div ref={khung} className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-sm font-semibold text-ink">
          {t('checkIn.luotHomNay')}
          {chi === 'tat-ca' && ds.data ? (
            <span className="ml-2 text-xs font-normal text-muted">
              {t('checkIn.demLuot', { vao: dem.vao, tuChoi: dem.tuChoi })}
            </span>
          ) : null}
        </h3>
        <select
          aria-label={t('checkIn.locLuot')}
          className="field h-8 w-auto py-0 text-sm"
          value={chi}
          onChange={(e) => setChi(e.target.value as LocLuot)}
        >
          {LOC.map((x) => (
            <option key={x} value={x}>
              {t(`checkIn.loc.${x}`)}
            </option>
          ))}
        </select>
      </div>
      <QueryState
        isLoading={ds.isLoading}
        isError={ds.isError}
        error={ds.error}
        isEmpty={(ds.data?.items ?? []).length === 0}
        emptyText={t('checkIn.chuaCoLuot')}
        onRetry={() => void ds.refetch()}
      >
        <Table>
          <thead>
            <tr>
              <Th>{t('checkIn.cot.gio')}</Th>
              <Th tieuDeThe>{t('checkIn.cot.khach')}</Th>
              <Th>{t('checkIn.cot.ketQua')}</Th>
            </tr>
          </thead>
          <tbody>
            {(ds.data?.items ?? []).map((l) => (
              <tr key={`${l.loai}-${l.id}`} className="border-b border-line align-top">
                <Td className="whitespace-nowrap">{gio(l.luc)}</Td>
                <Td>
                  {l.khachId ? (
                    <Button variant="link" className="min-h-0 justify-start px-0 text-left text-brand-ink" onClick={() => onChon(l.khachId as string)}>
                      {l.khachTen}
                    </Button>
                  ) : (
                    <span className="text-muted">{t('checkIn.khongNhanDien')}</span>
                  )}
                  {l.nguoiThaoTac ? <span className="block text-xs text-muted">{l.nguoiThaoTac}</span> : null}
                </Td>
                <Td>
                  <NhanLuot l={l} />
                  {l.ghiChu && l.kieu === 'exception' ? (
                    <span className="block text-xs text-muted">{l.ghiChu}</span>
                  ) : null}
                </Td>
              </tr>
            ))}
          </tbody>
        </Table>
      </QueryState>
      {ds.data ? (
        <Pagination
          page={ds.data.page}
          pageCount={ds.data.totalPages}
          onPageChange={setTrang}
          tongSo={ds.data.total}
          kichThuoc={soDong}
          onKichThuoc={(n) => {
            setSoDong(n);
            setTrang(1);
          }}
          cuonToi={khung}
        />
      ) : null}
    </Card>
  );
}

/* ════════════════════════ Nhỏ ════════════════════════ */

function gio(iso: string | null): string {
  if (!iso) return '—';
  const d = new Date(iso);
  return Number.isNaN(d.getTime())
    ? '—'
    : `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

function toneTrangThai(s: string): 'ok' | 'warn' | 'bad' | 'default' {
  if (s === 'active' || s === 'con-hieu-luc') return 'ok';
  if (s === 'frozen' || s === 'pending' || s === 'cho-thu-tien' || s === 'pending_payment') return 'warn';
  if (s === 'expired' || s === 'exhausted' || s === 'used_up' || s === 'het-han' || s === 'da-dung-het') return 'bad';
  return 'default';
}
