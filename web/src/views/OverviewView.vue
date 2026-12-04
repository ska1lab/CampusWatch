<script setup lang="ts">
import AdminScopeCard from '@/components/AdminScopeCard.vue'
import HealthStatusCard from '@/components/HealthStatusCard.vue'
</script>

<template>
  <section class="flex flex-col gap-6">
    <div class="flex flex-col gap-1">
      <h2 class="text-2xl font-semibold tracking-tight">System Overview</h2>
      <p class="text-sm text-muted-foreground">
        Monitor backend connectivity, active session identity, and authorized campus scope across
        CampusWatch services.
      </p>
    </div>

    <AdminScopeCard />
    <HealthStatusCard />
  </section>
</template>
