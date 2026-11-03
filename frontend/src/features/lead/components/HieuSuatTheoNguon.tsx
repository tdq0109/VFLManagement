'use client';

import { Fragment, useId, useState } from 'react';
import { ChevronDown, ChevronRight, ChevronUp, ListTree, Settings2 } from 'lucide-react';
import { Table, Td, Th } from '@/components/ui';
import { useSession } from '@/components/auth/SessionProvider';
import { useT } from '@/components/shell/NgonNguProvider';
import { duocSuaNguonLead } from '@/lib/auth/capabilities';
import { cn } from '@/lib/utils';
import { phanTram, tiLe, trieu } from '../hieuSuat';
import { useHieuSuatTheoNguon } from '../hooks/useLead';
import { MA_KHONG_GHI, type ChiSoNguon } from '../types';
import { DanhMucNguonDrawer } from './DanhMucNguonDrawer';

/* Hiệu quả theo nguồn — nằm dưới Hiệu suất bán hàng, cùng kỳ, chỉ Quản lý trở lên.

   Mỗi dòng là một nhóm lead TẠO trong kỳ (theo nguồn → nguồn chi tiết) và đường
   đi của chúng tới hôm nay: bao nhiêu đã liên hệ, book hẹn, lên CLB, tập thử,
   chốt, và tiền đã thu từ hợp đồng của chính các lead đó. Tỉ lệ đều chia trên
   số lead mới của dòng — để so nguồn này với nguồn kia, không phải so bước.

   Nút "Danh mục nguồn" mở ngăn quản lý nguồn / nguồn chi tiết. */

interface Props {
  ky: string;
  locationId?: string;
}

export function HieuSuatTheoNguon({ ky, locationId }: Props) {
  const t = useT();
  const uid = useId();
  const [moRong, setMoRong] = useState(false);
  const [moDanhMuc, setMoDanhMuc] = useState(false);
  /* V55: nút sửa danh mục chỉ cho người có LEAD_SOURCE_MANAGE. */
  const suaNguon = duocSuaNguonLead(useSession());
  const [moNguon, setMoNguon] = useState<Record<string, boolean>>({});
  const q = useHieuSuatTheoNguon({ ky, locationId }, moRong);
  const d = q.data;

  const tenNguon = (ma: string, ten?: string) => (ma === MA_KHONG_GHI ? t('lead.nguonBc.khongGhiNguon') : (ten ?? ma));
  const tenChiTiet = (ma: string, ten?: string) =>
    ma === MA_KHONG_GHI ? t('lead.nguonBc.khongGhiChiTiet') : (ten ?? ma);

  return (
    <section aria-labelledby={`${uid}-td`} className="border-t border-line">
      <div className="flex flex-wrap items-center justify-between gap-2 px-4 py-2.5">
        <div className="flex flex-wrap items-center gap-2">
          <ListTree className="h-4 w-4 text-brand" aria-hidden />
          <h2 id={`${uid}-td`} className="text-sm font-bold text-ink">
            {t('lead.nguonBc.tieuDe')}
          </h2>
          <span className="text-xs text-muted">{t('lead.nguonBc.moTa', { ky: thangNhan(ky) })}</span>
        </div>
        <div className="flex items-center gap-2">
          {suaNguon ? (
          <button
            type="button"
            onClick={() => setMoDanhMuc(true)}
            className="inline-flex items-center gap-1 rounded-control px-2 py-1 text-xs font-semibold text-muted hover:bg-brand-soft hover:text-ink"
          >
            <Settings2 className="h-3.5 w-3.5" aria-hidden />
            {t('lead.nguonQl.tieuDe')}
          </button>
          ) : null}
          <button
            type="button"
            onClick={() => setMoRong((m) => !m)}
            aria-expanded={moRong}
            aria-controls={`${uid}-than`}
            className="inline-flex items-center gap-1 rounded-control px-2 py-1 text-xs font-semibold text-brand hover:bg-brand-soft"
          >
            {moRong ? <ChevronUp className="h-3.5 w-3.5" aria-hidden /> : <ChevronDown className="h-3.5 w-3.5" aria-hidden />}
            {moRong ? t('lead.hieuSuat.thuGon') : t('lead.nguonBc.xem')}
          </button>
        </div>
      </div>

      {moRong ? (
        <div id={`${uid}-than`} className="px-2 pb-2">
          {q.isError ? (
            <div className="flex items-center gap-3 rounded-control bg-pill-bad-bg px-3 py-2 text-xs text-pill-bad-fg">
              {t('lead.nguonBc.loi')}
              <button type="button" onClick={() => void q.refetch()} className="font-semibold underline">
                {t('lead.hieuSuat.thuLai')}
              </button>
            </div>
          ) : null}
          {!d ? (
            <p className="px-3 py-2 text-xs text-muted">{q.isLoading ? t('state.dangTai') : null}</p>
          ) : d.tong.leadMoi === 0 ? (
            <p className="px-3 py-2 text-xs text-muted">{t('lead.nguonBc.trong')}</p>
          ) : (
            <div className="rounded-control border border-line bg-surface">
              <Table className="text-xs">
                <thead>
                  <tr className="bg-bg/60">
                    <Th>{t('lead.nguonBc.nguon')}</Th>
                    <Th align="right">{t('lead.nguonBc.leadMoi')}</Th>
                    <Th align="right">{t('lead.nguonBc.lienHe')}</Th>
                    <Th align="right">{t('lead.hieuSuat.cot.book')}</Th>
                    <Th align="right">{t('lead.hieuSuat.cot.lenClb')}</Th>
                    <Th align="right">{t('lead.nguonBc.tapThu')}</Th>
                    <Th align="right">{t('lead.hieuSuat.cot.chot')}</Th>
                    <Th align="right">{t('lead.nguonBc.doanhSo')}</Th>
                  </tr>
                </thead>
                <tbody>
                  {d.nguon.map((n) => {
                    const khoa = n.id ?? n.ma;
                    const mo = moNguon[khoa] ?? false;
                    const coChiTiet = n.chiTiet.some((c) => c.leadMoi > 0);
                    return (
                      <Fragment key={khoa}>
                        <tr className={cn(n.leadMoi === 0 && 'text-muted')}>
                          <Td>
                            <button
                              type="button"
                              disabled={!coChiTiet}
                              aria-expanded={coChiTiet ? mo : undefined}
                              onClick={() => setMoNguon((m) => ({ ...m, [khoa]: !mo }))}
                              className="inline-flex items-center gap-1 font-semibold text-ink disabled:cursor-default"
                            >
                              {coChiTiet ? (
                                mo ? (
                                  <ChevronDown className="h-3.5 w-3.5 text-muted" aria-hidden />
                                ) : (
                                  <ChevronRight className="h-3.5 w-3.5 text-muted" aria-hidden />
                                )
                              ) : (
                                <span className="inline-block w-3.5" aria-hidden />
                              )}
                              {tenNguon(n.ma, n.ten)}
                            </button>
                          </Td>
                          <CotSo c={n} />
                        </tr>
                        {mo
                          ? n.chiTiet
                              .filter((c) => c.leadMoi > 0)
                              .map((c) => (
                                <tr key={`${khoa}-${c.id ?? c.ma}`} className="bg-bg/40">
                                  <Td className="pl-9 text-muted">{tenChiTiet(c.ma, c.ten)}</Td>
                                  <CotSo c={c} />
                                </tr>
                              ))
                          : null}
                      </Fragment>
                    );
                  })}
                  <tr className="border-t border-line font-semibold">
                    <Td>{t('chung.tong')}</Td>
                    <CotSo c={d.tong} />
                  </tr>
                </tbody>
              </Table>
            </div>
          )}
        </div>
      ) : null}

      {moDanhMuc ? <DanhMucNguonDrawer open onClose={() => setMoDanhMuc(false)} /> : null}
    </section>
  );
}

/** Các cột số của một dòng: số + tỉ lệ trên lead mới. */
function CotSo({ c }: { c: ChiSoNguon }) {
  const pct = (so: number) => (
    <>
      <b className="tabular-nums">{so}</b>{' '}
      <span className="text-muted">· {phanTram(tiLe(so, c.leadMoi))}</span>
    </>
  );
  return (
    <>
      <Td align="right" className="font-semibold tabular-nums">
        {c.leadMoi}
      </Td>
      <Td align="right">{pct(c.daLienHe)}</Td>
      <Td align="right">{pct(c.daBookHen)}</Td>
      <Td align="right">{pct(c.daLenClb)}</Td>
      <Td align="right">{pct(c.tapThu)}</Td>
      <Td align="right">{pct(c.chot)}</Td>
      <Td align="right" className="font-semibold">
        {c.doanhSoDaThu ? trieu(c.doanhSoDaThu) : '—'}
      </Td>
    </>
  );
}

/** '2026-08' → '08/2026'. */
function thangNhan(ky: string): string {
  const [y, m] = ky.split('-');
  return `${m}/${y}`;
}
