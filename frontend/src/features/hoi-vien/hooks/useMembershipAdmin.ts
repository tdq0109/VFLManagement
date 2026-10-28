import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { keys } from '@/lib/query/keys';
import { hoiVienApi } from '../api';
import type { CatalogVersionInput } from '../types';

export function useCatalogProducts(page: number, scope: object, enabled: boolean) {
  const params = { page, pageSize: 20 };
  return useQuery({
    queryKey: keys.hoiVien.catalogProducts(params, scope),
    queryFn: () => hoiVienApi.catalogProducts(page, 20),
    enabled,
    retry: false,
  });
}

export function useCatalogProduct(id: string | null, scope: object, enabled: boolean) {
  return useQuery({
    queryKey: keys.hoiVien.catalogProduct(id ?? 'none', scope),
    queryFn: () => hoiVienApi.catalogProduct(id!),
    enabled: enabled && id !== null,
    retry: false,
  });
}

export function useCatalogVersions(productId: string | null, page: number, scope: object, enabled: boolean) {
  const params = { page, pageSize: 20 };
  return useQuery({
    queryKey: keys.hoiVien.catalogVersions(productId ?? 'none', params, scope),
    queryFn: () => hoiVienApi.catalogVersions(productId!, page, 20),
    enabled: enabled && productId !== null,
    retry: false,
  });
}

export function useCatalogCommands() {
  const queryClient = useQueryClient();
  const refresh = () => queryClient.invalidateQueries({ queryKey: keys.hoiVien.all });
  return {
    update: useMutation({
      mutationFn: ({ id, name, status }: { id: string; name: string; status: string }) => hoiVienApi.updateCatalogProduct(id, name, status),
      onSuccess: refresh,
    }),
    createVersion: useMutation({
      mutationFn: ({ productId, input }: { productId: string; input: CatalogVersionInput }) => hoiVienApi.createCatalogVersion(productId, input),
      onSuccess: refresh,
    }),
  };
}
