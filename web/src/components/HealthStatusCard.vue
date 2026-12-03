<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { AlertCircleIcon, DatabaseIcon, RefreshCwIcon, ServerIcon } from '@lucide/vue'
import { fetchHealth, getApiBaseUrl, type HealthResponse } from '@/api/health'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge, type BadgeVariants } from '@/components/ui/badge'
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
import { Separator } from '@/components/ui/separator'
import { Spinner } from '@/components/ui/spinner'

const health = ref<HealthResponse | null>(null)
const loading = ref(false)
const errorMessage = ref<string | null>(null)
const apiBaseUrl = getApiBaseUrl()

const statusLabel = computed(() => {
  if (loading.value) {
    return 'CHECKING'
  }
  return health.value?.status ?? 'OFFLINE'
})

const statusBadgeVariant = computed<BadgeVariants['variant']>(() => {
  if (loading.value) {
    return 'secondary'
  }
  if (!health.value) {
    return 'destructive'
  }
  return health.value.status === 'UP' ? 'default' : 'secondary'
})

const databaseBadgeVariant = computed<BadgeVariants['variant']>(() => {
  if (!health.value) {
    return 'outline'
  }
  return health.value.database === 'UP' ? 'secondary' : 'destructive'
})

async function loadHealth() {
  loading.value = true
  errorMessage.value = null
  try {
    health.value = await fetchHealth(apiBaseUrl)
  } catch (err) {
    health.value = null
    errorMessage.value = err instanceof Error ? err.message : 'Unable to reach backend'
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void loadHealth()
})
</script>

<template>
  <Card class="w-full max-w-xl">
    <CardHeader>
      <CardTitle>Backend Health</CardTitle>
      <CardDescription>
        Endpoint: <code class="font-mono text-xs">{{ apiBaseUrl }}/api/v1/health</code>
      </CardDescription>
      <CardAction>
        <Badge :variant="statusBadgeVariant">
          {{ statusLabel }}
        </Badge>
      </CardAction>
    </CardHeader>

    <CardContent class="flex flex-col gap-4">
      <dl v-if="health" class="flex flex-col gap-3 text-sm">
        <div class="flex items-center justify-between gap-4">
          <dt class="flex items-center gap-2 text-muted-foreground">
            <ServerIcon class="size-4 shrink-0" />
            <span>Service</span>
          </dt>
          <dd class="font-medium">{{ health.service }}</dd>
        </div>

        <Separator />

        <div class="flex items-center justify-between gap-4">
          <dt class="flex items-center gap-2 text-muted-foreground">
            <DatabaseIcon class="size-4 shrink-0" />
            <span>Database</span>
          </dt>
          <dd>
            <Badge :variant="databaseBadgeVariant">{{ health.database }}</Badge>
          </dd>
        </div>

        <Separator />

        <div class="flex items-center justify-between gap-4">
          <dt class="text-muted-foreground">Timestamp (UTC)</dt>
          <dd class="font-mono text-xs font-medium">{{ health.timestamp }}</dd>
        </div>
      </dl>

      <Alert v-else-if="errorMessage" variant="destructive">
        <AlertCircleIcon />
        <AlertTitle>Backend Unreachable</AlertTitle>
        <AlertDescription>{{ errorMessage }}</AlertDescription>
      </Alert>
    </CardContent>

    <CardFooter class="justify-end">
      <Button :disabled="loading" @click="loadHealth">
        <Spinner v-if="loading" data-icon="inline-start" />
        <RefreshCwIcon v-else data-icon="inline-start" />
        {{ loading ? 'Checking...' : 'Refresh Status' }}
      </Button>
    </CardFooter>
  </Card>
</template>
