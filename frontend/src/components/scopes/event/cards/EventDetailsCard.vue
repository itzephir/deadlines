<script setup lang="ts">
import { Calendar } from "@vicons/fa";
import { NCard, NCollapse, NCollapseItem, NDivider, NIcon, NPagination } from 'naive-ui';
import { computed } from 'vue';
import { useI18n } from 'vue-i18n';
import type { EventModel } from '@/api/adapters/event';
import type { MemberModel } from "@/api/adapters/user";
import ShortLongTimeDisplay from "@/components/home/common/ShortLongTimeDisplay.vue";
import SkeletonGrid from '@/components/home/common/SkeletonGrid.vue';
import UserAvatar from "@/components/home/common/UserAvatar.vue";
import EventHeader from "@/components/home/events/EventHeader.vue";
import { EVENT_PRESENTATIONS } from "@/domain/events";
import { useCurrentScopeStore } from "@/stores/CurrentScopeStore";
import { useLocalizationStore } from "@/stores/LocalizationStore";
import { computeEventState } from "@/utils/state";
import EventStatusButton from "../EventStatusButton.vue";

const props = defineProps<{
  event: EventModel,
  assignees: MemberModel[],
  assigneePage: number,
  assigneePageSize: number,
  assigneeTotalPages: number,
  isLoadingAssignees?: boolean,
  isLoadingStatusChange?: boolean
}>();
const emit = defineEmits<{
  statusChange: [currentStatus: boolean],
  assigneesPageChange: [page: number]
}>();

const { t } = useI18n();

const currentScopeStore = useCurrentScopeStore();
const localizationStore = useLocalizationStore();
const parentTitles = computed(() => {
  return { organization: currentScopeStore.organization?.title, thread: currentScopeStore.thread?.title }
})

const state = computed(() => computeEventState(props.event));
const presentation = computed(() => EVENT_PRESENTATIONS[props.event.kind]);
</script>

<template>
  <n-card class="card">
    <header>
      <EventHeader
        :event="event"
        :parent-titles="parentTitles"
        :icon-size="28"
        header-type="h1"
      />
    </header>
    <n-divider/>
    <div class="w-full grid grid-cols-1 gap-3 sm:gap-0 sm:grid-cols-[1fr_1fr]">
      <div
        class="description flex items-center space-x-2"
        :class="{ 'text-status-error/80 font-bold': state === 'overdue' }"
      >
        <NIcon :size="18">
          <Calendar/>
        </NIcon>
        <span class="flex space-x-1 font-medium">
          <span>{{ t(presentation.dueLabelKey) }}</span>
          <short-long-time-display
            :time="event.due"
            :time-zone="localizationStore.timeZone"
            :long-format="true"
          />
        </span>
      </div>
      <n-collapse>
        <n-collapse-item :title="`${t('scopes.event.assigned-to')} (${event.stats.assignees})`" name="1">
          <div v-if="isLoadingAssignees" class="grid">
            <SkeletonGrid :show="isLoadingAssignees" :count="3" :card-height="32" />
          </div>
          <template v-else>
            <div
              v-for="assignee in assignees"
              :key="assignee.user.id"
            >
              <user-avatar :user="assignee.user"/>
            </div>
          </template>
          <n-pagination
            v-if="assigneeTotalPages > 1"
            class="mt-3"
            :page="assigneePage + 1"
            :page-count="assigneeTotalPages"
            :page-slot="5"
            :simple="assigneePageSize === 2"
            :disabled="isLoadingAssignees"
            @update:page="emit('assigneesPageChange', $event - 1)"
          />
        </n-collapse-item>
      </n-collapse>
    </div>
    <div v-if="event.permissions.update && presentation.supportsCompletion">
      <n-divider/>
      <div class="flex flex-col items-center">
        <EventStatusButton
          @click="emit('statusChange', event.isCompleted)"
          :is-completed="event.isCompleted"
          :is-loading="isLoadingStatusChange"
        />
      </div>
    </div>
  </n-card>
</template>
