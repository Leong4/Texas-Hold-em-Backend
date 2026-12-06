<template>
  <section aria-label="结算审批">
    <el-alert v-if="!hasPermission('bar:tournament:write')" title="结算草稿的审批需要店主授予赛事写入权限，请配置后再操作。" type="info" :closable="false" show-icon />
    <template v-else>
      <el-alert title="工作人员提交名次且名次中包含本店工作人员绑定的会员时，结算转为草稿待审批（工作人员可参玩，为防舞弊由店长复核）。通过后落分并按奖励规则发放名次奖励；驳回则清除草稿，局保持进行中。" type="info" :closable="false" show-icon />
      <el-alert v-if="!canReadList" title="读取赛事列表需要酒馆赛事查询权限，请店主配置后操作。" type="warning" :closable="false" show-icon />
      <el-button class="mt-12px" :loading="loading" :disabled="busy || !shopId" @click="loadList">刷新待审批草稿</el-button>
      <p v-if="loadError" role="alert">{{ loadError }}</p>

      <el-table v-if="ready" class="mt-12px" :data="drafts" empty-text="暂无待审批的结算草稿">
        <el-table-column label="赛事名"><template #default="{ row }">{{ row.name }}</template></el-table-column>
        <el-table-column label="赛制"><template #default="{ row }">{{ row.formatCode }}</template></el-table-column>
        <el-table-column label="开局时间"><template #default="{ row }">{{ formatBarDateTime(row.startTime) }}</template></el-table-column>
        <el-table-column label="工作人员会员ID"><template #default="{ row }">{{ draftOf(row)?.dealerUserId ?? '—' }}</template></el-table-column>
        <el-table-column label="提交时间"><template #default="{ row }">{{ formatBarDateTime(draftOf(row)?.submittedAt) }}</template></el-table-column>
        <el-table-column label="草稿名次明细"><template #default="{ row }">{{ draftDetail(draftOf(row)) }}</template></el-table-column>
        <el-table-column label="操作">
          <template #default="{ row }">
            <el-button type="primary" link :disabled="busy || !revisionOf(row) || !hasPermission('bar:tournament:write')" @click="approve(row)">通过结算</el-button>
            <el-button type="warning" link :disabled="busy || !revisionOf(row) || !hasPermission('bar:tournament:write')" @click="reject(row)">驳回</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="ready && total > PAGE_SIZE" class="mt-12px">
        <el-button :disabled="busy || page <= 1" @click="changePage(-1)">上一页</el-button>
        <span class="mx-12px">第{{ page }}页，共{{ total }}条</span>
        <el-button :disabled="busy || page * PAGE_SIZE >= total" @click="changePage(1)">下一页</el-button>
      </div>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useBarContext } from '../useBarContext'
import { formatBarDateTime } from '../format'
import { listTournaments, type Tournament } from '@/api/bar/competition'
import * as api from '@/api/bar/dealer'
import { useUserStore } from '@/store/modules/user'

const { shopId, hasPermission, loadContext } = useBarContext()
const user = useUserStore()

const PAGE_SIZE = 50
const loading = ref(false), busy = ref(false), ready = ref(false), loadError = ref('')
const tournaments = ref<Tournament[]>([]), drafts = ref<Tournament[]>([])
const page = ref(1), total = ref(0)
// 赛事列表接口要求赛事查询权限，缺权限时不加载
const canReadList = computed(() => hasPermission('bar:tournament:read'))

interface DealerDraft {
  ranks: Array<{ userId: number; rank: number }>
  dealerUserId?: number
  submittedAt?: string
}

/** 防御性解析草稿：kind 不符、结构异常一律视为无草稿（与后端 parseDraft 口径一致） */
function parseDraft(value: string | null): DealerDraft | null {
  if (value == null || value === '') return null
  try {
    const parsed: unknown = JSON.parse(value)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return null
    const record = parsed as Record<string, unknown>
    if (record.kind !== 'DEALER_SETTLE_DRAFT' || !Array.isArray(record.ranks)) return null
    const ranks: Array<{ userId: number; rank: number }> = []
    for (const item of record.ranks) {
      if (!item || typeof item !== 'object' || Array.isArray(item)) return null
      const entry = item as Record<string, unknown>
      if (typeof entry.userId !== 'number' || !Number.isSafeInteger(entry.userId) || entry.userId <= 0 ||
          typeof entry.rank !== 'number' || !Number.isInteger(entry.rank) || entry.rank < 1 || entry.rank > 3) return null
      ranks.push({ userId: entry.userId, rank: entry.rank })
    }
    // 与后端 requireValidRanks 完全对齐：3 条且 userId/rank 均不重复
    if (ranks.length !== 3 || new Set(ranks.map(r => r.userId)).size !== 3 || new Set(ranks.map(r => r.rank)).size !== 3) return null
    return {
      ranks: ranks.slice().sort((a, b) => a.rank - b.rank),
      dealerUserId: typeof record.dealerUserId === 'number' ? record.dealerUserId : undefined,
      submittedAt: typeof record.submittedAt === 'string' ? record.submittedAt : undefined
    }
  } catch {
    return null
  }
}

function draftOf(row: Tournament): DealerDraft | null {
  return parseDraft(row.resultJson)
}

function revisionOf(row: Tournament): string | null {
  return row.approvalState === 'PENDING' && typeof row.revision === 'string' &&
    row.revision.length > 0 && row.revision.length <= 96 ? row.revision : null
}

function draftDetail(draft: DealerDraft | null): string {
  if (!draft) return '—'
  return draft.ranks.map(r => `第${r.rank}名:会员ID ${r.userId}`).join(' / ')
}

let loadVersion = 0
async function loadList() {
  const shop = shopId.value, version = ++loadVersion
  ready.value = false
  tournaments.value = []
  drafts.value = []
  loadError.value = ''
  if (!shop || !canReadList.value) return
  loading.value = true
  try {
    const data = await listTournaments({ shopId: shop, pageNo: page.value, pageSize: PAGE_SIZE, status: 1 })
    if (version !== loadVersion || shop !== shopId.value) return
    if (!Array.isArray(data?.list) || !Number.isSafeInteger(data.total) || !data.list.every(x => x.shopId === shop)) throw Error()
    tournaments.value = data.list
    total.value = data.total
    drafts.value = data.list.filter(row => parseDraft(row.resultJson) != null && revisionOf(row) != null)
    ready.value = true
  } catch {
    if (version === loadVersion && shop === shopId.value) loadError.value = '赛事读取失败或无权限，请核对后重试。'
  } finally {
    if (version === loadVersion) loading.value = false
  }
}

function changePage(delta: number) {
  const next = page.value + delta
  if (!busy.value && next >= 1 && (next - 1) * PAGE_SIZE < total.value) { page.value = next; loadList() }
}

async function approve(row: Tournament) {
  const shop = shopId.value
  const operator = user.getUser.id, revision = revisionOf(row)
  if (!shop || !operator || !ready.value || !revision || !hasPermission('bar:tournament:write') || busy.value || row.shopId !== shop || !drafts.value.some(d => d.id === row.id)) return
  const draft = draftOf(row)
  if (!draft) return
  busy.value = true
  try {
    await ElMessageBox.confirm(
      `确认通过 ${row.name} 的结算草稿（${draftDetail(draft)}）？通过后将按草稿名次落分并发放名次奖励，不可撤销。`,
      '请核对后确认', { type: 'warning' })
    if (shop !== shopId.value || operator !== user.getUser.id || !hasPermission('bar:tournament:write')) return
    const result = await api.approveDealerSettle(row.id, revision)
    if (result == null) throw Error()
    if (shop !== shopId.value || operator !== user.getUser.id) return
    ElMessage.success(`结算完成：${result.playerCount} 名会员，共 ${result.totalPoints} 分`)
    await loadList()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close' && shop === shopId.value && operator === user.getUser.id) {
      ElMessage.error('审批未确认，正在重新核对最新草稿，请勿直接重复提交。')
      await loadList()
    }
  } finally {
    busy.value = false
  }
}

async function reject(row: Tournament) {
  const shop = shopId.value
  const operator = user.getUser.id, revision = revisionOf(row)
  if (!shop || !operator || !ready.value || !revision || !hasPermission('bar:tournament:write') || busy.value || row.shopId !== shop || !drafts.value.some(d => d.id === row.id)) return
  busy.value = true
  try {
    await ElMessageBox.confirm(
      `确认驳回 ${row.name} 的结算草稿？草稿将清除，局保持进行中，工作人员可修正名次后重新提交。`,
      '请核对后确认', { type: 'warning' })
    if (shop !== shopId.value || operator !== user.getUser.id || !hasPermission('bar:tournament:write')) return
    const result = await api.rejectDealerSettle(row.id, revision)
    if (result == null || result === false) throw Error()
    if (shop !== shopId.value || operator !== user.getUser.id) return
    ElMessage.success('已驳回，草稿清除，局保持进行中')
    await loadList()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close' && shop === shopId.value && operator === user.getUser.id) {
      ElMessage.error('驳回未确认，正在重新核对最新草稿，请勿直接重复提交。')
      await loadList()
    }
  } finally {
    busy.value = false
  }
}

watch(shopId, () => {
  loadVersion++
  loading.value = false
  ready.value = false
  tournaments.value = []
  drafts.value = []
  total.value = 0
  page.value = 1
  loadError.value = ''
  if (shopId.value) loadList()
}, { flush: 'sync' })

onMounted(async () => {
  await loadContext()
  if (shopId.value) await loadList()
})
</script>

<style scoped>
.mt-12px { margin-top: 12px; }
.mx-12px { margin: 0 12px; }
</style>
