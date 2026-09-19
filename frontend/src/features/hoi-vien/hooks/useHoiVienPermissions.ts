import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import { ALL_LOCATIONS } from '@/components/shell/LocationProvider';
import { useSession } from '@/components/auth/SessionProvider';
import { keys } from '@/lib/query/keys';
import { hoiVienApi } from '../api';
import type { EffectiveGrantsResponse, HoiVienPermissionState } from '../types';

const READ = ['MEMBER_READ', 'MEMBER_VIEW'];
const UPDATE = ['MEMBER_UPDATE', 'MEMBER_MANAGE'];
const STATUS = ['MEMBER_STATUS_CHANGE', 'MEMBER_MANAGE'];
const CONTACT = ['MEMBER_CONTACT_READ', 'MEMBER_MANAGE'];
const PACKAGE_MANAGE = ['MEMBER_MANAGE'];
const USAGE_READ = ['MEMBERSHIP_USAGE_READ'];
const USAGE_ADJUST = ['MEMBERSHIP_USAGE_ADJUST'];
const FINANCE_READ = ['MEMBER_FINANCE_READ'];
const CHANGE_APPROVE = ['MEMBERSHIP_CHANGE_APPROVE'];
const CHANGE_APPLY = ['MEMBERSHIP_CHANGE_APPLY'];
const CUSTOMER_READ = ['CUSTOMER_READ'];
const CUSTOMER_WRITE = ['CUSTOMER_WRITE'];
const CATALOG_MANAGE = ['CATALOG_MANAGE'];
const CATALOG_READ = ['CATALOG_VIEW', 'PRODUCT_VIEW', 'CATALOG_MANAGE'];
const ALL_RELEVANT = [
  ...READ,
  ...UPDATE,
  ...STATUS,
  ...CONTACT,
  ...PACKAGE_MANAGE,
  ...USAGE_READ,
  ...USAGE_ADJUST,
  ...FINANCE_READ,
  ...CHANGE_APPROVE,
  ...CHANGE_APPLY,
  ...CUSTOMER_READ,
  ...CUSTOMER_WRITE,
  ...CATALOG_MANAGE,
  ...CATALOG_READ,
];

function uniqSorted(values: string[]): string[] {
  return Array.from(new Set(values)).sort();
}

function permissionsDigest(branchPermissions: Record<string, string[]> | undefined): string {
  if (!branchPermissions) return 'none';
  return Object.entries(branchPermissions)
    .sort(([a], [b]) => a.localeCompare(b))
    .map(([branchId, permissions]) => {
      const relevant = uniqSorted(permissions.filter((p) => ALL_RELEVANT.includes(p)));
      return `${branchId}:${relevant.join(',')}`;
    })
    .join('|') || 'empty';
}

function fromSession(
  permissions: string[] | undefined,
  branchPermissions: Record<string, string[]> | undefined,
): EffectiveGrantsResponse | null {
  if (!branchPermissions && (!permissions || permissions.length === 0)) return null;
  return {
    grants: [],
    branchPermissions: {
      ...(branchPermissions ?? {}),
      tenant: uniqSorted([...(branchPermissions?.tenant ?? []), ...(permissions ?? [])]),
    },
  };
}

function buildState(
  response: EffectiveGrantsResponse | null,
  source: HoiVienPermissionState['source'],
): HoiVienPermissionState {
  const branchPermissions = response?.branchPermissions ?? {};
  const tenantPermissions = branchPermissions.tenant ?? [];
  const grants = response?.grants ?? [];

  function has(codes: string[], locationId?: string): boolean {
    if (tenantPermissions.some((p) => codes.includes(p))) return true;
    if (locationId && locationId !== ALL_LOCATIONS) {
      return (branchPermissions[locationId] ?? []).some((p) => codes.includes(p));
    }
    return grants.some(
      (g) =>
        codes.includes(g.permission) &&
        (g.scope === 'TENANT' ||
          (locationId !== undefined && locationId !== ALL_LOCATIONS && g.branchId === locationId)),
    );
  }

  return {
    canRead: has(READ),
    canUpdate: (locationId) => has(UPDATE, locationId),
    canChangeStatus: (locationId) => has(STATUS, locationId),
    canReadContact: (locationId) => has(CONTACT, locationId),
    canManagePackage: (locationId) => has(PACKAGE_MANAGE, locationId),
    canReadUsage: (locationId) => has(USAGE_READ, locationId),
    canAdjustUsage: (locationId) => has(USAGE_ADJUST, locationId),
    canReadFinance: (locationId) => has(FINANCE_READ, locationId),
    canApproveChange: (locationId) => has(CHANGE_APPROVE, locationId),
    canApplyChange: (locationId) => has(CHANGE_APPLY, locationId),
    canReadCustomers: (locationId) => has(CUSTOMER_READ, locationId) || has(CUSTOMER_WRITE, locationId),
    canWriteCustomers: (locationId) => has(CUSTOMER_WRITE, locationId),
    canManageCatalog: (locationId) => has(CATALOG_MANAGE, locationId),
    canReadCatalog: (locationId) => has(CATALOG_READ, locationId),
    cacheScope: `${source}:${permissionsDigest(branchPermissions)}`,
    source,
  };
}

export function useHoiVienPermissions(locationScope: string) {
  const user = useSession();
  const sessionPermissionMap = useMemo(
    () => fromSession(user.permissions, user.branchPermissions)?.branchPermissions,
    [user.branchPermissions, user.permissions],
  );
  const sessionFallback = useMemo(
    () => fromSession(user.permissions, user.branchPermissions),
    [user.permissions, user.branchPermissions],
  );

  const scope = useMemo(
    () => ({
      tenantId: user.activeTenantId ?? 'none',
      userId: user.id,
      locationScope,
      sessionPermissions: permissionsDigest(sessionPermissionMap),
    }),
    [locationScope, sessionPermissionMap, user.activeTenantId, user.id],
  );

  const query = useQuery({
    queryKey: keys.hoiVien.grants(scope),
    queryFn: () => hoiVienApi.grants(),
    staleTime: 60_000,
    retry: false,
  });

  const state = useMemo(() => {
    if (query.data) {
      const sessionBranches = sessionFallback?.branchPermissions ?? {};
      const grantBranches = query.data.branchPermissions ?? {};
      const branchIds = new Set([...Object.keys(sessionBranches), ...Object.keys(grantBranches)]);
      const branchPermissions = Object.fromEntries(
        Array.from(branchIds).map((branchId) => [
          branchId,
          uniqSorted([...(sessionBranches[branchId] ?? []), ...(grantBranches[branchId] ?? [])]),
        ]),
      );
      return buildState({ grants: query.data.grants, branchPermissions }, 'grants');
    }
    if (sessionFallback) return buildState(sessionFallback, 'session');
    return buildState(null, 'none');
  }, [query.data, sessionFallback]);

  const queryScope = useMemo(
    () => ({
      tenantId: user.activeTenantId ?? 'none',
      userId: user.id,
      locationScope,
      permissionScope: state.cacheScope,
    }),
    [locationScope, state.cacheScope, user.activeTenantId, user.id],
  );

  return { ...state, queryScope, query };
}
