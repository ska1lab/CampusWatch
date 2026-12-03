<script setup lang="ts">
import HealthStatusCard from '@/components/HealthStatusCard.vue'
</script>

<template>
  <section class="flex flex-col gap-6">
    <div class="flex flex-col gap-1">
      <h2 class="text-2xl font-semibold tracking-tight">System Overview</h2>
      <p class="text-sm text-muted-foreground">
        Monitor backend connectivity and database readiness across CampusWatch services.
      </p>
    </div>

    <HealthStatusCard />
  </section>
</template>
