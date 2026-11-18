'use client';

import { useMemo, useRef, useState } from 'react';
import { Plus, ShieldAlert } from 'lucide-react';
import { Button, Drawer, Pagination, QueryState, VungNhap } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useLocationScope } from '@/components/shell/LocationProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { coQuyenTaiClb } from '@/lib/auth/capabilities';
import { useOTimUrl, useTrangThaiUrl } from '@/lib/hooks/useTrangThaiUrl';
import { TaiKhoanDetail } from './components/TaiKhoanDetail';
import { TaiKhoanForm } from './components/TaiKhoanForm';
import { TaiKhoanTable } from './components/TaiKhoanTable';
import { useTaiKhoanDetail, useTaiKhoanList, useVaiTroKhaDung } from './hooks/useTaiKhoan';
import {
  useDatLaiMatKhau,
  useDoiTrangThaiTaiKhoan,
  useDoiVaiTroTaiKhoan,
  useTaoTaiKhoan,
} from './hooks/useTaiKhoanMutations';
import type { TaiKhoan, TaiKhoanListParams } from './types';

/* Màn Tài khoản.

   PHẠM VI LÀ ĐƠN VỊ, KHÔNG PHẢI CLB. Tài khoản không thuộc về một CLB — nó thuộc
   về đơn vị, và vai trò của nó mới có phạm vi CLB. Vì thế màn này KHÔNG lọc theo
   `useLocationScope().current` như màn Nhân viên: lọc đi thì một tài khoản có vai
   trò ở CLB khác sẽ biến mất khỏi danh sách trong khi nó vẫn đăng nhập được.
   `options` vẫn dùng — để biết người đang gán được phép gán tại những CLB nào.

   Backend kiểm quyền theo phạm vi ĐƠN VỊ (`requirePermission(..., null)`), nên
   cổng vào màn cũng tra quyền ở cấp đơn vị, không phải cấp CLB. */

/* Bộ lọc mặc định — hằng ngoài component (useTrangThaiUrl). */
const LOC_TK = { search: '', trangThai: '' };

type Panel = { mode: 'closed' } | { mode: 'create' } | { mode: 'detail'; id: string };

function fieldErrorsOf(err: unknown): Record<string, string> | undefined {
  return err instanceof ApiError ? err.fieldErrors : undefined;
}

/** Chữ ký của bộ vai trò máy chủ đang giữ — xem chỗ dùng làm `key`. */
function khoaVaiTro(tk: TaiKhoan): string {
  const tenant = tk.vaiTroTenant.map((vt) => vt.id).join(',');
  const clb = tk.vaiTroClb
    .map((c) => `${c.locationId}:${c.vaiTro.map((vt) => vt.id).join('+')}`)
    .join(',');
  return `${tk.id}|${tenant}|${clb}`;
}

export function TaiKhoanScreen() {
  const t = useT();
  const actor = useSession();
  const { options: clbKhaDung } = useLocationScope();

  /* Quyền cấp đơn vị: truyền locationId = null để `coQuyenTaiClb` chỉ nhìn vào
     `permissions` (grant tenant), bỏ qua `branchPermissions`. */
  const duocXem = coQuyenTaiClb(actor, 'ACCOUNT_VIEW', null);
  const duocQuanLy = coQuyenTaiClb(actor, 'ACCOUNT_MANAGE', null);
  const duocGanVaiTro = coQuyenTaiClb(actor, 'ACCOUNT_ROLE_ASSIGN', null);

  /* Trang, số dòng, bộ lọc nằm trên URL (CHUAN_UI §5). Tài khoản cấp đơn vị → không có phạm vi CLB. */
  const ds = useTrangThaiUrl({ loc: LOC_TK });
  const [chuTim, setChuTim] = useOTimUrl(ds.loc.search, (v) => ds.doiLoc({ search: v }));
  const chiHoatDong = ds.loc.trangThai === 'mo' || ds.loc.trangThai === 'khoa' ? ds.loc.trangThai : 'tat-ca';
  const page = ds.trang;
  const khung = useRef<HTMLDivElement>(null);
  const [panel, setPanel] = useState<Panel>({ mode: 'closed' });

  const debounced = ds.loc.search;

  const params: TaiKhoanListParams = useMemo(
    () => ({
      page,
      pageSize: ds.kichThuoc,
      search: debounced || undefined,
      dangHoatDong: chiHoatDong === 'tat-ca' ? undefined : chiHoatDong === 'mo',
    }),
    [page, ds.kichThuoc, debounced, chiHoatDong],
  );

  const list = useTaiKhoanList(params, duocXem);
  const vaiTro = useVaiTroKhaDung(duocXem);

  const activeId = panel.mode === 'detail' ? panel.id : null;
  const detail = useTaiKhoanDetail(activeId);

  const taoMut = useTaoTaiKhoan();
  const vaiTroMut = useDoiVaiTroTaiKhoan();
  const trangThaiMut = useDoiTrangThaiTaiKhoan();
  const matKhauMut = useDatLaiMatKhau();

  /* Không có ACCOUNT_VIEW thì màn không gọi API nào cả. Người dùng đến được đây
     qua URL trực tiếp (menu đã ẩn mục này) nên câu trả lời phải là một lời từ
     chối đọc được, không phải một bảng rỗng. */
  if (!duocXem) {
    return (
      <div className="flex items-start gap-3 rounded-card border border-line bg-surface p-6">
        <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-warn" aria-hidden />
        <div className="space-y-1">
          <p className="font-medium text-ink">{t('taiKhoan.thieuQuyenXem')}</p>
          <p className="text-sm text-muted">{t('taiKhoan.thieuQuyenXemMoTa')}</p>
        </div>
      </div>
    );
  }

  const rows = list.data?.items ?? [];
  /* Gỡ ra biến cục bộ: TypeScript không giữ được thu hẹp kiểu của `detail.data`
     bên trong các closure truyền xuống prop. */
  const chiTiet = detail.data;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-2">
        <input
          type="search"
          className="field max-w-xs flex-1"
          placeholder={t('taiKhoan.timKiem')}
          aria-label={t('taiKhoan.timKiem')}
          value={chuTim}
          onChange={(e) => setChuTim(e.target.value)}
        />
        <select
          className="field w-auto"
          value={chiHoatDong}
          onChange={(e) => ds.doiLoc({ trangThai: e.target.value === 'tat-ca' ? '' : e.target.value })}
          aria-label={t('chung.trangThai')}
        >
          <option value="tat-ca">{t('taiKhoan.locTatCa')}</option>
          <option value="mo">{t('taiKhoan.dangHoatDong')}</option>
          <option value="khoa">{t('taiKhoan.daKhoaNhan')}</option>
        </select>
        <div className="flex-1" />
        {duocQuanLy ? (
          <Button onClick={() => setPanel({ mode: 'create' })}>
            <Plus className="h-4 w-4" aria-hidden />
            {t('taiKhoan.capTaiKhoan')}
          </Button>
        ) : null}
      </div>

      <div ref={khung}>
      <QueryState
        kieu="bang"
        isLoading={list.isPending}
        isError={list.isError}
        error={list.error}
        isEmpty={rows.length === 0}
        onRetry={() => void list.refetch()}
        emptyText={t('taiKhoan.trong')}
      >
        <TaiKhoanTable rows={rows} onRowClick={(id) => setPanel({ mode: 'detail', id })} />
      </QueryState>
      </div>

      {list.data ? (
        <Pagination
          page={list.data.page}
          pageCount={list.data.totalPages}
          onPageChange={ds.doiTrang}
          tongSo={list.data.total}
          kichThuoc={ds.kichThuoc}
          onKichThuoc={ds.doiKichThuoc}
          cuonToi={khung}
        />
      ) : null}

      <Drawer
        open={panel.mode === 'create'}
        onOpenChange={(open) => !open && setPanel({ mode: 'closed' })}
        title={t('taiKhoan.capTaiKhoan')}
        description={t('taiKhoan.capTaiKhoanMoTa')}
        focusODau
      >
        <VungNhap>
        <TaiKhoanForm
          vaiTroKhaDung={vaiTro.data ?? []}
          clbKhaDung={clbKhaDung}
          duocGanVaiTro={duocGanVaiTro}
          pending={taoMut.isPending}
          fieldErrors={fieldErrorsOf(taoMut.error)}
          onCancel={() => setPanel({ mode: 'closed' })}
          onSubmit={(input) =>
            taoMut.mutate(input, { onSuccess: () => setPanel({ mode: 'closed' }) })
          }
        />
        </VungNhap>
      </Drawer>

      <Drawer
        open={panel.mode === 'detail'}
        onOpenChange={(open) => !open && setPanel({ mode: 'closed' })}
        title={t('taiKhoan.chiTiet')}
      >
        <QueryState
          isLoading={detail.isPending}
          isError={detail.isError}
          error={detail.error}
          onRetry={() => void detail.refetch()}
        >
          {chiTiet ? (
            <TaiKhoanDetail
              /* Gắn lại panel khi dữ liệu vai trò TỪ MÁY CHỦ đổi — đổi tài khoản,
                 hoặc vừa lưu xong. Không dùng `key={chiTiet.id}` đơn thuần: sau
                 một lần lưu id không đổi, nên ô chọn sẽ giữ nguyên trạng thái cũ
                 kể cả khi backend đã chuẩn hoá khác đi. */
              key={khoaVaiTro(chiTiet)}
              taiKhoan={chiTiet}
              vaiTroKhaDung={vaiTro.data ?? []}
              clbKhaDung={clbKhaDung}
              duocGanVaiTro={duocGanVaiTro}
              duocQuanLy={duocQuanLy}
              laChinhMinh={chiTiet.id === String(actor.id)}
              pending={
                vaiTroMut.isPending || trangThaiMut.isPending || matKhauMut.isPending
              }
              onLuuVaiTro={(input) => vaiTroMut.mutate({ id: chiTiet.id, input })}
              onDoiTrangThai={(dangHoatDong) =>
                trangThaiMut.mutate({ id: chiTiet.id, dangHoatDong })
              }
              onDatLaiMatKhau={(matKhauMoi) =>
                matKhauMut.mutate({ id: chiTiet.id, matKhauMoi })
              }
            />
          ) : null}
        </QueryState>
      </Drawer>
    </div>
  );
}
