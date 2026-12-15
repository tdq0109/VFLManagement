'use client';

import { useState } from 'react';
import { Pencil } from 'lucide-react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, FormField, HopThoai, VungNhap, toast } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { keys } from '@/lib/query/keys';
import { sanPhamApi } from '../api';
import type { FreeServiceUsesInput, FreeServiceUsesView } from '../types';

const KINDS = ['transfer', 'upgrade', 'freeze'] as const;
type Kind = (typeof KINDS)[number];

/* Free transfer / upgrade / freeze uses of a membership or PT product (15/12/2026). An empty number follows
   the company setting (Hội viên › Cài đặt gói), so most products never need this. */
export function FreeServiceUsesPanel({ productId, duocSua }: { productId: string; duocSua: boolean }) {
  const t = useT();
  const [mo, setMo] = useState(false);
  const q = useQuery({
    queryKey: keys.sanPham.freeServiceUses(productId),
    queryFn: () => sanPhamApi.freeServiceUses(productId),
  });
  if (!q.data?.applies) return null;
  const v = q.data;
  const hien = (k: Kind) =>
    v.own[k] == null
      ? t('sanPham.mienPhi.theoCongTy', { so: v.company[k] })
      : t('sanPham.mienPhi.lan', { so: v.own[k] ?? 0 });

  return (
    <section className="space-y-2">
      <div className="flex items-center justify-between gap-2">
        <h3 className="text-sm font-semibold text-ink">{t('sanPham.mienPhi.tieuDe')}</h3>
        {duocSua ? (
          <Button size="sm" variant="ghost" onClick={() => setMo(true)}>
            <Pencil className="h-4 w-4" aria-hidden />
            {t('action.sua')}
          </Button>
        ) : null}
      </div>
      <dl className="grid gap-2 text-sm sm:grid-cols-3">
        {KINDS.map((k) => (
          <div key={k}>
            <dt className="text-xs text-muted">{t(`membership.caiDat.mienPhi.${k}`)}</dt>
            <dd className="text-ink">{hien(k)}</dd>
          </div>
        ))}
      </dl>
      {mo ? <SuaHop view={v} onClose={() => setMo(false)} /> : null}
    </section>
  );
}

function SuaHop({ view, onClose }: { view: FreeServiceUsesView; onClose: () => void }) {
  const t = useT();
  const qc = useQueryClient();
  const [vals, setVals] = useState<Record<Kind, string>>({
    transfer: view.own.transfer == null ? '' : String(view.own.transfer),
    upgrade: view.own.upgrade == null ? '' : String(view.own.upgrade),
    freeze: view.own.freeze == null ? '' : String(view.own.freeze),
  });
  const luu = useMutation({
    mutationFn: (input: FreeServiceUsesInput) => sanPhamApi.setFreeServiceUses(view.productId, input),
    onSuccess: (data) => {
      qc.setQueryData(keys.sanPham.freeServiceUses(view.productId), data);
      toast.ok(t('sanPham.daLuu'));
      onClose();
    },
  });
  const so = (s: string) => (s.trim() === '' ? null : Number(s));
  const hopLe = KINDS.every((k) => {
    const n = so(vals[k]);
    return n === null || (Number.isInteger(n) && n >= 0 && n <= 99);
  });
  const loi = luu.error instanceof ApiError ? luu.error.fieldErrors : {};

  return (
    <HopThoai open onOpenChange={(m) => (!m ? onClose() : undefined)} title={t('sanPham.mienPhi.tieuDe')} focusODau>
      <VungNhap>
        <form
          className="space-y-4"
          onSubmit={(e) => {
            e.preventDefault();
            if (!hopLe) return;
            luu.mutate({ transfer: so(vals.transfer), upgrade: so(vals.upgrade), freeze: so(vals.freeze) });
          }}
        >
          <p className="text-xs text-muted">{t('sanPham.mienPhi.goiY')}</p>
          <div className="grid gap-3 sm:grid-cols-3">
            {KINDS.map((k) => (
              <FormField
                key={k}
                label={t(`membership.caiDat.mienPhi.${k}`)}
                htmlFor={`sp-mien-${k}`}
                error={loi[k]}
                hint={t('sanPham.mienPhi.theoCongTy', { so: view.company[k] })}
              >
                <input
                  id={`sp-mien-${k}`}
                  type="number"
                  min={0}
                  max={99}
                  step={1}
                  className="field"
                  placeholder={String(view.company[k])}
                  value={vals[k]}
                  onChange={(e) => setVals({ ...vals, [k]: e.target.value })}
                />
              </FormField>
            ))}
          </div>
          {luu.error && !(luu.error instanceof ApiError && Object.keys(loi).length) ? (
            <p className="text-sm text-bad">{luu.error instanceof ApiError ? luu.error.message : String(luu.error)}</p>
          ) : null}
          <div className="flex justify-end gap-2">
            <Button type="button" variant="ghost" onClick={onClose}>{t('action.huy')}</Button>
            <Button type="submit" data-nut-luu disabled={!hopLe || luu.isPending}>{t('action.luu')}</Button>
          </div>
        </form>
      </VungNhap>
    </HopThoai>
  );
}
