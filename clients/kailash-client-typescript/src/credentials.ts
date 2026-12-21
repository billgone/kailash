///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: MIT
///

type CredentialKind = "password" | "token" | "none";

type CredentialValue =
  | { kind: "password"; username: string; password: string }
  | { kind: "token"; token: string }
  | { kind: "none" };

const credentialValues = new WeakMap<Credentials, CredentialValue>();

export class Credentials {
  private constructor(readonly kind: CredentialKind) {}

  static password(username: string, password: string): Credentials {
    const credentials = new Credentials("password");
    credentialValues.set(credentials, { kind: "password", username, password });
    return credentials;
  }

  static token(token: string): Credentials {
    const credentials = new Credentials("token");
    credentialValues.set(credentials, { kind: "token", token });
    return credentials;
  }

  static none(): Credentials {
    const credentials = new Credentials("none");
    credentialValues.set(credentials, { kind: "none" });
    return credentials;
  }
}

export function getCredentialValue(credentials: Credentials): CredentialValue {
  return credentialValues.get(credentials)!;
}
