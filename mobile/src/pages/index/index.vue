<template>
  <view class="page">
    <view class="card">
      <view class="header">
        <text class="title">CampusWatch</text>
        <text class="badge" :class="badgeClass">{{ statusLabel }}</text>
      </view>

      <text class="endpoint">{{ healthUrl }}</text>

      <view v-if="health" class="details">
        <view class="row">
          <text class="label">Service</text>
          <text class="value">{{ health.service }}</text>
        </view>
        <view class="row">
          <text class="label">Database</text>
          <text class="value">{{ health.database }}</text>
        </view>
        <view class="row">
          <text class="label">Timestamp</text>
          <text class="value">{{ health.timestamp }}</text>
        </view>
      </view>

      <view v-else-if="errorMessage" class="error-box">
        <text class="error-text">{{ errorMessage }}</text>
      </view>

      <button class="refresh-btn" :disabled="loading" @click="loadHealth">
        {{ loading ? 'Checking...' : 'Refresh Status' }}
      </button>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { fetchHealth, getHealthUrl, type HealthResponse } from '../../api/health'

const health = ref<HealthResponse | null>(null)
const loading = ref(false)
const errorMessage = ref<string | null>(null)
const healthUrl = getHealthUrl()

const statusLabel = computed(() => {
  if (loading.value) return 'CHECKING'
  return health.value?.status ?? 'OFFLINE'
})

const badgeClass = computed(() => {
  if (!health.value) return 'offline'
  return health.value.status.toLowerCase()
})

async function loadHealth() {
  loading.value = true
  errorMessage.value = null
  try {
    health.value = await fetchHealth()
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

<style>
.page {
  min-height: 100vh;
  padding: 40rpx 32rpx;
  background-color: #f8fafc;
  box-sizing: border-box;
}

.card {
  background-color: #ffffff;
  border-radius: 20rpx;
  padding: 36rpx;
  box-shadow: 0 8rpx 24rpx rgba(15, 23, 42, 0.06);
}

.header {
  display: flex;
  flex-direction: row;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16rpx;
}

.title {
  font-size: 40rpx;
  font-weight: 700;
  color: #0f172a;
}

.badge {
  font-size: 24rpx;
  font-weight: 700;
  padding: 6rpx 18rpx;
  border-radius: 999rpx;
}

.badge.up {
  background-color: #dcfce7;
  color: #166534;
}

.badge.degraded {
  background-color: #fef9c3;
  color: #854d0e;
}

.badge.offline {
  background-color: #fee2e2;
  color: #991b1b;
}

.endpoint {
  display: block;
  font-size: 24rpx;
  color: #64748b;
  margin-bottom: 28rpx;
  word-break: break-all;
}

.details {
  margin-bottom: 32rpx;
}

.row {
  display: flex;
  flex-direction: row;
  justify-content: space-between;
  padding: 16rpx 0;
  border-bottom: 1rpx solid #f1f5f9;
}

.label {
  font-size: 26rpx;
  color: #64748b;
}

.value {
  font-size: 26rpx;
  font-weight: 600;
  color: #0f172a;
}

.error-box {
  padding: 20rpx;
  border-radius: 12rpx;
  background-color: #fef2f2;
  margin-bottom: 32rpx;
}

.error-text {
  font-size: 26rpx;
  color: #991b1b;
}

.refresh-btn {
  background-color: #0f172a;
  color: #ffffff;
  font-size: 28rpx;
  font-weight: 600;
  border-radius: 12rpx;
}
</style>
