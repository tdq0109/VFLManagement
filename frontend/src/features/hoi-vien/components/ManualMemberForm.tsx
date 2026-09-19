'use client';

import { useState } from 'react';
import { Button, Card, FormField, QueryState } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { Location } from '@/lib/api/types';
import { cn } from '@/lib/utils';
import { useDebouncedValue } from '@/lib/hooks/useDebouncedValue';
import { useCustomerOptions } from '../hooks/useMembershipQueries';
import type { HoiVienCreateInput, HoiVienInput } from '../types';
import { HoiVienForm } from './HoiVienForm';

interface Props {
  locations: Location[];
  queryScope: object;
  initialCustomerId?: string;
  fieldErrors?: Record<string, string>;
  submitting?: boolean;
  onSubmit: (input: HoiVienCreateInput) => void;
  onCancel: () => void;
}

export function ManualMemberForm({ locations, queryScope, initialCustomerId, fieldErrors = {}, submitting, onSubmit, onCancel }: Props) {
  const t = useT();
  const [mode, setMode] = useState<'existing' | 'new'>('existing');
  const [search, setSearch] = useState('');
  const [customerId, setCustomerId] = useState(initialCustomerId ?? '');
  const [locationId, setLocationId] = useState(locations[0]?.id ?? '');
  const [notes, setNotes] = useState('');
  const debouncedSearch = useDebouncedValue(search.trim(), 300);
  const customers = useCustomerOptions(debouncedSearch, queryScope, mode === 'existing');
  const hasCustomerOptions = Boolean(initialCustomerId || customers.data?.length);

  function submitExisting(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!customerId || !locationId) return;
    onSubmit({ customerId, locationId, ghiChu: notes.trim() || undefined });
  }

  function submitNew(input: HoiVienInput) {
    onSubmit(input);
  }

  return <div className="space-y-4">
    <div className="grid grid-cols-2 rounded-control border border-line p-1">
      {(['existing', 'new'] as const).map((item) => <button key={item} type="button" onClick={() => setMode(item)} className={cn('rounded-control px-3 py-2 text-sm font-medium', mode === item ? 'bg-brand-soft text-brand-ink' : 'text-muted hover:text-ink')}>{t(item === 'existing' ? 'hoiVien.taoTuKhachCoSan' : 'hoiVien.taoKhachMoi')}</button>)}
    </div>
    <Card className="text-sm text-muted">{t('hoiVien.taoThuCongMoTa')}</Card>

    {mode === 'existing' ? <form className="space-y-4" onSubmit={submitExisting}>
      <FormField label={t('hoiVien.timKhachHang')} hint={t('hoiVien.timKhachHangGoiY')}><input className="field w-full" value={search} onChange={(event) => { setSearch(event.target.value); setCustomerId(''); }} placeholder={t('customer.search')} /></FormField>
      <QueryState isLoading={customers.isLoading} isError={customers.isError} error={customers.error} isEmpty={debouncedSearch.length >= 2 && customers.data?.length === 0} emptyText={t('customer.empty')} onRetry={() => customers.refetch()}>
        {hasCustomerOptions ? <FormField label={t('hoiVien.chonKhachHang')} error={fieldErrors.customerId} required><select className="field w-full" value={customerId} onChange={(event) => setCustomerId(event.target.value)} required><option value="">{t('hoiVien.chonKhachHangPlaceholder')}</option>{initialCustomerId && !customers.data?.some((customer) => customer.id === initialCustomerId) ? <option value={initialCustomerId}>{t('hoiVien.khachHangDaChon')}</option> : null}{customers.data?.map((customer) => <option key={customer.id} value={customer.id}>{customer.customerCode} · {customer.fullName}{customer.phone ? ` · ${customer.phone}` : ''}</option>)}</select></FormField> : null}
      </QueryState>
      <FormField label={t('chung.cauLacBo')} error={fieldErrors.locationId} required><select className="field w-full" value={locationId} onChange={(event) => setLocationId(event.target.value)} required>{locations.map((location) => <option key={location.id} value={location.id}>{location.name}</option>)}</select></FormField>
      <FormField label={t('chung.ghiChu')} error={fieldErrors.ghiChu}><textarea className="field min-h-20 w-full" value={notes} onChange={(event) => setNotes(event.target.value)} /></FormField>
      <div className="flex justify-end gap-2"><Button variant="ghost" onClick={onCancel}>{t('action.huy')}</Button><Button type="submit" disabled={submitting || !customerId || !locationId}>{submitting ? t('state.dangLuu') : t('action.them')}</Button></div>
    </form> : <HoiVienForm locations={locations} fieldErrors={fieldErrors} submitting={submitting} submitLabelKhoa="action.them" onSubmit={submitNew} onCancel={onCancel} />}
  </div>;
}
