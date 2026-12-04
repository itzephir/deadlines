<script setup lang="ts">
import { CircleHelp } from "@lucide/vue";
import { ArrowLeft, ArrowRight } from "@vicons/fa";
import { type FormInst, type FormRules, NButton, NForm, NFormItem, NIcon, NInput, NRadioButton, NRadioGroup, NTooltip } from "naive-ui";
import { computed, ref } from "vue";
import { useI18n } from "vue-i18n";
import { useRoute } from "vue-router";
import { toCreateEventRequest } from "@/api/adapters/event";
import EntityCreationDialogLayout from "@/components/home/common/dialogs/EntityCreationDialogLayout.vue";
import DynamicUserInvitationInput from "@/components/home/common/forms/DynamicUserInvitationInput.vue";
import Step from "@/components/home/common/stepper/Step.vue";
import { useEventMutations } from "@/composables/events/useEventMutations";
import { useEntityCreate } from "@/composables/shared/useEntityCreate";
import { DEFAULT_EVENT_INVITATION_ROLE } from "@/constants/defaults";
import { MIN_EVENT_DURATION_MS } from "@/constants/forms";
import { HOUR_MS, MINUTE_MS } from "@/constants/time";
import { EVENT_PRESENTATIONS, type EventKind } from "@/domain/events";
import { tFormError } from "@/locales/utils";
import emitter from "@/plugins/emitter";
import { useCurrentScopeStore } from "@/stores/CurrentScopeStore";
import { useLocalizationStore } from "@/stores/LocalizationStore";
import { parsePositiveRouteId } from "@/utils/route";
import EventDatePicker from "./EventDatePicker.vue";

const route = useRoute();
const { t } = useI18n();
const currentScopeStore = useCurrentScopeStore();
const localizationStore = useLocalizationStore();

const thrId = currentScopeStore.thread?.id ?? parsePositiveRouteId(route.query.thrId) ?? 0;
if (!thrId) {
  emitter.emit("closeCreateEntityDialog");
}

type EventFormModel = {
  kind: EventKind;
  title: string;
  description: string;
  due: number | null;
}

const formRef = ref<FormInst | null>(null);
const extraFormRules: FormRules = {
  due: [
    { required: true, type: "number", renderMessage: () => tFormError(t, "due-date"), trigger: ["input", "blur"] },
    {
      validator: (_, value: number | null) => value !== null && value >= Date.now() + MIN_EVENT_DURATION_MS,
      renderMessage: () => t("scopes.event.date-picker.minimum", { minutes: MIN_EVENT_DURATION_MS / 60000 }),
      trigger: ["change", "blur"],
    },
  ],
};

const { create } = useEventMutations(thrId);
const { formModel, formRules, invitationFormModel, validateFormData, handleCreation } = useEntityCreate<EventFormModel>({
  formRef,
  initialFormModel: { kind: "DEADLINE", title: "", description: "", due: Math.ceil((Date.now() + HOUR_MS) / MINUTE_MS) * MINUTE_MS },
  extraFormRules,
  isLoading: create.isLoading,
  create: (model, invitations) => {
    if (model.due === null) throw new TypeError("An event requires a due date");

    return create.mutateAsync({
      threadId: thrId,
      createEventRequest: toCreateEventRequest({ ...model, due: model.due, invitations }),
    });
  },
  entityName: (): string => t(EVENT_PRESENTATIONS[formModel.value.kind].nameKey),
});
const presentation = computed(() => EVENT_PRESENTATIONS[formModel.value.kind]);
const entityName = computed(() => t(presentation.value.nameKey));
</script>

<template>
  <EntityCreationDialogLayout scope-type="event" :entity-name="entityName">
    <Step :title="t('scopes.common.form-sections.details')" :value="1" v-slot="{ nextStep }">
      <div class="
        overflow-y-auto
        landscape-mobile:max-h-[65vh]
      ">
        <n-form ref="formRef" :model="formModel" :rules="formRules">
          <n-form-item path="kind">
            <template #label>
              <span class="flex items-center gap-2">
                {{ t('scopes.event.entry-type') }}
              <n-tooltip trigger="hover">
                <template #trigger>
                  <button type="button" class="description shrink-0" :aria-label="t(presentation.descriptionKey)">
                    <CircleHelp :size="18" />
                  </button>
                </template>
                {{ t(presentation.descriptionKey) }}
              </n-tooltip>
              </span>
            </template>
            <n-radio-group v-model:value="formModel.kind" name="entry-kind" class="flex! w-full!">
              <n-radio-button value="DEADLINE" class="flex-1! text-center!">{{ t('scopes.event.kind.DEADLINE') }}</n-radio-button>
              <n-radio-button value="ALERT" class="flex-1! text-center!">{{ t('scopes.event.kind.ALERT') }}</n-radio-button>
            </n-radio-group>
          </n-form-item>
          <n-form-item :label="t('scopes.common.form-labels.title')" path="title">
            <n-input v-model:value="formModel.title" />
          </n-form-item>
          <n-form-item :label="t('scopes.common.form-labels.description')" path="description">
            <n-input v-model:value="formModel.description" type="textarea" />
          </n-form-item>
          <div class="flex justify-center">
            <n-form-item :label="t(presentation.dateLabelKey)" path="due">
              <event-date-picker
                v-model:value="formModel.due"
                :time-zone="localizationStore.timeZone"
              />
            </n-form-item>
          </div>
        </n-form>
        <div class="
          flex flex-1 justify-end
          landscape-mobile:ml-4 landscape-mobile:items-end
        ">
          <n-button role="button" @click="() => validateFormData(nextStep!)">
            <template #icon>
              <n-icon>
                <ArrowRight />
              </n-icon>
            </template>
          </n-button>
        </div>
      </div>
    </Step>
    <Step :title="t('scopes.common.form-sections.invitations')" :value="2" v-slot="{ prevStep }">
      <n-form ref="invitationFormRef" :model="invitationFormModel">
        <n-form-item :label="t('scopes.common.form-labels.invitations')" path="username">
          <DynamicUserInvitationInput
            v-model="invitationFormModel"
            :default-role="DEFAULT_EVENT_INVITATION_ROLE"
            :placeholder="t('scopes.event.no-assignees')"
            :organization-id="currentScopeStore.organization?.id ?? 0"
          />
        </n-form-item>
      </n-form>
      <div class="flex flex-1 justify-between">
        <n-button role="button" @click="prevStep">
          <n-icon>
            <ArrowLeft />
          </n-icon>
        </n-button>
        <n-button
          role="button"
          @click="handleCreation"
          type="info"
          :loading="create.isLoading.value"
          :disabled="create.isLoading.value"
        >
          {{ t("actions.create") }}
        </n-button>
      </div>
    </Step>
  </EntityCreationDialogLayout>
</template>
