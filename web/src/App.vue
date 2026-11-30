<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { fetchHealth, getApiBaseUrl, type HealthResponse } from './api/health'

const health = ref<HealthResponse | null>(null)
const loading = ref(false)
const errorMessage = ref<string | null>(null)
const apiBaseUrl = getApiBaseUrl()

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
  <main class="page">
    <section class="card">
      <header class="header">
        <h1>CampusWatch</h1>
        <span class="badge" :class="health ? health.status.toLowerCase() : 'offline'">
          {{ loading ? 'CHECKING' : (health?.status ?? 'OFFLINE') }}
        </span>
      </header>

      <p class="endpoint">Endpoint: <code>{{ apiBaseUrl }}/api/v1/health</code></p>

      <dl v-if="health" class="details">
        <div>
          <dt>Service</dt>
          <dd>{{ health.service }}</dd>
        </div>
        <div>
          <dt>Database</dt>
          <dd>{{ health.database }}</dd>
        </div>
        <div>
          <dt>Timestamp (UTC)</dt>
          <dd>{{ health.timestamp }}</dd>
        </div>
      </dl>

      <p v-else-if="errorMessage" class="error" role="alert">{{ errorMessage }}</p>

      <button type="button" class="refresh-btn" :disabled="loading" @click="loadHealth">
        {{ loading ? 'Checking...' : 'Refresh Status' }}
      </button>
    </section>
  </main>
</template>

<style scoped>
.page {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
  font-family: system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif;
  background: #f8fafc;
  color: #0f172a;
}

.card {
  width: 100%;
  max-width: 480px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 12px;
  padding: 24px;
  box-shadow: 0 4px 16px rgba(15, 23, 42, 0.06);
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

h1 {
  margin: 0;
  font-size: 1.5rem;
}

.badge {
  font-size: 0.75rem;
  font-weight: 700;
  padding: 4px 10px;
  border-radius: 999px;
  letter-spacing: 0.04em;
}

.badge.up {
  background: #dcfce7;
  color: #166534;
}

.badge.degraded {
  background: #fef9c3;
  color: #854d0e;
}

.badge.offline {
  background: #fee2e2;
  color: #991b1b;
}

.endpoint {
  margin: 0 0 16px;
  font-size: 0.875rem;
  color: #475569;
}

.details {
  display: grid;
  gap: 10px;
  margin: 0 0 20px;
}

.details div {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  border-bottom: 1px solid #f1f5f9;
  padding-bottom: 8px;
}

dt {
  color: #64748b;
  font-size: 0.875rem;
}

dd {
  margin: 0;
  font-weight: 600;
  font-size: 0.875rem;
}

.error {
  margin: 0 0 20px;
  padding: 12px;
  border-radius: 8px;
  background: #fef2f2;
  color: #991b1b;
  font-size: 0.875rem;
}

.refresh-btn {
  width: 100%;
  padding: 10px 16px;
  border: none;
  border-radius: 8px;
  background: #0f172a;
  color: #ffffff;
  font-weight: 600;
  cursor: pointer;
}

.refresh-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
</style>
