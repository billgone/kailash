///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import { defineStore } from "pinia";
import { loginApi, logoutApi, fetchMeApi, AuthError, type AuthUser, type UserRole } from "../api/auth";
import {
  getOidcUser,
  oidcLoginRedirect,
  oidcLogoutRedirect,
  oidcRemoveUser,
  oidcSigninCallback,
} from "../oidc/kailashOidc";

export type { AuthUser, UserRole };

export type AuthMode = "local" | "external";

const TOKEN_STORAGE_KEY = "kailash_token";

export function hasOidcCallbackParams(): boolean {
  const params = new URLSearchParams(window.location.search);
  return params.has("state") && (params.has("code") || params.has("error"));
}

export function consumeOidcErrorCallback(): string | null {
  const params = new URLSearchParams(window.location.search);
  if (!params.has("error") || !params.has("state")) {
    return null;
  }
  const code = params.get("error") ?? "";
  const description = params.get("error_description");
  stripOidcCallbackParams();
  return description !== null ? `${code}: ${description}` : code;
}

function stripOidcCallbackParams(): void {
  const url = new URL(window.location.href);
  url.search = "";
  window.history.replaceState(window.history.state, "", url.href);
}

export const useAuthStore = defineStore("auth", {
  state: () => ({
    token: localStorage.getItem(TOKEN_STORAGE_KEY),
    user: null as AuthUser | null,
    mode: null as AuthMode | null,
  }),
  getters: {
    isLoggedIn: (state): boolean => state.token !== null,
    isRoot: (state): boolean => state.user?.role === "ROOT",
  },
  actions: {

    async login(username: string, password: string): Promise<void> {
      const { token } = await loginApi(username, password);
      this.token = token;
      localStorage.setItem(TOKEN_STORAGE_KEY, token);
      await this.fetchMe();
    },

    async probeAuthMode(): Promise<AuthMode | null> {
      if (this.mode !== null) {
        return this.mode;
      }
      try {
        const resp = await fetch("/api/categories", { credentials: "omit" });
        const challenge = resp.headers.get("WWW-Authenticate") ?? "";
        this.mode = challenge.startsWith("Basic") ? "local" : challenge.startsWith("Bearer") ? "external" : null;
      } catch {
        this.mode = null;
      }
      return this.mode;
    },

    async oidcLogin(): Promise<void> {
      await oidcLoginRedirect();
    },

    async completeOidcSignin(): Promise<void> {
      const user = await oidcSigninCallback();
      this.mode = "external";
      this.token = user.access_token;
      await this.fetchMe();
      stripOidcCallbackParams();
    },

    async hydrateOidcSession(): Promise<void> {
      const user = await getOidcUser();
      if (user !== null) {
        this.mode = "external";
        this.token = user.access_token;
        await this.fetchMe();
      }
    },

    async fetchMe(): Promise<void> {
      if (this.token === null) return;
      try {
        this.user = await fetchMeApi(this.token);
      } catch (e) {
        if (e instanceof AuthError && (e.status === 401 || e.status === 403)) {

          this.clearAuth().catch((clearErr) => {
            console.warn("[auth] oidc session cleanup failed during 401 state clear (local state already cleared)", clearErr);
          });
        }
        throw e;
      }
    },

    async logout(): Promise<void> {
      if (this.token !== null) {
        if (this.mode === "external") {
          await this.clearAuth();
          await oidcLogoutRedirect();
          return;
        }
        try {
          await logoutApi(this.token);
        } finally {
          await this.clearAuth();
        }
      }
    },

    async clearAuth(): Promise<void> {
      const wasExternal = this.mode === "external";
      this.token = null;
      this.user = null;
      localStorage.removeItem(TOKEN_STORAGE_KEY);
      if (wasExternal) {
        await oidcRemoveUser();
      }
    },
  },
});
