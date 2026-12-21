import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

import { describe, expect, it } from "vitest";

const moduleRoot = fileURLToPath(new URL("..", import.meta.url));
const apisRoot = join(moduleRoot, "src", "apis");

function sourceFiles(root: string): string[] {
  return readdirSync(root, { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => join(entry.parentPath, entry.name));
}

describe("generated authentication surface", () => {
  it("does not expose an HTTP Basic path in generated APIs or runtime", () => {
    const files = [
      join(moduleRoot, "src", "runtime.ts"),
      join(moduleRoot, "templates", "apis.mustache"),
      join(moduleRoot, "templates", "runtime.mustache"),
      ...sourceFiles(apisRoot),
    ];

    for (const file of files) {
      const source = readFileSync(file, "utf8");
      expect(source, file).not.toMatch(/\bBasic\b|isBasicBasic|parameter for basic security/i);
    }
  });
});
