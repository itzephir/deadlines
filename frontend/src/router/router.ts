import { createRouter, createWebHistory } from "vue-router";

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: "/organizations",
      name: "Organizations",
      component: () => import("../views/OrganizationView.vue"),
    },
    {
      path: "/threads",
      name: "Threads",
      component: () => import("../views/ThreadsView.vue"),
    },
    {
      path: "/events",
      name: "Events",
      component: () => import("../views/EventsView.vue"),
    },
    {
      path: "/invitations",
      name: "Invitations",
      component: () => import("../views/InvitationsView.vue"),
    },
    {
      path: "/auth",
      name: "Auth",
      component: () => import("../views/AuthView.vue"),
    },
    {
      path: "/auth/otp",
      name: "OTP",
      component: () => import("../views/OtpView.vue"),
    },
    {
      path: "/event",
      name: "Event",
      component: () => import("../views/EventView.vue"),
    },
    {
      path: "/profile",
      name: "Profile",
      component: () => import("../views/ProfileView.vue"),
    },
    {
      path: "/:catchAll(.*)",
      redirect: "/organizations",
    },
  ],
});

export default router;
