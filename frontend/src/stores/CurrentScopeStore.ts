import { defineStore } from "pinia";
import { ref } from "vue";
import { type EventModel, toEvent } from "@/api/adapters/event";
import { type OrganizationModel, toOrganization } from "@/api/adapters/organization";
import { type ThreadModel, toThread } from "@/api/adapters/thread";
import { getGetEventQueryKey } from "@/api/generated/endpoints/events/events";
import { getGetOrganizationMetadataQueryKey } from "@/api/generated/endpoints/organizations/organizations";
import { getGetThreadQueryKey } from "@/api/generated/endpoints/threads/threads";
import type { OrganizationResponse, ThreadResponse } from "@/api/generated/models";
import { useCachedEntity } from "@/composables/shared/useCachedEntity";
import type { ScopeType } from "@/types/scope";

type ScopeEntity =
  | { entity: OrganizationModel; type: "organization" }
  | { entity: ThreadModel; type: "thread" }
  | { entity: EventModel; type: "event" };

export type ScopeHierarchy = {
  organization: OrganizationModel | null;
  thread: ThreadModel | null;
  event: EventModel | null;
};

export const useCurrentScopeStore = defineStore("currentScope", () => {
  const organizationId = ref<number | null>(null);
  const organization = useCachedEntity(
    organizationId,
    getGetOrganizationMetadataQueryKey,
    toOrganization<OrganizationResponse>,
  );

  const threadId = ref<number | null>(null);
  const thread = useCachedEntity(threadId, getGetThreadQueryKey, toThread<ThreadResponse>);

  const eventId = ref<number | null>(null);
  const event = useCachedEntity(eventId, getGetEventQueryKey, toEvent);

  function withScope(config: ScopeEntity) {
    switch (config.type) {
      case "organization":
        organizationId.value = config.entity.id;
        threadId.value = null;
        eventId.value = null;
        break;
      case "thread":
        if (organizationId.value !== config.entity.organizationId) {
          organizationId.value = null;
        }
        threadId.value = config.entity.id;
        eventId.value = null;
        break;
      case "event":
        if (threadId.value !== config.entity.threadId) {
          organizationId.value = null;
          threadId.value = null;
        }
        eventId.value = config.entity.id;
        break;
    }
  }

  function exitScope(scopeType: ScopeType) {
    switch (scopeType) {
      case "organization":
        organizationId.value = null;
        threadId.value = null;
        eventId.value = null;
        break;
      case "thread":
        threadId.value = null;
        eventId.value = null;
        break;
      case "event":
        eventId.value = null;
        break;
    }
  }

  function exitAndSet(config: ScopeEntity) {
    exitScope(config.type);
    withScope(config);
  }

  function replaceScope(scope: ScopeHierarchy) {
    if (scope.thread && scope.organization?.id !== scope.thread.organizationId) {
      throw new Error("Thread does not belong to the current organization");
    }
    if (scope.event && scope.thread?.id !== scope.event.threadId) {
      throw new Error("Event does not belong to the current thread");
    }

    organizationId.value = scope.organization?.id ?? null;
    threadId.value = scope.thread?.id ?? null;
    eventId.value = scope.event?.id ?? null;
  }

  function $reset() {
    exitScope("organization");
  }

  return {
    organization,
    organizationId,
    thread,
    threadId,
    event,
    eventId,
    withScope,
    exitScope,
    exitAndSet,
    replaceScope,
    $reset,
  };
});
