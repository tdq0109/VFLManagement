'use client';

import { useId, useMemo, useRef, useState } from 'react';
import { Button, FormField, MoneyInput, QueryState, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { money } from '@/lib/format';
import { useLapHoan, usePhieuThuGoc } from '../hooks/useTien';
import type { PhuongThucTien } from '../types';

/* ĐIỂM MÓC ĐỢT C (giám sát) — form lập yêu cầu hoàn tiền (PAY-09), dùng chung:
     · c_goi gắn vào màn huỷ gói (lyDo = 'huy-goi', changeRequestId bắt buộc) — MEM-10, PTP-09;
     · c_tien dùng cho 'thu-nham' trên màn hợp đồng / hàng chờ hoàn.
   Thân do c_tien viết; chữ ký props do giám sát chốt, chỉ được THÊM prop tuỳ chọn.

   Số tiền do người lập NHẬP (PAY-09 "hệ thống không tự tính") — form chỉ hiện trần "còn hoàn
   được" của từng phiếu gốc để người lập khỏi đoán; backend kiểm lại (REFUND_EXCEEDS_BALANCE).
   Phương thức mặc định theo phiếu gốc (PAY-09 "ưu tiên phương thức gốc"). Hoàn trên ngưỡng
   (2.000.000 đ mặc định) cần thêm Ban điều hành — backend quyết, form chỉ nhắc. */

export type LyDoHoan = 'huy-goi' | 'thu-nham' | 'tra-thua';

export interface YeuCauHoanFormProps {
  /** orders.id của đơn có khoản thu gốc. */
  orderId: string;
  /** CLB của đơn (kiểm quyền REFUND_REQUEST theo CLB). */
  locationId: string;
  lyDo: LyDoHoan;
  /** membership_change_requests.id của yêu cầu huỷ đã áp dụng — bắt buộc khi lyDo = 'huy-goi'. */
  changeRequestId?: string;
  membershipId?: string;
  /** Gọi sau khi lập yêu cầu thành công, kèm id yêu cầu hoàn. */
  onXong?: (refundRequestId: string) => void;
  onHuy?: () => void;
}

const PHUONG_THUC: PhuongThucTien[] = ['tien-mat', 'chuyen-khoan', 'the'];

function khoaMoi(): string {
  return globalThis.crypto?.randomUUID?.() ?? `hoan-${Date.now()}-${Math.random()}`;
}

export function YeuCauHoanForm({
  orderId,
  lyDo,
  changeRequestId,
  membershipId,
  onXong,
  onHuy,
}: YeuCauHoanFormProps) {
  const t = useT();
  const uid = useId();
  const phieuQ = usePhieuThuGoc(orderId);
  const lap = useLapHoan();
  /* Một khoá chống lặp cho cả vòng đời form: bấm lại sau lỗi mạng không lập yêu cầu thứ hai. */
  const khoa = useRef(khoaMoi());

  const ds = useMemo(() => phieuQ.data ?? [], [phieuQ.data]);
  const [chon, setChon] = useState<string>('');
  const goc = ds.find((p) => p.id === chon) ?? ds.find((p) => p.conHoanDuoc > 0);
  const [soTien, setSoTien] = useState<number>(0);
  const [phuongThuc, setPhuongThuc] = useState<PhuongThucTien | ''>('');
  const [ghiChu, setGhiChu] = useState('');

  const loi = lap.error instanceof ApiError ? lap.error.fieldErrors : {};
  const pt = phuongThuc || goc?.phuongThuc || 'tien-mat';
  const vuot = goc ? soTien > goc.conHoanDuoc : false;
  const thieuLyDo = lyDo === 'thu-nham' && !ghiChu.trim();
  const thieuHuy = lyDo === 'huy-goi' && !changeRequestId;
  const chan = !goc || soTien <= 0 || vuot || thieuLyDo || thieuHuy || lyDo === 'tra-thua';

  function gui() {
    if (!goc || chan) return;
    lap.mutate(
      {
        orderId,
        phieuThuGocId: goc.id,
        lyDo: lyDo === 'huy-goi' ? 'huy-goi' : 'thu-nham',
        changeRequestId,
        membershipId,
        soTien,
        phuongThuc: pt,
        ghiChu: ghiChu.trim() || undefined,
        idempotencyKey: khoa.current,
      },
      { onSuccess: (yc) => onXong?.(yc.id) },
    );
  }

  return (
    <VungNhap className="space-y-3">
      <p className="text-sm text-muted">{t(`dcTien.hoan.moTaLyDo.${lyDo}`)}</p>
      {thieuHuy ? <p className="text-xs text-bad">{t('dcTien.hoan.canHuyGoi')}</p> : null}

      <QueryState
        isLoading={phieuQ.isLoading}
        isError={phieuQ.isError}
        error={phieuQ.error}
        isEmpty={ds.length === 0}
        emptyText={t('dcTien.hoan.khongCoPhieuGoc')}
        onRetry={() => phieuQ.refetch()}
      >
        <FormField label={t('dcTien.hoan.phieuGoc')} htmlFor={`${uid}-goc`} error={loi.phieuThuGocId} required>
          <select
            id={`${uid}-goc`}
            className="field"
            value={goc?.id ?? ''}
            onChange={(e) => setChon(e.target.value)}
          >
            {ds.map((p) => (
              <option key={p.id} value={p.id} disabled={p.conHoanDuoc <= 0}>
                {t('dcTien.hoan.dongPhieuGoc', {
                  so: p.so,
                  soTien: money(p.soTien),
                  con: money(p.conHoanDuoc),
                })}
              </option>
            ))}
          </select>
        </FormField>

        <div className="grid grid-cols-1 gap-2.5 md:grid-cols-2">
          <FormField label={t('dcTien.hoan.soTien')} htmlFor={`${uid}-tien`} error={loi.soTien} required>
            <MoneyInput id={`${uid}-tien`} value={soTien} onValueChange={setSoTien} placeholder="0" />
          </FormField>
          <FormField label={t('dcTien.hoan.phuongThuc')} htmlFor={`${uid}-pt`} error={loi.phuongThuc} required>
            <select
              id={`${uid}-pt`}
              className="field"
              value={pt}
              onChange={(e) => setPhuongThuc(e.target.value as PhuongThucTien)}
            >
              {PHUONG_THUC.map((p) => (
                <option key={p} value={p}>
                  {t(`dcTien.phuongThuc.${p}`)}
                </option>
              ))}
            </select>
          </FormField>
        </div>
        {goc ? (
          <p className={vuot ? 'text-xs text-bad' : 'text-xs text-muted'}>
            {t('dcTien.hoan.conHoanDuoc', { soTien: money(goc.conHoanDuoc) })}
          </p>
        ) : null}

        <FormField
          label={t('dcTien.hoan.ghiChu')}
          htmlFor={`${uid}-gc`}
          error={loi.ghiChu}
          required={lyDo === 'thu-nham'}
        >
          <textarea
            id={`${uid}-gc`}
            className="field min-h-16"
            value={ghiChu}
            onChange={(e) => setGhiChu(e.target.value)}
            placeholder={t('dcTien.hoan.ghiChuGoiY')}
          />
        </FormField>
        <p className="text-xs text-muted">{t('dcTien.hoan.nhacDuyet')}</p>
      </QueryState>

      <div className="flex justify-end gap-2">
        {onHuy ? (
          <Button variant="ghost" onClick={onHuy}>
            {t('dcTien.boQua')}
          </Button>
        ) : null}
        <Button data-nut-luu disabled={chan || lap.isPending} onClick={gui}>
          {lap.isPending ? t('dcTien.dangGui') : t('dcTien.hoan.lap')}
        </Button>
      </div>
    </VungNhap>
  );
}
