///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import { UserManager, WebStorageStateStore, type User } from "oidc-client-ts";

export interface KailashOidcConfig {

  authority: string;

  clientId: string;

  redirectUri: string;

  scope: string;
}

const DEFAULT_SCOPE = "openid profile";

export function oidcConfigFromEnv(
  env: Record<string, string | undefined> = import.meta.env,
): KailashOidcConfig {
  const clientId = env.VITE_KAILASH_OIDC_CLIENT_ID;
  if (!clientId) {
    throw new Error(
      "[kailash-web] OIDC client_id missing: external mode deployments must configure VITE_KAILASH_OIDC_CLIENT_ID (first-party client registration on wxcount-iam)",
    );
  }
  const authority = env.VITE_KAILASH_OIDC_AUTHORITY;
  if (!authority) {
    throw new Error(
      "[kailash-web] OIDC authority missing: external mode deployments must configure VITE_KAILASH_OIDC_AUTHORITY (wxcount-iam base URL, discovery root — e.g. https://iam.example.com)",
    );
  }
  return {
    clientId,
    authority,

    redirectUri: new URL(import.meta.env.BASE_URL, window.location.origin).href,
    scope: env.VITE_KAILASH_OIDC_SCOPE ?? DEFAULT_SCOPE,
  };
}

let userManager: UserManager | null = null;

export function getOidcUserManager(): UserManager {
  if (userManager === null) {
    const config = oidcConfigFromEnv();
    userManager = new UserManager({
      authority: config.authority,
      client_id: config.clientId,
      redirect_uri: config.redirectUri,
      scope: config.scope,
      response_type: "code",
      automaticSilentRenew: true,
      userStore: new WebStorageStateStore({ store: localStorage }),
    });
  }
  return userManager;
}

export function resetOidcUserManagerForTest(): void {
  userManager = null;
}

export async function getOidcUser(): Promise<User | null> {
  return (await getOidcUserManager().getUser()) ?? null;
}

export async function oidcLoginRedirect(): Promise<void> {
  await getOidcUserManager().signinRedirect();
}

export async function oidcSigninCallback(): Promise<User> {
  const user = await getOidcUserManager().signinCallback();
  if (!user) {
    throw new Error("[kailash-web] OIDC callback produced no session (code/state invalid or already consumed)");
  }
  return user;
}

export async function oidcRemoveUser(): Promise<void> {
  await getOidcUserManager().removeUser();
}

export async function oidcLogoutRedirect(): Promise<void> {
  await getOidcUserManager().signoutRedirect();
}
