'use client';

import type { ReactNode } from 'react';
import { Info } from 'lucide-react';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDate } from '@/lib/format';
import { soNgay } from '../../nhanSu';
import type { DayPart, NguoiRutGon } from '../../nhanSuTypes';
import { thuCua } from './nghiPhep';

/* Mảnh giao diện dùng lại trong khu Nghỉ & OFF: ô người, khoảng ngày, dòng
   quy tắc một câu, và hàm đọc lỗi field của một mutation. */

/** Tên đậm, dưới là "mã · CLB" chữ nhỏ. */
export function NguoiO({ nguoi }: { nguoi: NguoiRutGon }) {
  return (
    <div className="min-w-0">
      <p className="truncate font-semibold text-ink">{nguoi.hoTen}</p>
      <p className="truncate text-xs text-muted">
        {nguoi.maNhanVien}
        {nguoi.locationName ? ` · ${nguoi.locationName}` : ''}
      </p>
    </div>
  );
}

/** "Thứ 3, 12/05/2026" cho một ngày; "12/05 – 15/05/2026 · 4 ngày" cho khoảng. */
export function KhoangNgay({ tu, den, so, coThu, dayPart }: { tu: string; den: string; so?: number; coThu?: boolean; dayPart?: DayPart }) {
  const t = useT();
  const thu = coThu && tu === den ? thuCua(tu) : null;
  return (
    <span className="whitespace-nowrap tabular-nums">
      {thu !== null ? `${t(`nhanSu.thu.${thu}`)}, ` : ''}
      {tu === den ? fmtDate(tu) : `${fmtDate(tu)} – ${fmtDate(den)}`}
      {dayPart && dayPart !== 'full' ? <span className="text-muted"> · {t(`leave.dayPart.${dayPart}`)}</span> : null}
      {so !== undefined && so > 1 ? (
        <span className="text-muted"> · {t('nhanSu.chung.ngay', { so: soNgay(so) })}</span>
      ) : null}
    </span>
  );
}

/** Quy tắc nghiệp vụ gói trong một dòng chữ nhỏ — không viết thành đoạn. */
export function QuyTac({ children }: { children: ReactNode }) {
  return (
    <p className="flex items-start gap-1.5 text-xs text-muted">
      <Info className="mt-px h-3.5 w-3.5 shrink-0" aria-hidden />
      <span>{children}</span>
    </p>
  );
}

/** Lỗi của một field trong lỗi mutation (ProblemDetails), nếu có. */
export function loiTruong(err: unknown, ten: string): string | undefined {
  return err instanceof ApiError ? err.fieldError(ten) : undefined;
}
