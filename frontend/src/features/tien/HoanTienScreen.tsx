'use client';

import { useId, useRef, useState } from 'react';
import { useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { Button, Card, ConfirmDialog, FormField, Pagination, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { ALL_LOCATIONS, useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime, money } from '@/lib/format';
import { useDanhSachHoan, useLenhHoan } from './hooks/useTien';
import {
  TRANG_THAI_HOAN_TONE,
  type HanhDongHoan,
  type LocTrangThaiHoan,
  type PhuongThucTien,
  type YeuCauHoan,
} from './types';

/* Hàng chờ hoàn tiền (PAY-09, PAY-19): Kế toán trưởng duyệt, Ban điều hành duyệt khoản vượt
   ngưỡng, Thu ngân / Kế toán chi. Nút trên mỗi dòng lấy ĐÚNG từ `hanhDong` backend trả — backend
   đã tính quyền theo CLB và luật không tự duyệt, màn không tự đoán lại. Chi chuyển khoản / thẻ
   bắt buộc mã giao dịch; chi tiền mặt ra từ két của ca đang mở. */

const LOC: LocTrangThaiHoan[] = ['dang-mo', 'cho-duyet', 'cho-bdh-duyet', 'da-duyet', 'da-chi', 'tu-choi', 'da-huy', 'tat-ca'];
const PHUONG_THUC: PhuongThucTien[] = ['tien-mat', 'chuyen-khoan', 'the'];

type Lenh = { loai: HanhDongHoan; yc: YeuCauHoan };

/* Bộ lọc mặc định — hằng ngoài component (useTrangThaiUrl). Mặc định: yêu cầu còn mở. */
const LOC_HOAN = { trangThai: 'dang-mo' };

export function HoanTienScreen() {
  const t = useT();
  const uid = useId();
  const { current } = useLocationScope();
  const locationId = current === ALL_LOCATIONS ? undefined : current;
  /* Trang, số dòng, trạng thái trên URL (CHUAN_UI §5); đổi CLB về trang 1. */
  const dsUrl = useTrangThaiUrl({ phamVi: current, loc: LOC_HOAN });
  const trangThai = dsUrl.loc.trangThai as LocTrangThaiHoan;
  const setTrangThai = (v: LocTrangThaiHoan) => dsUrl.doiLoc({ trangThai: v });
  const q = useDanhSachHoan({ locationId, trangThai, page: dsUrl.trang, pageSize: dsUrl.kichThuoc });
  const khung = useRef<HTMLDivElement>(null);
  const lenh = useLenhHoan();

  const [dang, setDang] = useState<Lenh | null>(null);
  const [ghiChu, setGhiChu] = useState('');
  const [phuongThuc, setPhuongThuc] = useState<PhuongThucTien>('tien-mat');
  const [maGd, setMaGd] = useState('');
  const [taiKhoan, setTaiKhoan] = useState('');
  const [chuKy, setChuKy] = useState('');

  function mo(loai: HanhDongHoan, yc: YeuCauHoan) {
    lenh.reset();
    setGhiChu('');
    setPhuongThuc(yc.phuongThuc === 'khac' ? 'chuyen-khoan' : yc.phuongThuc);
    setMaGd('');
    setTaiKhoan('');
    setChuKy('');
    setDang({ loai, yc });
  }

  const loi = lenh.error instanceof ApiError ? lenh.error.fieldErrors : {};
  const thieuGhiChu = dang?.loai === 'tu-choi' && !ghiChu.trim();
  const thieuMaGd = dang?.loai === 'chi' && phuongThuc !== 'tien-mat' && !maGd.trim();

  function xacNhan() {
    if (!dang || thieuGhiChu || thieuMaGd) return;
    const id = dang.yc.id;
    const xong = { onSuccess: () => setDang(null) };
    switch (dang.loai) {
      case 'duyet':
        lenh.mutate({ loai: 'duyet', id, ghiChu: ghiChu.trim() || undefined }, xong);
        break;
      case 'tu-choi':
        lenh.mutate({ loai: 'tu-choi', id, ghiChu: ghiChu.trim() }, xong);
        break;
      case 'rut':
        lenh.mutate({ loai: 'rut', id }, xong);
        break;
      case 'chi':
        lenh.mutate(
          {
            loai: 'chi',
            id,
            input: {
              phuongThuc,
              maGiaoDich: maGd.trim() || undefined,
              taiKhoanNhan: taiKhoan.trim() || undefined,
              chuKyKhach: chuKy.trim() || undefined,
            },
          },
          xong,
        );
        break;
    }
  }

  const ds = q.data?.items ?? [];

  return (
    <div className="space-y-3">
      <Card className="flex flex-wrap items-end gap-3">
        <FormField label={t('chung.trangThai')} htmlFor={`${uid}-tt`}>
          <select
            id={`${uid}-tt`}
            className="field"
            value={trangThai}
            onChange={(e) => setTrangThai(e.target.value as LocTrangThaiHoan)}
          >
            {LOC.map((l) => (
              <option key={l} value={l}>
                {t(`dcTien.hoan.loc.${l}`)}
              </option>
            ))}
          </select>
        </FormField>
        <p className="pb-2 text-xs text-muted">{t('dcTien.hoan.moTaHangCho')}</p>
      </Card>

      <div ref={khung}>
      <Card className="p-0">
        <QueryState
          kieu="bang"
          isLoading={q.isLoading}
          isError={q.isError}
          error={q.error}
          isEmpty={ds.length === 0}
          emptyText={t('dcTien.hoan.trong')}
          onRetry={() => q.refetch()}
        >
          <Table>
            <thead>
              <tr>
                <Th>{t('dcTien.hoan.yeuCau')}</Th>
                <Th>{t('dcTien.congNo.hopDong')}</Th>
                <Th>{t('dcTien.hoan.lyDoCot')}</Th>
                <Th align="right">{t('chung.soTien')}</Th>
                <Th>{t('chung.trangThai')}</Th>
                <Th />
              </tr>
            </thead>
            <tbody>
              {ds.map((yc) => (
                <tr key={yc.id}>
                  <Td>
                    <div className="font-medium text-ink">#{yc.id}</div>
                    <div className="text-xs text-muted">
                      {yc.nguoiLap.ten} · {fmtDateTime(yc.luc)}
                    </div>
                  </Td>
                  <Td>
                    <div>{yc.maHopDong ?? yc.maDon}</div>
                    <div className="text-xs text-muted">
                      {yc.khachTen} · {yc.locationName}
                    </div>
                    <div className="text-xs text-muted">
                      {t('dcTien.hoan.phieuGocNgan', { so: yc.phieuThuGoc.so, soTien: money(yc.phieuThuGoc.soTien) })}
                    </div>
                  </Td>
                  <Td className="max-w-64">
                    <Pill>{t(`dcTien.hoan.lyDo.${yc.lyDo}`)}</Pill>
                    <div className="mt-0.5 text-xs text-muted">{yc.ghiChu}</div>
                  </Td>
                  <Td align="right">
                    <div className="font-semibold">{money(yc.soTien)}</div>
                    <div className="text-xs text-muted">{t(`dcTien.phuongThuc.${yc.phuongThuc}`)}</div>
                    {yc.canBdh ? <div className="text-xs text-warn">{t('dcTien.hoan.canBdh')}</div> : null}
                  </Td>
                  <Td>
                    <Pill tone={TRANG_THAI_HOAN_TONE[yc.trangThai]}>{t(`dcTien.hoan.trangThai.${yc.trangThai}`)}</Pill>
                    {yc.ktt ? (
                      <div className="text-xs text-muted">{t('dcTien.hoan.kttDuyet', { ten: yc.ktt.ten })}</div>
                    ) : null}
                    {yc.bdh ? (
                      <div className="text-xs text-muted">{t('dcTien.hoan.bdhDuyet', { ten: yc.bdh.ten })}</div>
                    ) : null}
                    {yc.nguoiTuChoi ? (
                      <div className="text-xs text-bad">
                        {t('dcTien.hoan.tuChoiBoi', { ten: yc.nguoiTuChoi.ten, ghiChu: yc.ghiChuQuyet ?? '' })}
                      </div>
                    ) : null}
                    {yc.nguoiChi ? (
                      <div className="text-xs text-muted">
                        {t('dcTien.hoan.daChiBoi', { ten: yc.nguoiChi.ten })}
                        {yc.phieuChi ? ` · ${yc.phieuChi.so}` : ''}
                        {yc.maGiaoDich ? ` · ${yc.maGiaoDich}` : ''}
                      </div>
                    ) : null}
                  </Td>
                  <Td align="right">
                    <div className="flex flex-wrap justify-end gap-1">
                      {yc.hanhDong.map((h) => (
                        <Button
                          key={h}
                          size="sm"
                          variant={h === 'tu-choi' || h === 'rut' ? 'ghost' : 'primary'}
                          onClick={() => mo(h, yc)}
                        >
                          {t(`dcTien.hoan.hanhDong.${h}`)}
                        </Button>
                      ))}
                    </div>
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        </QueryState>
      </Card>
      </div>
      {q.data ? (
        <Pagination
          page={q.data.page}
          pageCount={q.data.totalPages}
          onPageChange={dsUrl.doiTrang}
          tongSo={q.data.total}
          kichThuoc={dsUrl.kichThuoc}
          onKichThuoc={dsUrl.doiKichThuoc}
          cuonToi={khung}
        />
      ) : null}

      <ConfirmDialog
        open={dang !== null}
        onOpenChange={(o) => (o ? null : setDang(null))}
        title={dang ? t(`dcTien.hoan.hoi.${dang.loai}`, { id: dang.yc.id, soTien: money(dang.yc.soTien) }) : ''}
        description={dang ? `${dang.yc.maHopDong ?? dang.yc.maDon} · ${dang.yc.khachTen}` : undefined}
        confirmLabel={dang ? t(`dcTien.hoan.hanhDong.${dang.loai}`) : undefined}
        danger={dang?.loai === 'tu-choi' || dang?.loai === 'rut'}
        pending={lenh.isPending}
        onConfirm={xacNhan}
      >
        {dang && (dang.loai === 'duyet' || dang.loai === 'tu-choi') ? (
          <FormField
            label={t('chung.ghiChu')}
            htmlFor={`${uid}-gc`}
            required={dang.loai === 'tu-choi'}
            error={loi.ghiChu ?? (thieuGhiChu ? t('dcTien.hoan.canGhiChuTuChoi') : undefined)}
          >
            <textarea id={`${uid}-gc`} className="field min-h-16" value={ghiChu} onChange={(e) => setGhiChu(e.target.value)} />
          </FormField>
        ) : null}
        {dang && dang.loai === 'chi' ? (
          <div className="space-y-2.5">
            {dang.yc.lyDo === 'tra-thua' ? <p className="text-xs text-muted">{t('dcTien.hoan.chiTraThua')}</p> : null}
            <FormField label={t('dcTien.hoan.phuongThuc')} htmlFor={`${uid}-pt`} error={loi.phuongThuc}>
              <select
                id={`${uid}-pt`}
                className="field"
                value={phuongThuc}
                onChange={(e) => setPhuongThuc(e.target.value as PhuongThucTien)}
              >
                {PHUONG_THUC.map((p) => (
                  <option key={p} value={p}>
                    {t(`dcTien.phuongThuc.${p}`)}
                  </option>
                ))}
              </select>
            </FormField>
            {phuongThuc === 'tien-mat' ? (
              <>
                <p className="text-xs text-muted">{t('dcTien.hoan.chiTienMat')}</p>
                <FormField label={t('dcTien.hoan.chuKyKhach')} htmlFor={`${uid}-ck`} hint={t('dcTien.hoan.chuKyKhachGoiY')}>
                  <input id={`${uid}-ck`} className="field" value={chuKy} onChange={(e) => setChuKy(e.target.value)} />
                </FormField>
              </>
            ) : (
              <>
                <FormField
                  label={t('dcTien.hoan.maGiaoDich')}
                  htmlFor={`${uid}-gd`}
                  required
                  error={loi.maGiaoDich ?? (thieuMaGd ? t('dcTien.hoan.canMaGiaoDich') : undefined)}
                >
                  <input id={`${uid}-gd`} className="field" value={maGd} onChange={(e) => setMaGd(e.target.value)} />
                </FormField>
                <FormField label={t('dcTien.hoan.taiKhoanNhan')} htmlFor={`${uid}-tk`} error={loi.taiKhoanNhan}>
                  <input id={`${uid}-tk`} className="field" value={taiKhoan} onChange={(e) => setTaiKhoan(e.target.value)} />
                </FormField>
              </>
            )}
          </div>
        ) : null}
      </ConfirmDialog>
    </div>
  );
}
