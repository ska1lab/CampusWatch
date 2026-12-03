<script lang="ts" setup>
import type { HealthResponse } from '@/api/health'
import { computed, onMounted, ref } from 'vue'
import { fetchHealth, getHealthUrl } from '@/api/health'

defineOptions({
  name: 'Home',
})

definePage({
  type: 'home',
  style: {
    navigationStyle: 'default',
    navigationBarTitleText: 'CampusWatch',
  },
})

const health = ref<HealthResponse | null>(null)
const loading = ref(false)
const errorMessage = ref<string | null>(null)
const healthUrl = getHealthUrl()

const statusLabel = computed(() => {
  if (loading.value)
    return 'CHECKING'
  return health.value?.status ?? 'OFFLINE'
})

const tagType = computed<'success' | 'warning' | 'danger' | 'primary'>(() => {
  if (loading.value)
    return 'primary'
  if (!health.value)
    return 'danger'
  return health.value.status === 'UP' ? 'success' : 'warning'
})

async function loadHealth() {
  loading.value = true
  errorMessage.value = null
  try {
    health.value = await fetchHealth()
  }
  catch (err) {
    health.value = null
    errorMessage.value = err instanceof Error ? err.message : 'Unable to reach backend'
  }
  finally {
    loading.value = false
  }
}

onMounted(() => {
  void loadHealth()
})
</script>

<template>
  <view class="min-h-screen bg-slate-50 px-4 py-5 box-border">
    <wd-card title="CampusWatch" custom-class="!mx-0">
      <template #title>
        <view class="flex items-center justify-between">
          <text class="text-lg font-bold text-slate-900">CampusWatch</text>
          <wd-tag :type="tagType" round>
            {{ statusLabel }}
          </wd-tag>
        </view>
      </template>

      <view class="mb-3 break-all text-xs text-slate-500">
        {{ healthUrl }}
      </view>

      <wd-cell-group v-if="health" border>
        <wd-cell title="Service" :value="health.service" />
        <wd-cell title="Database" :value="health.database" />
        <wd-cell title="Timestamp" :value="health.timestamp" />
      </wd-cell-group>

      <view v-else-if="errorMessage" class="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red-700">
        {{ errorMessage }}
      </view>

      <template #footer>
        <wd-button block type="primary" :loading="loading" @click="loadHealth">
          {{ loading ? 'Checking...' : 'Refresh Status' }}
        </wd-button>
      </template>
    </wd-card>
  </view>
</template>
