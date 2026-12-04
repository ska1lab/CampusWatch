<script setup lang="ts">
import { ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { AlertCircleIcon, ArrowLeftIcon, LogInIcon, ShieldCheckIcon } from '@lucide/vue'
import { DEMO_PASSWORD, MOCK_ACCOUNT_PRESETS, type MockAccountPreset } from '@/api/auth'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { Field, FieldDescription, FieldError, FieldGroup, FieldLabel } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { Separator } from '@/components/ui/separator'
import { Spinner } from '@/components/ui/spinner'
import { useAuthStore } from '@/stores/auth'

const authStore = useAuthStore()
const router = useRouter()

const loginInput = ref('admin.all')
const passwordInput = ref(DEMO_PASSWORD)
const loginError = ref<string | null>(null)
const passwordError = ref<string | null>(null)
const submitError = ref<string | null>(null)

function applyPreset(preset: MockAccountPreset) {
  loginInput.value = preset.login
  passwordInput.value = DEMO_PASSWORD
  loginError.value = null
  passwordError.value = null
  submitError.value = null
}

async function handleSubmit() {
  loginError.value = loginInput.value.trim() ? null : '请输入模拟账号登录名'
  passwordError.value = passwordInput.value ? null : '请输入密码'
  submitError.value = null

  if (loginError.value || passwordError.value) {
    return
  }

  try {
    await authStore.login({
      login: loginInput.value.trim(),
      password: passwordInput.value,
    })
    await router.push('/')
  } catch (error) {
    submitError.value =
      error instanceof Error ? error.message : '登录失败，请确认账号密码及后端服务状态'
  }
}
</script>

<template>
  <div class="flex min-h-screen items-center justify-center bg-background p-4 text-foreground">
    <div class="flex w-full max-w-lg flex-col gap-4">
      <div class="flex items-center justify-between">
        <div class="flex items-center gap-2.5">
          <div
            class="flex size-9 items-center justify-center rounded-lg bg-primary text-primary-foreground"
          >
            <ShieldCheckIcon class="size-5" />
          </div>
          <div class="flex flex-col">
            <span class="text-sm font-semibold">CampusWatch</span>
            <span class="text-xs text-muted-foreground">Web 值班管理控制台</span>
          </div>
        </div>

        <Button as-child variant="ghost" size="sm">
          <RouterLink to="/">
            <ArrowLeftIcon data-icon="inline-start" />
            返回总览
          </RouterLink>
        </Button>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>模拟账号登录</CardTitle>
          <CardDescription>
            签发后端可撤销不透明 Bearer 会话（<code>POST /api/v1/auth/sessions</code>）。
          </CardDescription>
        </CardHeader>

        <CardContent class="flex flex-col gap-5">
          <Alert v-if="submitError" variant="destructive">
            <AlertCircleIcon />
            <AlertTitle>登录未通过</AlertTitle>
            <AlertDescription>{{ submitError }}</AlertDescription>
          </Alert>

          <form class="flex flex-col gap-4" @submit.prevent="handleSubmit">
            <FieldGroup>
              <Field :data-invalid="Boolean(loginError) || undefined">
                <FieldLabel for="login-account">登录名</FieldLabel>
                <Input
                  id="login-account"
                  v-model="loginInput"
                  autocomplete="username"
                  placeholder="例如 admin.all / admin.east"
                  :aria-invalid="Boolean(loginError) || undefined"
                />
                <FieldError v-if="loginError">{{ loginError }}</FieldError>
              </Field>

              <Field :data-invalid="Boolean(passwordError) || undefined">
                <FieldLabel for="login-password">密码</FieldLabel>
                <Input
                  id="login-password"
                  v-model="passwordInput"
                  type="password"
                  autocomplete="current-password"
                  placeholder="请输入演示密码"
                  :aria-invalid="Boolean(passwordError) || undefined"
                />
                <FieldDescription>
                  本地预置模拟账号统一演示密码为 <code>{{ DEMO_PASSWORD }}</code>。
                </FieldDescription>
                <FieldError v-if="passwordError">{{ passwordError }}</FieldError>
              </Field>
            </FieldGroup>

            <Button type="submit" :disabled="authStore.loading">
              <Spinner v-if="authStore.loading" data-icon="inline-start" />
              <LogInIcon v-else data-icon="inline-start" />
              {{ authStore.loading ? '正在登录...' : '登录工作台' }}
            </Button>
          </form>

          <Separator />

          <div class="flex flex-col gap-2.5">
            <span class="text-xs font-medium text-muted-foreground">快速填入预置模拟账号</span>
            <div class="flex flex-col gap-2">
              <Button
                v-for="preset in MOCK_ACCOUNT_PRESETS"
                :key="preset.login"
                type="button"
                variant="outline"
                size="sm"
                class="h-auto justify-between py-2 text-left"
                @click="applyPreset(preset)"
              >
                <span class="flex flex-col items-start gap-0.5">
                  <span class="font-medium">{{ preset.label }}</span>
                  <span class="font-mono text-xs text-muted-foreground">{{ preset.login }}</span>
                </span>
                <Badge variant="secondary">{{ preset.scopeHint }}</Badge>
              </Button>
            </div>
          </div>
        </CardContent>

        <CardFooter class="text-xs text-muted-foreground">
          令牌仅通过 Authorization: Bearer 头传递，服务端只持久化 SHA-256 摘要。
        </CardFooter>
      </Card>
    </div>
  </div>
</template>
