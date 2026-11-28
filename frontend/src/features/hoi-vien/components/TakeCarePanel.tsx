import { useRef, useState } from 'react';
import { HeartHandshake, Pencil, Trash2, UserRoundCog } from 'lucide-react';
import {
  Button,
  ChonMot,
  ConfirmDialog,
  FormField,
  HopThoai,
  NgayGioInput,
  NhomChon,
  Pagination,
  Pill,
  QueryState,
} from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime } from '@/lib/format';
import { useChuaLuu } from '@/lib/hooks/useChuaLuu';
import { useEnterChuyenO } from '@/lib/hooks/useEnterChuyenO';
import { useFocusLoiDau } from '@/lib/hooks/useFocusLoiDau';
import { useMembershipEmployees } from '../hooks/useMembershipQueries';
import {
  useGhiTakeCare,
  useGiaoTakeCare,
  useLichSuTakeCare,
  useSuaTakeCare,
  useXoaTakeCare,
} from '../hooks/useTakeCare';
import type { HoiVien, TakeCare, VaiTroTakeCare } from '../types';

/* Tab Take care của hồ sơ hội viên: lịch sử (mới nhất trước) + ghi một lần take care.
   Ai ghi được và ghi vai trò nào do backend trả trong `takeCareDuocGhi`.
   Quản lý (`takeCareQuanLy`) còn sửa / xoá từng lần và đổi Sale / PT take care. */
interface Props {
  hoiVien: HoiVien;
  queryScope: object;
}

const GHI_CHU_TOI_DA = 500;
const FORM_ID = 'hoi-vien-ghi-take-care';
const FORM_GIAO_ID = 'hoi-vien-giao-take-care';

type Hop =
  | { loai: 'dong' }
  | { loai: 'ghi'; lan: number }
  | { loai: 'sua'; lan: TakeCare }
  | { loai: 'giao'; vaiTro: VaiTroTakeCare };

export function TakeCarePanel({ hoiVien, queryScope }: Props) {
  const t = useT();
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [hop, setHop] = useState<Hop>({ loai: 'dong' });
  /* Mỗi lần mở là một form mới (key đổi): vai trò đầu tiên được ghi, thời điểm = bây giờ. */
  const [lanMo, setLanMo] = useState(0);
  const [canXoa, setCanXoa] = useState<TakeCare | null>(null);
  const khung = useRef<HTMLDivElement>(null);
  const lichSu = useLichSuTakeCare(hoiVien.id, page, pageSize, queryScope);
  const xoa = useXoaTakeCare(hoiVien.id);
  const duocGhi = hoiVien.takeCareDuocGhi;
  const quanLy = hoiVien.takeCareQuanLy;
  const data = lichSu.data;
  const tenVaiTro = (v: VaiTroTakeCare) => t(v === 'pt' ? 'hoiVien.takeCare.vaiTroPt' : 'hoiVien.takeCare.vaiTroSale');
  const moHop = (h: Hop) => {
    setLanMo((n) => n + 1);
    setHop(h);
  };
  const dongHop = (open: boolean) => {
    if (!open) setHop({ loai: 'dong' });
  };

  return (
    <div ref={khung} className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-sm text-muted">
          {t('hoiVien.takeCare.phuTrach', {
            sale: hoiVien.saleTakeCareTen ?? '—',
            pt: hoiVien.ptTakeCareTen ?? '—',
          })}
        </p>
        <div className="flex flex-wrap gap-2">
          {quanLy ? (
            <>
              <Button size="sm" variant="ghost" onClick={() => moHop({ loai: 'giao', vaiTro: 'sale' })}>
                <UserRoundCog className="h-4 w-4" aria-hidden />
                {t('hoiVien.takeCare.doiSale')}
              </Button>
              <Button size="sm" variant="ghost" onClick={() => moHop({ loai: 'giao', vaiTro: 'pt' })}>
                <UserRoundCog className="h-4 w-4" aria-hidden />
                {t('hoiVien.takeCare.doiPt')}
              </Button>
            </>
          ) : null}
          {duocGhi.length > 0 ? (
            <Button size="sm" onClick={() => moHop({ loai: 'ghi', lan: lanMo + 1 })}>
              <HeartHandshake className="h-4 w-4" aria-hidden />
              {t('hoiVien.takeCare.ghi')}
            </Button>
          ) : null}
        </div>
      </div>

      <QueryState
        isLoading={lichSu.isLoading}
        isError={lichSu.isError}
        error={lichSu.error}
        onRetry={() => lichSu.refetch()}
        isEmpty={data !== undefined && data.items.length === 0}
        emptyText={t('hoiVien.takeCare.chuaCo')}
      >
        {data ? (
          <>
            <ul className="divide-y divide-line">
              {data.items.map((lan) => (
                <li key={lan.id} className="flex items-start gap-2 py-2.5">
                  <div className="min-w-0 flex-1 space-y-1">
                    <div className="flex flex-wrap items-center gap-2 text-sm">
                      <Pill tone={lan.vaiTro === 'pt' ? 'ok' : 'default'}>{tenVaiTro(lan.vaiTro)}</Pill>
                      <span className="font-medium text-ink">{lan.nhanVienTen}</span>
                      <span className="tabular-nums text-muted">{fmtDateTime(lan.thoiDiem)}</span>
                      {lan.daSua ? <span className="text-xs text-muted">({t('hoiVien.takeCare.daSuaNhan')})</span> : null}
                    </div>
                    <p className="whitespace-pre-wrap break-words text-sm text-ink">{lan.ghiChu}</p>
                  </div>
                  {quanLy ? (
                    <div className="flex shrink-0 gap-1">
                      <Button
                        size="icon"
                        variant="ghost"
                        aria-label={t('hoiVien.takeCare.sua')}
                        onClick={() => moHop({ loai: 'sua', lan })}
                      >
                        <Pencil className="h-4 w-4" aria-hidden />
                      </Button>
                      <Button
                        size="icon"
                        variant="ghost"
                        aria-label={t('hoiVien.takeCare.xoa')}
                        onClick={() => setCanXoa(lan)}
                      >
                        <Trash2 className="h-4 w-4" aria-hidden />
                      </Button>
                    </div>
                  ) : null}
                </li>
              ))}
            </ul>
            {data.total > 20 ? (
              <Pagination
                page={data.page}
                pageCount={data.totalPages}
                onPageChange={setPage}
                tongSo={data.total}
                kichThuoc={pageSize}
                onKichThuoc={(k) => {
                  setPageSize(k);
                  setPage(1);
                }}
                cuonToi={khung}
              />
            ) : null}
          </>
        ) : null}
      </QueryState>

      {hop.loai === 'ghi' || hop.loai === 'sua' ? (
        <GhiTakeCareHop
          key={lanMo}
          open
          onOpenChange={dongHop}
          memberId={hoiVien.id}
          hoTen={hoiVien.hoTen}
          duocGhi={duocGhi}
          sua={hop.loai === 'sua' ? hop.lan : undefined}
          onXong={() => {
            setHop({ loai: 'dong' });
            if (hop.loai === 'ghi') setPage(1);
          }}
        />
      ) : null}

      {hop.loai === 'giao' ? (
        <GiaoTakeCareHop
          key={lanMo}
          onOpenChange={dongHop}
          hoiVien={hoiVien}
          vaiTro={hop.vaiTro}
          queryScope={queryScope}
          onXong={() => setHop({ loai: 'dong' })}
        />
      ) : null}

      <ConfirmDialog
        open={canXoa !== null}
        onOpenChange={(open) => {
          if (!open) setCanXoa(null);
        }}
        title={t('hoiVien.takeCare.xoa')}
        description={
          canXoa
            ? t('hoiVien.takeCare.xoaCanhBao', {
                vaiTro: tenVaiTro(canXoa.vaiTro),
                nhanVien: canXoa.nhanVienTen,
                luc: fmtDateTime(canXoa.thoiDiem),
              })
            : undefined
        }
        confirmLabel={t('hoiVien.takeCare.xoa')}
        danger
        pending={xoa.isPending}
        onConfirm={() => {
          if (canXoa) xoa.mutate(canXoa.id, { onSuccess: () => setCanXoa(null) });
        }}
      />
    </div>
  );
}

/** 'YYYY-MM-DDTHH:mm' theo giờ máy (người dùng ở VN) — giá trị của NgayGioInput. */
function cucBo(d: Date): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`;
}

interface HopProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  memberId: string;
  hoTen: string;
  duocGhi: VaiTroTakeCare[];
  /** Có = quản lý sửa lần này (vai trò, người chăm sóc giữ nguyên). */
  sua?: TakeCare;
  onXong: () => void;
}

function GhiTakeCareHop({ open, onOpenChange, memberId, hoTen, duocGhi, sua, onXong }: HopProps) {
  const t = useT();
  const formRef = useRef<HTMLFormElement>(null);
  const ghi = useGhiTakeCare(memberId);
  const suaMut = useSuaTakeCare(memberId);
  const m = sua ? suaMut : ghi;
  const [banDau] = useState<{ vaiTro: VaiTroTakeCare; thoiDiem: string; ghiChu: string }>(() =>
    sua
      ? { vaiTro: sua.vaiTro, thoiDiem: cucBo(new Date(sua.thoiDiem)), ghiChu: sua.ghiChu }
      : { vaiTro: duocGhi[0] ?? 'sale', thoiDiem: cucBo(new Date()), ghiChu: '' },
  );
  const [form, setForm] = useState(banDau);
  const chuaLuu = useChuaLuu(banDau, form);
  const loi = m.error instanceof ApiError ? m.error : undefined;
  useEnterChuyenO(formRef, open);
  useFocusLoiDau(formRef, m.error);

  function gui(e: React.FormEvent) {
    e.preventDefault();
    if (m.isPending) return;
    /* Giờ nhập là giờ Việt Nam; gửi kèm múi giờ để backend lưu đúng thời điểm. */
    const thoiDiem = form.thoiDiem ? `${form.thoiDiem}:00+07:00` : undefined;
    const ghiChu = form.ghiChu.trim();
    if (sua) {
      if (!thoiDiem) return;
      suaMut.mutate({ takeCareId: sua.id, input: { thoiDiem, ghiChu } }, { onSuccess: onXong });
    } else {
      ghi.mutate({ vaiTro: form.vaiTro, thoiDiem, ghiChu }, { onSuccess: onXong });
    }
  }

  return (
    <HopThoai
      open={open}
      onOpenChange={onOpenChange}
      title={t(sua ? 'hoiVien.takeCare.sua' : 'hoiVien.takeCare.ghi')}
      description={sua ? `${hoTen} · ${sua.nhanVienTen}` : hoTen}
      chuaLuu={chuaLuu && !m.isPending}
      focusODau
    >
      <form id={FORM_ID} ref={formRef} onSubmit={gui} className="space-y-3">
        <FormField label={t('hoiVien.takeCare.vaiTro')} required error={loi?.fieldError('vaiTro')}>
          {!sua && duocGhi.length > 1 ? (
            <NhomChon
              aria-label={t('hoiVien.takeCare.vaiTro')}
              value={form.vaiTro}
              onChange={(v) => setForm({ ...form, vaiTro: v })}
              options={[
                { value: 'sale', label: t('hoiVien.takeCare.vaiTroSale') },
                { value: 'pt', label: t('hoiVien.takeCare.vaiTroPt') },
              ]}
            />
          ) : (
            <p className="text-sm text-ink">
              {t(form.vaiTro === 'pt' ? 'hoiVien.takeCare.vaiTroPt' : 'hoiVien.takeCare.vaiTroSale')}
            </p>
          )}
        </FormField>
        <FormField
          label={t('hoiVien.takeCare.thoiDiem')}
          htmlFor="take-care-thoi-diem"
          required
          error={loi?.fieldError('thoiDiem')}
        >
          <NgayGioInput
            id="take-care-thoi-diem"
            className="field"
            value={form.thoiDiem}
            onChange={(e) => setForm({ ...form, thoiDiem: e.target.value })}
          />
        </FormField>
        <FormField
          label={t('hoiVien.takeCare.ghiChu')}
          htmlFor="take-care-ghi-chu"
          required
          hint={t('hoiVien.takeCare.ghiChuConLai', { n: GHI_CHU_TOI_DA - form.ghiChu.length })}
          error={loi?.fieldError('ghiChu')}
        >
          <textarea
            id="take-care-ghi-chu"
            className="field min-h-24"
            maxLength={GHI_CHU_TOI_DA}
            value={form.ghiChu}
            onChange={(e) => setForm({ ...form, ghiChu: e.target.value })}
          />
        </FormField>
        <div className="flex justify-end gap-2 pt-1">
          <Button variant="ghost" onClick={() => onOpenChange(false)} disabled={m.isPending}>
            {t('action.huy')}
          </Button>
          <Button
            type="submit"
            form={FORM_ID}
            disabled={m.isPending || form.ghiChu.trim() === '' || (sua !== undefined && !form.thoiDiem)}
          >
            {t('action.luu')}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}

interface GiaoProps {
  onOpenChange: (open: boolean) => void;
  hoiVien: HoiVien;
  vaiTro: VaiTroTakeCare;
  queryScope: object;
  onXong: () => void;
}

/** Quản lý đổi Sale / PT take care: một nhân viên cho mọi gói còn hạn, từ bây giờ, có lý do. */
function GiaoTakeCareHop({ onOpenChange, hoiVien, vaiTro, queryScope, onXong }: GiaoProps) {
  const t = useT();
  const formRef = useRef<HTMLFormElement>(null);
  const m = useGiaoTakeCare(hoiVien.id);
  const nhanVien = useMembershipEmployees(queryScope, true);
  const [banDau] = useState({ nhanVienId: '', lyDo: '' });
  const [form, setForm] = useState(banDau);
  const chuaLuu = useChuaLuu(banDau, form);
  const loi = m.error instanceof ApiError ? m.error : undefined;
  useEnterChuyenO(formRef, true);
  useFocusLoiDau(formRef, m.error);
  const tenVaiTro = t(vaiTro === 'pt' ? 'hoiVien.takeCare.vaiTroPt' : 'hoiVien.takeCare.vaiTroSale');
  const hienTai = (vaiTro === 'pt' ? hoiVien.ptTakeCareTen : hoiVien.saleTakeCareTen) ?? '—';

  function gui(e: React.FormEvent) {
    e.preventDefault();
    if (m.isPending || !form.nhanVienId) return;
    m.mutate({ vaiTro, nhanVienId: form.nhanVienId, lyDo: form.lyDo.trim() }, { onSuccess: onXong });
  }

  return (
    <HopThoai
      open
      onOpenChange={onOpenChange}
      title={t('hoiVien.takeCare.doiTieuDe', { vaiTro: tenVaiTro })}
      description={t('hoiVien.takeCare.doiMoTa', { hoTen: hoiVien.hoTen, hienTai })}
      chuaLuu={chuaLuu && !m.isPending}
      focusODau
    >
      <form id={FORM_GIAO_ID} ref={formRef} onSubmit={gui} className="space-y-3">
        <FormField
          label={t('hoiVien.takeCare.nhanVien')}
          htmlFor="take-care-nhan-vien"
          required
          hint={t('hoiVien.takeCare.nhanVienGoiY')}
          error={loi?.fieldError('nhanVienId')}
        >
          <QueryState
            isLoading={nhanVien.isLoading}
            isError={nhanVien.isError}
            error={nhanVien.error}
            onRetry={() => nhanVien.refetch()}
          >
            <ChonMot
              id="take-care-nhan-vien"
              placeholder={t('hoiVien.takeCare.chonNhanVien')}
              giaTri={form.nhanVienId}
              onChange={(v) => setForm({ ...form, nhanVienId: v ?? '' })}
              muc={(nhanVien.data ?? [])
                .filter((nv) => nv.employmentStatus !== 'terminated')
                .map((nv) => ({
                  giaTri: nv.id,
                  nhan: nv.displayName ?? nv.fullName,
                  phu: `${nv.employeeCode} · ${nv.homeBranchName ?? '—'}`,
                }))}
            />
          </QueryState>
        </FormField>
        <FormField
          label={t('hoiVien.takeCare.lyDo')}
          htmlFor="take-care-ly-do"
          required
          hint={t('hoiVien.takeCare.ghiChuConLai', { n: GHI_CHU_TOI_DA - form.lyDo.length })}
          error={loi?.fieldError('lyDo')}
        >
          <textarea
            id="take-care-ly-do"
            className="field min-h-20"
            maxLength={GHI_CHU_TOI_DA}
            value={form.lyDo}
            onChange={(e) => setForm({ ...form, lyDo: e.target.value })}
          />
        </FormField>
        <div className="flex justify-end gap-2 pt-1">
          <Button variant="ghost" onClick={() => onOpenChange(false)} disabled={m.isPending}>
            {t('action.huy')}
          </Button>
          <Button
            type="submit"
            form={FORM_GIAO_ID}
            disabled={m.isPending || !form.nhanVienId || form.lyDo.trim() === ''}
          >
            {t('action.luu')}
          </Button>
        </div>
      </form>
    </HopThoai>
  );
}
