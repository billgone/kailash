/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */

export class KailashApiError extends Error {

  constructor(status, message, messageKey = undefined) {
    super(message);
    this.name = "KailashApiError";
    this.status = status;
    this.messageKey = messageKey;
  }

  static fromResponseError(err) {
    const response = err.response ?? {};
    const status = typeof err.status === "number" ? err.status : (response.status ?? 0);
    const body = response.body;
    if (body !== null && typeof body === "object") {
      const message =
        typeof body.message === "string"
          ? body.message
          : response.statusText || `HTTP ${status}`;
      const messageKey = typeof body.messageKey === "string" ? body.messageKey : undefined;
      return new KailashApiError(status, message, messageKey);
    }
    return new KailashApiError(status, response.statusText || `HTTP ${status}`);
  }

  static fromUnknown(e) {
    if (e !== null && typeof e === "object" && typeof e.status === "number" && e.status > 0) {
      return KailashApiError.fromResponseError(e);
    }
    return new KailashApiError(0, e instanceof Error ? e.message : String(e));
  }
}
