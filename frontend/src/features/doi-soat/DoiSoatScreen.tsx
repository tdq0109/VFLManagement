'use client';

import { useState } from 'react';
import { CheckCircle2, ChevronDown, ChevronRight, PlayCircle, ShieldAlert, TriangleAlert } from 'lucide-react';
import { Button, QueryState } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { useBangDoiSoat, useChiTietDoiSoat, useKichHoatDenHan } from './hooks/useDoiSoat';
import type { MaTinHieu, TinHieu } from './types';

/* Màn Đối soát vận hành — tiêu chí nghiệm thu §20 dòng 12.

   VÌ SAO MÀN NÀY TỒN TẠI. Mọi lỗi nghiêm trọng của đợt này có cùng một hình dạng: hệ thống báo
   thành công trong khi kết quả không có thật, và không ai biết cho tới khi một khách đến quầy.
   Hợp đồng `completed` mà gói `pending`; phiếu thu không có dòng phân bổ; gói `active` với 0
   quyền lợi. Cả ba đều sống hàng tuần trước khi có người tình cờ nhìn thấy.

   PHẠM VI LÀ ĐƠN VỊ. Số liệu gộp tiền, hợp đồng và gói của toàn đơn vị, nên cổng vào tra quyền
   ở cấp đơn vị (`locationId = null`) — khớp `requirePermission(..., null)` ở backend. Một
   trưởng CLB xem được màn này là xem được doanh thu CLB khác. */

/** Ô đếm của một tín hiệu. Bấm vào để mở danh sách bản ghi lệch. */
function TheTinHieu({
  tinHieu,
  dangMo,
  onToggle,
}: {
  tinHieu: TinHieu;
  dangMo: boolean;
  onToggle: () => void;
}) {
  const t = useT();
  const coVanDe = tinHieu.soLuong > 0;
  /* Ba mức, không phải hai: LỖI (đỏ), việc-cần-làm (vàng), sạch (xám). Gộp hai mức đầu sẽ
     khiến bảng lúc nào cũng đỏ vì danh sách gói chờ xử lý gần như luôn khác 0, và một bảng
     lúc nào cũng đỏ thì không ai nhìn nữa. */
  const tone = !coVanDe
    ? 'border-line'
    : tinHieu.nghiemTrong
      ? 'border-bad/40 bg-bad/5'
      : 'border-warn/40 bg-warn/5';

  return (
    <div className={`rounded-card border ${tone}`}>
      <button
        type="button"
        onClick={onToggle}
        disabled={!coVanDe}
        className="flex w-full items-start gap-3 p-4 text-left disabled:cursor-default"
      >
        {coVanDe ? (
          <TriangleAlert
            className={`mt-0.5 h-5 w-5 shrink-0 ${tinHieu.nghiemTrong ? 'text-bad' : 'text-warn'}`}
            aria-hidden
          />
        ) : (
          <CheckCircle2 className="mt-0.5 h-5 w-5 shrink-0 text-ok" aria-hidden />
        )}
        <div className="min-w-0 flex-1">
          <p className="font-medium text-ink">{t(`doiSoat.tinHieu.${tinHieu.ma}`)}</p>
          <p className="text-sm text-muted">{t(`doiSoat.tinHieuMoTa.${tinHieu.ma}`)}</p>
        </div>
        <span
          className={`shrink-0 text-2xl font-semibold tabular-nums ${
            coVanDe ? (tinHieu.nghiemTrong ? 'text-bad' : 'text-warn') : 'text-muted'
          }`}
        >
          {tinHieu.soLuong}
        </span>
        {coVanDe ? (
          dangMo ? (
            <ChevronDown className="mt-1 h-4 w-4 shrink-0 text-muted" aria-hidden />
          ) : (
            <ChevronRight className="mt-1 h-4 w-4 shrink-0 text-muted" aria-hidden />
          )
        ) : null}
      </button>
      {dangMo ? <ChiTiet ma={tinHieu.ma} /> : null}
    </div>
  );
}

/**
 * Bảng bản ghi lệch.
 *
 * Cột dựng từ khoá của dòng đầu, không khai cứng: sáu tín hiệu có sáu bộ cột khác nhau, và
 * khai cứng sẽ là sáu chỗ phải sửa mỗi lần backend thêm một cột chẩn đoán.
 */
function ChiTiet({ ma }: { ma: MaTinHieu }) {
  const t = useT();
  const q = useChiTietDoiSoat(ma);
  const rows = q.data ?? [];
  const cols = rows.length > 0 ? Object.keys(rows[0]!) : [];

  return (
    <div className="border-t border-line p-4">
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} onRetry={q.refetch}>
        {rows.length === 0 ? (
          <p className="text-sm text-muted">{t('doiSoat.khongConLech')}</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-line text-left text-muted">
                  {cols.map((c) => (
                    <th key={c} className="whitespace-nowrap px-2 py-1 font-medium">
                      {c}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {rows.map((row, i) => (
                  // Không có id ổn định cho mọi view — chỉ số dòng là khoá đúng ở đây, vì
                  // bảng này chỉ đọc và không sắp xếp lại.
                  <tr key={i} className="border-b border-line/50">
                    {cols.map((c) => (
                      <td key={c} className="whitespace-nowrap px-2 py-1 text-ink">
                        {row[c] ?? '—'}
                      </td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </QueryState>
    </div>
  );
}

export function DoiSoatScreen() {
  const t = useT();
  const actor = useSession();

  const duocXem = coQuyenTaiClb(actor, 'RECONCILIATION_VIEW', null);
  const duocChay = coQuyenTaiClb(actor, 'MEMBERSHIP_ACTIVATION_RETRY', null);

  const [dangMo, setDangMo] = useState<MaTinHieu | null>(null);
  const bang = useBangDoiSoat(duocXem);
  const chay = useKichHoatDenHan();

  /* Thiếu quyền thì màn không gọi API nào. Người dùng đến được đây qua URL trực tiếp (menu đã
     ẩn mục này), nên câu trả lời phải là một lời từ chối đọc được, không phải bảng rỗng. */
  if (!duocXem) {
    return (
      <div className="flex items-start gap-3 rounded-card border border-line bg-surface p-6">
        <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-warn" />
        <div className="space-y-1">
          <p className="font-medium text-ink">{t('doiSoat.thieuQuyen')}</p>
          <p className="text-sm text-muted">{t('doiSoat.thieuQuyenMoTa')}</p>
        </div>
      </div>
    );
  }

  const data = bang.data;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        {data ? (
          <p className={`text-sm font-medium ${data.sach ? 'text-ok' : 'text-bad'}`}>
            {data.sach ? t('doiSoat.sach') : t('doiSoat.coLech')}
          </p>
        ) : (
          <span />
        )}
        {duocChay ? (
          <Button
            size="sm"
            variant="ghost"
            disabled={chay.isPending}
            onClick={() => chay.mutate(undefined)}
          >
            <PlayCircle className="h-4 w-4" />
            {t('doiSoat.kichHoat.nut')}
          </Button>
        ) : null}
      </div>

      <QueryState
        isLoading={bang.isLoading}
        isError={bang.isError}
        error={bang.error}
        onRetry={bang.refetch}
      >
        <div className="space-y-3">
          {(data?.tinHieu ?? []).map((th) => (
            <TheTinHieu
              key={th.ma}
              tinHieu={th}
              dangMo={dangMo === th.ma}
              onToggle={() => setDangMo(dangMo === th.ma ? null : th.ma)}
            />
          ))}
        </div>
      </QueryState>
    </div>
  );
}
