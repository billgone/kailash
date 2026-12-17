<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <main class="content">
    <div class="toolbar">
      <h1>{{ $t("nav.users") }}</h1>
      <span class="count">{{ $t("common.count", { n: rows.length }) }}</span>
      <div class="spacer" />
      <a-input-search
        v-model="qInput"
        size="small"
        :placeholder="$t('users.searchPlaceholder')"
        style="width: 240px"
        allow-clear
      />
      <a-button size="small" @click="reset">⟲ {{ $t("common.reset") }}</a-button>
      <a-button type="primary" size="small" data-testid="users-create-btn" @click="createVisible = true">
        {{ $t("users.createUser") }}
      </a-button>
    </div>

    <div class="filter-tags">
      <FilterTagGroup v-model="selRoles" :label="$t('users.filters.role')" :options="roleOptions" />
    </div>

    <a-table
      :columns="columns"
      :data="filteredRows"
      size="small"
      :pagination="false"
      :bordered="false"
      :loading="loading"
      row-key="username"
      :row-selection="{ type: 'radio', selectedRowKeys }"
      @sorter-change="onSorterChange"
      @selection-change="onSelectionChange"
    >
      <template #empty>
        <a-empty :description="emptyText" />
      </template>
      <template #usernameCell="{ record }">
        <span class="mono">{{ record.username }}</span>
      </template>
      <template #role="{ record }">
        <a-tag v-if="record.role === 'ROOT'" size="small" color="arcoblue">ROOT</a-tag>
        <a-tag v-else-if="record.role === 'AGENT'" size="small" color="green">AGENT</a-tag>
        <a-tag v-else size="small">USER</a-tag>
      </template>
      <template #createdAt="{ record }">
        <span class="mono">{{ formatUserDate(record.createdAt) }}</span>
      </template>
      <template #uactions="{ record }">
        <a-space :size="10" class="actions">
          <a-tooltip :content="$t('users.actions.slots')">
            <a-link @click="goUserSlots(record)"><icon-eye /></a-link>
          </a-tooltip>
          <a-tooltip :content="$t('users.actions.changePassword')">
            <a-link :disabled="actingUserId !== null" @click="openChangePassword(record)"><icon-lock /></a-link>
          </a-tooltip>
          <a-popconfirm
            :content="$t('users.actions.removeConfirm')"
            type="warning"
            :ok-text="$t('common.confirm')"
            :cancel-text="$t('common.cancel')"
            @ok="deleteUser(record)"
          >
            <a-link status="danger" :disabled="actingUserId !== null"><icon-delete /></a-link>
          </a-popconfirm>
        </a-space>
      </template>
    </a-table>

    <UserCreateDialog v-model:visible="createVisible" @create="onCreateUser" />
    <UserPasswordDialog v-model:visible="passwordVisible" :user="passwordUser" @save="onChangePassword" />
  </main>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useI18n } from "vue-i18n";
import type { TableColumnData } from "@arco-design/web-vue";
import { IconEye, IconLock, IconDelete } from "@arco-design/web-vue/es/icon";
import FilterTagGroup, { type FilterOption } from "../components/FilterTagGroup.vue";
import UserCreateDialog from "../components/UserCreateDialog.vue";
import UserPasswordDialog from "../components/UserPasswordDialog.vue";
import { api, notifyApiError } from "../api/client";
import { toViewUser } from "../api/mappers";
import { sortByField } from "../lib/clientSort";
import { debounce } from "../lib/debounce";
import type { UserView } from "../lib/types";

const route = useRoute();
const router = useRouter();
const { t } = useI18n();

const loading = ref(false);
const rows = ref<UserView[]>([]);

async function loadUsers(): Promise<void> {
  loading.value = true;
  try {
    rows.value = (await api.users.listUsers()).map(toViewUser);
  } catch (e) {
    await notifyApiError(e);
  } finally {
    loading.value = false;
  }
}

onMounted(() => {
  void loadUsers();
});

const qInput = ref("");
const q = ref("");
const selRoles = ref<string[]>([]);
const sortField = ref("createdAt");
const sortAsc = ref(false);

const debouncedSearch = debounce((value: string) => {
  q.value = value;
}, 300);
watch(qInput, (value) => debouncedSearch(value));
onUnmounted(() => debouncedSearch.cancel());

const filteredRows = computed(() => {
  let result = rows.value;
  if (q.value !== "") {
    const needle = q.value.toLowerCase();
    result = result.filter(
      (u) =>
        u.username.toLowerCase().includes(needle) || u.nickName.toLowerCase().includes(needle),
    );
  }
  if (selRoles.value.length > 0) {
    result = result.filter((u) => selRoles.value.includes(u.role));
  }
  return sortByField(result, sortField.value as keyof UserView & string, sortAsc.value);
});

const roleOptions: FilterOption[] = [{ value: "ROOT" }, { value: "AGENT" }, { value: "USER" }];

const columns = computed<TableColumnData[]>(() => {
  const sortOrder = (field: string): "ascend" | "descend" | undefined =>
    sortField.value === field ? (sortAsc.value ? "ascend" : "descend") : undefined;
  return [
    { title: t("users.columns.username"), dataIndex: "username", slotName: "usernameCell", sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("username") },
    { title: t("users.columns.nickName"), dataIndex: "nickName", sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("nickName") },
    { title: t("users.columns.role"), slotName: "role", width: 100 },
    { title: t("users.columns.createdAt"), dataIndex: "createdAt", slotName: "createdAt", width: 200, sortable: { sortDirections: ["ascend", "descend"] }, sortOrder: sortOrder("createdAt") },
    { title: t("users.columns.actions"), slotName: "uactions", width: 150 },
  ];
});

function onSorterChange(dataIndex: string, direction: string): void {
  if (direction === "") {
    sortField.value = "createdAt";
    sortAsc.value = false;
  } else {
    sortField.value = dataIndex;
    sortAsc.value = direction === "ascend";
  }
}

function reset(): void {
  qInput.value = "";
  q.value = "";
  selRoles.value = [];
  sortField.value = "createdAt";
  sortAsc.value = false;
}

function goUserSlots(record: UserView): void {
  void router.push({ path: "/slots", query: { ownerUsername: record.username } });
}

const createVisible = ref(false);
const passwordVisible = ref(false);
const passwordUser = ref<UserView | null>(null);
const actingUserId = ref<string | null>(null);

function openChangePassword(user: UserView): void {
  passwordUser.value = user;
  passwordVisible.value = true;
}

async function onCreateUser(payload: {
  username: string;
  nickName: string;
  password: string;
  role: "ROOT" | "USER";
}): Promise<void> {
  try {
    await api.users.createUser({ createUserRequest: payload });
    await loadUsers();
  } catch (e) {
    await notifyApiError(e);
  }
}

async function onChangePassword(payload: { id: string; newPassword: string }): Promise<void> {
  try {
    await api.users.changePassword({
      id: payload.id,
      changePasswordRequest: { newPassword: payload.newPassword },
    });
  } catch (e) {
    await notifyApiError(e);
  }
}

function deleteUser(user: UserView): void {
  if (actingUserId.value !== null) return;
  actingUserId.value = user.id;
  void (async () => {
    try {
      await api.users.deleteUser({ id: user.id });
      await loadUsers();
    } catch (e) {
      await notifyApiError(e);
    } finally {
      actingUserId.value = null;
    }
  })();
}

function formatUserDate(iso: string): string {
  if (iso === "") return "-";
  const d = new Date(iso);
  const pad = (n: number): string => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

const selectedRowKeys = ref<string[]>([]);
function onSelectionChange(rowKeys: (string | number)[]): void {
  selectedRowKeys.value = rowKeys.map(String);
}

onMounted(async () => {
  const select = route.query.select;
  if (typeof select === "string" && select !== "") {
    selectedRowKeys.value = [select];
    await nextTick();

    for (const tr of Array.from(document.querySelectorAll(".arco-table-body tr"))) {
      const keyCell = Array.from(tr.querySelectorAll("td")).find(
        (td) => (td.textContent ?? "").trim() !== "",
      );
      if (keyCell?.textContent?.trim() === select) {
        tr.scrollIntoView({ block: "center" });
        break;
      }
    }
  }
});

const hasAnyFilter = computed(() => q.value !== "" || selRoles.value.length > 0);
const emptyText = computed(() => (hasAnyFilter.value ? t("users.emptyFiltered") : t("users.empty")));
</script>

<style scoped>
.content {
  position: relative;
  z-index: 1;
  padding: 16px 20px;
}
.toolbar {
  display: flex;
  align-items: center;
  margin-bottom: 12px;
  gap: 10px;
}
.toolbar h1 {
  font-size: 15px;
  font-weight: 600;
}
.count {
  font-size: 12px;
  color: var(--color-text-2);
}
.spacer {
  flex: 1;
}
.filter-tags {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.actions :deep(.arco-link) {
  color: var(--color-text-2);
}
.actions :deep(.arco-link:hover) {
  color: rgb(var(--primary-6));
}
.actions :deep(.arco-link.arco-link-danger) {
  color: var(--color-text-2);
}
.actions :deep(.arco-link.arco-link-danger:hover) {
  color: rgb(var(--danger-6));
}
:deep(.arco-table-th) {
  white-space: nowrap;
}
</style>
