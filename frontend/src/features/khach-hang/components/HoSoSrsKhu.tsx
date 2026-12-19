'use client';

import { useState } from 'react';
import { Button, Card, FormField, Pill, QueryState, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { useHoSoSrs, useTraCuuKhach } from '../hooks/useKhachHang';
import { useDuyetDoiTen, useGanGiamHo, useGhiDongY, useNgungDung } from '../hooks/useKhachHangMutations';
import type { HoSoSrs, KhachHang, KhachTimThay, LoaiDongY, TrangThaiDongY } from '../types';

/* Phần hồ sơ khách theo SRS v1.0 ở màn chi tiết khách:
   - SYS-06: họ tên khoá sau hợp đồng ký, yêu cầu đổi tên đang chờ (người có quyền duyệt ngay tại đây);
   - SYS-07: đồng ý xử lý dữ liệu / nhận tin tiếp thị, mỗi lần đổi là một dòng lịch sử;
   - SYS-08: tuổi, người giám hộ (dưới 18 tuổi bắt buộc), người mình đang giám hộ;
   - SYS-11: ngừng dùng hồ sơ trùng, chỉ ra hồ sơ giữ lại. */

interface Props {
  khachHang: KhachHang;
  scope: object;
  canEdit: boolean;
  onMoHoSo: (id: string) => void;
}

function ngay(iso?: string | null) {
  return iso ? new Date(iso).toLocaleString('vi-VN', { dateStyle: 'short', timeStyle: 'short' }) : '';
}

export function HoSoSrsKhu({ khachHang, scope, canEdit, onMoHoSo }: Props) {
  const q = useHoSoSrs(khachHang.id, scope);
  const hs = q.data;

  return (
    <VungNhap>
    <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={() => void q.refetch()}>
      {hs ? (
        <div className="space-y-4">
          {hs.ngungDung ? <NgungDungThe hs={hs} onMoHoSo={onMoHoSo} /> : null}
          <KhoaTenThe hs={hs} />
          <DongYThe khachId={khachHang.id} hs={hs} canEdit={canEdit && !hs.ngungDung} />
          <GiamHoThe khachId={khachHang.id} hs={hs} canEdit={canEdit && !hs.ngungDung} onMoHoSo={onMoHoSo} />
          {hs.ngungDungDuoc ? <NgungDungForm khachId={khachHang.id} /> : null}
        </div>
      ) : null}
    </QueryState>
    </VungNhap>
  );
}

/* ---------- SYS-06 ---------- */

function KhoaTenThe({ hs }: { hs: HoSoSrs }) {
  const t = useT();
  const duyet = useDuyetDoiTen();
  const [ghiChu, setGhiChu] = useState('');
  const yc = hs.yeuCauDoiTenDangCho;
  if (!hs.khoaTen && !yc) return null;
  return (
    <Card className="space-y-2 p-4 text-sm">
      <h3 className="font-semibold text-ink">{t('khachHang.srs.hoTenTieuDe')}</h3>
      {hs.khoaTen ? <p className="text-muted">{t('khachHang.srs.hoTenDaKhoa')}</p> : null}
      {yc ? (
        <div className="space-y-2 rounded-control border border-warn/40 bg-pill-warn-bg/40 p-3">
          <p className="text-ink">
            {t('khachHang.srs.yeuCauCho', { cu: yc.hoTenCu ?? '—', moi: yc.hoTenMoi })}
          </p>
          <p className="text-xs text-muted">
            {t('khachHang.srs.yeuCauBoi', { ai: yc.nguoiYeuCau ?? '—', luc: ngay(yc.yeuCauLuc) })} · {yc.lyDo}
          </p>
          {hs.duyetDoiTenDuoc ? (
            <div className="flex flex-wrap items-center gap-2">
              <input
                aria-label={t('khachHang.srs.ghiChuDuyet')}
                placeholder={t('khachHang.srs.ghiChuDuyet')}
                className="field max-w-xs text-sm"
                value={ghiChu}
                onChange={(e) => setGhiChu(e.target.value)}
              />
              <Button
                size="sm"
                disabled={duyet.isPending}
                onClick={() => duyet.mutate({ id: yc.id, input: { dongY: true, ghiChu: ghiChu.trim() || undefined } })}
              >
                {t('khachHang.srs.duyet')}
              </Button>
              <Button
                size="sm"
                variant="danger"
                disabled={duyet.isPending || !ghiChu.trim()}
                title={t('khachHang.srs.tuChoiCanLyDo')}
                onClick={() => duyet.mutate({ id: yc.id, input: { dongY: false, ghiChu: ghiChu.trim() } })}
              >
                {t('khachHang.srs.tuChoi')}
              </Button>
            </div>
          ) : null}
        </div>
      ) : null}
    </Card>
  );
}

/* ---------- SYS-07 ---------- */

function DongYThe({ khachId, hs, canEdit }: { khachId: string; hs: HoSoSrs; canEdit: boolean }) {
  const t = useT();
  const [moLichSu, setMoLichSu] = useState(false);
  return (
    <Card className="space-y-3 p-4 text-sm">
      <h3 className="font-semibold text-ink">{t('khachHang.srs.dongYTieuDe')}</h3>
      <DongYDong khachId={khachId} loai="data_processing" tt={hs.dongYDuLieu} canEdit={canEdit} />
      <DongYDong khachId={khachId} loai="marketing" tt={hs.dongYTiepThi} canEdit={canEdit} />
      <p className="text-xs text-muted">{t('khachHang.srs.tiepThiGoiY')}</p>
      {hs.lichSuDongY.length > 0 ? (
        <div>
          <Button variant="link" className="text-xs" aria-expanded={moLichSu} onClick={() => setMoLichSu((v) => !v)}>
            {moLichSu ? t('khachHang.srs.anLichSu') : t('khachHang.srs.xemLichSu', { so: hs.lichSuDongY.length })}
          </Button>
          {moLichSu ? (
            <ul className="mt-2 space-y-1 text-xs text-muted">
              {hs.lichSuDongY.map((d) => (
                <li key={d.id}>
                  {ngay(d.luc)} · {t(`khachHang.srs.loai.${d.loai}`)} ·{' '}
                  <span className={d.dongY ? 'text-ok' : 'text-bad'}>
                    {d.dongY ? t('khachHang.srs.dongY') : t('khachHang.srs.khongDongY')}
                  </span>
                  {d.nguoiGhi ? ` · ${d.nguoiGhi}` : ''}
                  {d.nguon ? ` · ${t(`khachHang.srs.nguon.${d.nguon}`)}` : ''}
                  {d.mucDich ? ` · ${d.mucDich}` : ''}
                  {d.ghiChu ? ` · ${d.ghiChu}` : ''}
                </li>
              ))}
            </ul>
          ) : null}
        </div>
      ) : null}
    </Card>
  );
}

function DongYDong({ khachId, loai, tt, canEdit }: { khachId: string; loai: LoaiDongY; tt?: TrangThaiDongY; canEdit: boolean }) {
  const t = useT();
  const ghi = useGhiDongY();
  const [mo, setMo] = useState(false);
  const [mucDich, setMucDich] = useState('');
  const [ghiChu, setGhiChu] = useState('');
  const dangDongY = Boolean(tt?.dongY);
  return (
    <div className="space-y-2">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <span className="text-ink">{t(`khachHang.srs.loai.${loai}`)}</span>{' '}
          {tt ? (
            <Pill tone={dangDongY ? 'ok' : 'bad'}>{dangDongY ? t('khachHang.srs.dongY') : t('khachHang.srs.khongDongY')}</Pill>
          ) : (
            <Pill>{t('khachHang.srs.chuaGhiNhan')}</Pill>
          )}
          {tt?.luc ? <span className="ml-2 text-xs text-muted">{ngay(tt.luc)}{tt.nguoiGhi ? ` · ${tt.nguoiGhi}` : ''}</span> : null}
        </div>
        {canEdit && !mo ? (
          <Button size="sm" variant="ghost" onClick={() => setMo(true)}>
            {dangDongY ? t('khachHang.srs.rutLai') : t('khachHang.srs.ghiDongY')}
          </Button>
        ) : null}
      </div>
      {mo ? (
        <form
          className="flex flex-wrap items-end gap-2"
          onSubmit={(e) => {
            e.preventDefault();
            ghi.mutate(
              { id: khachId, input: { loai, dongY: !dangDongY, mucDich: mucDich.trim() || undefined, ghiChu: ghiChu.trim() || undefined } },
              { onSuccess: () => setMo(false) },
            );
          }}
        >
          {!dangDongY && loai === 'data_processing' ? (
            <input
              aria-label={t('khachHang.srs.mucDich')}
              placeholder={t('khachHang.srs.mucDich')}
              className="field max-w-xs text-sm"
              value={mucDich}
              onChange={(e) => setMucDich(e.target.value)}
            />
          ) : null}
          <input
            aria-label={t('chung.ghiChu')}
            placeholder={t('chung.ghiChu')}
            className="field max-w-xs text-sm"
            value={ghiChu}
            onChange={(e) => setGhiChu(e.target.value)}
          />
          <Button size="sm" type="submit" variant={dangDongY ? 'danger' : 'primary'} disabled={ghi.isPending}>
            {dangDongY ? t('khachHang.srs.xacNhanRutLai') : t('khachHang.srs.xacNhanDongY')}
          </Button>
          <Button size="sm" variant="ghost" onClick={() => setMo(false)}>
            {t('action.huy')}
          </Button>
        </form>
      ) : null}
    </div>
  );
}

/* ---------- SYS-08 ---------- */

function GiamHoThe({
  khachId,
  hs,
  canEdit,
  onMoHoSo,
}: {
  khachId: string;
  hs: HoSoSrs;
  canEdit: boolean;
  onMoHoSo: (id: string) => void;
}) {
  const t = useT();
  const gan = useGanGiamHo();
  const [mo, setMo] = useState(false);
  /* 18/12/2026: the guardian is typed on the child's profile (name, relation, phone, ID / passport). The ID
     number never comes back to the screen: blank keeps the stored one. */
  const [o, setO] = useState({ hoTen: '', quanHe: '', soDienThoai: '', cccd: '' });
  const loi = gan.error instanceof ApiError ? gan.error : null;
  if (!hs.canGiamHo && !hs.giamHo && hs.duocGiamHo.length === 0 && !canEdit) return null;

  function moForm() {
    const g = hs.giamHo;
    setO({ hoTen: g?.hoTen ?? '', quanHe: g?.quanHe ?? '', soDienThoai: g?.soDienThoai ?? '', cccd: '' });
    gan.reset();
    setMo(true);
  }

  return (
    <Card className="space-y-2 p-4 text-sm">
      <div className="flex items-center justify-between gap-2">
        <h3 className="font-semibold text-ink">{t('khachHang.srs.giamHoTieuDe')}</h3>
        {hs.tuoi !== undefined && hs.tuoi !== null ? (
          <span className="text-xs text-muted">{t('khachHang.srs.tuoi', { so: hs.tuoi })}</span>
        ) : null}
      </div>
      {hs.canGiamHo && !hs.giamHo ? <p className="text-warn">{t('khachHang.srs.canGiamHo')}</p> : null}
      {hs.giamHo && !mo ? (
        <div className="flex flex-wrap items-center justify-between gap-2">
          {hs.giamHo.id ? (
            <Button variant="link" className="justify-start px-0 text-left" onClick={() => onMoHoSo(hs.giamHo!.id!)}>
              {hs.giamHo.hoTen} · {hs.giamHo.maKhach}
              {hs.giamHo.quanHe ? ` (${hs.giamHo.quanHe})` : ''}
              {hs.giamHo.soDienThoai ? ` · ${hs.giamHo.soDienThoai}` : ''}
            </Button>
          ) : (
            <span className="text-ink">
              {hs.giamHo.hoTen}
              {hs.giamHo.quanHe ? ` (${hs.giamHo.quanHe})` : ''}
              {hs.giamHo.soDienThoai ? ` · ${hs.giamHo.soDienThoai}` : ''}
              {hs.giamHo.cccdCuoi4 ? ` · ${t('khachHang.srs.giamHoCccd', { so: hs.giamHo.cccdCuoi4 })}` : ''}
            </span>
          )}
          {canEdit ? (
            <Button size="sm" variant="ghost" disabled={gan.isPending} onClick={() => gan.mutate({ id: khachId, input: {} })}>
              {t('khachHang.srs.boGiamHo')}
            </Button>
          ) : null}
        </div>
      ) : null}
      {hs.duocGiamHo.length > 0 ? (
        <p className="text-muted">
          {t('khachHang.srs.dangGiamHo')}{' '}
          {hs.duocGiamHo.map((k, i) => (
            <span key={k.id}>
              {i > 0 ? ', ' : ''}
              <Button variant="link" className="px-0" onClick={() => onMoHoSo(k.id)}>
                {k.hoTen}
              </Button>
            </span>
          ))}
        </p>
      ) : null}
      {canEdit && !mo ? (
        <Button size="sm" variant="ghost" onClick={moForm}>
          {hs.giamHo ? t('khachHang.srs.doiGiamHo') : t('khachHang.srs.ganGiamHo')}
        </Button>
      ) : null}
      {mo ? (
        <form
          className="space-y-2"
          onSubmit={(e) => {
            e.preventDefault();
            if (!o.hoTen.trim()) return;
            gan.mutate(
              {
                id: khachId,
                input: {
                  hoTen: o.hoTen.trim(),
                  quanHe: o.quanHe.trim() || undefined,
                  soDienThoai: o.soDienThoai.trim() || undefined,
                  cccd: o.cccd.trim() || undefined,
                },
              },
              { onSuccess: () => setMo(false) },
            );
          }}
        >
          <div className="grid gap-2 sm:grid-cols-2">
            <FormField label={t('lead.hsmr.o.giamHoHoTen')} htmlFor={`gh-ten-${khachId}`} required error={loi?.fieldError('hoTen')}>
              <input id={`gh-ten-${khachId}`} className="field text-sm" maxLength={150} value={o.hoTen}
                onChange={(e) => setO((c) => ({ ...c, hoTen: e.target.value }))} />
            </FormField>
            <FormField label={t('khachHang.srs.quanHe')} htmlFor={`gh-qh-${khachId}`} error={loi?.fieldError('quanHe')}>
              <input id={`gh-qh-${khachId}`} className="field text-sm" maxLength={30} placeholder={t('khachHang.srs.quanHeGoiY')}
                value={o.quanHe} onChange={(e) => setO((c) => ({ ...c, quanHe: e.target.value }))} />
            </FormField>
            <FormField label={t('lead.hsmr.o.giamHoSdt')} htmlFor={`gh-sdt-${khachId}`} error={loi?.fieldError('soDienThoai')}>
              <input id={`gh-sdt-${khachId}`} className="field text-sm tabular-nums" inputMode="tel" maxLength={30}
                value={o.soDienThoai} onChange={(e) => setO((c) => ({ ...c, soDienThoai: e.target.value }))} />
            </FormField>
            <FormField
              label={t('lead.hsmr.o.giamHoCccd')}
              htmlFor={`gh-cccd-${khachId}`}
              error={loi?.fieldError('cccd')}
              hint={hs.giamHo?.cccdCuoi4 ? t('khachHang.srs.giamHoCccdGiu', { so: hs.giamHo.cccdCuoi4 }) : undefined}
            >
              <input id={`gh-cccd-${khachId}`} className="field text-sm tabular-nums" maxLength={20}
                value={o.cccd} onChange={(e) => setO((c) => ({ ...c, cccd: e.target.value }))} />
            </FormField>
          </div>
          <div className="flex justify-end gap-2">
            <Button size="sm" variant="ghost" onClick={() => setMo(false)}>
              {t('action.huy')}
            </Button>
            <Button size="sm" type="submit" disabled={!o.hoTen.trim() || gan.isPending}>
              {t('action.luu')}
            </Button>
          </div>
        </form>
      ) : null}
    </Card>
  );
}

/* ---------- SYS-11 ---------- */

function NgungDungThe({ hs, onMoHoSo }: { hs: HoSoSrs; onMoHoSo: (id: string) => void }) {
  const t = useT();
  const n = hs.ngungDung!;
  return (
    <Card className="space-y-1 border-bad/40 p-4 text-sm">
      <div className="flex items-center gap-2">
        <Pill tone="bad">{t('khachHang.srs.ngungDung')}</Pill>
        <span className="text-xs text-muted">
          {ngay(n.luc)}
          {n.nguoi ? ` · ${n.nguoi}` : ''}
        </span>
      </div>
      {n.lyDo ? <p className="text-ink">{n.lyDo}</p> : null}
      {n.giuLai ? (
        <p className="text-muted">
          {t('khachHang.srs.hoSoGiuLai')}{' '}
          <Button variant="link" className="px-0" onClick={() => onMoHoSo(n.giuLai!.id)}>
            {n.giuLai.hoTen} · {n.giuLai.maKhach}
          </Button>
        </p>
      ) : null}
    </Card>
  );
}

function NgungDungForm({ khachId }: { khachId: string }) {
  const t = useT();
  const ngung = useNgungDung();
  const [mo, setMo] = useState(false);
  const [chon, setChon] = useState<KhachTimThay | null>(null);
  const [lyDo, setLyDo] = useState('');
  if (!mo) {
    return (
      <div>
        <Button size="sm" variant="ghost" className="text-bad" onClick={() => setMo(true)}>
          {t('khachHang.srs.ngungDungNut')}
        </Button>
      </div>
    );
  }
  return (
    <Card className="space-y-2 p-4 text-sm">
      <h3 className="font-semibold text-ink">{t('khachHang.srs.ngungDungTieuDe')}</h3>
      <p className="text-xs text-muted">{t('khachHang.srs.ngungDungGoiY')}</p>
      <form
        className="space-y-2"
        onSubmit={(e) => {
          e.preventDefault();
          if (!chon?.id || !lyDo.trim()) return;
          ngung.mutate({ id: khachId, input: { giuLaiId: chon.id, lyDo: lyDo.trim() } }, { onSuccess: () => setMo(false) });
        }}
      >
        <ChonKhach boQuaId={khachId} chon={chon} onChon={setChon} nhanKhoa="khachHang.srs.chonHoSoGiuLai" />
        <FormField label={t('khachHang.srs.lyDoNgungDung')} htmlFor={`nd-ly-do-${khachId}`} required>
          <input id={`nd-ly-do-${khachId}`} className="field text-sm" value={lyDo} onChange={(e) => setLyDo(e.target.value)} />
        </FormField>
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="ghost" onClick={() => setMo(false)}>
            {t('action.huy')}
          </Button>
          <Button size="sm" type="submit" variant="danger" disabled={!chon?.id || !lyDo.trim() || ngung.isPending}>
            {t('khachHang.srs.xacNhanNgungDung')}
          </Button>
        </div>
      </form>
    </Card>
  );
}

/* ---------- Chọn một hồ sơ khác (SYS-10: hồ sơ bị che không chọn được) ---------- */

function ChonKhach({
  boQuaId,
  chon,
  onChon,
  nhanKhoa = 'khachHang.srs.timNguoiGiamHo',
}: {
  boQuaId: string;
  chon: KhachTimThay | null;
  onChon: (k: KhachTimThay | null) => void;
  nhanKhoa?: string;
}) {
  const t = useT();
  const [q, setQ] = useState('');
  const tim = useTraCuuKhach(q, {});
  const ds = (tim.data ?? []).filter((k) => k.id !== boQuaId);

  if (chon) {
    return (
      <div className="flex items-center justify-between gap-2 rounded-control border border-line px-3 py-2">
        <span className="text-ink">
          {chon.hoTen} · {chon.maKhach} {chon.soDienThoai ? `· ${chon.soDienThoai}` : ''}
        </span>
        <Button size="sm" variant="ghost" onClick={() => onChon(null)}>
          {t('action.sua')}
        </Button>
      </div>
    );
  }
  return (
    <div className="space-y-1">
      <FormField label={t(nhanKhoa)} htmlFor={`chon-khach-${boQuaId}-${nhanKhoa}`}>
        <input
          id={`chon-khach-${boQuaId}-${nhanKhoa}`}
          className="field text-sm"
          placeholder={t('khachHang.timTheo')}
          value={q}
          onChange={(e) => setQ(e.target.value)}
        />
      </FormField>
      {ds.length > 0 ? (
        <ul className="max-h-48 divide-y divide-line overflow-y-auto rounded-control border border-line">
          {ds.map((k, i) => (
            <li key={k.id ?? `che-${i}`}>
              <button
                type="button"
                disabled={k.daChe || !k.id || k.ngungDung}
                onClick={() => onChon(k)}
                className="flex w-full items-center justify-between gap-2 px-3 py-1.5 text-left text-sm hover:bg-brand-tint disabled:cursor-not-allowed disabled:opacity-60"
              >
                <span>
                  {k.hoTen} {k.maKhach ? <span className="text-xs text-muted">{k.maKhach}</span> : null}
                </span>
                <span className="text-xs text-muted">
                  {k.soDienThoai ?? ''}
                  {k.daChe ? ` · ${t('khachHang.srs.ngoaiPhamVi')}` : ''}
                  {k.ngungDung ? ` · ${t('khachHang.srs.ngungDung')}` : ''}
                </span>
              </button>
            </li>
          ))}
        </ul>
      ) : q.trim().length >= 2 && !tim.isFetching ? (
        <p className="text-xs text-muted">{t('khachHang.khongCo')}</p>
      ) : null}
    </div>
  );
}
