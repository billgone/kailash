///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

export function sortByField<T>(rows: T[], field: keyof T & string, asc: boolean): T[] {
  return [...rows].sort((a, b) => {
    const va = String(a[field] ?? "");
    const vb = String(b[field] ?? "");
    const cmp = va.localeCompare(vb);
    return asc ? cmp : -cmp;
  });
}
