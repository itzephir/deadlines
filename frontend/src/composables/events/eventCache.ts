import type { EntryKey, useQueryCache } from "@pinia/colada";
import { getGetAttachmentMetadataQueryKey } from "@/api/generated/endpoints/attachments/attachments";
import {
  getGetEventAssigneesQueryKey,
  getGetEventAttachmentsMetadataQueryKey,
  getGetEventQueryKey,
} from "@/api/generated/endpoints/events/events";
import type { AttachmentResponse, EventResponseWithRole } from "@/api/generated/models";
import { clearQueryEntries, refreshQueryEntries, removeInfiniteQueryItems } from "@/composables/shared/queryCache";
import { eventListsPrefix, threadEventsPrefix, userAssignedEventsPrefix } from "./useEvents";

type QueryCache = ReturnType<typeof useQueryCache>;
export const eventAssigneesPrefix = (id: number) =>
  getGetEventAssigneesQueryKey(id, { page: 0, size: 10 }).slice(0, -1);
const detailsPrefix = getGetEventQueryKey(0).slice(0, -1);
const attachmentsPrefix = getGetAttachmentMetadataQueryKey(0).slice(0, -1);

export function removeEventRows(cache: QueryCache, matches: (item: EventResponseWithRole) => boolean) {
  removeInfiniteQueryItems(cache, [userAssignedEventsPrefix, eventListsPrefix], matches);
}

export function clearEvent(cache: QueryCache, id: number) {
  // Clear individual attachment metadata as well as the event-owned collection.
  const attachments = cache.getQueryData<AttachmentResponse[]>(getGetEventAttachmentsMetadataQueryKey(id)) ?? [];
  const attachmentIds = new Set(attachments.map((attachment) => attachment.id));

  for (const entry of cache.getEntries({ key: attachmentsPrefix })) {
    const dto = entry.state.value.data as AttachmentResponse | undefined;
    if (dto?.attachedTo === id) attachmentIds.add(dto.id);
  }

  for (const attachmentId of attachmentIds) clearQueryEntries(cache, getGetAttachmentMetadataQueryKey(attachmentId));

  for (const key of [getGetEventQueryKey(id), eventAssigneesPrefix(id), getGetEventAttachmentsMetadataQueryKey(id)]) {
    clearQueryEntries(cache, key);
  }
}

export function clearThreadEvents(cache: QueryCache, threadId: number) {
  const ids = new Set<number>();

  for (const entry of cache.getEntries({ key: detailsPrefix })) {
    const dto = entry.state.value.data as EventResponseWithRole | undefined;
    if (dto?.threadId === threadId) ids.add(dto.id);
  }

  removeEventRows(cache, (dto) => {
    if (dto.threadId !== threadId) return false;
    ids.add(dto.id);
    return true;
  });

  for (const id of ids) clearEvent(cache, id);
  clearQueryEntries(cache, threadEventsPrefix(threadId));

  return refreshQueryEntries(cache, { key: userAssignedEventsPrefix });
}

export function refreshEventAttachmentAccess(cache: QueryCache, eventId: number) {
  const keys: EntryKey[] = [getGetEventAttachmentsMetadataQueryKey(eventId)];

  for (const entry of cache.getEntries({ key: attachmentsPrefix })) {
    const dto = entry.state.value.data as AttachmentResponse | undefined;
    if (dto?.attachedTo === eventId) keys.push(entry.key);
  }

  return Promise.all(keys.map((key) => refreshQueryEntries(cache, { key }, "all")));
}

/** Parent roles can change inherited event and attachment permissions. */
export function refreshEventAccess(cache: QueryCache) {
  const prefixes = [
    userAssignedEventsPrefix,
    eventListsPrefix,
    detailsPrefix,
    eventAssigneesPrefix(0).slice(0, -1),
    getGetEventAttachmentsMetadataQueryKey(0).slice(0, -1),
    attachmentsPrefix,
  ];

  return Promise.all(prefixes.map((key) => refreshQueryEntries(cache, { key }, "all")));
}
