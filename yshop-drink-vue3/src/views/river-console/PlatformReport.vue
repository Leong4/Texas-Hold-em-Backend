<template>
<p v-if="!canViewPlatformStats">当前账号未开通统计权限。</p>
    <section
      v-if="canViewPlatformStats"
      class="river-workbench__metrics"
      aria-label="全平台运营统计"
      :aria-busy="loading"
    >
      <div v-if="loading" class="river-metric-state" role="status">
        正在加载全平台统计数据…
      </div>
      <div v-else-if="error" class="river-metric-state" role="alert">
        <p>全平台统计暂时无法加载，请检查连接后重试。</p>
        <el-button type="primary" @click="getData">重新加载</el-button>
      </div>
      <el-row v-else-if="count" :gutter="16" class="baseInfo">
        <el-col :xs="24" :sm="12" :md="6" :lg="6" class="river-workbench__metric-col">
          <el-card class="river-metric-card" shadow="never">
            <template #header>
              <div class="river-metric-card__header">
                <span>会员总数</span>
                <el-tag class="river-scope-tag" effect="plain">全平台</el-tag>
              </div>
            </template>
            <div class="river-metric-card__body" v-if="count">
              <span class="river-metric-card__value">
                <count-to :start-val="0" :end-val="count.userCount" :duration="2600" />
              </span>
              <el-divider />
              <div class="river-metric-card__foot">
                <span>今日订单数</span>
                <strong>{{ count.todayCount }} 单</strong>
              </div>
            </div>
          </el-card>
        </el-col>

        <el-col :xs="24" :sm="12" :md="6" :lg="6" class="river-workbench__metric-col">
          <el-card class="river-metric-card" shadow="never">
            <template #header>
              <div class="river-metric-card__header">
                <span>订单总数</span>
                <el-tag class="river-scope-tag" effect="plain">全平台</el-tag>
              </div>
            </template>
            <div class="river-metric-card__body" v-if="count">
              <span class="river-metric-card__value">
                <count-to :start-val="0" :end-val="count.orderCount" :duration="3000" />
              </span>
              <el-divider />
              <div class="river-metric-card__foot">
                <span>昨日订单数</span>
                <strong>{{ count.proCount }} 单</strong>
              </div>
            </div>
          </el-card>
        </el-col>

        <el-col :xs="24" :sm="12" :md="6" :lg="6" class="river-workbench__metric-col">
          <el-card class="river-metric-card" shadow="never">
            <template #header>
              <div class="river-metric-card__header">
                <span>总金额</span>
                <el-tag class="river-scope-tag" effect="plain">全平台</el-tag>
              </div>
            </template>
            <div class="river-metric-card__body" v-if="count">
              <span class="river-metric-card__value">
                <count-to :start-val="0" :end-val="count.priceCount" :duration="3200" />
              </span>
              <el-divider />
              <div class="river-metric-card__foot">
                <span>上周订单数</span>
                <strong>{{ count.lastWeekCount }} 单</strong>
              </div>
            </div>
          </el-card>
        </el-col>

        <el-col :xs="24" :sm="12" :md="6" :lg="6" class="river-workbench__metric-col">
          <el-card class="river-metric-card" shadow="never">
            <template #header>
              <div class="river-metric-card__header">
                <span>商品总数</span>
                <el-tag class="river-scope-tag" effect="plain">全平台</el-tag>
              </div>
            </template>
            <div class="river-metric-card__body" v-if="count">
              <span class="river-metric-card__value">
                <count-to :start-val="0" :end-val="count.goodsCount" :duration="3600" />
              </span>
              <el-divider />
              <div class="river-metric-card__foot">
                <span>本月订单数</span>
                <strong>{{ count.monthCount }} 单</strong>
              </div>
            </div>
          </el-card>
        </el-col>
      </el-row>
    </section>


</template>
<script setup lang="ts">
import * as StoreOrderApi from '@/api/mall/order/storeOrder'
import { useUserStore } from '@/store/modules/user'
import { canReadPlatformReport } from '@/layout/console/reportPermissions'

const count = ref<ShopCount | null>(null)
// Global aggregates require global scope, not the ordinary store-order query permission alone.
const user = useUserStore()
const canViewPlatformStats = canReadPlatformReport(user.getPermissions, user.getRoles)

const loading = ref(true)
const error = ref(false)
let requestInFlight = false

/** 查询真实统计数据 */
const getData = async () => {
  if (!canViewPlatformStats || requestInFlight) return

  requestInFlight = true
  loading.value = true
  error.value = false
  count.value = null

  try {
    const data = await StoreOrderApi.getShopCount()
    if (!data || typeof data !== 'object') {
      error.value = true
      return
    }
    count.value = data as ShopCount
  } catch {
    error.value = true
  } finally {
    requestInFlight = false
    loading.value = false
  }
}

interface ShopCount {
  todayPrice: number
  todayCount: number
  proPrice: number
  proCount: number
  monthPrice: number
  monthCount: number
  lastWeekCount: number
  lastWeekPrice: number
  userCount: number
  orderCount: number
  priceCount: number
  goodsCount: number
}

onMounted(() => {
  if (canViewPlatformStats) getData()
})
</script>
