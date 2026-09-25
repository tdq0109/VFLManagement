'use client';

import { useMemo, useState } from 'react';
import { Lock, Plus } from 'lucide-react';
import { Button, Card, ConfirmDialog, Pill, QueryState, Table, Td, Th } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { fmtDateTime, money } from '@/lib/format';
import { useDanhSachPhieu } from '../../hooks/useNhanSu';
import { usePhatHanhPhieu } from '../../hooks/useNhanSuMutations';
import { xuatCsv } from '../../nhanSu';
import type { PhieuLuong } from '../../nhanSuTypes';
import { DaiSo } from '../nhan-su/BangSo';
import { HangKhongKhop, TenNguoi, khopNguoi, tenFile, tong, type DungCongCu } from './chung';
import { PhieuLuongDrawer } from './PhieuLuongDrawer';

/* Mục Phiếu lương (Giám đốc / CEO). Kỳ = tháng trên thanh công cụ.
   Danh sách gọn: người · thực nhận · trạng thái · thao tác; soạn / xem trong
   ngăn kéo. Phát hành là bước khoá phiếu và cho nhân viên thấy nên luôn qua
   hộp xác nhận; chỉ CEO có nút này (quyen.phatHanhDuoc). Backend trả 403 cho
   người dưới Giám đốc — khi đó hiện một câu ngắn thay cho lỗi chung. */

type Soan = { id: string | null } | null;

interface Props {
  ky: string;
  tim: string;
  congCu: DungCongCu;
}

export function PhieuLuongTab({ ky, tim, congCu }: Props) {
  const t = useT();
  const q = useDanhSachPhieu(ky);
  const phatHanh = usePhatHanhPhieu();
  const [soan, setSoan] = useState<Soan>(null);
  const [xacNhan, setXacNhan] = useState<PhieuLuong | null>(null);

  const d = q.data;
  const dung = d && d.ky === ky ? d : undefined;
  const dong = useMemo(() => (dung?.phieu ?? []).filter((p) => khopNguoi(tim, p.nhanVien)), [dung, tim]);
  const loaiTru = useMemo(() => (dung?.phieu ?? []).map((p) => p.nhanVien.id), [dung]);
  const suaDuoc = dung?.quyen.suaDuoc ?? false;
  const khongQuyen = (q.error instanceof ApiError && q.error.status === 403) || (d !== undefined && !d.quyen.suaDuoc);

  const xuat = () => {
    if (!dung) return;
    xuatCsv(
      tenFile('phieu-luong', dung.ky, undefined),
      [t('nhanSu.luong.cot.maNv'), t('nhanSu.luong.cot.nhanVien'), t('nhanSu.phieu.thucNhan'), t('chung.trangThai'), t('nhanSu.phieu.daXem')],
      dong.map((p) => [
        p.nhanVien.maNhanVien,
        p.nhanVien.hoTen,
        p.thucNhan,
        t(`nhanSu.phieu.trangThai.${p.trangThai}`),
        p.daXemLuc ? fmtDateTime(p.daXemLuc) : '',
      ]),
    );
  };

  if (khongQuyen) {
    return (
      <div className="space-y-3">
        {congCu({})}
        <Card className="flex items-center gap-3 text-sm text-muted">
          <Lock className="h-4 w-4 shrink-0" aria-hidden />
          {t('nhanSu.phieu.chiGiamDoc')}
        </Card>
      </div>
    );
  }

  const nutMoi = suaDuoc ? (
    <Button size="sm" className="h-9" onClick={() => setSoan({ id: null })}>
      <Plus className="h-4 w-4" aria-hidden />
      {t('nhanSu.phieu.moi')}
    </Button>
  ) : null;

  return (
    <div className="space-y-3">
      {congCu({ onXuat: xuat, coTheXuat: dong.length > 0, them: nutMoi })}
      <QueryState isLoading={q.isLoading || (!dung && q.isFetching)} isError={q.isError} error={q.error} onRetry={() => q.refetch()}>
        {dung ? (
          <>
            <DaiSo
              o={[
                { nhan: t('nhanSu.phieu.soPhieu'), giaTri: String(dung.phieu.length) },
                { nhan: t('nhanSu.phieu.trangThai.draft'), giaTri: String(dung.phieu.filter((p) => p.trangThai === 'draft').length) },
                { nhan: t('nhanSu.phieu.trangThai.issued'), giaTri: String(dung.phieu.filter((p) => p.trangThai === 'issued').length) },
                { nhan: t('nhanSu.phieu.tongThucNhan'), giaTri: money(tong(dung.phieu, (p) => p.thucNhan)), noiBat: true },
              ]}
            />
            <Card className="p-0">
              {dung.phieu.length === 0 ? (
                <div className="flex flex-col items-center gap-3 py-10 text-center text-sm text-muted">
                  {t('nhanSu.phieu.chuaCo', { ky: dung.ky })}
                  {nutMoi}
                </div>
              ) : (
                <Table>
                  <thead>
                    <tr>
                      <Th>{t('nhanSu.luong.cot.nhanVien')}</Th>
                      <Th align="right">{t('nhanSu.phieu.thucNhan')}</Th>
                      <Th>{t('chung.trangThai')}</Th>
                      <Th>
                        <span className="sr-only">{t('nhanSu.lop.thaoTac')}</span>
                      </Th>
                    </tr>
                  </thead>
                  <tbody>
                    {dong.length === 0 ? <HangKhongKhop cot={4} /> : null}
                    {dong.map((p) => {
                      const nhap = p.trangThai === 'draft';
                      return (
                        <tr key={p.id}>
                          <Td>
                            <TenNguoi
                              nv={p.nhanVien}
                              phu={<span className="ml-1.5 text-xs text-muted">{p.nhanVien.maNhanVien}</span>}
                            />
                          </Td>
                          <Td align="right" className={p.thucNhan < 0 ? 'font-bold text-bad' : 'font-bold'}>
                            {money(p.thucNhan)}
                          </Td>
                          <Td>
                            <div className="flex flex-wrap items-center gap-1.5">
                              <Pill tone={nhap ? 'warn' : 'ok'}>{t(`nhanSu.phieu.trangThai.${p.trangThai}`)}</Pill>
                              {p.daXemLuc ? (
                                <Pill title={fmtDateTime(p.daXemLuc)}>{t('nhanSu.phieu.daXem')}</Pill>
                              ) : null}
                              {!nhap && p.phatHanhLuc ? (
                                <span className="text-xs text-muted">{fmtDateTime(p.phatHanhLuc)}</span>
                              ) : null}
                            </div>
                          </Td>
                          <Td>
                            <div className="flex justify-end gap-1.5">
                              <Button size="sm" variant="ghost" onClick={() => setSoan({ id: p.id })}>
                                {nhap ? t('action.sua') : t('nhanSu.phieu.xem')}
                              </Button>
                              {nhap && dung.quyen.phatHanhDuoc ? (
                                <Button size="sm" variant="subtle" onClick={() => setXacNhan(p)}>
                                  {t('nhanSu.phieu.phatHanh')}
                                </Button>
                              ) : null}
                            </div>
                          </Td>
                        </tr>
                      );
                    })}
                  </tbody>
                </Table>
              )}
            </Card>
          </>
        ) : null}
      </QueryState>

      <PhieuLuongDrawer
        mo={soan !== null}
        id={soan?.id ?? null}
        ky={ky}
        loaiTru={loaiTru}
        onDong={() => setSoan(null)}
      />

      <ConfirmDialog
        open={xacNhan !== null}
        onOpenChange={(o) => !o && setXacNhan(null)}
        title={t('nhanSu.phieu.phatHanhTieuDe')}
        description={
          xacNhan
            ? t('nhanSu.phieu.phatHanhMoTa', { ten: xacNhan.nhanVien.hoTen, ky: xacNhan.ky, tien: money(xacNhan.thucNhan) })
            : undefined
        }
        confirmLabel={t('nhanSu.phieu.phatHanh')}
        pending={phatHanh.isPending}
        onConfirm={() => {
          if (!xacNhan) return;
          phatHanh.mutate(xacNhan.id, { onSuccess: () => setXacNhan(null) });
        }}
      />
    </div>
  );
}
