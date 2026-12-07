# Frontend screenshot tests

Playwright compares 12 UI scenarios in four Chromium profiles: desktop/mobile,
light/dark and English/Russian. The scenarios cover event states, empty/error
pages, details and completion, creation/editing, organizations and threads.

## Run locally

Start Docker Desktop or Colima, then run from `frontend/`:

```sh
bun install --frozen-lockfile
bun run test:visual:docker
```

The wrapper builds `Dockerfile.visual` for Linux x64 with the exact Playwright
version from `package.json`, a pinned image digest and Bun 1.4.5. It isolates Linux dependencies from
the host's `node_modules`. If Docker is not on PATH, set `DOCKER_BINARY`.

To run a focused comparison:

```sh
bun run test:visual:docker --project desktop-dark-ru --grep 'event list'
```

The same scripts can be run with `npm run ... -- [options]`.

## Update reviewed baselines

```sh
bun run test:visual:docker --update-snapshots
bun run test:visual:docker
```

Inspect the PNG changes in `tests/visual/screenshots/` before committing them.
Only the explicit update command mounts that directory writable. Ordinary runs
never accept missing or changed baselines automatically and do not retry failed
tests. Update the CI image and `Dockerfile.visual` (version and digest) together with
the pinned Playwright dependency.

## Reports and fixtures

Failures retain actual/expected/diff images and traces in `test-results/visual/`.
Open the HTML report with `bun run test:visual:report`. CI uploads the report and
failure artifacts for seven days.

The suite uses a fixed date, Moscow time zone, bundled frontend assets and
typed API fixtures. Each test has its own browser context and data. Unmocked
requests, external network traffic and application exceptions fail the test.
No backend, production account or real data is used. To add a scenario, extend
`fixtures.ts` with the required endpoint and add a screenshot assertion.

The test server builds into `dist-visual/` and listens on port 4179. It leaves
the normal `dist/` build and local preview on port 4178 alone.

Native `test:visual` / `test:visual:update` commands are the Linux x64 CI/container
entry points. Generate and compare baselines in the same Docker environment:
browser rendering differs across operating systems and fonts. See the
[Playwright visual-comparison guide](https://playwright.dev/docs/test-snapshots).
