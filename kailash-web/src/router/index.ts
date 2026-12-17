///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

import { createRouter, createWebHashHistory } from "vue-router";
import { Message } from "@arco-design/web-vue";
import { i18n } from "../i18n";
import { useAuthStore, hasOidcCallbackParams, consumeOidcErrorCallback } from "../stores/auth";
import { AuthError } from "../api/auth";
import LoginView from "../views/LoginView.vue";
import SlotsView from "../views/SlotsView.vue";
import SnapshotsView from "../views/SnapshotsView.vue";
import CategoriesView from "../views/CategoriesView.vue";
import InstancesView from "../views/InstancesView.vue";
import UsersView from "../views/UsersView.vue";
import AuditView from "../views/AuditView.vue";
import SlotStatsView from "../views/SlotStatsView.vue";
import UsageSummaryView from "../views/UsageSummaryView.vue";

const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: "/login", name: "login", component: LoginView },
    { path: "/slots", name: "slots", component: SlotsView },
    { path: "/snapshots", name: "snapshots", component: SnapshotsView },

    { path: "/slot-stats", name: "slot-stats", component: SlotStatsView },
    { path: "/usage", name: "usage", component: UsageSummaryView },
    { path: "/categories", name: "categories", component: CategoriesView },
    { path: "/instances", name: "instances", component: InstancesView },
    { path: "/users", name: "users", component: UsersView },
    { path: "/audit", name: "audit", component: AuditView },
    { path: "/", redirect: "/slots" },
  ],
});

router.beforeEach(async (to) => {
  const auth = useAuthStore();

  if (hasOidcCallbackParams()) {

    const oidcError = consumeOidcErrorCallback();
    if (oidcError !== null) {
      Message.error(i18n.global.t("login.oidcCallbackFailed", { message: oidcError }));
      return { name: "login" };
    }
    try {
      await auth.completeOidcSignin();
    } catch (e) {
      if (e instanceof AuthError && e.status === 403) {
        Message.error(i18n.global.t("login.agentUiForbidden"));
      }

      console.warn("[router] OIDC callback handling failed; callback params cleaned up", e);
      window.history.replaceState(window.history.state, "", window.location.pathname + window.location.hash);
    }
    return { name: "slots" };
  }

  if (to.name === "login") {
    return auth.isLoggedIn ? { name: "slots" } : true;
  }
  if (!auth.isLoggedIn) {
    if (auth.mode === null) {
      await auth.probeAuthMode();
    }
    if (auth.mode === "external") {

      try {
        await auth.hydrateOidcSession();
      } catch (e) {
        if (e instanceof AuthError && e.status === 403) {
          Message.error(i18n.global.t("login.agentUiForbidden"));
        }
        console.warn(
          "[router] OIDC session restore failed (missing config or unreadable session storage); proceeding to login page",
          e,
        );
      }
    }
    if (!auth.isLoggedIn) {
      return { name: "login" };
    }
  }
  if (auth.user === null) {
    try {
      await auth.fetchMe();
    } catch (e) {
      if (e instanceof AuthError && e.status === 403) {
        Message.error(i18n.global.t("login.agentUiForbidden"));
      }

    }
    if (!auth.isLoggedIn) {
      return { name: "login" };
    }
  }
  if ((to.name === "categories" || to.name === "users" || to.name === "audit") && !auth.isRoot) {
    return { name: "slots" };
  }
  return true;
});

export default router;
