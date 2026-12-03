<script setup lang="ts">
import { getApiBaseUrl } from '@/api/http'
import { Badge } from '@/components/ui/badge'
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { Separator } from '@/components/ui/separator'

const apiBaseUrl = getApiBaseUrl()
const runtimeMode = import.meta.env.MODE
</script>

<template>
  <section class="flex flex-col gap-6">
    <div class="flex flex-col gap-1">
      <h2 class="text-2xl font-semibold tracking-tight">Environment</h2>
      <p class="text-sm text-muted-foreground">
        Active Web client runtime settings and API gateway target.
      </p>
    </div>

    <Card class="w-full max-w-xl">
      <CardHeader>
        <CardTitle>Client Configuration</CardTitle>
        <CardDescription>
          Read-only runtime configuration injected via Vite environment variables.
        </CardDescription>
      </CardHeader>
      <CardContent class="flex flex-col gap-3 text-sm">
        <div class="flex items-center justify-between gap-4">
          <span class="text-muted-foreground">API Base URL</span>
          <code class="font-mono text-xs font-medium">{{ apiBaseUrl }}</code>
        </div>
        <Separator />
        <div class="flex items-center justify-between gap-4">
          <span class="text-muted-foreground">Build Mode</span>
          <Badge variant="outline">{{ runtimeMode }}</Badge>
        </div>
        <Separator />
        <div class="flex items-center justify-between gap-4">
          <span class="text-muted-foreground">Auth Header Strategy</span>
          <span class="font-medium">Authorization: Bearer &lt;token&gt;</span>
        </div>
      </CardContent>
    </Card>
  </section>
</template>
