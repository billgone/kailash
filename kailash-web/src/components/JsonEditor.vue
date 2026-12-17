<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <div ref="hostEl" class="json-editor" data-testid="json-editor"></div>
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from "vue";
import { EditorView, keymap, placeholder as cmPlaceholder } from "@codemirror/view";
import { EditorState } from "@codemirror/state";
import { defaultKeymap, history, historyKeymap, indentWithTab } from "@codemirror/commands";
import { json } from "@codemirror/lang-json";
import { syntaxHighlighting, HighlightStyle } from "@codemirror/language";
import { tags as t } from "@lezer/highlight";

const props = defineProps<{ modelValue: string; placeholder?: string }>();
const emit = defineEmits<{ "update:modelValue": [value: string] }>();

const hostEl = ref<HTMLDivElement>();
let view: EditorView | undefined;

const editorTheme = EditorView.theme({
  "&": {
    backgroundColor: "var(--color-fill-1)",
    color: "var(--color-text-1)",
    border: "1px solid var(--color-border-2)",
    borderRadius: "4px",
    fontSize: "12px",
  },
  ".cm-scroller": {
    fontFamily: "ui-monospace, SFMono-Regular, Menlo, Consolas, monospace",
    maxHeight: "220px",
    overflow: "auto",
    padding: "6px 8px",
  },
  ".cm-content": { caretColor: "rgb(var(--primary-6))" },
  "&.cm-focused": { outline: "1px solid rgb(var(--primary-6))" },
  ".cm-activeLine": { backgroundColor: "var(--color-fill-2)" },
  "&.cm-selectionBackground, .cm-selectionBackground ::selection": {
    backgroundColor: "var(--color-primary-light-1)",
  },
  ".cm-selectionMatch": { backgroundColor: "var(--color-fill-3)" },
  ".cm-cursor": { borderLeftColor: "rgb(var(--primary-6))" },
});

const jsonHighlight = HighlightStyle.define([
  { tag: t.propertyName, color: "rgb(var(--primary-6))" },
  { tag: t.string, color: "rgb(var(--success-6))" },
  { tag: t.number, color: "rgb(var(--warning-6))" },
  { tag: t.bool, color: "rgb(var(--warning-6))" },
  { tag: t.null, color: "rgb(var(--danger-6))" },
  { tag: t.invalid, color: "rgb(var(--danger-6))" },
]);

onMounted(() => {
  if (hostEl.value === undefined) return;
  view = new EditorView({
    parent: hostEl.value,
    state: EditorState.create({
      doc: props.modelValue,
      extensions: [
        EditorView.lineWrapping,
        history(),
        keymap.of([...defaultKeymap, ...historyKeymap, indentWithTab]),
        json(),
        syntaxHighlighting(jsonHighlight),
        editorTheme,
        cmPlaceholder(props.placeholder ?? ""),
        EditorView.updateListener.of((update) => {
          if (update.docChanged) {
            emit("update:modelValue", update.state.doc.toString());
          }
        }),
      ],
    }),
  });
});

watch(
  () => props.modelValue,
  (value) => {
    if (view === undefined) return;
    const current = view.state.doc.toString();
    if (current !== value) {
      view.dispatch({ changes: { from: 0, to: current.length, insert: value } });
    }
  },
);

onUnmounted(() => {
  view?.destroy();
  view = undefined;
});
</script>

<style scoped>
.json-editor {
  width: 100%;
}
</style>
