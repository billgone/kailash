///
/// Copyright (c) 2026 Yiting Qiang
/// SPDX-License-Identifier: BUSL-1.1
///

export function statusBg(status: string): string {
  return (
    {
      PROVISIONED: "var(--color-success-light-1)",
      ALLOCATED: "var(--color-warning-light-1)",
      FAILED: "var(--color-danger-light-1)",
      UP: "var(--color-success-light-1)",
    } as Record<string, string>
  )[status] ?? "";
}

export function statusFg(status: string): string {
  return (
    {
      PROVISIONED: "rgb(var(--success-6))",
      ALLOCATED: "rgb(var(--warning-6))",
      FAILED: "rgb(var(--danger-6))",
      UP: "rgb(var(--success-6))",
    } as Record<string, string>
  )[status] ?? "";
}
