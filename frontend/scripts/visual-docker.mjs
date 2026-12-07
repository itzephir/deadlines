import { spawnSync } from "node:child_process";
import { mkdirSync, readFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("../", import.meta.url));
const { devDependencies } = JSON.parse(readFileSync(path.join(root, "package.json"), "utf8"));
const version = devDependencies["@playwright/test"];
if (!/^\d+\.\d+\.\d+$/.test(version)) throw new Error("Pin @playwright/test to an exact version.");
const dockerfile = readFileSync(path.join(root, "Dockerfile.visual"), "utf8");
if (!dockerfile.includes(`playwright:v${version}-noble@sha256:`)) {
  throw new Error("Update Dockerfile.visual and the CI image together with @playwright/test.");
}
const tag = `deadlines-frontend-visual:${version}`;
const docker = process.env.DOCKER_BINARY || "docker";
const args = process.argv.slice(2);
const updating = args.some((arg) => arg === "-u" || arg.startsWith("--update-snapshots"));

function run(argv) {
  const result = spawnSync(docker, argv, { cwd: root, stdio: "inherit" });
  if (result.error)
    throw new Error("Docker is required. Start the engine and set DOCKER_BINARY if the CLI is not on PATH.", {
      cause: result.error,
    });
  if (result.status !== 0) process.exit(result.status ?? 1);
}

for (const directory of ["tests/visual/screenshots", "test-results", "playwright-report"]) {
  mkdirSync(path.join(root, directory), { recursive: true });
}

run(["build", "--platform", "linux/amd64", "-f", "Dockerfile.visual", "-t", tag, "."]);
run([
  "run",
  "--rm",
  "--init",
  "--ipc=host",
  "--platform",
  "linux/amd64",
  "-e",
  "CI=1",
  "--mount",
  `type=bind,source=${path.join(root, "tests/visual/screenshots")},target=/app/tests/visual/screenshots${updating ? "" : ",readonly"}`,
  "--mount",
  `type=bind,source=${path.join(root, "test-results")},target=/app/test-results`,
  "--mount",
  `type=bind,source=${path.join(root, "playwright-report")},target=/app/playwright-report`,
  tag,
  "bun",
  "run",
  "test:visual",
  ...args,
]);
