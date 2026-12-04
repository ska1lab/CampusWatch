<script lang="ts" setup>
import { onMounted } from 'vue'
import { useToast } from 'wot-design-uni/components/wd-toast'
import { useMobileAuthStore } from '@/store/auth'

definePage({
  style: {
    navigationBarTitleText: '我的',
  },
})

const toast = useToast()
const authStore = useMobileAuthStore()

async function handleVerifySession() {
  try {
    await authStore.refreshMe()
    toast.success('当前 Bearer 会话有效')
  }
  catch (err) {
    toast.error(err instanceof Error ? err.message : '会话已失效（401）')
  }
}

async function handleLogout() {
  await authStore.logout()
  toast.info('已注销当前会话')
}

function goHomeLogin() {
  uni.switchTab({ url: '/pages/index/index' })
}

onMounted(() => {
  void authStore.hydrateSession()
})
</script>

<template>
  <view class="min-h-screen box-border bg-slate-50 px-4 py-5 pb-24">
    <wd-toast />

    <wd-card custom-class="!mx-0">
      <template #title>
        <view class="flex items-center justify-between">
          <text class="text-base font-bold text-slate-900">个人中心与会话管理</text>
          <wd-tag :type="authStore.isAuthenticated ? 'success' : 'default'" round>
            {{ authStore.portal.roleLabel }}
          </wd-tag>
        </view>
      </template>

      <view v-if="authStore.authError" class="mb-3 rounded-lg bg-red-50 p-3 text-xs text-red-700">
        {{ authStore.authError }}
      </view>

      <template v-if="authStore.isAuthenticated && authStore.actor">
        <wd-cell-group border>
          <wd-cell title="显示名称" :value="authStore.actor.displayName" />
          <wd-cell title="登录账号" :value="authStore.actor.login" />
          <wd-cell title="业务角色" :value="authStore.portal.roleLabel" />
          <wd-cell title="所属校区" :value="authStore.actor.homeCampus.name" />
          <wd-cell title="到期时间" :value="authStore.actor.sessionExpiresAt" />
        </wd-cell-group>
      </template>

      <view v-else class="mb-3 text-sm text-slate-600">
        尚未登录模拟账号。请返回首页选择师生或处置人员账号登录。
      </view>

      <template #footer>
        <view v-if="authStore.isAuthenticated && authStore.actor" class="flex flex-col gap-2">
          <wd-button
            block
            plain
            type="primary"
            :loading="authStore.loading"
            @click="handleVerifySession"
          >
            实时校验会话（GET /api/v1/auth/me）
          </wd-button>
          <wd-button
            block
            type="error"
            :loading="authStore.loading"
            @click="handleLogout"
          >
            退出登录并撤销令牌
          </wd-button>
        </view>
        <wd-button v-else block type="primary" @click="goHomeLogin">
          前往首页登录
        </wd-button>
      </template>
    </wd-card>
  </view>
</template>
