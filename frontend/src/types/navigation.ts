import type { Component } from "vue";

export type MainSection = "organizations" | "threads" | "events" | "invitations";

export type NavigationButtonConfig = {
  section: MainSection;
  icon: Component;
};
