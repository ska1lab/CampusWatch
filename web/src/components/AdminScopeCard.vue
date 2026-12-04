<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import {
  AlertCircleIcon,
  Building2Icon,
  LogInIcon,
  LogOutIcon,
  ShieldCheckIcon,
} from '@lucide/vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardAction,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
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
import { ALL_CAMPUSES_SCOPE, useAuthStore } from '@/stores/auth'

const authStore = useAuthStore()
const router = useRouter()

const roleLabel = computed(() => {
  switch (authStore.actor?.role) {
    case 'DUTY_ADMIN':
      return '值班管理员'
    case 'STUDENT_STAFF':
      return '师生用户'
    case 'RESPONDER':
      return '处置人员'
    default:
      return '未登录'
  }
})

const scopeSummary = computed(() => {
  if (!authStore.isDutyAdmin) {
    return '无管理校区授权'
  }
  if (authStore.activeCampus) {
    return `${authStore.activeCampus.name}（${authStore.activeCampus.code}）`
  }
  return `全部已授权校区（共 ${authStore.availableCampuses.length} 个）`
})

function handleCampusChange(value: unknown) {
  if (typeof value === 'string') {
    authStore.selectCampus(value)
  }
}

async function handleSignOut() {
  await authStore.logout()
  await router.push('/login')
}
</script>

<template>
  <Card>
    <CardHeader>
      <CardTitle class="flex items-center gap-2">
        <ShieldCheckIcon class="size-4 text-muted-foreground" />
        <span>当前身份与属地权限</span>
      </CardTitle>
      <CardDescription>
        由后端可撤销不透明 Bearer 会话实时校验角色与管理员校区授权范围。
      </CardDescription>
      <CardAction>
        <Badge :variant="authStore.isAuthenticated ? 'default' : 'outline'">
          {{ roleLabel }}
        </Badge>
      </CardAction>
    </CardHeader>

    <CardContent class="flex flex-col gap-4">
      <Alert v-if="authStore.authError" variant="destructive">
        <AlertCircleIcon />
        <AlertTitle>会话状态提示</AlertTitle>
        <AlertDescription>{{ authStore.authError }}</AlertDescription>
      </Alert>

      <div
        v-if="!authStore.isAuthenticated"
        class="flex flex-col gap-3 rounded-lg border border-dashed p-4"
      >
        <p class="text-sm text-muted-foreground">
          尚未登录模拟账号。请使用双校区管理员（<code>admin.all</code>）或单校区管理员（<code>admin.east</code>
          / <code>admin.west</code>）登录验证属地权限范围。
        </p>
        <div>
          <Button as-child size="sm">
            <RouterLink to="/login">
              <LogInIcon data-icon="inline-start" />
              前往模拟账号登录
            </RouterLink>
          </Button>
        </div>
      </div>

      <template v-else-if="authStore.actor && !authStore.isDutyAdmin">
        <Alert variant="destructive">
          <AlertCircleIcon />
          <AlertTitle>Web 管理工作台仅限值班管理员访问</AlertTitle>
          <AlertDescription>
            当前账号 <strong>{{ authStore.actor.displayName }}</strong>（{{ roleLabel }}）属于移动端业务角色，无法管理校区资源。请切换管理员账号，或在移动端进入以下可用入口：
          </AlertDescription>
        </Alert>

        <div class="flex flex-wrap gap-2">
          <Badge
            v-for="entry in authStore.actor.entries"
            :key="entry.code"
            variant="secondary"
          >
            {{ entry.label }}（{{ entry.platform }}）
          </Badge>
        </div>
      </template>

      <template v-else-if="authStore.actor">
        <dl class="grid grid-cols-1 gap-3 text-sm sm:grid-cols-3">
          <div class="flex flex-col gap-1 rounded-lg border p-3">
            <dt class="text-xs text-muted-foreground">当前登录账号</dt>
            <dd class="font-medium">{{ authStore.actor.displayName }}</dd>
            <dd class="font-mono text-xs text-muted-foreground">{{ authStore.actor.login }}</dd>
          </div>

          <div class="flex flex-col gap-1 rounded-lg border p-3">
            <dt class="text-xs text-muted-foreground">当前管理视野</dt>
            <dd class="font-medium">{{ scopeSummary }}</dd>
            <dd class="text-xs text-muted-foreground">
              所属校区：{{ authStore.actor.homeCampus.name }}
            </dd>
          </div>

          <div class="flex flex-col gap-1 rounded-lg border p-3">
            <dt class="text-xs text-muted-foreground">会话到期时间（UTC）</dt>
            <dd class="truncate font-mono text-xs font-medium">
              {{ authStore.actor.sessionExpiresAt }}
            </dd>
          </div>
        </dl>

        <Separator />

        <div class="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <div class="flex flex-col gap-1">
            <span class="flex items-center gap-1.5 text-sm font-medium">
              <Building2Icon class="size-4 text-muted-foreground" />
              <span>已授权管理校区（{{ authStore.availableCampuses.length }}）</span>
            </span>
            <div class="flex flex-wrap gap-2">
              <Badge
                v-for="campus in authStore.availableCampuses"
                :key="campus.id"
                variant="secondary"
              >
                {{ campus.name }}（{{ campus.code }} · {{ campus.timeZone }}）
              </Badge>
            </div>
          </div>

          <Select
            v-if="authStore.availableCampuses.length > 0"
            :model-value="authStore.selectedCampusId"
            @update:model-value="handleCampusChange"
          >
            <SelectTrigger aria-label="切换管理校区视野" class="w-56">
              <SelectValue placeholder="选择管理校区" />
            </SelectTrigger>
            <SelectContent>
              <SelectGroup>
                <SelectLabel>授权校区范围</SelectLabel>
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
        </div>

        <Separator />

        <div class="flex flex-col gap-2">
          <span class="text-xs font-medium text-muted-foreground">当前角色已开放工作台入口</span>
          <div class="flex flex-wrap gap-2">
            <Badge
              v-for="entry in authStore.actor.entries"
              :key="entry.code"
              variant="outline"
            >
              {{ entry.label }}
            </Badge>
          </div>
        </div>
      </template>
    </CardContent>

    <CardFooter v-if="authStore.isAuthenticated" class="justify-end gap-2">
      <Button variant="outline" size="sm" :disabled="authStore.loading" @click="handleSignOut">
        <LogOutIcon data-icon="inline-start" />
        退出登录并撤销令牌
      </Button>
    </CardFooter>
  </Card>
</template>
