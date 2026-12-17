<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <a-modal
    :visible="visible"
    :title="$t('acquire.title')"
    :width="520"
    :mask-closable="false"
    @update:visible="onVisibleChange"
  >
    <a-form ref="formRef" :model="form" :rules="rules" layout="vertical" size="small">
      <a-form-item :label="$t('acquire.callerApp')" field="callerApp" required>
        <a-input v-model="form.callerApp" class="mono" :placeholder="$t('acquire.callerAppPlaceholder')" />
      </a-form-item>
      <a-form-item :label="$t('acquire.callerRun')" field="callerRun" required>
        <a-input v-model="form.callerRun" class="mono" :placeholder="$t('acquire.callerRunPlaceholder')" />
      </a-form-item>
      <a-form-item :label="$t('acquire.category')" field="category" required>
        <a-select v-model="form.category">
          <a-option v-for="c in categories" :key="c.category" :value="c.category">
            {{ c.category }}
          </a-option>
        </a-select>
      </a-form-item>

      <a-form-item v-if="form.category === 'postgresql'" :label="$t('acquire.schemaSuffix')" field="schemaSuffix" required>
        <a-input v-model="form.schemaSuffix" class="mono" :placeholder="$t('acquire.schemaSuffixPlaceholder')" />
      </a-form-item>
      <template v-if="form.category === 'elasticsearch'">
        <a-form-item :label="$t('acquire.indexSuffix')" field="indexSuffix" required>
          <a-input v-model="form.indexSuffix" class="mono" :placeholder="$t('acquire.indexSuffixPlaceholder')" />
        </a-form-item>
        <a-form-item :label="$t('acquire.indexConfig')" field="indexConfig">
          <JsonEditor v-model="form.indexConfig" :placeholder="$t('acquire.indexConfigPlaceholder')" />
        </a-form-item>
        <a-form-item :label="$t('acquire.templates')" field="templates">
          <JsonEditor v-model="form.templates" :placeholder="$t('acquire.templatesPlaceholder')" />
        </a-form-item>
      </template>
      <a-form-item v-if="form.category === 'minio'" :label="$t('acquire.bucket')" field="bucket">
        <a-input v-model="form.bucket" class="mono" :placeholder="$t('acquire.bucketPlaceholder')" />
      </a-form-item>
      <template v-if="form.category === 'mysql'">
        <a-form-item :label="$t('acquire.databaseName')" field="databaseName">
          <a-input v-model="form.databaseName" class="mono" :placeholder="$t('acquire.databaseNamePlaceholder')" />
        </a-form-item>
        <a-form-item :label="$t('acquire.createSchemaPrivilege')" field="createSchemaPrivilege">
          <a-switch v-model="form.createSchemaPrivilege" size="small" type="round" />
        </a-form-item>
      </template>

      <a-form-item :label="$t('acquire.timeoutSeconds')" field="timeoutSeconds" required>
        <a-input-number v-model="form.timeoutSeconds" :min="1" style="width: 200px" />
        <template #help>{{ $t("acquire.timeoutSecondsHelp") }}</template>
      </a-form-item>
      <a-form-item :label="$t('acquire.precreateResource')" field="precreateResource">
        <a-switch v-model="form.precreateResource" size="small" type="round" />
      </a-form-item>
      <a-form-item :label="$t('acquire.version')" field="version">
        <a-select v-model="form.version" allow-clear :placeholder="$t('acquire.version')">
          <a-option v-for="v in currentVersions" :key="v" :value="v">{{ v }}</a-option>
        </a-select>
      </a-form-item>

      <template v-if="credentialGroupVisible">
        <a-form-item :label="$t('acquire.requestedCredentials')" field="requestedCredentialsUsername">
          <a-input v-model="form.requestedCredentialsUsername" class="mono" :placeholder="$t('acquire.requestedCredentialsUsernamePlaceholder')" />
        </a-form-item>
        <a-form-item :label="$t('acquire.requestedCredentialsPassword')" field="requestedCredentialsPassword">
          <a-input-password v-model="form.requestedCredentialsPassword" class="mono" :placeholder="$t('acquire.requestedCredentialsPasswordPlaceholder')" />
        </a-form-item>
      </template>
      <a-form-item :label="$t('acquire.seed')" field="seed">

        <JsonEditor v-model="form.seed" :placeholder="$t('acquire.seedPlaceholder')" />
      </a-form-item>
    </a-form>
    <template #footer>
      <a-button size="small" data-testid="acquire-cancel" @click="onVisibleChange(false)">
        {{ $t("common.cancel") }}
      </a-button>
      <a-button type="primary" size="small" data-testid="acquire-submit" :loading="submitting" @click="handleCreate">
        {{ $t("common.create") }}
      </a-button>
    </template>
  </a-modal>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import type { FieldRule, FormInstance } from "@arco-design/web-vue";
import JsonEditor from "./JsonEditor.vue";
import type { CategoryView } from "../lib/types";

const props = defineProps<{ visible: boolean; categories: CategoryView[] }>();
const emit = defineEmits<{ "update:visible": [visible: boolean]; create: [payload: Record<string, unknown>] }>();

const { t } = useI18n();
const formRef = ref<FormInstance>();

interface AcquireForm {
  callerApp: string;
  callerRun: string;
  category: string;
  schemaSuffix: string;
  indexSuffix: string;
  indexConfig: string;
  templates: string;
  bucket: string;
  databaseName: string;
  createSchemaPrivilege: boolean;
  timeoutSeconds: number | undefined;
  precreateResource: boolean;
  version: string | undefined;
  requestedCredentialsUsername: string;
  requestedCredentialsPassword: string;
  seed: string;
}

function emptyForm(): AcquireForm {
  return {
    callerApp: "",
    callerRun: "",
    category: props.categories[0]?.category ?? "",
    schemaSuffix: "",
    indexSuffix: "",
    indexConfig: "",
    templates: "",
    bucket: "",
    databaseName: "",
    createSchemaPrivilege: false,
    timeoutSeconds: 600,
    precreateResource: false,
    version: undefined,
    requestedCredentialsUsername: "",
    requestedCredentialsPassword: "",
    seed: "",
  };
}

const form = reactive<AcquireForm>(emptyForm());

const currentVersions = computed(
  () => props.categories.find((c) => c.category === form.category)?.supportedVersions ?? [],
);

const CREDENTIAL_GROUP_CATEGORIES: ReadonlySet<string> = new Set([
  "minio",
  "postgresql",
  "elasticsearch",
  "mysql",
  "rabbitmq",
]);

const credentialGroupVisible = computed(() => CREDENTIAL_GROUP_CATEGORIES.has(form.category));

watch(
  () => form.category,
  () => {
    form.version = undefined;
    if (!CREDENTIAL_GROUP_CATEGORIES.has(form.category)) {
      form.requestedCredentialsUsername = "";
      form.requestedCredentialsPassword = "";
      formRef.value?.clearValidate(["requestedCredentialsUsername", "requestedCredentialsPassword"]);
    }
  },
);

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      Object.assign(form, emptyForm());
      formRef.value?.clearValidate();
      submitting.value = false;
    }
  },
);

const submitting = ref(false);

function makeJsonRule(message: string): FieldRule {
  return {
    validator: (value: unknown, callback: (error?: string) => void) => {
      if (value === "" || value === undefined || value === null) {
        callback();
        return;
      }
      try {
        JSON.parse(value as string);
        callback();
      } catch {
        callback(message);
      }
    },
  };
}

function makeCredentialPairRule(
  otherField: "requestedCredentialsUsername" | "requestedCredentialsPassword",
  message: string,
): FieldRule {
  return {
    validator: (value: unknown, callback: (error?: string) => void) => {
      const selfFilled = value !== "" && value !== undefined && value !== null;
      const otherFilled = form[otherField] !== "";
      if (selfFilled !== otherFilled) {
        callback(message);
        return;
      }
      callback();
    },
  };
}

watch(
  () => [form.requestedCredentialsUsername, form.requestedCredentialsPassword],
  ([self, other]) => {
    if ((self !== "") === (other !== "")) {
      formRef.value?.clearValidate(["requestedCredentialsUsername", "requestedCredentialsPassword"]);
    }
  },
);

const rules = computed<Record<string, FieldRule[]>>(() => ({
  callerApp: [{ required: true, message: t("acquire.callerAppRequired") }],
  callerRun: [{ required: true, message: t("acquire.callerRunRequired") }],
  category: [{ required: true, message: t("acquire.categoryRequired") }],

  timeoutSeconds: [
    { required: true, message: t("acquire.timeoutSecondsRequired") },
    { type: "number", max: 3600, message: t("acquire.timeoutSecondsMax") },
  ],
  ...(form.category === "postgresql"
    ? { schemaSuffix: [{ required: true, message: t("acquire.schemaSuffixRequired") }] }
    : {}),
  ...(form.category === "elasticsearch"
    ? { indexSuffix: [{ required: true, message: t("acquire.indexSuffixRequired") }] }
    : {}),
  indexConfig: [makeJsonRule(t("acquire.indexConfigInvalidJson"))],
  templates: [makeJsonRule(t("acquire.templatesInvalidJson"))],
  requestedCredentialsUsername: [
    makeCredentialPairRule("requestedCredentialsPassword", t("acquire.requestedCredentialsPair")),
  ],
  requestedCredentialsPassword: [
    makeCredentialPairRule("requestedCredentialsUsername", t("acquire.requestedCredentialsPair")),
  ],
  seed: [makeJsonRule(t("acquire.seedInvalidJson"))],
}));

function buildPayload(): Record<string, unknown> {
  const payload: Record<string, unknown> = {
    callerApp: form.callerApp,
    callerRun: form.callerRun,
    category: form.category,
    timeoutSeconds: form.timeoutSeconds,
    precreateResource: form.precreateResource,
  };
  if (form.version !== undefined && form.version !== "") {
    payload.version = form.version;
  }

  if (form.requestedCredentialsUsername !== "" && form.requestedCredentialsPassword !== "") {
    payload.requestedCredentials = {
      username: form.requestedCredentialsUsername,
      password: form.requestedCredentialsPassword,
    };
  }
  if (form.category === "postgresql") {
    payload.schemaSuffix = form.schemaSuffix;
  } else if (form.category === "elasticsearch") {
    payload.indexSuffix = form.indexSuffix;
    if (form.templates !== "") {
      payload.templates = JSON.parse(form.templates);
    }
    if (form.indexConfig !== "") {
      payload.indexConfig = JSON.parse(form.indexConfig);
    }
  } else if (form.category === "minio") {
    payload.bucket = form.bucket;
  } else if (form.category === "mysql") {
    payload.databaseName = form.databaseName;
    payload.createSchemaPrivilege = form.createSchemaPrivilege;
  }
  if (form.seed !== "") {
    payload.seed = JSON.parse(form.seed);
  }
  return payload;
}

async function handleCreate(): Promise<void> {
  if (submitting.value) {
    return;
  }
  submitting.value = true;
  const errors = await formRef.value?.validate();
  if (errors) {
    submitting.value = false;
    return;
  }
  emit("create", buildPayload());
  onVisibleChange(false);
}

function onVisibleChange(visible: boolean): void {
  emit("update:visible", visible);
}
</script>

<style scoped>
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
</style>
