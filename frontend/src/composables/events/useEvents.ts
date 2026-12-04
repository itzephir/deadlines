import type { useQueryCache } from "@pinia/colada";
import { computed, type MaybeRefOrGetter, toValue } from "vue";
import { type EventModel, toEvent } from "@/api/adapters/event";
import { toMember } from "@/api/adapters/user";
import {
  getEvents,
  getGetEventQueryOptions,
  getGetEventsQueryKey,
  getGetUserEventsQueryKey,
  getUserEvents,
  useGetEvent,
  useGetEventAssignees,
} from "@/api/generated/endpoints/events/events";
import type { EventResponseWithRole } from "@/api/generated/models";
import type { MemberPagination } from "@/composables/shared/useMemberPagination";
import { usePagedList } from "@/composables/shared/usePagedList";

export const userAssignedEventsPrefix = getGetUserEventsQueryKey({ page: 0 }).slice(0, -1);
export const threadEventsPrefix = (id: number) => getGetEventsQueryKey(id, { page: 0 }).slice(0, -1);
export const eventListsPrefix = getGetEventsQueryKey(0, { page: 0 }).slice(0, -2);
export const userAssignedEventsKey = [...userAssignedEventsPrefix, "infinite"] as const;
export const threadEventsKey = (id: number) => [...threadEventsPrefix(id), "infinite"] as const;

export function useUserAssignedEvents(enabled: MaybeRefOrGetter<boolean> = true) {
  return usePagedList<EventResponseWithRole, EventModel>(() => ({
    key: userAssignedEventsKey,
    enabled: toValue(enabled),
    fetchPage: (page, signal) => getUserEvents({ page }, { signal }),
    map: toEvent,
  }));
}

export function useThreadEvents(threadId: MaybeRefOrGetter<number>) {
  return usePagedList<EventResponseWithRole, EventModel>(() => {
    const id = toValue(threadId);

    return {
      key: threadEventsKey(id),
      enabled: id > 0,
      requiresAuth: false,
      fetchPage: (page, signal) => getEvents(id, { page }, { signal }),
      map: toEvent,
    };
  });
}

export function useEvent(eventId: MaybeRefOrGetter<number>) {
  const query = useGetEvent(eventId, () => ({
    query: { enabled: toValue(eventId) > 0 },
  }));

  return { ...query, event: computed(() => (query.data.value ? toEvent(query.data.value) : undefined)) };
}

export async function resolveEvent(eventId: number, cache: ReturnType<typeof useQueryCache>) {
  const entry = cache.ensure(getGetEventQueryOptions(eventId, { query: { enabled: true } }));
  const state = await cache.refresh(entry);

  return state.data ? toEvent(state.data) : null;
}

export function useEventAssignees(eventId: MaybeRefOrGetter<number>, pagination: MaybeRefOrGetter<MemberPagination>) {
  const query = useGetEventAssignees(eventId, pagination, () => ({
    query: { enabled: toValue(eventId) > 0 },
  }));

  return {
    ...query,
    members: computed(() => query.data.value?.data.map(toMember) ?? []),
    totalPages: computed(() => query.data.value?.totalPages ?? 0),
  };
}
