<script setup lang="ts">
import { computed, ref, type Component } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'
import {
  ActivityIcon,
  MenuIcon,
  Settings2Icon,
  ShieldCheckIcon,
  XIcon,
} from '@lucide/vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Separator } from '@/components/ui/separator'
import { cn } from '@/lib/utils'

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
    name: 'environment',
    to: '/environment',
    label: 'Environment',
    icon: Settings2Icon,
  },
]

const route = useRoute()
const mobileMenuOpen = ref(false)

const pageTitle = computed(() => {
  const title = route.meta.title
  return typeof title === 'string' ? title : 'System Overview'
})

function closeMobileMenu() {
  mobileMenuOpen.value = false
}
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
    </aside>

    <div class="flex min-w-0 flex-1 flex-col">
      <header class="flex h-14 items-center justify-between gap-4 border-b px-4 md:px-6">
        <div class="flex items-center gap-3">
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

        <Badge variant="outline">v1</Badge>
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
