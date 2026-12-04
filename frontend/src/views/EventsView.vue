<script setup lang="ts">
import { computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import type { EventModel } from "@/api/adapters/event";
import PageLayout from "@/components/home/common/PageLayout.vue";
import CreateEventDialog from "@/components/home/events/CreateEventDialog.vue";
import EditEventDialog from "@/components/home/events/EditEventDialog.vue";
import EventCard from "@/components/home/events/EventCard.vue";
import { useThreadEvents, useUserAssignedEvents } from "@/composables/events/useEvents";
import { useCurrentScopeStore } from "@/stores/CurrentScopeStore";
import { parsePositiveRouteId } from "@/utils/route";

const route = useRoute();
const router = useRouter();
const scope = useCurrentScopeStore();

const threadId = computed(() => parsePositiveRouteId(route.query.thrId) ?? 0);
const showAssigned = computed(() => route.query.thrId === undefined);
const assigned = useUserAssignedEvents(showAssigned);
const scopedEvents = useThreadEvents(threadId);
const events = computed(() => showAssigned.value ? assigned : scopedEvents);

const showCreateEventButton = computed(() =>
  scope.thread?.id === threadId.value && scope.thread.permissions.createEvents,
);

const onCardClick = (event: EventModel) => {
  router.push({ path: "/event", query: { evtId: event.id } });
};
</script>

<template>
  <page-layout
    @card-clicked="onCardClick"
    :entity-card-component="EventCard"
    :edit-dialog-component="EditEventDialog"
    :create-dialog-component="CreateEventDialog"
    :items="events.items.value" :loading="events.isLoading.value" :error="events.error.value"
    :has-more="events.hasNextPage.value" :load-more="events.loadMore" :retry="events.retry"
    :show-create-button="showCreateEventButton"
    scope-type="event"
  />
</template>
