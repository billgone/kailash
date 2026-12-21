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
import { Credentials, getCredentialValue } from "./credentials";
import {
  Configuration,
  type ConfigurationParameters,
  type FetchAPI,
  type Middleware,
} from "./runtime";

const DEFAULT_BASE_URL = "http://localhost:18080";
const CLIENT_FACTORY = Symbol("KailashClient.factory");
const BUILDER_FACTORY = Symbol("KailashClientBuilder.factory");

interface AuthState {
  token: string | null;
}

const authStates = new WeakMap<Configuration, AuthState>();

function authMiddleware(authState: AuthState): Middleware {
  return {
    pre: async ({ url, init }) => {
      const headers = new Headers(init.headers);
      if (authState.token !== null && !headers.has("Authorization")) {
        headers.set("Authorization", `Bearer ${authState.token}`);
      }
      return { url, init: { ...init, headers } };
    },
  };
}

function createConfiguration(parameters: ConfigurationParameters, authState: AuthState): Configuration {
  const configuration = new Configuration({
    ...parameters,
    middleware: [authMiddleware(authState), ...(parameters.middleware ?? [])],
  });
  authStates.set(configuration, authState);
  return configuration;
}

function withTimeout(fetchApi: FetchAPI, timeoutMs: number): FetchAPI {
  return async (input, init) => {
    if (init?.signal !== undefined && init.signal !== null) {
      return fetchApi(input, init);
    }

    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    try {
      return await fetchApi(input, { ...init, signal: controller.signal });
    } finally {
      clearTimeout(timer);
    }
  };
}

export class KailashClient {
  private readonly authState: AuthState;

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

  static builder(baseUrl: string = DEFAULT_BASE_URL, credentials?: Credentials): KailashClientBuilder {
    if (credentials === undefined) {
      throw new Error("kailash client: credentials is required");
    }
    return KailashClientBuilder[BUILDER_FACTORY](baseUrl, credentials);
  }

  private constructor(configuration: Configuration) {
    this.authState = authStates.get(configuration)!;
    this.configuration = configuration;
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

  static [CLIENT_FACTORY](configuration: Configuration): KailashClient {
    return new KailashClient(configuration);
  }

  async login(username: string, password: string): Promise<void> {
    const result = await this.auth.login({ loginRequest: { username, password } });
    if (!result.token || result.token.trim().length === 0) {
      throw new Error("kailash login response missing token");
    }
    this.authState.token = result.token;
  }

  async logout(): Promise<void> {
    try {
      await this.auth.logout();
    } finally {
      this.authState.token = null;
    }
  }
}

export class KailashClientBuilder {
  private timeoutMs?: number;
  private customFetchApi?: FetchAPI;
  private middlewares: Middleware[] = [];

  private constructor(
    private readonly baseUrl: string,
    private readonly credentials: Credentials,
  ) {}

  static [BUILDER_FACTORY](baseUrl: string, credentials: Credentials): KailashClientBuilder {
    return new KailashClientBuilder(baseUrl, credentials);
  }

  timeout(ms: number): this {
    this.timeoutMs = ms;
    return this;
  }

  fetchApi(fetchApi: FetchAPI): this {
    this.customFetchApi = fetchApi;
    return this;
  }

  middleware(...middleware: Middleware[]): this {
    this.middlewares.push(...middleware);
    return this;
  }

  async build(): Promise<KailashClient> {
    const credential = getCredentialValue(this.credentials);
    const fetchApi = this.timeoutMs === undefined
      ? this.customFetchApi
      : withTimeout(this.customFetchApi ?? fetch, this.timeoutMs);
    let token: string | null = null;

    if (credential.kind === "password") {
      const loginAuthState: AuthState = { token: null };
      const loginConfiguration = createConfiguration({
        basePath: this.baseUrl,
        fetchApi,
      }, loginAuthState);
      const loginClient = KailashClient[CLIENT_FACTORY](loginConfiguration);
      await loginClient.login(credential.username, credential.password);
      token = loginAuthState.token;
    } else if (credential.kind === "token") {
      token = credential.token;
    }

    const configuration = createConfiguration({
      basePath: this.baseUrl,
      fetchApi,
      middleware: this.middlewares,
    }, { token });
    return KailashClient[CLIENT_FACTORY](configuration);
  }
}
