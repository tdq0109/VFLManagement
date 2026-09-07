'use client';

import { useState } from 'react';
import * as Dialog from '@radix-ui/react-dialog';
import { Button } from '@/components/ui';
import { Sparkles, Users, X } from 'lucide-react';
import { MOCK_SALES_STAFF } from '../mockData';

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  selectedLeadCount: number;
  totalUnassignedCount: number;
  onChiaBai: (salesIds: string[], cheDo: 'round-robin' | 'single') => void;
}

export function ChiaBaiModal({
  open,
  onOpenChange,
  selectedLeadCount,
  totalUnassignedCount,
  onChiaBai,
}: Props) {
  const [selectedStaff, setSelectedStaff] = useState<string[]>(
    MOCK_SALES_STAFF.map((s) => s.id),
  );
  const [cheDo, setCheDo] = useState<'round-robin' | 'single'>('round-robin');
  const [singleStaffId, setSingleStaffId] = useState(
    MOCK_SALES_STAFF[0]?.id ?? '',
  );

  const soLuongChia = selectedLeadCount > 0 ? selectedLeadCount : totalUnassignedCount;

  function toggleStaff(id: string) {
    setSelectedStaff((prev) =>
      prev.includes(id) ? prev.filter((s) => s !== id) : [...prev, id],
    );
  }

  function handleConfirm() {
    if (cheDo === 'single') {
      onChiaBai([singleStaffId], 'single');
    } else {
      if (selectedStaff.length === 0) return;
      onChiaBai(selectedStaff, 'round-robin');
    }
    onOpenChange(false);
  }

  return (
    <Dialog.Root open={open} onOpenChange={onOpenChange}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-40 bg-ink/30" />
        <Dialog.Content className="fixed left-1/2 top-1/2 z-50 w-full max-w-md -translate-x-1/2 -translate-y-1/2 rounded-card bg-surface p-5 shadow-menu focus:outline-none">
          <div className="flex items-center justify-between border-b border-line pb-3">
            <div className="flex items-center gap-2">
              <div className="grid h-8 w-8 place-items-center rounded-control bg-amber-50 text-amber-600">
                <Sparkles className="h-4 w-4" />
              </div>
              <Dialog.Title className="text-base font-bold text-ink">
                Chia bài Lead (Phân bổ tư vấn)
              </Dialog.Title>
            </div>
            <Dialog.Close className="rounded-control p-1 text-muted hover:bg-brand-tint hover:text-ink">
              <X className="h-4 w-4" />
            </Dialog.Close>
          </div>

          <div className="mt-4 space-y-4 text-xs">
            <div className="rounded-control bg-brand-soft/60 p-3 text-brand-ink">
              <div className="font-semibold">
                Số lượng Lead sẽ phân bổ:{' '}
                <span className="font-bold text-sm tabular-nums text-brand">
                  {soLuongChia} Lead
                </span>
              </div>
              <div className="text-[11px] text-muted mt-0.5">
                {selectedLeadCount > 0
                  ? `Đang chọn ${selectedLeadCount} Lead từ bảng`
                  : `Tất cả ${totalUnassignedCount} Lead chưa có người phụ trách`}
              </div>
            </div>

            <div className="space-y-2">
              <label className="font-semibold text-ink">Phương thức chia:</label>
              <div className="grid grid-cols-2 gap-2">
                <button
                  type="button"
                  onClick={() => setCheDo('round-robin')}
                  className={`rounded-control border p-2 text-left transition ${
                    cheDo === 'round-robin'
                      ? 'border-brand bg-brand-tint text-brand-ink font-semibold'
                      : 'border-line text-muted hover:text-ink'
                  }`}
                >
                  <div className="font-bold">Chia đều (Xoay vòng)</div>
                  <div className="text-[10px] text-muted">Phân bổ đều cho các sales đang chọn</div>
                </button>

                <button
                  type="button"
                  onClick={() => setCheDo('single')}
                  className={`rounded-control border p-2 text-left transition ${
                    cheDo === 'single'
                      ? 'border-brand bg-brand-tint text-brand-ink font-semibold'
                      : 'border-line text-muted hover:text-ink'
                  }`}
                >
                  <div className="font-bold">Gán cho 1 người</div>
                  <div className="text-[10px] text-muted">Chỉ định toàn bộ cho 1 tư vấn viên</div>
                </button>
              </div>
            </div>

            {cheDo === 'round-robin' ? (
              <div className="space-y-2">
                <div className="flex items-center justify-between">
                  <span className="font-semibold text-ink">
                    Chọn nhân viên nhận Lead trong ca ({selectedStaff.length}):
                  </span>
                  <button
                    type="button"
                    onClick={() =>
                      setSelectedStaff(
                        selectedStaff.length === MOCK_SALES_STAFF.length
                          ? []
                          : MOCK_SALES_STAFF.map((s) => s.id),
                      )
                    }
                    className="text-[11px] text-brand hover:underline"
                  >
                    {selectedStaff.length === MOCK_SALES_STAFF.length ? 'Bỏ chọn hết' : 'Chọn tất cả'}
                  </button>
                </div>

                <div className="space-y-1.5 max-h-44 overflow-y-auto">
                  {MOCK_SALES_STAFF.map((staff) => {
                    const isChecked = selectedStaff.includes(staff.id);
                    return (
                      <label
                        key={staff.id}
                        className={`flex items-center justify-between rounded-control border px-3 py-2 cursor-pointer transition ${
                          isChecked
                            ? 'border-brand/50 bg-brand-soft/30 text-ink'
                            : 'border-line text-muted'
                        }`}
                      >
                        <div className="flex items-center gap-2">
                          <input
                            type="checkbox"
                            checked={isChecked}
                            onChange={() => toggleStaff(staff.id)}
                            className="rounded border-line text-brand focus:ring-brand"
                          />
                          <span className="font-medium">{staff.ten}</span>
                        </div>
                        <span className="text-[10px] text-muted">{staff.vaiTro}</span>
                      </label>
                    );
                  })}
                </div>
              </div>
            ) : (
              <div className="space-y-1">
                <label className="font-semibold text-ink">Chọn nhân viên:</label>
                <select
                  value={singleStaffId}
                  onChange={(e) => setSingleStaffId(e.target.value)}
                  className="field text-xs"
                >
                  {MOCK_SALES_STAFF.map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.ten} — {s.vaiTro}
                    </option>
                  ))}
                </select>
              </div>
            )}
          </div>

          <div className="mt-5 flex justify-end gap-2 border-t border-line pt-3">
            <Button variant="ghost" size="sm" onClick={() => onOpenChange(false)}>
              Hủy
            </Button>
            <Button
              size="sm"
              disabled={cheDo === 'round-robin' && selectedStaff.length === 0}
              onClick={handleConfirm}
            >
              <Users className="h-3.5 w-3.5" />
              <span>Tiến hành chia bài</span>
            </Button>
          </div>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
