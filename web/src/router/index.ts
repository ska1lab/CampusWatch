import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import AppLayout from '@/layouts/AppLayout.vue'

export const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/LoginView.vue'),
    meta: { title: 'Sign In' },
  },
  {
    path: '/',
    component: AppLayout,
    children: [
      {
        path: '',
        name: 'overview',
        component: () => import('@/views/OverviewView.vue'),
        meta: { title: 'System Overview' },
      },
      {
        path: 'notices',
        name: 'notices',
        component: () => import('@/views/NoticesView.vue'),
        meta: { title: '预警与通知' },
      },
      {
        path: 'incidents',
        name: 'incidents',
        component: () => import('@/views/IncidentsView.vue'),
        meta: { title: '事件受理与定级' },
      },
      {
        path: 'assistant',
        name: 'assistant',
        component: () => import('@/views/AssistantDispatchView.vue'),
        meta: { title: '智能草案与任务派发' },
      },
      {
        path: 'closure',
        name: 'closure',
        component: () => import('@/views/ClosureAndReviewView.vue'),
        meta: { title: '任务验收与人工结案' },
      },
      {
        path: 'knowledge',
        name: 'knowledge',
        component: () => import('@/views/KnowledgeView.vue'),
        meta: { title: '公开知识库' },
      },
      {
        path: 'qa',
        name: 'qa',
        component: () => import('@/views/QaView.vue'),
        meta: { title: '可追溯制度问答' },
      },
      {
        path: 'environment',
        name: 'environment',
        component: () => import('@/views/EnvironmentView.vue'),
        meta: { title: 'Environment' },
      },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/',
  },
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
})

export default router
