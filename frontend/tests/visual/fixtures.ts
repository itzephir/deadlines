import { test as base, expect, type Page, type Route } from "@playwright/test";
import type {
  EventResponseWithRole,
  MetadataResponse,
  OrganizationInvitationsPendingResponse,
  OrganizationResponseWithRole,
  PatchEventRequest,
  RolesMetadataResponse,
  UserScopeResponse,
} from "../../src/api/generated/models";
import en from "../../src/locales/en.json" with { type: "json" };
import ru from "../../src/locales/ru.json" with { type: "json" };
import { attachment, event, organization, thread, user } from "../api/fixtures";

export type VisualOptions = { language: "EN" | "RU" };
const NOW = "2026-12-07T12:00:00.000Z";
const BASE_URL = "http://127.0.0.1:4179";

export class VisualApp {
  readonly messages;
  readonly currentUser;
  readonly organization: OrganizationResponseWithRole;
  readonly thread;
  readonly events: EventResponseWithRole[];
  readonly members: UserScopeResponse[];
  readonly attachments;
  readonly unexpectedRequests: string[] = [];
  readonly pageErrors: string[] = [];
  eventListState: "ready" | "empty" | "error" = "ready";

  constructor(
    readonly page: Page,
    readonly language: VisualOptions["language"],
  ) {
    this.messages = language === "RU" ? ru : en;
    this.currentUser = user({ fullName: "Alex Morgan", language, timeZone: "Europe/Moscow", joinedAt: NOW });
    this.organization = {
      ...organization({
        title: language === "RU" ? "Команда релизов" : "Release team",
        createdAt: NOW,
        stats: { members: 2, threads: 1 },
        permissions: { createThreads: true, delete: true, invite: true, manageRoles: true, update: true },
      }),
      role: "ORG_OWNER",
    };
    this.thread = thread({
      title: language === "RU" ? "Запуск продукта" : "Product launch",
      createdAt: NOW,
      role: "THR_OWNER",
      globalRole: "ORG_OWNER",
      stats: { assignees: 2, events: 5, completedEvents: 1 },
      permissions: { createEvents: true, delete: true, manageAssignees: true, update: true },
    });
    const titles =
      language === "RU"
        ? ["Запуск новой версии", "Подготовить анонс", "Проверить сборку", "Годовщина проекта", "Обновить документацию"]
        : [
            "Launch the new release",
            "Prepare the announcement",
            "Verify the build",
            "Project anniversary",
            "Update documentation",
          ];
    const dates = ["2026-12-09", "2026-12-10", "2026-12-06", "2026-12-05", "2026-12-10"];
    this.events = titles.map((title, index) =>
      event({
        id: index + 3,
        title,
        kind: index === 0 || index === 3 ? "ALERT" : "DEADLINE",
        due: `${dates[index]}T12:00:00.000Z`,
        createdAt: NOW,
        isCompleted: index === 4,
        description: "**Release checklist**\n\n- Review the announcement\n- Publish the update",
        role: "EVT_ASSIGNEE",
        globalRole: "ORG_OWNER",
        stats: { assignees: index === 0 ? 2 : 0, attachments: index === 0 ? 2 : 0 },
        permissions: { delete: true, manageAssignees: true, manageAttachments: true, update: true },
      }),
    );
    this.members = [
      { user: this.currentUser, role: "EVT_ASSIGNEE", assignedAt: NOW },
      {
        user: user({ id: 8, username: "robin", fullName: "Robin Taylor", language, joinedAt: NOW }),
        role: "EVT_ASSIGNEE",
        assignedAt: NOW,
      },
    ];
    this.attachments = [
      attachment({
        id: 11,
        attachedTo: 3,
        filename: "Release-plan.pdf",
        mimeType: "application/pdf",
        sizeBytes: 240_000,
        uploadedAt: NOW,
        uploadedBy: this.currentUser,
        permissions: { delete: true, update: true },
      }),
      attachment({
        id: 12,
        attachedTo: 3,
        filename: "Announcement.png",
        mimeType: "image/png",
        sizeBytes: 102_400,
        uploadedAt: NOW,
        uploadedBy: this.currentUser,
        permissions: { delete: true, update: true },
      }),
    ];
  }

  async install() {
    await this.page.clock.setFixedTime(new Date(NOW));
    await this.page.addInitScript(() => {
      localStorage.clear();
      localStorage.setItem("token-store", JSON.stringify({ accessToken: "visual-test", refreshToken: "visual-test" }));
    });
    this.page.on("pageerror", (error) => this.pageErrors.push(error.message));
    await this.page.route("**/*", async (route) => {
      const url = new URL(route.request().url());
      if ((url.protocol === "http:" || url.protocol === "https:") && url.origin !== BASE_URL) {
        this.unexpectedRequests.push(route.request().url());
        await route.abort();
      } else {
        await route.fallback();
      }
    });
    await this.page.route("**/api/**", (route) => this.handleApi(route));
  }

  private async handleApi(route: Route) {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname;
    if (url.origin !== BASE_URL) return this.unexpected(route);
    if (request.method() === "GET") {
      const roles = ["ORG_MEMBER", "EVT_ASSIGNEE", "THR_ASSIGNEE", "THR_ADMIN", "THR_OWNER", "ORG_ADMIN", "ORG_OWNER"];
      const responses: Record<string, unknown> = {
        "/api/user": this.currentUser,
        "/api/metadata": {
          rolesMetadataVersion: "visual-v1",
          botsMetadataVersion: "visual-v1",
        } satisfies MetadataResponse,
        "/api/metadata/bots": [],
        "/api/roles/metadata": {
          roles,
          matrix: roles.map((_, owner) => roles.map((_, member) => owner >= member)),
        } satisfies RolesMetadataResponse,
        "/api/invitation/me/pending-received-number": { pending: 0 } satisfies OrganizationInvitationsPendingResponse,
        "/api/organizations": { data: [this.organization], totalPages: 1 },
        "/api/organizations/1": this.organization,
        "/api/organizations/1/metadata": this.organization,
        "/api/organizations/1/threads": { data: [this.thread], totalPages: 1 },
        "/api/threads/me": { data: [this.thread], totalPages: 1 },
        "/api/threads/2": this.thread,
        "/api/threads/2/assignees": {
          data: this.members.map((member) => ({ ...member, role: "THR_ASSIGNEE" })),
          totalPages: 1,
        },
      };
      if (path in responses) return route.fulfill({ json: responses[path] });
      if (path === "/api/threads/2/events" || path === "/api/events/me") {
        if (this.eventListState === "error") return route.fulfill({ status: 503, json: { code: "unknown-error" } });
        return route.fulfill({
          json: {
            data: this.eventListState === "empty" ? [] : this.events,
            totalPages: this.eventListState === "empty" ? 0 : 1,
          },
        });
      }
      const match = path.match(/^\/api\/events\/(\d+)(?:\/(assignees|attachments))?$/);
      if (match) {
        const item = this.events.find((item) => item.id === Number(match[1]));
        if (!item) return this.unexpected(route);
        if (match[2] === "assignees") return route.fulfill({ json: { data: this.members, totalPages: 1 } });
        if (match[2] === "attachments") return route.fulfill({ json: this.attachments });
        return route.fulfill({ json: item });
      }
    }
    const match = path.match(/^\/api\/events\/(\d+)$/);
    if (request.method() === "PATCH" && match) {
      const item = this.events.find((item) => item.id === Number(match[1]));
      if (!item) return this.unexpected(route);
      const patch: PatchEventRequest = request.postDataJSON();
      if (Object.keys(patch).some((key) => !["title", "description", "due", "isCompleted"].includes(key)))
        return this.unexpected(route);
      Object.assign(item, patch);
      this.thread.stats.completedEvents = this.events.filter((item) => item.isCompleted).length;
      return route.fulfill({ status: 200, body: "" });
    }
    return this.unexpected(route);
  }

  private async unexpected(route: Route) {
    this.unexpectedRequests.push(`${route.request().method()} ${route.request().url()}`);
    await route.fulfill({ status: 501, json: { code: "unknown-error" } });
  }

  async open(path: string) {
    await this.page.goto(path);
    await expect(this.page.locator("html")).toHaveAttribute("lang", this.language.toLowerCase());
  }

  async openEvents() {
    await this.open("/events?thrId=2");
    await expect(
      this.page.getByRole("heading", { name: this.messages.scopes.event.header, exact: true }),
    ).toBeVisible();
    await expect(this.page.getByRole("button", { name: this.messages.actions.create, exact: true })).toBeVisible();
  }

  async openEvent() {
    await this.open("/event?evtId=3");
    await expect(this.page.getByRole("heading", { name: this.events[0]!.title, exact: true })).toBeVisible();
    await expect(
      this.page.getByRole("button", { name: this.messages["actions"]["mark-as-done"], exact: true }),
    ).toBeVisible();
  }

  async screenshot(name: string, keepHover = false) {
    await expect(this.page.locator(".n-skeleton")).toHaveCount(0);
    await expect(this.page.locator(".n-button--loading")).toHaveCount(0);
    await this.page.evaluate(async () => {
      await document.fonts.ready;
    });
    if (!keepHover) await this.page.mouse.move(0, 0);
    await expect(this.page).toHaveScreenshot(name);
  }
}

export const test = base.extend<VisualOptions & { app: VisualApp }>({
  language: ["EN", { option: true }],
  app: async ({ page, language }, use) => {
    const app = new VisualApp(page, language);
    await app.install();
    await use(app);
    expect(app.unexpectedRequests, "Every API request must be explicitly mocked").toEqual([]);
    expect(app.pageErrors, "The visual scenario must not hide application errors").toEqual([]);
  },
});

export { expect };
