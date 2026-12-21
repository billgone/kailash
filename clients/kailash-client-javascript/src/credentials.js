/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */

const credentialValues = new WeakMap();

export class Credentials {

  constructor(kind, values) {
    credentialValues.set(this, { kind, values });
  }

  get kind() {
    return credentialValues.get(this).kind;
  }

  static password(username, password) {
    return new Credentials("password", { username, password });
  }

  static token(token) {
    if (token === null || token === undefined || token.trim().length === 0) {
      throw new Error("A Bearer token is required (null, empty and blank are rejected)");
    }
    return new Credentials("token", { token });
  }

  static none() {
    return new Credentials("none", {});
  }
}

export function getCredentialValues(credentials) {
  return credentialValues.get(credentials);
}
