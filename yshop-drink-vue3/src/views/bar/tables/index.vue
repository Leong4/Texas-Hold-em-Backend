<template>
  <ContentWrap title="店内桌台">
    <BarShopPanel />
    <el-alert title="展示授权门店 API 返回的全部桌台。长期桌码绑定门店与桌台，会员核销入场券后自动选空座；短期码约10分钟。码不是付款凭证，现场真机仍须验收。" type="info" :closable="false" show-icon />
    <el-alert v-if="uncertain" class="mt-16px" :title="uncertainMessage" type="warning" :closable="false" show-icon />
    <el-button v-if="uncertain" class="mt-16px" :disabled="busy || !reviewReady" @click="acknowledge">我已切回原门店并核对桌台记录</el-button>
    <el-button class="mt-16px" :loading="loading" :disabled="busy || !shopId || !hasPermission('bar:table:write')" @click="loadTables">刷新桌台</el-button>
    <p v-if="busy" role="status">正在等待确认或处理桌台操作…</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-if="ready && !tables.length">当前授权门店未配置桌台，可用下方"新增桌台"创建。</p>
    <el-card v-for="table in tables" :key="table.id" class="mt-16px" shadow="never">
      <template #header>{{ table.tableCode }} · {{ table.name }}</template>
      <el-alert v-if="table.seatConfigWarning" :title="table.seatConfigWarning" type="warning" :closable="false" show-icon />
      <p>已入座 {{ table.seats.filter(s => s.status === 1).length }} / {{ table.seats.length }} 人</p>
      <el-table :data="table.seats" empty-text="没有配置座位">
        <el-table-column prop="seatNo" label="座位" />
        <el-table-column label="状态"><template #default="{ row }">{{ row.status === 1 ? '已入座' : row.status === 0 ? '空位' : '状态异常' }}</template></el-table-column>
        <el-table-column label="会员"><template #default="{ row }">{{ row.status === 1 ? row.nickname || `会员${row.userId}` : '—' }}</template></el-table-column>
        <el-table-column label="入座时间"><template #default="{ row }">{{ formatBarDateTime(row.seatTime) }}</template></el-table-column>
      </el-table>
      <el-button class="mt-16px" type="primary" :disabled="busy || !ready || uncertain" @click="generateQr(table)">生成临时入座码</el-button>
      <el-button class="mt-16px" type="primary" plain :disabled="busy || !ready || uncertain" @click="generateLongQr(table)">生成长期桌码</el-button>
      <el-button class="mt-16px" type="primary" plain :disabled="busy || !ready || uncertain" @click="openSeatPrint(table)">打印座位码</el-button>
      <el-button class="mt-16px" type="warning" :disabled="busy || !ready || uncertain" @click="clear(table)">确认清桌</el-button>
    </el-card>
    <el-dialog v-model="qrVisible" :title="qrLong ? '长期牌桌入座码' : '临时牌桌入座码'" width="min(420px, 94vw)" @closed="discardQr">
      <p>{{ qrTableName }}</p>
      <Qrcode v-if="qrToken && !expired" :text="qrToken" :width="220" />
      <el-alert v-else title="二维码已过期或不可用，请关闭后重新生成。" type="warning" :closable="false" />
      <p v-if="!qrLong">令牌有效期至 {{ formatBarDateTime(expiresAt) }}（北京时间，服务器最终校验）。</p>
      <p v-else>可用于桌贴；无一次性nonce，密钥轮换或桌台停用后失效。只定位桌台，仍需会员登录与一张有效入场券。</p>
      <p>不是微信付款码。生成后请先由店员用测试会员验证，不自动归档或印刷。</p>
    </el-dialog>
    <el-dialog v-model="seatPrintVisible" title="打印座位入座码" width="min(900px, 96vw)" @closed="discardSeatPrint">
      <p v-if="seatCardTableLabel">{{ seatCardTableLabel }}：共 {{ seatPrintSeatCount }} 张座位卡。打印后沿虚线裁剪，贴到对应座位；码只定位座位，仍需会员登录与一张有效入场券。</p>
      <p v-if="seatPrintLoading" role="status">正在逐座位生成入座码…</p>
      <el-alert v-if="seatPrintError" :title="seatPrintError" type="error" :closable="false" show-icon />
      <el-button v-if="seatPrintError" class="mt-8px" :disabled="seatPrintLoading" @click="retrySeatPrint">重新生成</el-button>
      <div v-if="seatCards.length" class="seat-preview-grid">
        <div v-for="card in seatCards" :key="card.seatNo" class="seat-card">
          <div class="seat-card-info">
            <p class="seat-card-shop">{{ seatShopName }}</p>
            <p class="seat-card-table">{{ seatCardTableLabel }}</p>
            <p class="seat-card-seat">座位 {{ card.seatNo }}</p>
            <p class="seat-card-hint">微信扫码 · 进菜单 · 定位本座</p>
          </div>
          <div class="seat-card-qr"><img :src="'data:image/jpeg;base64,' + card.imageBase64" style="width:144px;height:144px;display:block" /></div>
        </div>
      </div>
      <p v-else-if="!seatPrintLoading && !seatPrintError">暂无可打印的座位。</p>
      <template #footer>
        <el-button @click="seatPrintVisible = false">关闭</el-button>
        <el-button type="primary" :disabled="seatPrintLoading || Boolean(seatPrintError) || !seatCards.length" @click="printSeatCodes">打印</el-button>
      </template>
    </el-dialog>
    <!-- 打印专用区块：挂在 body 下，屏幕隐藏，仅打印时显示，保证分页与裁切线不受页面布局影响 -->
    <Teleport to="body">
      <div v-if="seatPrintVisible && seatCards.length" class="seat-print-sheet">
        <div v-for="card in seatCards" :key="card.seatNo" class="seat-card">
          <div class="seat-card-info">
            <p class="seat-card-shop">{{ seatShopName }}</p>
            <p class="seat-card-table">{{ seatCardTableLabel }}</p>
            <p class="seat-card-seat">座位 {{ card.seatNo }}</p>
            <p class="seat-card-hint">微信扫码 · 进菜单 · 定位本座</p>
          </div>
          <div class="seat-card-qr"><img :src="'data:image/jpeg;base64,' + card.imageBase64" style="width:144px;height:144px;display:block" /></div>
        </div>
      </div>
    </Teleport>
    <p v-if="notice" role="status">{{ notice }}</p>
  </ContentWrap>

  <el-card class="mt-16px" shadow="never">
    <template #header>桌台管理（新增 / 改名 / 调整座位）</template>
    <el-form :inline="true" class="mt-8px">
      <el-form-item label="桌号"><el-input v-model="mgmt.code" maxlength="16" placeholder="如 T3" style="width: 150px" /><small class="table-code-hint">唯一；仅大写字母、数字和短横线，最多16位。</small></el-form-item>
      <el-form-item label="名称"><el-input v-model="mgmt.name" placeholder="如 三号桌" style="width: 140px" /></el-form-item>
      <el-form-item label="座位数"><el-input-number v-model="mgmt.seats" :min="1" :max="9" :disabled="editingOccupied" /></el-form-item>
      <el-form-item>
        <el-button type="primary" :loading="busy" :disabled="!canSaveTable" @click="upsert">{{ editingTableId ? '保存修改' : '新增桌台' }}</el-button>
        <el-button v-if="editingTableId" :disabled="busy" @click="cancelEdit">取消编辑</el-button>
      </el-form-item>
      <el-form-item v-if="editingOccupied"><small>有客时可以改名，座位数保持不变。</small></el-form-item>
    </el-form>
    <el-table :data="tables" size="small" class="mt-8px">
      <el-table-column prop="tableCode" label="桌号" width="80" />
      <el-table-column prop="name" label="名称" />
      <el-table-column label="座位" width="160">
        <template #default="{ row }">{{ row.seats.length }} 座（{{ row.seats.filter(s => s.status === 1).length }} 已入座）</template>
      </el-table-column>
      <el-table-column label="操作" width="170">
        <template #default="{ row }">
          <el-button size="small" :disabled="busy || !hasPermission('bar:table:write')" @click="editTable(row)">编辑</el-button>
          <el-button size="small" type="danger" :disabled="busy || !hasPermission('bar:table:write')" @click="removeTable(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessageBox } from 'element-plus'
import BarShopPanel from '../BarShopPanel.vue'
import { useBarContext } from '../useBarContext'
import { formatBarDateTime } from '../format'
import * as api from '@/api/bar/tables'
const { shopId, selectedShop, hasPermission, loadContext } = useBarContext()
const tables = ref<api.BarTable[]>([]), loading = ref(false), ready = ref(false), error = ref(''), busy = ref(false), uncertain = ref(false), uncertainShopId = ref<number>(), uncertainTableId = ref<number>(), notice = ref('')
const qrVisible = ref(false), qrToken = ref(''), qrTableName = ref(''), expiresAt = ref(0), now = ref(Date.now())
// 座位码打印：逐座位向后端取微信真太阳码（小程序太阳码），整桌成功后才允许打印
const seatPrintVisible = ref(false), seatPrintLoading = ref(false), seatPrintError = ref('')
const seatPrintTable = ref<api.BarTable>()
const seatCards = ref<{ seatNo: number; imageBase64: string }[]>([])
const seatShopName = computed(() => selectedShop.value?.name || '')
const seatCardTableLabel = computed(() => {
  const table = seatPrintTable.value
  return table ? `${table.tableCode} · ${table.name}` : ''
})
const seatPrintSeatCount = computed(() => seatPrintTable.value?.seats.length ?? 0)

// 桌台管理
const mgmt = ref({ code: '', name: '', seats: 9 })
const editingTableId = ref<number | undefined>(undefined)
const tableCodePattern = /^[A-Z0-9-]{1,16}$/
const editingTable = computed(() => tables.value.find(table => table.id === editingTableId.value))
const editingOccupied = computed(() => Boolean(editingTable.value?.seats.some(seat => seat.status === 1)))
const validTableCode = computed(() => {
  const code = mgmt.value.code.trim()
  return tableCodePattern.test(code) && !tables.value.some(table => table.tableCode === code && table.id !== editingTableId.value)
})
const canSaveTable = computed(() => ready.value && !busy.value && !uncertain.value && Boolean(shopId.value) && hasPermission('bar:table:write')
  && validTableCode.value && Boolean(mgmt.value.name.trim()) && Number.isInteger(mgmt.value.seats)
  && mgmt.value.seats >= 1 && mgmt.value.seats <= 9 && (editingTableId.value === undefined || Boolean(editingTable.value)))
function resetMgmt() { editingTableId.value = undefined; mgmt.value = { code: '', name: '', seats: 9 } }
function cancelEdit() { resetMgmt(); error.value = '' }
const upsert = async () => {
  if (busy.value || !canSaveTable.value) {
    if (!tableCodePattern.test(mgmt.value.code.trim())) error.value = '桌号仅支持大写字母、数字和短横线，长度为1到16位。'
    else if (!validTableCode.value) error.value = '桌号已存在，请使用唯一桌号。'
    return
  }
  const tableCode = mgmt.value.code.trim()
  const tableName = mgmt.value.name.trim()
  const seatCount = mgmt.value.seats
  const editingId = editingTableId.value
  const shop = shopId.value!, context = generation
  busy.value = true
  error.value = ''
  try {
    const savedId = await api.upsertTable({
      shopId: shop,
      ...(editingId === undefined ? {} : { tableId: editingId }),
      tableCode,
      name: tableName,
      seatCount,
    })
    if (context !== generation || shop !== shopId.value) {
      notice.value = `门店${shop}的桌台保存请求已返回，请切回原门店刷新核对。`
      return
    }
    await loadTables()
    if (context !== generation || shop !== shopId.value) return
    const readBack = tables.value.find(table => table.id === savedId)
    if (ready.value && readBack?.tableCode === tableCode && readBack.name === tableName && readBack.seats.length === seatCount) {
      notice.value = `桌台 ${tableCode} 已从接口回读确认。`
      resetMgmt()
    } else {
      ready.value = false
      notice.value = `桌台 ${tableCode} 保存请求已返回，列表未能回读确认，请刷新核对。`
    }
  } catch (e) {
    if (context === generation && shop === shopId.value) {
      ready.value = false
      error.value = (e as Error)?.message || '保存失败'
      notice.value = '桌台保存结果待核对，请先刷新列表，确认是否已保存后再继续。'
    } else {
      notice.value = `门店${shop}的桌台保存结果待核对，请切回原门店刷新。`
    }
  } finally {
    busy.value = false
  }
}
const editTable = (row: api.BarTable) => {
  editingTableId.value = row.id
  mgmt.value = { code: row.tableCode, name: row.name, seats: row.seats.length }
}

const removeTable = async (row: api.BarTable) => {
  try {
    await ElMessageBox.confirm(
      `确认删除「${row.name || row.tableCode}」？删除后该桌与座位不可再使用（历史赛事记录保留）；有人入座或对局进行中时会被拒绝。`,
      '请核对后确认',
      { type: 'warning' }
    )
  } catch {
    return
  }
  busy.value = true
  try {
    await api.deleteTable(shopId.value!, row.id)
    notice.value = `已删除「${row.name || row.tableCode}」。`
    editingTableId.value = editingTableId.value === row.id ? undefined : editingTableId.value
    await loadTables()
  } catch (error) {
    notice.value = (error as { msg?: string })?.msg || '删除失败：有人入座或局未结束时不能删除'
  } finally {
    busy.value = false
  }
}
const qrLong = ref(false)
const expired = computed(() => !qrLong.value && now.value >= expiresAt.value)
const reviewReady = computed(() => uncertain.value && shopId.value === uncertainShopId.value && ready.value)
const uncertainMessage = computed(() => shopId.value === uncertainShopId.value
  ? `门店${uncertainShopId.value}桌台${uncertainTableId.value}的清桌结果待核对。请刷新并核对座位状态后再解除门禁。`
  : `门店${uncertainShopId.value}桌台${uncertainTableId.value}的清桌结果待核对。请切回该授权门店刷新并核对，当前门店不能解除门禁。`)
let generation = 0, request = 0, timer: ReturnType<typeof setInterval> | undefined
function discardQr() { qrToken.value = ''; expiresAt.value = 0; qrTableName.value = ''; qrLong.value = false }
function markUncertain(shop: number, tableId: number) {
  request++; loading.value = false; ready.value = false; tables.value = []
  uncertain.value = true; uncertainShopId.value = shop; uncertainTableId.value = tableId
  notice.value = `门店${shop}桌台${tableId}的清桌结果未确认，请切回该门店刷新并核对座位状态。`
}
async function loadTables() {
  const shop = shopId.value, version = ++request, context = generation
  ready.value = false; tables.value = []; error.value = ''
  if (!shop || !hasPermission('bar:table:write')) return
  loading.value = true
  try {
    const data = await api.getTables(shop)
    if (context !== generation || version !== request) return
    if (!Array.isArray(data) || new Set(data.map(t => t?.id)).size !== data.length || new Set(data.map(t => t?.tableCode)).size !== data.length
      || data.some(t => !Number.isSafeInteger(t?.id) || t.id <= 0 || typeof t.tableCode !== 'string' || !tableCodePattern.test(t.tableCode)
        || typeof t.name !== 'string' || !t.name.trim() || !Array.isArray(t.seats) || t.seats.length < 1 || t.seats.length > 9
        || new Set(t.seats.map(s => s?.seatNo)).size !== t.seats.length
        || !t.seats.every(s => Number.isSafeInteger(s?.seatNo) && s.seatNo >= 1 && s.seatNo <= t.seats.length && (s.status === 0 || s.status === 1)))) throw Error()
    tables.value = data; ready.value = true
  } catch { if (context === generation && version === request) error.value = '桌台读取失败或配置冲突，请重试；本次操作已禁用。' }
  finally { if (context === generation && version === request) loading.value = false }
}
async function generateQr(table: api.BarTable) {
  if (busy.value || uncertain.value || !ready.value || !shopId.value || !hasPermission('bar:table:write') || !tables.value.some(t => t.id === table.id)) return
  const shop = shopId.value, version = generation
  busy.value = true; discardQr(); notice.value = ''
  try {
    const result = await api.createTableQr(shop, table.id)
    if (version !== generation || !hasPermission('bar:table:write')) return
    const match = /^T(\d+)\.(\d+)\.[a-f0-9]{64}$/.exec(result.token)
    const expiry = match ? Number(match[2]) * 1000 : 0
    if (!match || Number(match[1]) !== table.id || !Number.isSafeInteger(expiry) || expiry <= Date.now()) throw Error()
    expiresAt.value = expiry; now.value = Date.now(); qrToken.value = result.token; qrTableName.value = `${table.tableCode} · ${table.name}`; qrVisible.value = true
  } catch { if (version === generation) notice.value = '无法生成有效入座码，请核对配置和权限后重试。' }
  finally { busy.value = false }
}
async function generateLongQr(table: api.BarTable) {
  if (busy.value || uncertain.value || !ready.value || !shopId.value || !hasPermission('bar:table:write') || !tables.value.some(t => t.id === table.id)) return
  const shop = shopId.value, version = generation
  busy.value = true
  try {
    const result = await api.createAdmissionQr(shop, table.id)
    if (version !== generation || shop !== shopId.value || !hasPermission('bar:table:write')) return
    const match = /^R1\.([1-9]\d*)\.([1-9]\d*)\.([A-Z0-9-]{1,16})\.0\.[a-f0-9]{64}$/.exec(result.token)
    if (!match || Number(match[1]) !== shop || Number(match[2]) !== table.id || match[3] !== table.tableCode) throw Error()
    qrLong.value = true; qrToken.value = result.token; qrTableName.value = `${table.tableCode} · ${table.name}`; qrVisible.value = true
  } catch { if (version === generation) notice.value = '无法生成长期桌码，请核对运行版本、密钥和权限。' }
  finally { busy.value = false }
}

let seatPrintSeq = 0
function discardSeatPrint() {
  seatPrintSeq++; seatPrintVisible.value = false; seatPrintLoading.value = false; seatPrintError.value = ''
  seatPrintTable.value = undefined; seatCards.value = []
}
async function openSeatPrint(table: api.BarTable) {
  if (busy.value || uncertain.value || !ready.value || !shopId.value || !hasPermission('bar:table:write') || !tables.value.some(t => t.id === table.id)) return
  const shop = shopId.value, version = generation, seq = ++seatPrintSeq
  seatPrintTable.value = table; seatCards.value = []; seatPrintError.value = ''; seatPrintVisible.value = true
  seatPrintLoading.value = true
  try {
    const seats = [...table.seats].sort((a, b) => a.seatNo - b.seatNo)
    for (const seat of seats) {
      const result = await api.getAdmissionWxacode(shop, table.id, seat.seatNo)
      if (seq !== seatPrintSeq || version !== generation || shop !== shopId.value) return
      // 逐字段校验后端返回的太阳码 scene/page，防止渲染到错误门店/桌台/座位的码
      const expectedScene = `s${shop}c${table.tableCode}n${seat.seatNo}`
      if (!result || result.scene !== expectedScene || result.page !== 'pages-bar/scan/index'
        || typeof result.imageBase64 !== 'string' || !result.imageBase64) throw Error()
      seatCards.value = [...seatCards.value, { seatNo: seat.seatNo, imageBase64: result.imageBase64 }]
    }
  } catch {
    if (seq === seatPrintSeq && version === generation && shop === shopId.value) {
      seatCards.value = []
      seatPrintError.value = '座位码生成失败或返回校验不符，请重试；连续失败请检查运行版本与权限。'
    }
  } finally {
    if (seq === seatPrintSeq && version === generation && shop === shopId.value) seatPrintLoading.value = false
  }
}
function retrySeatPrint() {
  const table = seatPrintTable.value
  if (table && !seatPrintLoading.value) openSeatPrint(table)
}
function printSeatCodes() {
  if (seatPrintLoading.value || seatPrintError.value || !seatCards.value.length) return
  window.print()
}

async function clear(table: api.BarTable) {
  if (busy.value || uncertain.value || !ready.value || !shopId.value || !hasPermission('bar:table:write') || !tables.value.some(t => t.id === table.id)) return
  const shop = shopId.value, version = generation
  let submitted = false
  busy.value = true
  try {
    await ElMessageBox.confirm(`确认清空 ${table.tableCode} ${table.name} 的全部座位？清桌不会退款、退券或结算赛事。`, '确认清桌', { type: 'warning' })
    if (version !== generation || shop !== shopId.value || !hasPermission('bar:table:write')) return
    submitted = true
    if (await api.clearTable(shop, table.id) !== true) throw Error()
    if (version !== generation || shop !== shopId.value) { markUncertain(shop, table.id); return }
    discardQr(); qrVisible.value = false; await loadTables(); notice.value = ready.value ? '清桌已返回并刷新，请核对座位状态。' : '清桌已返回，回读失败，请重新查询确认。'
    if (version !== generation || shop !== shopId.value) markUncertain(shop, table.id)
  } catch (e) { if (submitted && e !== 'cancel' && e !== 'close') markUncertain(shop, table.id) }
  finally { busy.value = false }
}
async function acknowledge() {
  if (busy.value || !reviewReady.value) return
  const version = generation, shop = uncertainShopId.value, tableId = uncertainTableId.value
  busy.value = true
  try {
    await ElMessageBox.confirm(`确认已切回门店${shop}并刷新，核对桌台${tableId}当前座位状态？若清桌已执行，请勿重复清理。`, '确认核对结果', { type: 'warning' })
    if (version === generation && shop === shopId.value && shop === uncertainShopId.value && tableId === uncertainTableId.value && reviewReady.value) {
      uncertain.value = false; uncertainShopId.value = undefined; uncertainTableId.value = undefined; notice.value = ''
    }
  } catch { /* Keep the uncertain state. */ } finally { busy.value = false }
}
watch(shopId, () => { generation++; request++; loading.value = false; if (!uncertain.value) notice.value = ''; qrVisible.value = false; discardQr(); discardSeatPrint(); loadTables() }, { flush: 'sync' })
onMounted(async () => { timer = setInterval(() => { now.value = Date.now() }, 1000); await loadContext(); if (!loading.value && !ready.value) await loadTables() })
onBeforeUnmount(() => { if (timer) clearInterval(timer); discardQr(); discardSeatPrint() })
</script>
<style lang="scss">
/* 打印专用水印级样式：只显示 body 下挂载的 .seat-print-sheet，黑白友好（无背景色依赖），分页不切断卡片 */
@media print {
  @page {
    margin: 8mm;
  }

  /* 仅当打印区块挂载时才隐藏其余内容，避免影响其他页面的浏览器打印 */
  body:has(.seat-print-sheet) * {
    visibility: hidden !important;
  }

  .seat-print-sheet {
    position: absolute !important;
    top: 0 !important;
    left: 0 !important;
    display: grid !important;
    grid-template-columns: repeat(2, max-content);
    gap: 5mm;
    justify-content: center;
    width: 100% !important;
    visibility: visible !important;
  }

  .seat-print-sheet * {
    visibility: visible !important;
  }
}

/* 座位入座码卡片（微信真太阳码）：屏幕预览与打印共用；类名以 seat- 前缀隔离，仅本页使用 */
.seat-preview-grid {
  display: grid;
  grid-template-columns: repeat(2, max-content);
  gap: 16px;
  justify-content: center;
  padding: 8px 0 4px;
}

.seat-card {
  display: flex;
  width: 90mm;
  height: 50mm;
  padding: 4mm 5mm;
  color: #111;
  background: #fff;
  border: 1px dashed #555; /* 裁切虚线 */
  box-sizing: border-box;
  align-items: center;
  gap: 5mm;
  break-inside: avoid;
  page-break-inside: avoid;
}

.seat-card-info {
  display: flex;
  min-width: 0;
  flex: 1 1 auto;
  flex-direction: column;
  gap: 1.5mm;
}

.seat-card-shop {
  margin: 0;
  overflow: hidden;
  font-size: 13pt;
  font-weight: 700;
  line-height: 1.2;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.seat-card-table {
  margin: 0;
  overflow: hidden;
  font-size: 9.5pt;
  color: #444;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.seat-card-seat {
  margin: 0;
  font-size: 24pt;
  font-weight: 700;
  line-height: 1.15;
}

.seat-card-hint {
  margin: auto 0 0;
  font-size: 8.5pt;
  color: #444;
}

.seat-print-sheet {
  display: none; /* 屏幕上隐藏，仅作为打印源 */
}
</style>
