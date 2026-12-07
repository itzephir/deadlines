import type { EventModel } from "@/api/adapters/event";
import { EVENT_PRESENTATIONS } from "@/domain/events";
import type { EventDisplayState } from "@/types/state";

export const computeEventState = (event: Pick<EventModel, "due" | "isCompleted" | "kind">): EventDisplayState => {
  return EVENT_PRESENTATIONS[event.kind].state(event, Date.now());
};
