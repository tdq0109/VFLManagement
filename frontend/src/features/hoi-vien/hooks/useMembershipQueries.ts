import type { BulkExtensionInput, ThamSoBaoPhi } from '../types';
import { useQuery } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { hoiVienApi } from '../api';

export function useMemberPackages(memberId: string | null, scope: object, page = 1) {
  const params = { page, pageSize: 20 };
  return useQuery({
    queryKey: keys.hoiVien.packages(memberId ?? 'none', params, scope),
    queryFn: () => hoiVienApi.packagesForMember(memberId!, params.page, params.pageSize),
    enabled: memberId !== null,
  });
}

export function useMembershipPackage(id: string | null, scope: object) {
  return useQuery({
    queryKey: keys.hoiVien.packageDetail(id ?? 'none', scope),
    queryFn: () => hoiVienApi.packageDetail(id!),
    enabled: id !== null,
  });
}

/** Một yêu cầu đổi gói theo id — mở thẳng từ thông báo chờ duyệt. */
export function useMembershipChangeRequest(id: string | null, scope: object) {
  return useQuery({
    queryKey: [...keys.hoiVien.all, 'change-request', scope, id ?? 'none'] as const,
    queryFn: () => hoiVienApi.changeRequest(id!),
    enabled: id !== null,
  });
}

export function useMembershipEligibility(id: string | null, scope: object, enabled: boolean) {
  return useQuery({
    queryKey: keys.hoiVien.eligibility(id ?? 'none', scope),
    queryFn: () => hoiVienApi.eligibility(id!),
    enabled: id !== null && enabled,
    retry: false,
  });
}

export function useMembershipParticipants(id: string | null, scope: object, enabled: boolean) {
  return useQuery({
    queryKey: keys.hoiVien.participants(id ?? 'none', scope),
    queryFn: () => hoiVienApi.participants(id!),
    enabled: id !== null && enabled,
  });
}

export function useMembershipEntitlements(id: string | null, scope: object, enabled: boolean) {
  return useQuery({
    queryKey: keys.hoiVien.entitlements(id ?? 'none', scope),
    queryFn: () => hoiVienApi.entitlements(id!),
    enabled: id !== null && enabled,
  });
}

export function useMembershipBranchAccess(id: string | null, scope: object, enabled: boolean) {
  return useQuery({
    queryKey: keys.hoiVien.branchAccess(id ?? 'none', scope),
    queryFn: () => hoiVienApi.branchAccess(id!),
    enabled: id !== null && enabled,
  });
}

export function useMembershipUsage(
  id: string | null,
  scope: object,
  page: number,
  enabled: boolean,
) {
  const params = { page, pageSize: 20 };
  return useQuery({
    queryKey: keys.hoiVien.usage(id ?? 'none', params, scope),
    queryFn: () => hoiVienApi.usage(id!, params.page, params.pageSize),
    enabled: id !== null && enabled,
  });
}

export function useMembershipFreezes(id: string | null, scope: object, enabled: boolean) {
  return useQuery({
    queryKey: keys.hoiVien.freezes(id ?? 'none', scope),
    queryFn: () => hoiVienApi.freezes(id!),
    enabled: id !== null && enabled,
  });
}

export function useMembershipChanges(
  id: string | null,
  scope: object,
  page: number,
  enabled: boolean,
) {
  const params = { page, pageSize: 20, membershipId: id ?? undefined };
  return useQuery({
    queryKey: keys.hoiVien.changes(params, scope),
    queryFn: () => hoiVienApi.changeRequests(params),
    enabled: id !== null && enabled,
  });
}

export function useMembershipAssignments(id: string | null, scope: object, enabled: boolean) {
  return useQuery({
    queryKey: keys.hoiVien.assignments(id ?? 'none', scope),
    queryFn: () => hoiVienApi.assignments(id!),
    enabled: id !== null && enabled,
  });
}

export function useMembershipEmployees(scope: object, enabled: boolean) {
  return useQuery({
    queryKey: keys.hoiVien.employees(scope),
    queryFn: () => hoiVienApi.employees(),
    enabled,
  });
}

export function useConfirmedOrders(scope: object, enabled: boolean) {
  return useQuery({
    queryKey: keys.hoiVien.orders(scope),
    queryFn: () => hoiVienApi.confirmedOrders(),
    enabled,
  });
}

export function useUpgradeOptions(membershipId: string, scope: object, enabled: boolean) {
  return useQuery({
    queryKey: [...keys.hoiVien.all, 'upgrade-options', scope, membershipId] as const,
    queryFn: () => hoiVienApi.upgradeOptions(membershipId),
    enabled,
  });
}

export function useFeeQuote(params: ThamSoBaoPhi, scope: object, enabled: boolean) {
  return useQuery({
    queryKey: [...keys.hoiVien.all, 'fee-quote', scope, params] as const,
    queryFn: () => hoiVienApi.feeQuote(params),
    enabled,
  });
}

export function usePackageSettings(scope: object) {
  return useQuery({
    queryKey: [...keys.hoiVien.all, 'package-settings', scope] as const,
    queryFn: () => hoiVienApi.packageSettings(),
  });
}

export function useCustomerOptions(search: string, scope: object, enabled: boolean) {
  return useQuery({
    queryKey: keys.hoiVien.customers(search, scope),
    queryFn: () => hoiVienApi.customers(search),
    enabled: enabled && search.trim().length >= 2,
  });
}

export function useMembershipChangeQueue(
  params: { page: number; pageSize: number; status?: string },
  scope: object,
  enabled: boolean,
) {
  return useQuery({
    queryKey: keys.hoiVien.changes(params, scope),
    queryFn: () => hoiVienApi.changeRequests(params),
    enabled,
  });
}

export function useUnassignedPackages(
  role: 'care_sale' | 'trainer',
  page: number,
  scope: object,
  enabled: boolean,
) {
  const params = { role, page, pageSize: 20 };
  return useQuery({
    queryKey: keys.hoiVien.management('unassigned', params, scope),
    queryFn: () => hoiVienApi.unassigned(role, page, params.pageSize),
    enabled,
    retry: false,
  });
}

export function useExpiringPackages(
  withinDays: number,
  page: number,
  scope: object,
  enabled: boolean,
) {
  const params = { withinDays, page, pageSize: 20 };
  return useQuery({
    queryKey: keys.hoiVien.management('expiring', params, scope),
    queryFn: () => hoiVienApi.expiringSoon(withinDays, page, params.pageSize),
    enabled,
    retry: false,
  });
}

export function useBulkExtensionPreview(input: BulkExtensionInput, enabled: boolean) {
  return useQuery({
    queryKey: [...keys.hoiVien.all, 'bulk-extension-preview', input] as const,
    queryFn: () => hoiVienApi.bulkExtensionPreview(input),
    enabled,
  });
}

export function useBulkExtensions(page: number, pageSize: number) {
  return useQuery({
    queryKey: [...keys.hoiVien.all, 'bulk-extensions', page, pageSize] as const,
    queryFn: () => hoiVienApi.bulkExtensions(page, pageSize),
  });
}
