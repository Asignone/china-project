import { createRouter, createWebHistory } from 'vue-router'

import { setupGuards } from '@/router/guard'
import { routes } from '@/router/routes'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
  scrollBehavior: () => ({ top: 0 }),
})

setupGuards(router)

export default router
