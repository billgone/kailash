///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

export interface HourlyRollupRow {

  hourBucket: string;
  category: string;
  sampleCount: number | null;
  docCountLastSum: number | null;
  docCountMax: number | null;
}

export interface TrendSeries {
  name: string;

  data: Array<number | null>;
}

export interface HourlyTrend {
  xLabels: string[];

  lastSumSeries: TrendSeries[];

  maxSeries: TrendSeries[];

  sampleCountSeries: TrendSeries[];
}

interface GroupAggregate {
  lastSumSum: number | null;
  maxMax: number | null;
  sampleSum: number | null;
}

function groupKey(hour: string, category: string): string {
  return `${hour}\u0000${category}`;
}

export function aggregateHourlyTrend(rows: HourlyRollupRow[]): HourlyTrend {
  const hourSet = new Set<string>();
  const categorySet = new Set<string>();
  const groups = new Map<string, GroupAggregate>();

  for (const row of rows) {
    hourSet.add(row.hourBucket);
    categorySet.add(row.category);
    const key = groupKey(row.hourBucket, row.category);
    const agg = groups.get(key) ?? { lastSumSum: null, maxMax: null, sampleSum: null };
    if (row.docCountLastSum !== null) {
      agg.lastSumSum = (agg.lastSumSum ?? 0) + row.docCountLastSum;
    }
    if (row.docCountMax !== null) {
      agg.maxMax = Math.max(agg.maxMax ?? row.docCountMax, row.docCountMax);
    }
    if (row.sampleCount !== null) {
      agg.sampleSum = (agg.sampleSum ?? 0) + row.sampleCount;
    }
    groups.set(key, agg);
  }

  const xLabels = [...hourSet].sort();
  const categories = [...categorySet].sort();

  const buildSeries = (pick: (agg: GroupAggregate) => number | null): TrendSeries[] =>
    categories
      .map((category) => ({
        name: category,
        data: xLabels.map((hour) => {
          const agg = groups.get(groupKey(hour, category));
          return agg === undefined ? null : pick(agg);
        }),
      }))

      .filter((series) => series.data.some((value) => value !== null));

  return {
    xLabels,
    lastSumSeries: buildSeries((agg) => agg.lastSumSum),
    maxSeries: buildSeries((agg) => agg.maxMax),
    sampleCountSeries: buildSeries((agg) => agg.sampleSum),
  };
}
