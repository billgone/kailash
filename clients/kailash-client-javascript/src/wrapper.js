/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
import ApiClient from "./ApiClient.js";
import { KailashApiError } from "./errors.js";
import AuditControllerApi from "./api/AuditControllerApi.js";
import AuthControllerApi from "./api/AuthControllerApi.js";
import CategoryControllerApi from "./api/CategoryControllerApi.js";
import CdpDiscoveryControllerApi from "./api/CdpDiscoveryControllerApi.js";
import InstanceControllerApi from "./api/InstanceControllerApi.js";
import ProbeControllerApi from "./api/ProbeControllerApi.js";
import SlotControllerApi from "./api/SlotControllerApi.js";
import SlotListControllerApi from "./api/SlotListControllerApi.js";
import SnapshotControllerApi from "./api/SnapshotControllerApi.js";
import UserControllerApi from "./api/UserControllerApi.js";

export const DEFAULT_BASE_URL = "http://localhost:18080";

export { KailashApiError } from "./errors.js";

export class KailashClient {
  constructor(baseUrl = DEFAULT_BASE_URL, auth, apiClient) {
    this.basic = auth
      ? `Basic ${btoa(`${auth[0]}:${auth[1]}`)}`
      : null;
    this.apiClient = apiClient ?? new ApiClient();
    this.apiClient.basePath = baseUrl;
    if (this.basic) {
      this.apiClient.defaultHeaders["Authorization"] = this.basic;
    }
    this.auth = new AuthControllerApi(this.apiClient);
    this.audit = new AuditControllerApi(this.apiClient);
    this.categories = new CategoryControllerApi(this.apiClient);
    this.cdp = new CdpDiscoveryControllerApi(this.apiClient);
    this.instances = new InstanceControllerApi(this.apiClient);
    this.probe = new ProbeControllerApi(this.apiClient);
    this.slots = new SlotControllerApi(this.apiClient);
    this.slotList = new SlotListControllerApi(this.apiClient);
    this.snapshots = new SnapshotControllerApi(this.apiClient);
    this.users = new UserControllerApi(this.apiClient);
  }

  async login(username, password) {
    const result = await new Promise((resolve, reject) => {
      this.auth.login({ username, password }, (err, data) => (err ? reject(err) : resolve(data)));
    });
    if (!result.token) {
      throw new Error("kailash login response missing token");
    }
    this.apiClient.defaultHeaders["Authorization"] = `Bearer ${result.token}`;
  }

  async logout() {
    try {
      await new Promise((resolve, reject) => {
        this.auth.logout((err) => (err ? reject(err) : resolve(undefined)));
      });
    } finally {
      if (this.basic) {
        this.apiClient.defaultHeaders["Authorization"] = this.basic;
      } else {
        delete this.apiClient.defaultHeaders["Authorization"];
      }
    }
  }

  async auditEventsExportStream(filters = {}) {
    const query = Object.entries(filters)
      .filter(([, value]) => value !== undefined && value !== null)
      .map(
        ([key, value]) =>
          `${key}=${encodeURIComponent(value instanceof Date ? value.toISOString() : String(value))}`,
      )
      .join("&");
    const url = `${this.apiClient.basePath}/api/audit/events/export${query ? `?${query}` : ""}`;
    let response;
    try {
      response = await fetch(url, { headers: { ...this.apiClient.defaultHeaders } });
    } catch (e) {
      throw new KailashApiError(0, e instanceof Error ? e.message : String(e));
    }
    if (!response.ok) {
      let message = response.statusText || `HTTP ${response.status}`;
      let messageKey;
      try {
        const body = await response.json();
        if (body !== null && typeof body === "object") {
          if (typeof body.message === "string") message = body.message;
          if (typeof body.messageKey === "string") messageKey = body.messageKey;
        }
      } catch {

      }
      throw new KailashApiError(response.status, message, messageKey);
    }
    if (!response.body) {
      throw new KailashApiError(response.status, "audit export response has no body stream");
    }
    return response.body;
  }
}
