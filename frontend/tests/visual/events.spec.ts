import { expect, test } from "./fixtures";

test("event list combines deadline and alert states", async ({ app, page }) => {
  await app.openEvents();
  await expect(page.getByRole("heading", { name: app.events[0]!.title, exact: true })).toBeVisible();
  await expect(page.getByRole("button", { name: app.messages.navigation.buttons.events, exact: true })).toBeVisible();
  await app.screenshot("events-list.png");
});

test("event list has an empty state", async ({ app, page }) => {
  app.eventListState = "empty";
  await app.openEvents();
  await expect(page.getByRole("heading", { level: 3 })).toHaveCount(0);
  await app.screenshot("events-empty.png");
});

test("event load failure exposes retry", async ({ app, page }) => {
  app.eventListState = "error";
  await app.openEvents();
  await expect(page.getByRole("button", { name: app.messages.actions.retry, exact: true })).toBeVisible();
  await app.screenshot("events-error.png");
});

test("alert details include description attachments and completion", async ({ app }) => {
  await app.openEvent();
  await app.screenshot("alert-details.png");
});

test("completed alert exposes reopening", async ({ app, page }) => {
  await app.openEvent();
  await page.getByRole("button", { name: app.messages.actions["mark-as-done"], exact: true }).click();
  await expect(
    page.getByRole("button", { name: app.messages.actions["mark-as-incomplete"], exact: true }),
  ).toBeVisible();
  await app.screenshot("alert-completed.png");
});

test("create deadline form", async ({ app, page }) => {
  await app.openEvents();
  await page.getByRole("button", { name: app.messages.actions.create, exact: true }).click();
  await expect(
    page.getByRole("heading", {
      name: `${app.messages.actions.create} ${app.messages.scopes.event.kind.DEADLINE}`,
      exact: true,
    }),
  ).toBeVisible();
  await app.screenshot("create-deadline.png");
});

test("create alert form and type tooltip", async ({ app, page }) => {
  await app.openEvents();
  await page.getByRole("button", { name: app.messages.actions.create, exact: true }).click();
  await page.getByText(app.messages.scopes.event.kind.ALERT, { exact: true }).click();
  await expect(page.getByRole("radio", { name: app.messages.scopes.event.kind.ALERT, exact: true })).toBeChecked();
  await expect(
    page.getByRole("heading", {
      name: `${app.messages.actions.create} ${app.messages.scopes.event.kind.ALERT}`,
      exact: true,
    }),
  ).toBeVisible();
  await page.getByRole("button", { name: app.messages.scopes.event["kind-description"].ALERT, exact: true }).hover();
  await expect(page.getByText(app.messages.scopes.event["kind-description"].ALERT, { exact: true })).toBeVisible();
  await app.screenshot("create-alert-tooltip.png", true);
});

test("edit alert form exposes completion", async ({ app, page }) => {
  await app.openEvents();
  const card = page
    .getByRole("button")
    .filter({ has: page.getByRole("heading", { name: app.events[0]!.title, exact: true }) });
  await card.getByRole("button").click();
  await expect(page.getByRole("button", { name: app.messages.actions.save, exact: true })).toBeVisible();
  await expect(page.getByRole("switch")).toBeVisible();
  await app.screenshot("edit-alert.png");
});

test("organization list", async ({ app, page }) => {
  await app.open("/organizations");
  await expect(page.getByRole("heading", { name: app.organization.title, exact: true })).toBeVisible();
  await app.screenshot("organizations.png");
});

test("create organization uses its explicit entity name", async ({ app, page }) => {
  await app.open("/organizations");
  await page.getByRole("button", { name: app.messages.actions.create, exact: true }).click();
  await expect(
    page.getByRole("heading", {
      name: `${app.messages.actions.create} ${app.messages.scopes.organization.name}`,
      exact: true,
    }),
  ).toBeVisible();
  await app.screenshot("create-organization.png");
});

test("thread list includes event progress", async ({ app, page }) => {
  await app.open("/threads?orgId=1");
  await expect(page.getByRole("heading", { name: app.thread.title, exact: true })).toBeVisible();
  await app.screenshot("threads.png");
});

test("create thread uses its explicit entity name", async ({ app, page }) => {
  await app.open("/threads?orgId=1");
  await page.getByRole("button", { name: app.messages.actions.create, exact: true }).click();
  await expect(
    page.getByRole("heading", {
      name: `${app.messages.actions.create} ${app.messages.scopes.thread.name}`,
      exact: true,
    }),
  ).toBeVisible();
  await app.screenshot("create-thread.png");
});
