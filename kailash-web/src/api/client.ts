///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import { Message } from "@arco-design/web-vue";
import {
  Configuration,
  FetchError,
  ResponseError,
  type FetchAPI,
  type Middleware,
} from "kailash-client-ts";
import {
  AuditControllerApi,
  AuthControllerApi,
  CategoryControllerApi,
  InstanceControllerApi,
  ProbeControllerApi,
  SlotControllerApi,
  SlotListControllerApi,
  SlotStatsControllerApi,
  SnapshotControllerApi,
  UsageControllerApi,
  UserControllerApi,
} from "kailash-client-ts";
import { getLocale, i18n } from "../i18n";
import router from "../router";
import { useAuthStore } from "../stores/auth";

const authLocaleMiddleware: Middleware = {
  async pre({ url, init }) {
    const headers: Record<string, string> = { ...(init.headers as Record<string, string>) };
    const auth = useAuthStore();
    if (auth.token !== null) {
      headers.Authorization = `Bearer ${auth.token}`;
    }
    headers["Accept-Language"] = getLocale();
    return { url, init: { ...init, headers } };
  },
  async post({ response }) {
    if (response.status === 401) {
      const auth = useAuthStore();
      if (auth.isLoggedIn) {

        auth.clearAuth().catch((e) => {
          console.warn(
            "[client] oidc session cleanup failed during 401 state clear (local state already cleared; login redirect unaffected)",
            e,
          );
        });
        void router.push({ name: "login" });
      }
    }
  },
};

const omitCredentialsFetch: FetchAPI = (url: string, init?: RequestInit) =>
  fetch(url, { ...init, credentials: "omit" });

export function createApiClient(fetchApi?: FetchAPI): { configuration: Configuration } {
  return {
    configuration: new Configuration({
      basePath: "",
      middleware: [authLocaleMiddleware],
      fetchApi: fetchApi ?? omitCredentialsFetch,
    }),
  };
}

const { configuration } = createApiClient();

export const api = {
  auth: new AuthControllerApi(configuration),
  slotList: new SlotListControllerApi(configuration),
  slots: new SlotControllerApi(configuration),
  snapshots: new SnapshotControllerApi(configuration),
  categories: new CategoryControllerApi(configuration),
  instances: new InstanceControllerApi(configuration),
  users: new UserControllerApi(configuration),
  probes: new ProbeControllerApi(configuration),
  audit: new AuditControllerApi(configuration),

  slotStats: new SlotStatsControllerApi(configuration),
  usage: new UsageControllerApi(configuration),
} as const;

export async function apiErrorMessage(e: unknown): Promise<string> {
  if (e instanceof ResponseError) {
    const body = (await e.response
      .clone()
      .json()
      .catch(() => null)) as { message?: string } | null;
    return body?.message ?? (e.response.statusText || `HTTP ${e.response.status}`);
  }
  if (e instanceof FetchError || e instanceof TypeError) {
    return i18n.global.t("errors.serviceUnreachable");
  }
  return e instanceof Error ? e.message : String(e);
}

export async function notifyApiError(e: unknown): Promise<void> {
  if (e instanceof ResponseError && e.response.status === 401) {
    return;
  }
  Message.error(await apiErrorMessage(e));
}
