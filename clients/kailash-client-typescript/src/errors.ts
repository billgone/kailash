///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: MIT
///

import { FetchError, ResponseError } from "./runtime";

export class KailashApiError extends Error {
  override name: "KailashApiError" = "KailashApiError";

  constructor(

    readonly status: number,

    message: string,

    readonly messageKey?: string,
  ) {
    super(message);

    const actualProto = new.target.prototype;
    if (Object.setPrototypeOf) {
      Object.setPrototypeOf(this, actualProto);
    }
  }

  static async fromResponseError(e: ResponseError): Promise<KailashApiError> {
    const status = e.response.status;
    const body = (await e.response
      .clone()
      .json()
      .catch(() => null)) as { message?: unknown; messageKey?: unknown } | null;
    const message =
      typeof body?.message === "string"
        ? body.message
        : e.response.statusText || `HTTP ${status}`;
    const messageKey = typeof body?.messageKey === "string" ? body.messageKey : undefined;
    return new KailashApiError(status, message, messageKey);
  }

  static async fromUnknown(e: unknown): Promise<KailashApiError> {
    if (e instanceof ResponseError) {
      return KailashApiError.fromResponseError(e);
    }
    if (e instanceof FetchError) {

      return new KailashApiError(0, e.cause.message);
    }
    if (e instanceof TypeError) {
      return new KailashApiError(0, e.message);
    }
    return new KailashApiError(0, e instanceof Error ? e.message : String(e));
  }
}
