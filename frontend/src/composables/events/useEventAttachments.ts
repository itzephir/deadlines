import { useMutation, useQueryCache } from "@pinia/colada";
import { computed, type MaybeRefOrGetter, toValue } from "vue";
import { toAttachment } from "@/api/adapters/attachment";
import { downloadAttachment } from "@/api/downloadAttachment";
import {
  getGetAttachmentMetadataQueryKey,
  useDeleteAttachment,
  useGetAttachmentMetadata,
  usePatchAttachmentMetadata,
  useReplaceAttachment,
} from "@/api/generated/endpoints/attachments/attachments";
import {
  getGetEventAttachmentsMetadataQueryKey,
  getGetEventQueryKey,
  useCreateAttachment,
  useGetEventAttachmentsMetadata,
} from "@/api/generated/endpoints/events/events";
import type { AttachmentResponse } from "@/api/generated/models";
import { clearQueryEntries, refreshQueryEntries } from "@/composables/shared/queryCache";
import { eventListsPrefix, userAssignedEventsPrefix } from "./useEvents";

export function useEventAttachments(eventId: MaybeRefOrGetter<number>) {
  const query = useGetEventAttachmentsMetadata(eventId, () => ({
    query: { enabled: toValue(eventId) > 0 },
  }));

  return { ...query, attachments: computed(() => query.data.value?.map(toAttachment) ?? []) };
}

export function useAttachment(attachmentId: MaybeRefOrGetter<number>) {
  const query = useGetAttachmentMetadata(attachmentId, () => ({
    query: { enabled: toValue(attachmentId) > 0 },
  }));

  return { ...query, attachment: computed(() => (query.data.value ? toAttachment(query.data.value) : undefined)) };
}

type ParentContext = { eventId: number };

export function useAttachmentMutations(eventId: MaybeRefOrGetter<number>) {
  const cache = useQueryCache();
  const captureParent = (): ParentContext => ({ eventId: toValue(eventId) });

  const refresh = (id: number, attachmentId?: number) =>
    Promise.all([
      refreshQueryEntries(cache, { key: getGetEventAttachmentsMetadataQueryKey(id) }),
      refreshQueryEntries(cache, { key: getGetEventQueryKey(id) }, "all"),
      refreshQueryEntries(cache, { key: userAssignedEventsPrefix }),
      refreshQueryEntries(cache, { key: eventListsPrefix }),
      ...(attachmentId === undefined
        ? []
        : [refreshQueryEntries(cache, { key: getGetAttachmentMetadataQueryKey(attachmentId) }, "all")]),
    ]);

  const create = useCreateAttachment({
    mutation: {
      onSuccess: (_, { eventId }) => refresh(eventId),
    },
  });

  const patch = usePatchAttachmentMetadata<Error, ParentContext>({
    mutation: {
      onMutate: captureParent,
      onSuccess: (_, { attachmentId }, parent) => refresh(parent.eventId, attachmentId),
    },
  });

  const replace = useReplaceAttachment<Error, ParentContext>({
    mutation: {
      onMutate: captureParent,
      onSuccess: (_, { attachmentId }, parent) => refresh(parent.eventId, attachmentId),
    },
  });

  const remove = useDeleteAttachment<Error, ParentContext>({
    mutation: {
      onMutate: captureParent,
      onSuccess: (_, { attachmentId }, parent) => {
        const key = getGetEventAttachmentsMetadataQueryKey(parent.eventId);
        const list = cache.getQueryData<AttachmentResponse[]>(key);
        if (list)
          cache.setQueryData(
            key,
            list.filter((item) => item.id !== attachmentId),
          );

        clearQueryEntries(cache, getGetAttachmentMetadataQueryKey(attachmentId));

        return refresh(parent.eventId);
      },
    },
  });

  return { create, patch, replace, remove };
}

export function useAttachmentDownload() {
  return useMutation({
    mutation: ({
      attachmentId,
      disposition,
      signal,
    }: {
      attachmentId: number;
      disposition: "attachment" | "inline";
      signal: AbortSignal;
    }) => downloadAttachment(attachmentId, disposition, { signal }),
  });
}
