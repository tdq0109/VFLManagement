'use client';

import { useState } from 'react';
import { Settings2 } from 'lucide-react';
import { Button, FormField, HopThoai, VungNhap } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import { ApiError } from '@/lib/api';
import { usePackageSettings } from '../hooks/useMembershipQueries';
import { useSavePackageSettings } from '../hooks/useMembershipMutations';
import type { CaiDatGoi } from '../types';

/** Cài đặt chuyển nhượng và gia hạn gói đã hết hạn — nút chỉ hiện cho Quản trị. */
export function CaiDatGoiNut({ scope }: { scope: object }) {
  const t = useT();
  const [mo, setMo] = useState(false);
  const caiDat = usePackageSettings(scope);
  if (!caiDat.data?.duocSua) return null;
  return (
    <>
      <Button size="sm" variant="ghost" onClick={() => setMo(true)}>
        <Settings2 className="h-4 w-4" aria-hidden />
        {t('membership.caiDat.nut')}
      </Button>
      {mo ? <Hop banDau={caiDat.data} onClose={() => setMo(false)} /> : null}
    </>
  );
}

function Hop({ banDau, onClose }: { banDau: CaiDatGoi; onClose: () => void }) {
  const t = useT();
  const [cn, setCn] = useState(banDau.chuyenNhuong);
  const [choHetHan, setChoHetHan] = useState(banDau.giaHan.choGiaHanHetHan);
  const [ngay, setNgay] = useState(String(banDau.giaHan.hetHanTrongNgay));
  const mien = banDau.freeServiceUses ?? { transfer: 1, upgrade: 1, freeze: 1 };
  const [mienPhi, setMienPhi] = useState({
    transfer: String(mien.transfer),
    upgrade: String(mien.upgrade),
    freeze: String(mien.freeze),
  });
  const [phiFoc, setPhiFoc] = useState(String(banDau.focTeachingFee ?? 0));
  const luu = useSavePackageSettings();
  const so = ngay.trim() === '' ? NaN : Number(ngay);
  const soLan = (v: string) => (v.trim() === '' ? NaN : Number(v));
  const lanHopLe = (v: string) => Number.isInteger(soLan(v)) && soLan(v) >= 0 && soLan(v) <= 99;
  const phiFocSo = soLan(phiFoc);
  const phiFocHopLe = Number.isInteger(phiFocSo) && phiFocSo >= 0 && phiFocSo <= 100_000_000;
  const hopLe = Number.isInteger(so) && so >= 0 && so <= 3650 && phiFocHopLe
    && lanHopLe(mienPhi.transfer) && lanHopLe(mienPhi.upgrade) && lanHopLe(mienPhi.freeze);
  const loiO = luu.error instanceof ApiError ? luu.error.fieldErrors : {};
  const o = (id: keyof Pick<typeof cn, 'bat' | 'coPhi' | 'nguoiNhanCungClb'>, nhan: string) => (
    <label className="flex items-center gap-2 text-sm text-ink">
      <input type="checkbox" checked={cn[id]} onChange={(e) => setCn({ ...cn, [id]: e.target.checked })} />
      {t(nhan)}
    </label>
  );

  return (
    <HopThoai open onOpenChange={(m) => (!m ? onClose() : undefined)} title={t('membership.caiDat.tieuDe')} size="lg" focusODau>
      <VungNhap>
        <form
          className="space-y-4"
          onSubmit={(e) => {
            e.preventDefault();
            if (!hopLe) return;
            luu.mutate(
              {
                chuyenNhuong: cn,
                giaHan: { choGiaHanHetHan: choHetHan, hetHanTrongNgay: so },
                duocSua: true,
                freeServiceUses: {
                  transfer: soLan(mienPhi.transfer),
                  upgrade: soLan(mienPhi.upgrade),
                  freeze: soLan(mienPhi.freeze),
                },
                focTeachingFee: phiFocSo,
              },
              { onSuccess: onClose },
            );
          }}
        >
          <fieldset className="space-y-2">
            <legend className="text-sm font-semibold text-ink">{t('membership.caiDat.chuyenNhuong')}</legend>
            {o('bat', 'membership.caiDat.bat')}
            {cn.bat ? (
              <>
                {o('coPhi', 'membership.caiDat.coPhi')}
                {o('nguoiNhanCungClb', 'membership.caiDat.cungClb')}
                <FormField label={t('membership.caiDat.lichDaDat')} htmlFor="cd-lich">
                  <select id="cd-lich" className="field" value={cn.lichDaDat} onChange={(e) => setCn({ ...cn, lichDaDat: e.target.value as typeof cn.lichDaDat })}>
                    <option value="BLOCK_TRANSFER">{t('membership.caiDat.lich.chan')}</option>
                    <option value="LEAVE_WITH_OUTGOING">{t('membership.caiDat.lich.giu')}</option>
                  </select>
                </FormField>
              </>
            ) : null}
          </fieldset>
          <fieldset className="space-y-2">
            <legend className="text-sm font-semibold text-ink">{t('membership.caiDat.giaHan')}</legend>
            <label className="flex items-center gap-2 text-sm text-ink">
              <input type="checkbox" checked={choHetHan} onChange={(e) => setChoHetHan(e.target.checked)} />
              {t('membership.caiDat.choHetHan')}
            </label>
            {choHetHan ? (
              <FormField label={t('membership.caiDat.trongNgay')} htmlFor="cd-ngay" required>
                <input id="cd-ngay" type="number" min={0} max={3650} step={1} className="field" value={ngay} onChange={(e) => setNgay(e.target.value)} />
              </FormField>
            ) : null}
          </fieldset>
          <fieldset className="space-y-2">
            <legend className="text-sm font-semibold text-ink">{t('membership.caiDat.mienPhi')}</legend>
            <p className="text-xs text-muted">{t('membership.caiDat.mienPhiGoiY')}</p>
            <div className="grid gap-3 sm:grid-cols-3">
              {(['transfer', 'upgrade', 'freeze'] as const).map((k) => (
                <FormField
                  key={k}
                  label={t(`membership.caiDat.mienPhi.${k}`)}
                  htmlFor={`cd-mien-${k}`}
                  error={loiO[`freeServiceUses.${k}`]}
                  required
                >
                  <input
                    id={`cd-mien-${k}`}
                    type="number"
                    min={0}
                    max={99}
                    step={1}
                    className="field"
                    value={mienPhi[k]}
                    onChange={(e) => setMienPhi({ ...mienPhi, [k]: e.target.value })}
                  />
                </FormField>
              ))}
            </div>
          </fieldset>
          <fieldset className="space-y-2">
            <legend className="text-sm font-semibold text-ink">{t('membership.caiDat.foc')}</legend>
            <FormField label={t('membership.caiDat.phiFoc')} htmlFor="cd-phi-foc" hint={t('membership.caiDat.phiFocGoiY')}
              error={loiO.focTeachingFee ?? (phiFoc !== '' && !phiFocHopLe ? t('membership.caiDat.phiFocLoi') : undefined)} required>
              <input id="cd-phi-foc" type="number" inputMode="numeric" min={0} max={100000000} step={1000} className="field"
                value={phiFoc} onChange={(e) => setPhiFoc(e.target.value)} />
            </FormField>
          </fieldset>
          {luu.error ? <p className="text-sm text-bad">{luu.error instanceof ApiError ? luu.error.message : String(luu.error)}</p> : null}
          <div className="flex justify-end gap-2">
            <Button type="button" variant="ghost" onClick={onClose}>{t('action.huy')}</Button>
            <Button type="submit" data-nut-luu disabled={!hopLe || luu.isPending}>{t('membership.caiDat.luu')}</Button>
          </div>
        </form>
      </VungNhap>
    </HopThoai>
  );
}
