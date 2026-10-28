import { Pill } from '@/components/ui';
import { useT } from '@/components/shell/NgonNguProvider';
import type { MembershipChangeStatus, MembershipFreeze, MembershipStatus } from '../types';

type Status = MembershipStatus | MembershipChangeStatus | MembershipFreeze['status'];

const LABELS: Record<Status, string> = {
  pending: 'membership.status.pending',
  scheduled: 'membership.status.scheduled',
  active: 'membership.status.active',
  expired: 'membership.status.expired',
  exhausted: 'membership.status.exhausted',
  frozen: 'membership.status.frozen',
  cancelled: 'membership.status.cancelled',
  requested: 'membership.status.requested',
  approved: 'membership.status.approved',
  rejected: 'membership.status.rejected',
  applied: 'membership.status.applied',
  unknown: 'membership.status.unknown',
};

function tone(status: Status): 'default' | 'ok' | 'warn' | 'bad' {
  if (status === 'active' || status === 'approved' || status === 'applied') return 'ok';
  /* `scheduled` là tông trung tính, không phải `ok`: gói chưa dùng được hôm nay, nên một chấm
     xanh sẽ nói sai. Cũng không phải `warn`: không có gì cần ai xử lý. */
  if (status === 'pending' || status === 'requested' || status === 'frozen') return 'warn';
  if (status === 'cancelled' || status === 'rejected') return 'bad';
  return 'default';
}

export function MembershipStatusPill({ status }: { status: Status }) {
  const t = useT();
  return <Pill tone={tone(status)}>{t(LABELS[status])}</Pill>;
}
