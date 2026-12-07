<script setup lang="ts">
import { Cog, UserFriends } from "@vicons/fa";
import { NButton } from "naive-ui";
import { useI18n } from "vue-i18n";
import type { ThreadWithRoleModel } from "@/api/adapters/thread";
import type { ThreadStats } from "@/api/generated/models";
import { hasAnyEditPermission } from "@/utils/permissions";
import EntityCard from "../common/EntityCard.vue";
import RoleTag from "../common/RoleTag.vue";
import ScopeHierarchy from "../common/ScopeHierarchy.vue";

const { t } = useI18n();

const props = defineProps<{
  entity: ThreadWithRoleModel;
}>();
const emit = defineEmits<{
  edit: [id: number];
}>();

const calculateCompletionPercentage = (stats: ThreadStats): number => {
  if (stats.events === 0) return 0;
  return Math.round((stats.completedEvents / stats.events) * 100)
}
</script>

<template>
  <entity-card>
    <template #header>
      <div class="flex min-w-0 w-full justify-between items-center">
        <div class="flex min-w-0 flex-1 items-center space-x-3">
          <h3 class="min-w-0 flex-1 overflow-x-auto whitespace-nowrap">{{ entity.title }}</h3>
          <role-tag class="shrink-0" scope-type="thread" :scope-role="entity.role" />
        </div>
        <div class="flex shrink-0 space-x-3 ml-4">
          <n-button
            role="button"
            v-if="hasAnyEditPermission({ ...entity.permissions })"
            @click.stop="emit('edit', entity.id)"
            text
          >
            <template #icon>
              <icon class="">
                <Cog/>
              </icon>
            </template>
          </n-button>
        </div>
      </div>
      <ScopeHierarchy
        class="col-start-2"
        :scope-id="entity.id"
      />
    </template>
     <template #body>
      <div class="width-full progress-bar mt-3 description">
        <div class="flex justify-between">
          <div>{{ t("scopes.thread.x-of-total-events-done", {
            done: entity.stats.completedEvents,
            total: entity.stats.events
          }) }}</div>
          <div>
            {{ calculateCompletionPercentage(entity.stats) }} %
          </div>
        </div>
        <!-- TODO: Use naive-ui colors -->
        <div class="w-full bg-blue-200 h-2 rounded-xl my-2 overflow-hidden">
          <div
            :style="{ width: `${calculateCompletionPercentage(entity.stats)}%` }"
            class="bg-blue-500 r-100 h-full transition-[width] ease-out duration-200"
          ></div>
        </div>
      </div>
    </template>
    <template #footer>
      <div class="flex items-center">
        <icon class="mr-2" size="16">
          <UserFriends />
        </icon>
        {{ entity.stats.assignees }} {{ t('scopes.common.assignees').toLowerCase() }}
      </div>
    </template>
  </entity-card>
</template>
