<!--

    Copyright (c) 2026 Yiting Qiang
    SPDX-License-Identifier: BUSL-1.1

-->
<template>
  <div
    ref="chartEl"
    class="line-chart"
    role="img"
    :aria-label="ariaLabel"
    data-testid="line-chart"
    :style="{ height: `${height}px` }"
  />
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from "vue";
import * as echarts from "echarts/core";
import { LineChart } from "echarts/charts";
import { GridComponent, TooltipComponent } from "echarts/components";
import { CanvasRenderer } from "echarts/renderers";

echarts.use([LineChart, GridComponent, TooltipComponent, CanvasRenderer]);

interface LineSeries {
  name: string;
  data: Array<number | null>;
}

const props = withDefaults(
  defineProps<{

    xLabels: string[];
    series: LineSeries[];

    height?: number;

    ariaLabel?: string;
  }>(),
  { height: 260, ariaLabel: "" },
);

const chartEl = ref<HTMLElement | null>(null);
let chart: echarts.ECharts | null = null;
let observer: ResizeObserver | null = null;

function buildOption(): echarts.EChartsCoreOption {
  return {
    animation: false,
    grid: { left: 56, right: 16, top: 16, bottom: 28 },
    tooltip: { trigger: "axis" },
    xAxis: { type: "category", data: props.xLabels },
    yAxis: { type: "value" },
    series: props.series.map((series) => ({
      name: series.name,
      type: "line" as const,
      data: series.data,

      connectNulls: false,
    })),
  };
}

onMounted(() => {
  if (chartEl.value === null) {
    return;
  }
  chart = echarts.init(chartEl.value);
  chart.setOption(buildOption());
  observer = new ResizeObserver(() => chart?.resize());
  observer.observe(chartEl.value);
});

watch(
  () => [props.xLabels, props.series],
  () => {
    chart?.setOption(buildOption());
  },
  { deep: true },
);

onUnmounted(() => {
  observer?.disconnect();
  observer = null;
  chart?.dispose();
  chart = null;
});
</script>

<style scoped>
.line-chart {
  width: 100%;
}
</style>
