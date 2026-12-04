import type { EventModel } from "@/api/adapters/event";
import type { EventDisplayState } from "@/types/state";

export type EventKind = EventModel["kind"];
type EventDisplayStateInput = Pick<EventModel, "due" | "isCompleted">;

interface EventPresentation {
  nameKey: string;
  descriptionKey: string;
  dateLabelKey: string;
  dueLabelKey: string;
  supportsCompletion: boolean;
  completionPatch: (completed: boolean) => boolean | undefined;
  state: (event: EventDisplayStateInput, now: number) => EventDisplayState;
}

export const EVENT_PRESENTATIONS = {
  DEADLINE: {
    nameKey: "scopes.event.kind.DEADLINE",
    descriptionKey: "scopes.event.kind-description.DEADLINE",
    dateLabelKey: "scopes.common.form-labels.due-date",
    dueLabelKey: "scopes.common.due",
    supportsCompletion: true,
    completionPatch: (completed) => completed,
    state: (event, now) => {
      if (event.isCompleted) return "completed";
      return now > event.due ? "overdue" : "open";
    },
  },
  ALERT: {
    nameKey: "scopes.event.kind.ALERT",
    descriptionKey: "scopes.event.kind-description.ALERT",
    dateLabelKey: "scopes.event.alert-date",
    dueLabelKey: "scopes.event.alert-date",
    supportsCompletion: true,
    completionPatch: (completed) => completed,
    state: (event, now) => {
      if (event.isCompleted) return "completed";
      return now >= event.due ? "occurred" : "upcoming";
    },
  },
} satisfies Record<EventKind, EventPresentation>;
