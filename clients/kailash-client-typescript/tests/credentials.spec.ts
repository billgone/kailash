///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: MIT
///

import { describe, expect, it } from "vitest";

import { Credentials } from "../src";

describe("Credentials", () => {
  it("password credentials expose only their kind", () => {
    const credentials = Credentials.password("user", "password");

    expect(credentials.kind).toBe("password");
    expect(Object.keys(credentials)).toEqual(["kind"]);
  });

  it("token credentials expose only their kind", () => {
    const credentials = Credentials.token("tok-9");

    expect(credentials.kind).toBe("token");
    expect(Object.keys(credentials)).toEqual(["kind"]);
  });

  it("anonymous credentials expose only their kind", () => {
    const credentials = Credentials.none();

    expect(credentials.kind).toBe("none");
    expect(Object.keys(credentials)).toEqual(["kind"]);
  });

  it("token credentials reject null, empty and blank tokens at construction", () => {

    for (const bad of [null, undefined, "", "   ", " \t\n"] as unknown as string[]) {
      expect(() => Credentials.token(bad), `token=${JSON.stringify(bad)}`).toThrowError(
        /token is required/i,
      );
    }
  });
});
