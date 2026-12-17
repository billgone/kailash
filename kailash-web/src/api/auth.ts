///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import { ResponseError } from "kailash-client-ts";
import { api, apiErrorMessage } from "./client";
import type { UserResponse } from "kailash-client-ts";

export type UserRole = "ROOT" | "AGENT" | "USER";

export interface AuthUser {
  username: string;
  nickName: string;
  role: UserRole;
}

export class AuthError extends Error {
  constructor(
    public readonly status: number,
    message: string,
  ) {
    super(message);
    this.name = "AuthError";
  }
}

async function toAuthError(e: unknown): Promise<AuthError> {
  if (e instanceof ResponseError) {
    return new AuthError(e.response.status, await apiErrorMessage(e));
  }
  return new AuthError(0, e instanceof Error ? e.message : String(e));
}

function toAuthUser(user: UserResponse): AuthUser {
  return {
    username: user.username ?? "",
    nickName: user.nickName ?? "",
    role: user.role === "ROOT" || user.role === "AGENT" ? user.role : "USER",
  };
}

export async function loginApi(username: string, password: string): Promise<{ token: string }> {
  try {
    const result = await api.auth.login({ loginRequest: { username, password } });
    if (result.token === undefined || result.token === "") {
      throw new Error("login response missing token");
    }
    return { token: result.token };
  } catch (e) {
    throw await toAuthError(e);
  }
}

export async function logoutApi(token: string): Promise<void> {
  void token;
  try {
    await api.auth.logout();
  } catch (e) {
    throw await toAuthError(e);
  }
}

export async function fetchMeApi(token: string): Promise<AuthUser> {
  void token;
  try {
    return toAuthUser(await api.users.getCurrentUser());
  } catch (e) {
    throw await toAuthError(e);
  }
}
