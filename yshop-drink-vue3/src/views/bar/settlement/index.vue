<template>
  <ContentWrap title="日结管理">
    <BarShopPanel />
    <el-alert title="营业日按北京时间每天12:00切换。手工日结按日期匹配赛季，只能处理已结束的营业日；上方赛季选择仅筛选记录。后端负责核算与幂等。" type="info" :closable="false" show-icon />
    <el-card shadow="never" class="mt-16px">
      <template #header>本店日结记录</template>
      <el-alert v-if="!hasPermission('bar:season:read') || !hasPermission('bar:score:read')" title="查看记录需赛季查询和段位查询权限。" type="warning" :closable="false" />
      <el-form v-else inline class="mt-16px">
        <el-form-item label="赛季"><el-select v-model="seasonId" placeholder="请选择真实赛季" :loading="seasonsLoading" :disabled="busy"><el-option v-for="season in seasons" :key="season.id" :label="season.name + (season.status === 0 ? '（进行中）' : '（已结束）')" :value="season.id" /></el-select></el-form-item>
        <el-form-item><el-button :loading="seasonsLoading" :disabled="busy || !shopId" @click="loadSeasons">刷新赛季</el-button></el-form-item>
      </el-form>
      <p v-if="seasonsError" role="alert">赛季读取失败，请重试。</p>
      <p v-else-if="!seasonsLoading && shopId && seasons.length === 0">没有可查询的赛季。</p>
      <el-skeleton v-if="daysLoading" :rows="2" animated />
      <p v-else-if="daysError" role="alert">已结日期读取失败。<el-button @click="loadDays">重试</el-button></p>
      <template v-else-if="daysReady">
        <p v-if="days.length === 0">该赛季暂无已结营业日。</p>
        <div class="closed-days"><el-tag v-for="day in days" :key="day">{{ day }}</el-tag></div>
      </template>
      <el-form inline class="mt-20px" @submit.prevent="closeDay">
        <el-form-item label="要结算的营业日"><el-date-picker v-model="date" type="date" value-format="YYYY-MM-DD" format="YYYY-MM-DD" :disabled="busy" :disabled-date="disabledDate" /></el-form-item>
        <el-form-item><el-button type="primary" native-type="submit" :disabled="busy || !shopId || !hasPermission('bar:score:write') || !daysReady" :loading="closing">确认手工日结</el-button></el-form-item>
      </el-form>
      <p v-if="notice" role="status">{{ notice }}</p>
    </el-card>
    <el-card shadow="never" class="mt-20px">
      <template #header>全局自动日结</template>
      <el-alert v-if="!globalSchedule" title="此设置影响全部门店，仅可由具备权限的超级管理员管理。当前账号不可操作。" type="info" :closable="false" show-icon />
      <template v-else>
        <p>设置持久化并实时生效。营业时间尚未确定时保持关闭；这不是本店套餐自动发放开关。</p>
        <el-skeleton v-if="scheduleLoading" :rows="3" animated />
        <p v-else-if="scheduleError" role="alert">无法读取调度，保存已禁用。<el-button @click="loadSchedule">重试</el-button></p>
        <el-form v-else-if="scheduleReady" label-width="120px" @submit.prevent="updateSchedule">
          <el-form-item label="自动日结"><el-switch v-model="enabled" :disabled="busy" /></el-form-item>
          <el-form-item label="北京时间"><input v-model="dailyTime" type="time" :disabled="busy" aria-label="每日自动日结时间" @change="useDailyTime" /><span class="ml-12px">选择时间后设为每日执行</span></el-form-item>
          <el-form-item label="Cron表达式"><el-input v-model="cron" :disabled="busy" maxlength="120" placeholder="六字段，例如 0 40 12 * * ?" /><small>支持已有自定义计划；后端执行最终校验。</small></el-form-item>
          <el-form-item label="已存计划下次执行">{{ formatBarDateTime(nextFire) }}<small class="ml-12px">以上为上次读取的服务器计划；编辑开关或时间后须确认保存才生效。</small></el-form-item>
          <el-form-item><el-button type="primary" native-type="submit" :loading="savingSchedule" :disabled="busy || !hasPermission('bar:score:write')">确认保存全局设置</el-button><el-button :disabled="busy" @click="loadSchedule">放弃修改并重读</el-button></el-form-item>
        </el-form>
      </template>
    </el-card>
  </ContentWrap>
</template>
<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import BarShopPanel from '../BarShopPanel.vue'
import { useBarContext } from '../useBarContext'
import * as api from '@/api/bar/management'
import { formatBarDateTime, previousBusinessDay, validClosedDay } from '../format'

const { shopId, hasPermission, globalSchedule, loadContext } = useBarContext()
const seasons = ref<api.BarSeason[]>([]), seasonId = ref<number>()
const seasonsLoading = ref(false), seasonsError = ref(false)
const days = ref<string[]>([]), daysLoading = ref(false), daysReady = ref(false), daysError = ref(false)
const date = ref(previousBusinessDay()), notice = ref(''), closing = ref(false), confirming = ref(false)
const scheduleLoading = ref(false), scheduleReady = ref(false), scheduleError = ref(false), savingSchedule = ref(false)
const enabled = ref(false), cron = ref(''), dailyTime = ref(''), nextFire = ref<api.BarDateTime>()
let generation = 0, daysGeneration = 0, scheduleGeneration = 0, seasonsGeneration = 0
const busy = computed(() => closing.value || confirming.value || savingSchedule.value)
const disabledDate = (value: Date) => {
  const local = `${value.getFullYear()}-${String(value.getMonth() + 1).padStart(2, '0')}-${String(value.getDate()).padStart(2, '0')}`
  return local > previousBusinessDay()
}
async function loadSeasons() {
  const shop = shopId.value, version = ++seasonsGeneration, context = generation
  seasons.value = []; seasonId.value = undefined; seasonsError.value = false
  if (!shop || !hasPermission('bar:season:read') || !hasPermission('bar:score:read')) return
  seasonsLoading.value = true
  try {
    const data = await api.getSeasons(shop)
    if (context !== generation || version !== seasonsGeneration) return
    if (!Array.isArray(data) || data.some(s => s.shopId !== shop)) throw Error()
    seasons.value = data; seasonId.value = data.find(s => s.status === 0)?.id ?? data[0]?.id
  } catch { if (context === generation && version === seasonsGeneration) seasonsError.value = true }
  finally { if (context === generation && version === seasonsGeneration) seasonsLoading.value = false }
}
async function loadDays() {
  const shop = shopId.value, season = seasonId.value, version = ++daysGeneration, context = generation
  days.value = []; daysReady.value = false; daysError.value = false
  if (!shop || !season || !hasPermission('bar:score:read')) return
  daysLoading.value = true
  try {
    const data = await api.getClosedDays(shop, season)
    if (context !== generation || version !== daysGeneration) return
    if (!Array.isArray(data)) throw Error()
    const values = data.map(d => Array.isArray(d) && d.length === 3 ? `${d[0]}-${String(d[1]).padStart(2, '0')}-${String(d[2]).padStart(2, '0')}` : String(d))
    if (!values.every(validClosedDay)) throw Error()
    days.value = values; daysReady.value = true
  } catch { if (context === generation && version === daysGeneration) daysError.value = true }
  finally { if (context === generation && version === daysGeneration) daysLoading.value = false }
}
async function closeDay() {
  if (busy.value || !shopId.value || !daysReady.value || !hasPermission('bar:score:write')) return
  if (!validClosedDay(date.value) || date.value > previousBusinessDay()) { ElMessage.warning('请选择已经结束的有效营业日'); return }
  const shop = shopId.value, target = date.value, version = generation
  confirming.value = true
  try {
    await ElMessageBox.confirm(`确认对当前门店的 ${target} 营业日执行缺席日结？可能调整会员积分，后端按营业日幂等处理。`, '确认日结', { type: 'warning' })
    if (version !== generation || shop !== shopId.value || !hasPermission('bar:score:write')) return
    closing.value = true
    const result = await api.settleDay(shop, target)
    if (version !== generation) { notice.value = `门店${shop}营业日${target}的日结已返回，请切回原门店回读日期核对。`; return }
    await loadDays()
    if (version !== generation) { notice.value = `门店${shop}营业日${target}的日结已返回，请切回原门店回读日期核对。`; return }
    notice.value = `后端返回影响人数：${result}。${daysReady.value ? '请在该日期所属赛季核对已结记录。' : '日期回读失败，请重新读取后确认。'}`
  } catch (e) { if (version !== generation && e !== 'cancel' && e !== 'close') notice.value = `门店${shop}营业日${target}的日结结果未确认，请切回原门店回读核对。`; if (version === generation && e !== 'cancel' && e !== 'close') notice.value = '日结结果未确认，请先回读日期再重试；相同营业日后端幂等。' }
  finally { closing.value = false; confirming.value = false }
}
async function loadSchedule() {
  const shop = shopId.value, version = ++scheduleGeneration
  scheduleReady.value = false; scheduleError.value = false
  if (!shop || !globalSchedule.value || !hasPermission('bar:score:read')) return
  scheduleLoading.value = true
  try {
    const data = await api.getSchedule(shop)
    if (version !== scheduleGeneration) return
    if (typeof data?.enabled !== 'boolean' || typeof data.cron !== 'string') throw Error()
    enabled.value = data.enabled; cron.value = data.cron; nextFire.value = data.nextFireTime
    const match = /^0 (\d{1,2}) (\d{1,2}) \* \* [*?]$/.exec(data.cron)
    dailyTime.value = match ? `${match[2].padStart(2, '0')}:${match[1].padStart(2, '0')}` : ''
    scheduleReady.value = true
  } catch { if (version === scheduleGeneration) scheduleError.value = true }
  finally { if (version === scheduleGeneration) scheduleLoading.value = false }
}
function useDailyTime() {
  if (!/^\d{2}:\d{2}$/.test(dailyTime.value)) return
  const [h, m] = dailyTime.value.split(':').map(Number)
  if (h < 24 && m < 60) cron.value = `0 ${m} ${h} * * ?`
}
async function updateSchedule() {
  if (busy.value || !scheduleReady.value || !globalSchedule.value || !hasPermission('bar:score:write')) return
  const expression = cron.value.trim(), targetEnabled = enabled.value, version = scheduleGeneration
  if (!expression || expression.split(/\s+/).length !== 6) { ElMessage.warning('请输入有效的六字段计划，或选择每日时间'); return }
  confirming.value = true
  try {
    await ElMessageBox.confirm(`此设置影响全部门店。确认${targetEnabled ? '开启' : '关闭'}自动日结，计划为 ${expression}（北京时间）？`, '确认全局调度', { type: 'warning' })
    if (version !== scheduleGeneration || !globalSchedule.value || !hasPermission('bar:score:write')) return
    savingSchedule.value = true
    if (await api.saveSchedule({ enabled: targetEnabled, cron: expression }) !== true) throw Error()
    if (version !== scheduleGeneration || !globalSchedule.value || !hasPermission('bar:score:write')) {
      notice.value = '全局日结计划保存已返回，操作期间上下文变化，请重新读取核对。'
      await loadSchedule()
      return
    }
    await loadSchedule()
    ElMessage.success(scheduleReady.value ? '全局日结计划已保存并回读' : '保存已返回，需重新读取核对计划')
  } catch (e) { if (version !== scheduleGeneration && e !== 'cancel' && e !== 'close') { notice.value = '全局日结计划保存结果未确认，请重新读取核对。'; await loadSchedule() }; if (version === scheduleGeneration && e !== 'cancel' && e !== 'close') { scheduleReady.value = false; scheduleError.value = true; ElMessage.error('调度结果未确认，请重新读取后核对') } }
  finally { savingSchedule.value = false; confirming.value = false }
}
watch(seasonId, loadDays)
watch([shopId, globalSchedule], () => {
  generation++; daysGeneration++; scheduleGeneration++; seasonsGeneration++
  seasons.value = []; seasonId.value = undefined; days.value = []; daysReady.value = false; daysError.value = false; daysLoading.value = false; seasonsLoading.value = false
  scheduleReady.value = false; scheduleLoading.value = false; scheduleError.value = false; date.value = previousBusinessDay()
  loadSeasons(); loadSchedule()
})
onMounted(async () => { await loadContext(); if (!seasonsLoading.value && !seasons.value.length) await loadSeasons(); if (!scheduleReady.value && !scheduleLoading.value) await loadSchedule() })
</script>
<style scoped>.closed-days { display: flex; flex-wrap: wrap; gap: 8px; } small { color: var(--el-text-color-secondary); } input[type=time] { color: var(--el-text-color-primary); background: var(--el-bg-color); padding: 8px; border: 1px solid var(--el-border-color); border-radius: 6px; }</style>
