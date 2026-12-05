<script setup lang="ts">
import { computed, onMounted, ref, type Component } from 'vue'
import { RouterLink, RouterView, useRoute, useRouter } from 'vue-router'
import {
  ActivityIcon,
  BellRingIcon,
  BookOpenIcon,
  BotIcon,
  ClipboardCheckIcon,
  ClipboardListIcon,
  LogInIcon,
  LogOutIcon,
  MenuIcon,
  MessageSquareQuoteIcon,
  Settings2Icon,
  ShieldCheckIcon,
  XIcon,
} from '@lucide/vue'
import { Avatar, AvatarFallback } from '@/components/ui/avatar'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectLabel,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Separator } from '@/components/ui/separator'
import { cn } from '@/lib/utils'
import { ALL_CAMPUSES_SCOPE, useAuthStore } from '@/stores/auth'

interface NavItem {
  name: string
  to: string
  label: string
  icon: Component
}

const navItems: NavItem[] = [
  {
    name: 'overview',
    to: '/',
    label: 'System Overview',
    icon: ActivityIcon,
  },
  {
    name: 'notices',
    to: '/notices',
    label: '预警与通知',
    icon: BellRingIcon,
  },
  {
    name: 'incidents',
    to: '/incidents',
    label: '事件受理与定级',
    icon: ClipboardListIcon,
  },
  {
    name: 'assistant',
    to: '/assistant',
    label: '智能草案与派发',
    icon: BotIcon,
  },
  {
    name: 'closure',
    to: '/closure',
    label: '验收与人工结案',
    icon: ClipboardCheckIcon,
  },
  {
    name: 'knowledge',
    to: '/knowledge',
    label: '公开知识库',
    icon: BookOpenIcon,
  },
  {
    name: 'qa',
    to: '/qa',
    label: '可追溯问答',
    icon: MessageSquareQuoteIcon,
  },
  {
    name: 'environment',
    to: '/environment',
    label: 'Environment',
    icon: Settings2Icon,
  },
]

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const mobileMenuOpen = ref(false)

const pageTitle = computed(() => {
  const title = route.meta.title
  return typeof title === 'string' ? title : 'System Overview'
})

const userInitials = computed(() => {
  const name = authStore.actor?.displayName || authStore.actor?.login || 'CW'
  return name.slice(0, 2).toUpperCase()
})

function closeMobileMenu() {
  mobileMenuOpen.value = false
}

function handleCampusChange(value: unknown) {
  if (typeof value === 'string') {
    authStore.selectCampus(value)
  }
}

async function handleSignOut() {
  await authStore.logout()
  await router.push('/login')
}

onMounted(() => {
  if (!authStore.initialized) {
    void authStore.hydrateSession()
  }
})
</script>

<template>
  <div class="flex min-h-screen bg-background text-foreground">
    <aside
      class="hidden w-64 shrink-0 flex-col border-r border-sidebar-border bg-sidebar text-sidebar-foreground md:flex"
    >
      <div class="flex h-14 items-center gap-2.5 px-4">
        <div
          class="flex size-8 items-center justify-center rounded-lg bg-sidebar-primary text-sidebar-primary-foreground"
        >
          <ShieldCheckIcon class="size-4" />
        </div>
        <div class="flex min-w-0 flex-col">
          <span class="truncate text-sm font-semibold">CampusWatch</span>
          <span class="truncate text-xs text-muted-foreground">Web Console</span>
        </div>
      </div>

      <Separator />

      <nav aria-label="Primary Navigation" class="flex flex-1 flex-col gap-1 p-3">
        <RouterLink
          v-for="item in navItems"
          :key="item.name"
          :to="item.to"
          :class="
            cn(
              'flex items-center gap-2.5 rounded-lg px-3 py-2 text-sm font-medium transition-colors',
              route.name === item.name
                ? 'bg-sidebar-accent text-sidebar-accent-foreground'
                : 'text-muted-foreground hover:bg-sidebar-accent/60 hover:text-sidebar-accent-foreground',
            )
          "
        >
          <component :is="item.icon" class="size-4 shrink-0" />
          <span class="truncate">{{ item.label }}</span>
        </RouterLink>
      </nav>

      <Separator />

      <div class="flex flex-col gap-2 p-3">
        <div v-if="authStore.isAuthenticated && authStore.actor" class="flex items-center gap-2.5">
          <Avatar size="sm">
            <AvatarFallback>{{ userInitials }}</AvatarFallback>
          </Avatar>
          <div class="flex min-w-0 flex-1 flex-col">
            <span class="truncate text-xs font-medium">{{ authStore.actor.displayName }}</span>
            <span class="truncate font-mono text-xs text-muted-foreground">
              {{ authStore.actor.login }}
            </span>
          </div>
        </div>
        <Button v-else as-child variant="outline" size="sm">
          <RouterLink to="/login">
            <LogInIcon data-icon="inline-start" />
            模拟账号登录
          </RouterLink>
        </Button>
      </div>
    </aside>

    <div class="flex min-w-0 flex-1 flex-col">
      <header class="flex h-14 items-center justify-between gap-4 border-b px-4 md:px-6">
        <div class="flex min-w-0 items-center gap-3">
          <Button
            variant="ghost"
            size="icon-sm"
            class="md:hidden"
            :aria-label="mobileMenuOpen ? 'Close navigation' : 'Open navigation'"
            @click="mobileMenuOpen = !mobileMenuOpen"
          >
            <XIcon v-if="mobileMenuOpen" />
            <MenuIcon v-else />
          </Button>
          <h1 class="truncate text-base font-semibold">{{ pageTitle }}</h1>
        </div>

        <div class="flex items-center gap-2">
          <Select
            v-if="authStore.isDutyAdmin && authStore.availableCampuses.length > 0"
            :model-value="authStore.selectedCampusId"
            @update:model-value="handleCampusChange"
          >
            <SelectTrigger aria-label="顶部校区范围筛选" size="sm" class="w-44">
              <SelectValue placeholder="授权校区" />
            </SelectTrigger>
            <SelectContent>
              <SelectGroup>
                <SelectLabel>已授权校区</SelectLabel>
                <SelectItem
                  v-if="authStore.availableCampuses.length > 1"
                  :value="ALL_CAMPUSES_SCOPE"
                >
                  全部授权校区（{{ authStore.availableCampuses.length }}）
                </SelectItem>
                <SelectItem
                  v-for="campus in authStore.availableCampuses"
                  :key="campus.id"
                  :value="campus.id"
                >
                  {{ campus.name }}（{{ campus.code }}）
                </SelectItem>
              </SelectGroup>
            </SelectContent>
          </Select>

          <Button
            v-if="authStore.isAuthenticated"
            variant="outline"
            size="sm"
            :disabled="authStore.loading"
            @click="handleSignOut"
          >
            <LogOutIcon data-icon="inline-start" />
            退出
          </Button>
          <Button v-else as-child variant="outline" size="sm">
            <RouterLink to="/login">
              <LogInIcon data-icon="inline-start" />
              登录
            </RouterLink>
          </Button>

          <Badge variant="outline">v1</Badge>
        </div>
      </header>

      <nav
        v-if="mobileMenuOpen"
        aria-label="Mobile Navigation"
        class="flex flex-col gap-1 border-b bg-sidebar p-3 text-sidebar-foreground md:hidden"
      >
        <RouterLink
          v-for="item in navItems"
          :key="item.name"
          :to="item.to"
          :class="
            cn(
              'flex items-center gap-2.5 rounded-lg px-3 py-2 text-sm font-medium transition-colors',
              route.name === item.name
                ? 'bg-sidebar-accent text-sidebar-accent-foreground'
                : 'text-muted-foreground hover:bg-sidebar-accent/60 hover:text-sidebar-accent-foreground',
            )
          "
          @click="closeMobileMenu"
        >
          <component :is="item.icon" class="size-4 shrink-0" />
          <span class="truncate">{{ item.label }}</span>
        </RouterLink>
      </nav>

      <main class="flex-1 p-4 md:p-6">
        <RouterView />
      </main>
    </div>
  </div>
</template>
