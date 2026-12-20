<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <div class="page">

    <div v-if="view === 'login'" class="login-split">
      <div class="brand-pane">
        <div class="brand-inner">
          <svg width="64" height="64" viewBox="0 0 24 24"><use href="#kailash-mark" /></svg>
          <div class="brand-name">Kailash</div>
          <div class="brand-tagline">Test resources on demand</div>
        </div>

        <svg class="brand-ridge" viewBox="0 0 480 120" preserveAspectRatio="xMidYMax meet" aria-hidden="true">
          <defs>
            <linearGradient id="brand-ridge-glow" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" style="stop-color: var(--kailash-glow-top)"/>
              <stop offset="0.5" style="stop-color: var(--kailash-glow-mid)"/>
              <stop offset="1" style="stop-color: var(--kailash-glow-base)"/>
            </linearGradient>
          </defs>
          <path d="M-10 118 Q60 70 110 96 Q160 118 210 78 Q240 52 268 80 Q300 112 340 88 Q400 50 430 92 Q460 120 500 100"
                fill="none" style="stroke: url(#brand-ridge-glow)" stroke-width="1.6" opacity="0.35" stroke-linejoin="round"/>
          <path d="M-10 118 Q80 90 140 104 Q200 118 260 96 Q320 74 380 104 Q430 122 500 108"
                fill="none" style="stroke: url(#brand-ridge-glow)" stroke-width="1.1" opacity="0.2" stroke-linejoin="round"/>
        </svg>
      </div>
      <div class="form-pane">
        <div class="login-box">
          <div class="login-heading">Sign In</div>
          <a-form layout="vertical" style="width: 300px">
            <a-form-item label="Username"><a-input size="large" /></a-form-item>
            <a-form-item label="Password"><a-input-password size="large" /></a-form-item>
            <a-button type="primary" long size="large">Sign In</a-button>
          </a-form>
          <div class="login-tools">
            <a-link @click="toggleTheme"><icon-sun v-if="dark" /><icon-moon v-else /></a-link>
          </div>
        </div>
      </div>
    </div>

    <template v-else>

      <header class="topbar">
        <div class="brand">
          <svg width="22" height="22" viewBox="0 0 24 24"><use href="#kailash-mark" /></svg>
          <span class="name">Kailash</span>
        </div>
        <nav class="nav">
          <a class="active">Slots</a><a>Snapshots</a><a>Categories</a><a>Users</a>
        </nav>
        <div class="spacer" />
        <div class="tools">
          <a-select default-value="zh" size="small" style="width: 96px">
            <a-option value="zh">中文</a-option>
            <a-option value="en">English</a-option>
          </a-select>
          <a-button size="small" shape="circle" @click="toggleTheme">
            <icon-sun v-if="dark" /><icon-moon v-else />
          </a-button>
          <a-dropdown>
            <a-tooltip content="username: root"><span class="user">System Administrator <a-tag size="small" color="arcoblue">ROOT</a-tag></span></a-tooltip>
            <template #content>
              <a-doption>Change Password</a-doption>
              <a-doption>Sign Out</a-doption>
            </template>
          </a-dropdown>
        </div>
      </header>

      <main class="content">
        <div class="toolbar">
          <h1>Slots</h1>
          <span class="count">{{ view === 'empty' ? '0 items' : '6 items' }}</span>
          <div class="spacer" />
          <a-input-search
            v-model="search"
            size="small"
            placeholder="Search ID / resource / endpoint"
            style="width: 240px"
            allow-clear
          />
          <a-button size="small" @click="reset">⟲ Reset</a-button>
          <a-button type="primary" size="small">+ Acquire Slot</a-button>
        </div>

        <div class="filter-tags">
          <span class="glabel">Category</span>
          <a-tag v-for="c in categories" :key="c" checkable :checked="selCategories.has(c)" @check="toggle(selCategories, c)">{{ c }}</a-tag>
          <a-divider direction="vertical" />
          <span class="glabel">Status</span>
          <a-tag v-for="s in statuses" :key="s" checkable class="status-filter" :color="statusBg(s)" :style="{ color: statusFg(s) }" :checked="selStatuses.has(s)" @check="toggle(selStatuses, s)">{{ s }}</a-tag>
          <a-divider direction="vertical" />
          <span class="glabel">Owner</span>
          <a-tag v-for="o in owners" :key="o" checkable :checked="selOwners.has(o)" @check="toggle(selOwners, o)">{{ o }}</a-tag>
        </div>

        <a-table
          :columns="columns"
          :data="view === 'empty' ? [] : data"
          size="small"
          :pagination="false"
          :bordered="false"
          :loading="false"
        >
          <template #empty>
            <a-empty description="No slots yet — click “+ Acquire Slot” at the top right to create one; if empty due to filters, click “Reset” to clear them" />
          </template>
          <template #slotId="{ record }">
            <a-typography-paragraph copyable class="mono copyable">{{ record.slotId }}</a-typography-paragraph>
          </template>
          <template #categoryCell="{ record }">
            <a class="cell-link" :href="'#/?view=categories&select=' + record.category">{{ record.category }}</a>
          </template>
          <template #ownerCell="{ record }">
            <a class="cell-link" :href="'#/?view=users&select=' + record.owner">{{ record.owner }}</a>
          </template>
          <template #resourceName="{ record }">
            <a-typography-paragraph copyable class="mono copyable">{{ record.resourceName }}</a-typography-paragraph>
          </template>
          <template #endpoint="{ record }">
            <a-tooltip :content="record.endpoint"><span class="mono ellipsis">{{ record.endpoint }}</span></a-tooltip>
          </template>
          <template #status="{ record }">
            <a-tag :color="statusBg(record.status)" :style="{ color: statusFg(record.status) }" size="small">{{ record.status }}</a-tag>
          </template>
          <template #ttl="{ record }">
            <a-tooltip :content="`Expires at ${record.expiresAt}`">
              <span class="mono" :class="{ 'ttl-low': record.ttlLow }">{{ record.ttl }}</span>
            </a-tooltip>
          </template>
          <template #actions="{ record }">
            <a-space :size="10" class="actions">
              <a-tooltip content="probe: health / logs / stats"><a-link><icon-eye /></a-link></a-tooltip>
              <a-tooltip v-if="record.status === 'ALLOCATED'" content="provision: provision to ready"><a-link><icon-play-circle /></a-link></a-tooltip>
              <a-tooltip v-else-if="record.status !== 'FAILED'" content="snapshot: take a snapshot"><a-link><icon-camera /></a-link></a-tooltip>
              <a-tooltip content="credentials: view credentials"><a-link><icon-lock /></a-link></a-tooltip>
              <a-tooltip content="Test connectivity"><a-link><icon-wifi /></a-link></a-tooltip>
              <a-tooltip content="return: release and delete">
                <a-popconfirm content="Confirm returning this slot?" type="warning"><a-link status="danger"><icon-delete /></a-link></a-popconfirm>
              </a-tooltip>
            </a-space>
          </template>
        </a-table>

        <div class="pager">
          <a-pagination :total="view === 'empty' ? 0 : 6" :page-size="20" size="small" show-total show-page-size :page-size-options="[10, 20, 50]" />
        </div>
      </main>

      <a-drawer :visible="view === 'probe'" :width="560" placement="right" :footer="false" :mask="true" :closable="false">
        <template #title><span class="mono">xK3m9pQ7rT2n</span><span class="drawer-sub">postgresql · kg-9f2ac1d3-it</span></template>
        <a-tabs default-active-key="logs">
          <a-tab-pane key="health" title="Health">
            <a-descriptions :column="1" size="small" bordered>
              <a-descriptions-item label="Status"><a-tag :color="statusBg('PROVISIONED')" :style="{ color: statusFg('PROVISIONED') }" size="small">UP</a-tag></a-descriptions-item>
              <a-descriptions-item label="Response Time"><span class="mono">12ms</span></a-descriptions-item>
              <a-descriptions-item label="Probed At"><span class="mono">2026-09-02 19:05:22</span></a-descriptions-item>
            </a-descriptions>
          </a-tab-pane>
          <a-tab-pane key="logs" title="Logs">
            <a-input-search size="small" placeholder="Search logs" style="margin-bottom: 8px" allow-clear />
            <pre class="log-lines">[19:05:20] slot xK3m9pQ7rT2n provision completed
[19:05:18] schema kg-9f2ac1d3-it created
[19:05:18] credentials minted (user kg-9f2ac1d3)
[19:05:17] slot accepted, ttl 3600s</pre>
            <a-pagination :total="42" :page-size="20" size="mini" simple style="margin-top: 8px" />
          </a-tab-pane>
          <a-tab-pane key="stats" title="Stats">
            <a-descriptions :column="1" size="small" bordered>
              <a-descriptions-item label="Documents"><span class="mono">128</span></a-descriptions-item>
              <a-descriptions-item label="Storage"><span class="mono">24.6 MB</span></a-descriptions-item>
              <a-descriptions-item label="Connections"><span class="mono">3</span></a-descriptions-item>
            </a-descriptions>
          </a-tab-pane>
        </a-tabs>
      </a-drawer>

      <a-modal :visible="view === 'profile'" title="Profile" :width="440" :mask-closable="false">
        <a-form layout="vertical" size="small">
          <a-form-item label="Username"><a-input default-value="root" /></a-form-item>
          <a-form-item label="Nickname"><a-input default-value="System Administrator" /></a-form-item>
          <a-form-item label="Role"><a-tag size="small" color="arcoblue">ROOT</a-tag> <span class="muted-note">(Role is assigned by admins and cannot be changed here)</span></a-form-item>
          <a-divider />
          <a-form-item label="Current Password" required><a-input-password /></a-form-item>
          <a-form-item label="New Password" required><a-input-password /></a-form-item>
          <a-form-item label="Confirm New Password" required><a-input-password /></a-form-item>
        </a-form>
        <template #footer>
          <a-button size="small">Cancel</a-button>
          <a-button type="primary" size="small">Save</a-button>
        </template>
      </a-modal>

      <a-modal :visible="view === 'credentials'" :width="560" :mask-closable="false">
        <template #title>Credentials <span class="mono drawer-sub">xK3m9pQ7rT2n · postgresql</span></template>
        <a-descriptions :column="1" size="small" bordered>
          <a-descriptions-item label="Endpoint">
            <a-typography-paragraph copyable class="mono copyable">jdbc:postgresql://192.0.2.10:5432/kailash</a-typography-paragraph>
          </a-descriptions-item>
          <a-descriptions-item label="Username">
            <a-typography-paragraph copyable class="mono copyable">kg-9f2ac1d3</a-typography-paragraph>
          </a-descriptions-item>
          <a-descriptions-item label="Password">
            <span class="mono">{{ revealPw ? "test-password" : "••••••••••••" }}</span>
            <a-link style="margin-left: 8px" @click="revealPw = !revealPw">{{ revealPw ? "Hide" : "Show" }}</a-link>
            <a-typography-paragraph copyable :copy-text="'test-password'" class="copyable" style="display: inline-flex" />
          </a-descriptions-item>
        </a-descriptions>
        <template #footer><a-button size="small">Close</a-button></template>
      </a-modal>

      <a-modal :visible="view === 'acquire'" title="Acquire Slot" :width="520" :mask-closable="false">
        <a-form layout="vertical" size="small">
          <a-form-item label="Category" required>
            <a-select v-model="acqCategory">
              <a-option v-for="c in categories" :key="c" :value="c">{{ c }}</a-option>
            </a-select>
          </a-form-item>
          <a-form-item v-if="acqCategory === 'postgresql'" label="schemaSuffix" required>
            <a-input class="mono" placeholder="e.g. it (resource name kg-xxxxxxxx-<suffix>)" />
          </a-form-item>
          <a-form-item v-if="acqCategory === 'elasticsearch'" label="indexSuffix" required>
            <a-input class="mono" placeholder="e.g. qa" />
          </a-form-item>
          <a-form-item label="timeoutSeconds">
            <a-input-number :default-value="3600" :min="1" style="width: 200px" />
          </a-form-item>
          <a-form-item label="requestedCredentials (credential group, optional)">
            <a-input class="mono" placeholder="Slots in the same group share credentials" />
          </a-form-item>
          <a-form-item label="seed (JSON, advanced)">
            <pre class="json-editor">{ <span class="j-key">"documents"</span>: [
  { <span class="j-key">"content"</span>: <span class="j-str">"……"</span>, <span class="j-key">"title"</span>: <span class="j-str">"……"</span>, <span class="j-key">"weight"</span>: <span class="j-num">0.8</span> }
] }</pre>
          </a-form-item>
        </a-form>
        <template #footer>
          <a-button size="small">Cancel</a-button>
          <a-button type="primary" size="small">Create</a-button>
        </template>
      </a-modal>
    </template>

    <div v-if="view === 'categories'" class="cat-page">
      <div class="toolbar">
        <h1>Categories</h1><span class="count">7 items</span>
        <div class="spacer" />
        <a-button size="small">⟲ Reset</a-button>
      </div>
      <a-table
        :columns="catColumns"
        :data="catData"
        size="small"
        :pagination="false"
        row-key="category"
        :row-selection="{ type: 'radio', selectedRowKeys: selCat }"
      >
        <template #enabled="{ record }">
          <a-tag v-if="record.enabled" :color="statusBg('PROVISIONED')" :style="{ color: statusFg('PROVISIONED') }" size="small">enabled</a-tag>
          <a-tag v-else size="small">disabled</a-tag>
        </template>
        <template #catLink="{ record }">
          <a class="cell-link" :href="'#/?view=slots&category=' + record.category">{{ record.category }}</a>
        </template>
        <template #versions="{ record }"><span class="mono">{{ record.versions }}</span></template>
        <template #actions="{ record }">
          <a-switch :model-value="record.enabled" size="small" type="round" />
        </template>
      </a-table>
    </div>

    <div v-if="view === 'users'" class="cat-page">
      <div class="toolbar">
        <h1>Users</h1><span class="count">3 items</span>
        <div class="spacer" />
        <a-button size="small">⟲ Reset</a-button>
        <a-button type="primary" size="small">+ New User</a-button>
      </div>
      <a-table
        :columns="userColumns"
        :data="userData"
        size="small"
        :pagination="false"
        row-key="username"
        :row-selection="{ type: 'radio', selectedRowKeys: selUser }"
      >
        <template #role="{ record }">
          <a-tag v-if="record.role === 'ROOT'" size="small" color="arcoblue">ROOT</a-tag>
          <a-tag v-else size="small">USER</a-tag>
        </template>
        <template #uactions="{ record }">
          <a-space :size="10" class="actions">
            <a-tooltip content="slots: slots owned by this user"><a-link><icon-eye /></a-link></a-tooltip>
            <a-tooltip content="Change password (ROOT)"><a-link><icon-lock /></a-link></a-tooltip>
            <a-popconfirm content="Confirm deleting this user? (409 if active slots exist)" type="warning"><a-link status="danger"><icon-delete /></a-link></a-popconfirm>
          </a-space>
        </template>
      </a-table>
    </div>

    <svg width="0" height="0" style="position: absolute">
      <defs>
        <linearGradient id="kailash-mark-glow" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" style="stop-color: var(--kailash-glow-top)"/>
          <stop offset="0.5" style="stop-color: var(--kailash-glow-mid)"/>
          <stop offset="1" style="stop-color: var(--kailash-glow-base)"/>
        </linearGradient>
        <g id="kailash-mark">
          <path d="M2.8 20 L11.4 3.8 Q12 2.6 12.6 3.8 L21.2 20"
                fill="none" style="stroke: url(#kailash-mark-glow)" stroke-width="1.6" stroke-linejoin="round" stroke-linecap="round" />
          <path d="M6.4 20 L11.7 9.8 Q12 9.1 12.3 9.8 L17.6 20"
                fill="none" style="stroke: url(#kailash-mark-glow)" stroke-width="1.4" stroke-linejoin="round" stroke-linecap="round" />
          <path d="M9.9 20 L11.9 16 Q12 15.7 12.1 16 L14.1 20"
                fill="none" style="stroke: url(#kailash-mark-glow)" stroke-width="1.3" stroke-linejoin="round" stroke-linecap="round" />
          <path d="M9.9 7.8 Q10.6 5.8 11.4 3.8 Q12 2.6 12.6 3.8 Q13.4 5.8 14.1 7.8 Q13.2 8.4 12.4 7.7 Q12 8.4 11.6 7.7 Q10.8 8.5 9.9 7.8 Z"
                style="fill: var(--kailash-snow); stroke: var(--kailash-snow-stroke)" stroke-width="0.95" stroke-linejoin="round" />
        </g>
      </defs>
    </svg>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { IconEye, IconCamera, IconPlayCircle, IconDelete, IconSun, IconMoon, IconLock, IconWifi } from "@arco-design/web-vue/es/icon";

const view = new URLSearchParams(location.search).get("view") ?? "slots";
const selectParam = new URLSearchParams(location.search).get("select") ?? "";

const selCat = ref<string[]>(selectParam && view === "categories" ? [selectParam] : []);
const selUser = ref<string[]>(selectParam && view === "users" ? [selectParam] : []);

const catColumns = [
  { title: "Category", dataIndex: "category", slotName: "catLink", sortable: { sortDirections: ["ascend", "descend"] } },
  { title: "Status", slotName: "enabled", width: 110 },
  { title: "Supported Versions", slotName: "versions" },
  { title: "SDK Version", dataIndex: "sdkVersion", width: 120 },
  { title: "On/Off", slotName: "actions", width: 80 },
];
const catData = [
  { category: "postgresql", enabled: true, versions: "15, 16", sdkVersion: "1.0" },
  { category: "elasticsearch", enabled: true, versions: "8.11", sdkVersion: "1.0" },
  { category: "redis", enabled: true, versions: "7.2", sdkVersion: "1.0" },
  { category: "hatchet", enabled: true, versions: "0.89", sdkVersion: "1.0" },
  { category: "minio", enabled: true, versions: "latest", sdkVersion: "1.0" },
  { category: "mysql", enabled: false, versions: "8.4", sdkVersion: "1.0" },
  { category: "demo", enabled: false, versions: "-", sdkVersion: "1.0" },
];
const userColumns = [
  { title: "Username", dataIndex: "username", sortable: { sortDirections: ["ascend", "descend"] } },
  { title: "Nickname", dataIndex: "nickName", sortable: { sortDirections: ["ascend", "descend"] } },
  { title: "Role", slotName: "role", width: 100 },
  { title: "Created At", dataIndex: "createdAt", sortable: { sortDirections: ["ascend", "descend"] }, width: 200 },
  { title: "Actions", slotName: "uactions", width: 150 },
];
const userData = [
  { username: "root", nickName: "System Administrator", role: "ROOT", createdAt: "2026-09-01 10:00" },
  { username: "e2e-runner", nickName: "E2E Runner", role: "USER", createdAt: "2026-09-01 10:05" },
  { username: "dev-zhangsan", nickName: "Zhang San", role: "USER", createdAt: "2026-09-02 09:12" },
];

const dark = ref(document.body.getAttribute("arco-theme") === "dark");
function toggleTheme(): void {
  dark.value = !dark.value;
  if (dark.value) {
    document.body.setAttribute("arco-theme", "dark");
  } else {
    document.body.removeAttribute("arco-theme");
  }
}

const search = ref("");
const revealPw = ref(false);
const acqCategory = ref("postgresql");
const categories = ["postgresql", "elasticsearch", "redis", "hatchet", "minio", "mysql"];
const statuses = ["PROVISIONED", "ALLOCATED", "FAILED"];
const owners = ["System Administrator", "E2E Runner", "Zhang San"];
const selCategories = reactive(new Set<string>(["postgresql"]));
const selStatuses = reactive(new Set<string>());
const selOwners = reactive(new Set<string>());

function toggle(set: Set<string>, v: string): void {
  if (set.has(v)) {
    set.delete(v);
  } else {
    set.add(v);
  }
}
function reset(): void {
  search.value = "";
  selCategories.clear();
  selStatuses.clear();
  selOwners.clear();
}

const columns = [
  { title: "Slot ID", dataIndex: "slotId", slotName: "slotId", sortable: { sortDirections: ["ascend", "descend"] }, width: 170 },
  { title: "Category", dataIndex: "category", slotName: "categoryCell", sortable: { sortDirections: ["ascend", "descend"] }, width: 132 },
  { title: "Resource", dataIndex: "resourceName", slotName: "resourceName", sortable: { sortDirections: ["ascend", "descend"] }, width: 220 },
  { title: "Endpoint", dataIndex: "endpoint", slotName: "endpoint", sortable: { sortDirections: ["ascend", "descend"] }, ellipsis: true, width: 420 },
  { title: "Status", dataIndex: "status", slotName: "status", sortable: { sortDirections: ["ascend", "descend"] }, width: 116 },
  { title: "Owner", dataIndex: "owner", slotName: "ownerCell", sortable: { sortDirections: ["ascend", "descend"] }, width: 140 },
  { title: "TTL Left", dataIndex: "ttl", slotName: "ttl", sortable: { sortDirections: ["ascend", "descend"] }, width: 130 },
  { title: "Actions", slotName: "actions", width: 150 },
];

const data = [
  { slotId: "xK3m9pQ7rT2n", category: "postgresql", resourceName: "kg-9f2ac1d3-it", endpoint: "jdbc:postgresql://192.0.2.10:5432/kailash", status: "PROVISIONED", owner: "E2E Runner", ttl: "47m 12s", ttlLow: false, expiresAt: "2026-09-02T19:52:35Z" },
  { slotId: "vR8w2nL5yB6k", category: "elasticsearch", resourceName: "kg-1b7e4f08-qa", endpoint: "http://192.0.2.10:9200", status: "PROVISIONED", owner: "E2E Runner", ttl: "3h 51m", ttlLow: false, expiresAt: "2026-09-02T22:56:40Z" },
  { slotId: "pQ5t9mN3wX7j", category: "hatchet", resourceName: "7c9e2a1b-4d3f-…", endpoint: "192.0.2.10:7077", status: "ALLOCATED", owner: "System Administrator", ttl: "52m 03s", ttlLow: false, expiresAt: "2026-09-02T19:57:26Z" },
  { slotId: "mN4b8vC2xZ6l", category: "redis", resourceName: "db=7", endpoint: "192.0.2.10:6379", status: "PROVISIONED", owner: "E2E Runner", ttl: "08m 41s", ttlLow: true, expiresAt: "2026-09-02T19:14:04Z" },
  { slotId: "tY7u3iO9pA1s", category: "minio", resourceName: "kg-4d8c2b16", endpoint: "http://192.0.2.10:9000", status: "FAILED", owner: "System Administrator", ttl: "29m 55s", ttlLow: false, expiresAt: "2026-09-02T19:35:18Z" },
  { slotId: "wE6r1tY5uI8o", category: "mysql", resourceName: "kg-7a3f9c24", endpoint: "jdbc:mysql://192.0.2.10:3306/kailash", status: "PROVISIONED", owner: "Zhang San", ttl: "58m 20s", ttlLow: false, expiresAt: "2026-09-02T20:03:43Z" },
];

function statusBg(s: string): string {
  return { PROVISIONED: "var(--color-success-light-1)", ALLOCATED: "var(--color-warning-light-1)", FAILED: "var(--color-danger-light-1)", UP: "var(--color-success-light-1)" }[s] ?? "";
}
function statusFg(s: string): string {
  return { PROVISIONED: "rgb(var(--success-6))", ALLOCATED: "rgb(var(--warning-6))", FAILED: "rgb(var(--danger-6))", UP: "rgb(var(--success-6))" }[s] ?? "";
}
</script>

<style scoped>
.page {
  min-height: 100vh;
  position: relative;
  overflow: hidden;
  background: var(--color-bg-2);
  color: var(--color-text-1);
  font-size: 13px;
}
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: 12px; }
.copyable { margin-bottom: 0 !important; display: inline-flex; }
.ellipsis { display: inline-block; max-width: 32ch; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }

.topbar, .content { position: relative; z-index: 1; }
.topbar {
  display: flex; align-items: center; height: 44px; padding: 0 20px; gap: 24px;
  background: var(--kailash-topbar);
  border-bottom: 1px solid var(--color-border-2);
}
.brand { display: flex; align-items: center; gap: 8px; }
.brand .name { font-size: 14px; font-weight: 600; letter-spacing: .02em; }
.nav { display: flex; gap: 4px; }
.nav a { padding: 5px 12px; border-radius: 4px; font-size: 13px; cursor: pointer; color: var(--color-text-2); }
.nav a.active { font-weight: 500; color: rgb(var(--primary-6)); background: var(--color-fill-3); }
.spacer { flex: 1; }
.tools { display: flex; align-items: center; gap: 12px; }
.user { cursor: pointer; font-weight: 500; display: inline-flex; align-items: center; gap: 4px; }

.content { padding: 16px 20px; }
.toolbar { display: flex; align-items: center; margin-bottom: 12px; gap: 10px; }
.toolbar h1 { font-size: 15px; font-weight: 600; }
.count { font-size: 12px; color: var(--color-text-2); }

.filter-tags { display: flex; align-items: center; gap: 6px; margin-bottom: 12px; flex-wrap: wrap; }
.glabel { font-size: 12px; color: var(--color-text-3); margin-right: 2px; }
.filter-tags :deep(.arco-tag) { cursor: pointer; }
.filter-tags :deep(.arco-tag-checkable:not(.arco-tag-checked)) {
  background: transparent;
  border: 1px solid var(--color-border-2);
  color: var(--color-text-2);
}
.filter-tags :deep(.arco-tag-checkable.status-filter) { border: 1px solid transparent; }
.filter-tags :deep(.arco-tag-checkable.status-filter.arco-tag-checked) { border-color: currentColor; font-weight: 600; }

.ttl-low { font-weight: 700; color: rgb(var(--danger-6)); }

.actions :deep(.arco-link) { color: var(--color-text-2); }
.actions :deep(.arco-link:hover) { color: rgb(var(--primary-6)); }
.actions :deep(.arco-link.arco-link-danger) { color: var(--color-text-2); }
.actions :deep(.arco-link.arco-link-danger:hover) { color: rgb(var(--danger-6)); }
.pager { display: flex; justify-content: flex-end; padding-top: 10px; }
.cell-link { color: var(--color-text-1); text-decoration: none; }
.cell-link:hover { color: rgb(var(--primary-6)); text-decoration: underline; }
.cat-page { padding: 16px 20px; }
:deep(.arco-table-th) { white-space: nowrap; }

.drawer-sub { margin-left: 10px; font-size: 12px; color: var(--color-text-3); }
.log-lines {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: 12px;
  background: var(--color-fill-1); border: 1px solid var(--color-border-1); border-radius: 4px;
  padding: 8px 10px; margin: 0; white-space: pre-wrap; word-break: break-all;
}
.json-editor {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: 12px;
  background: var(--color-fill-1); border: 1px solid var(--color-border-2); border-radius: 4px;
  padding: 8px 10px; margin: 0; white-space: pre-wrap; word-break: break-all;
}
.j-key { color: rgb(var(--primary-6)); }
.j-str { color: rgb(var(--success-6)); }
.j-num { color: rgb(var(--warning-6)); }
.muted-note { font-size: 12px; color: var(--color-text-3); }
.login-split { min-height: 100vh; display: flex; }
.brand-pane {
  flex: 0 0 44%; position: relative; overflow: hidden;
  background: var(--color-bg-3); border-right: 1px solid var(--color-border-2);
  display: flex; align-items: center; justify-content: center;
}
.brand-inner { text-align: center; margin-bottom: 15vh; }
.brand-name { font-size: 28px; font-weight: 600; letter-spacing: .03em; margin-top: 14px; }
.brand-tagline { font-size: 13px; color: var(--color-text-3); margin-top: 6px; }
.brand-ridge { position: absolute; bottom: 0; left: 0; width: 100%; height: 120px; }
.form-pane { flex: 1; display: flex; align-items: center; justify-content: center; position: relative; }
.login-box { display: flex; flex-direction: column; gap: 18px; }
.login-heading { font-size: 20px; font-weight: 600; }
.login-tools { position: absolute; top: 16px; right: 20px; }
@media (max-width: 900px) {
  .login-split { flex-direction: column; }
  .brand-pane { flex: none; padding: 48px 0 100px; border-right: none; border-bottom: 1px solid var(--color-border-2); }
  .brand-inner { margin-bottom: 0; }
}
</style>
