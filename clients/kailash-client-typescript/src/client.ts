///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: MIT
///

import {
  AuditControllerApi,
  AuthControllerApi,
  CategoryControllerApi,
  CdpDiscoveryControllerApi,
  InstanceControllerApi,
  ProbeControllerApi,
  SlotControllerApi,
  SlotListControllerApi,
  SnapshotControllerApi,
  UserControllerApi,
} from "./apis";
import { Configuration, type FetchAPI, type Middleware } from "./runtime";

const DEFAULT_BASE_URL = "http://localhost:18080";

export class KailashClient {
  private token: string | null = null;

  readonly configuration: Configuration;
  readonly auth: AuthControllerApi;
  readonly audit: AuditControllerApi;
  readonly categories: CategoryControllerApi;
  readonly cdp: CdpDiscoveryControllerApi;
  readonly instances: InstanceControllerApi;
  readonly probe: ProbeControllerApi;
  readonly slots: SlotControllerApi;
  readonly slotList: SlotListControllerApi;
  readonly snapshots: SnapshotControllerApi;
  readonly users: UserControllerApi;

  constructor(baseUrl: string = DEFAULT_BASE_URL, auth?: [string, string], fetchApi?: FetchAPI) {
    this.configuration = new Configuration({
      basePath: baseUrl,
      middleware: [this.authMiddleware(auth)],
      fetchApi,
    });
    this.auth = new AuthControllerApi(this.configuration);
    this.audit = new AuditControllerApi(this.configuration);
    this.categories = new CategoryControllerApi(this.configuration);
    this.cdp = new CdpDiscoveryControllerApi(this.configuration);
    this.instances = new InstanceControllerApi(this.configuration);
    this.probe = new ProbeControllerApi(this.configuration);
    this.slots = new SlotControllerApi(this.configuration);
    this.slotList = new SlotListControllerApi(this.configuration);
    this.snapshots = new SnapshotControllerApi(this.configuration);
    this.users = new UserControllerApi(this.configuration);
  }

  async login(username: string, password: string): Promise<void> {
    const result = await this.auth.login({ loginRequest: { username, password } });
    if (!result.token) {
      throw new Error("kailash login response missing token");
    }
    this.token = result.token;
  }

  async logout(): Promise<void> {
    try {
      await this.auth.logout();
    } finally {
      this.token = null;
    }
  }

  private authMiddleware(auth?: [string, string]): Middleware {
    return {
      pre: async ({ url, init }) => {
        const headers: Record<string, string> = { ...(init.headers as Record<string, string>) };
        const authValue = this.token !== null
          ? `Bearer ${this.token}`
          : auth !== undefined
            ? `Basic ${btoa(`${auth[0]}:${auth[1]}`)}`
            : undefined;
        if (authValue !== undefined && headers.Authorization === undefined) {
          headers.Authorization = authValue;
        }
        return { url, init: { ...init, headers } };
      },
    };
  }
}
