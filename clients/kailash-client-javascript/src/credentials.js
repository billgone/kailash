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
    return new Credentials("token", { token });
  }

  static none() {
    return new Credentials("none", {});
  }
}

export function getCredentialValues(credentials) {
  return credentialValues.get(credentials);
}
