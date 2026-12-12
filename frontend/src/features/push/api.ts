import { api } from '@/lib/api';

/* The only place that knows the push endpoints.
     PushController  @RequestMapping("/api/v1/me/push") */

export interface PushConfig {
  enabled: boolean;
  publicKey?: string;
}

export interface PushSubscriptionInput {
  endpoint: string;
  keys: { p256dh: string; auth: string };
  userAgent?: string;
}

const BASE = '/v1/me/push';

export const pushApi = {
  config(): Promise<PushConfig> {
    return api.get<PushConfig>(`${BASE}/config`);
  },

  subscribe(input: PushSubscriptionInput): Promise<{ ok: boolean }> {
    return api.post<{ ok: boolean }>(`${BASE}/subscriptions`, input);
  },

  unsubscribe(endpoint: string): Promise<{ ok: boolean }> {
    return api.post<{ ok: boolean }>(`${BASE}/subscriptions/remove`, { endpoint });
  },

  test(): Promise<{ ok: boolean }> {
    return api.post<{ ok: boolean }>(`${BASE}/test`);
  },
};
