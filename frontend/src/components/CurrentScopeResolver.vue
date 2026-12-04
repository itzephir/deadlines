<script setup lang="ts">
import { useQueryCache } from "@pinia/colada";
import { watch } from "vue";
import { type LocationQueryValue, useRoute } from "vue-router";
import { resolveEvent as resolveEventQuery } from "@/composables/events/useEvents";
import { resolveOrganization as resolveOrganizationQuery } from "@/composables/organizations/useOrganizations";
import { useDefaultQueryEnabled } from "@/composables/shared/useDefaultQueryEnabled";
import { useRequestError } from "@/composables/shared/useRequestError";
import { resolveThread as resolveThreadQuery } from "@/composables/threads/useThreads";
import { type ScopeHierarchy, useCurrentScopeStore } from "@/stores/CurrentScopeStore";
import { useTokenStore } from "@/stores/TokenStore";
import { parsePositiveRouteId } from "@/utils/route";

const route = useRoute();
const currentScopeStore = useCurrentScopeStore();
const cache = useQueryCache();
const tokens = useTokenStore();
const defaultEnabled = useDefaultQueryEnabled();
const displayError = useRequestError();

let resolutionGeneration: number = 0;

const resolveOrganization = async (organizationId: number) => {
  if (!defaultEnabled()) return null;

  try {
    return await resolveOrganizationQuery(organizationId, cache);
  }
  catch (error) {
    displayError(error);
    return null;
  }
};

const resolveThread = async (threadId: number) => {
  if (!defaultEnabled()) return null;

  try {
    const thread = await resolveThreadQuery(threadId, cache);
    if (!thread) return null;

    const organization = await resolveOrganization(thread.organizationId);
    return organization ? { organization, thread } : null;
  } catch (error) {
    displayError(error);
    return null;
  }
};

const resolveEvent = async (eventId: number) => {
  if (!defaultEnabled()) return null;

  try {
    const event = await resolveEventQuery(eventId, cache);
    if (!event) return null;

    const parentScope = await resolveThread(event.threadId);
    return parentScope ? { ...parentScope, event } : null;
  } catch (error) {
    displayError(error);
    return null;
  }
};

const resolveScopeByRoute = async <T>(
  queryId: LocationQueryValue | LocationQueryValue[], resolver: (id: number) => Promise<T>, generation: number, scopeMapper: (scope: T) => ScopeHierarchy
): Promise<boolean> => {
  const entityId = parsePositiveRouteId(queryId);
  if (!entityId) return false;

  const session = tokens.sessionSignal();
  const scope = await resolver(entityId);
  if (scope && generation === resolutionGeneration && !session.aborted) {
    currentScopeStore.replaceScope(scopeMapper(scope));
  }
  return scope !== null;
}

watch(
  () => route.fullPath,
  async () => {
    const generation = ++resolutionGeneration;
    const session = tokens.sessionSignal();
    // Render the destination immediately without exposing the previous route's scope.
    currentScopeStore.$reset();
    let resolved: boolean = false;

    switch (route.name) {
      case "Threads":
        resolved = await resolveScopeByRoute(route.query.orgId, resolveOrganization, generation, (organization) => {
          return { organization, thread: null, event: null }
        })
        break;
      case "Events": {
        resolved = await resolveScopeByRoute(route.query.thrId, resolveThread, generation, (scope) => {
          return { ...scope, event: null } as ScopeHierarchy
        })
        break;
      }
      case "Event": {
        resolved = await resolveScopeByRoute(route.query.evtId, resolveEvent, generation, (scope) => {
          return scope as ScopeHierarchy
        })
        break;
      }
    }

    if (generation !== resolutionGeneration || session.aborted) return;
    if (!resolved) currentScopeStore.$reset();
  },
  { immediate: true },
);
</script>

<template>
  <RouterView :key="route.fullPath" />
</template>
