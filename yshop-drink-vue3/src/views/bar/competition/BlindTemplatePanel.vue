<template>
  <div>
    <!-- D 当前场次监控 -->
    <template v-if="liveList.length">
      <h3>当前场次</h3>
      <el-alert
        class="mb-8px" type="warning" :closable="false" show-icon
        title="应急停止会让电视端立即结束本场（下次上报收到 STOP），场次转已结束。"
      />
      <el-table :data="liveList" size="small" class="mb-8px" v-loading="busy">
        <el-table-column label="台号" width="90">
          <template #default="{ row }">{{ row.tableName || row.tableCode || '—' }}</template>
        </el-table-column>
        <el-table-column label="模板" min-width="140">
          <template #default="{ row }">{{ row.templateName || row.templateCode }} · v{{ row.templateVersion }}</template>
        </el-table-column>
        <el-table-column label="级别" width="110">
          <template #default="{ row }">
            第 {{ row.levelIndex + 1 }} 级 / 共 {{ row.levelTotal }} 级
            <el-tag v-if="row.isBreak" size="small" type="info">休息</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="盲注" width="120">
          <template #default="{ row }">{{ row.isBreak ? '—' : `${row.smallBlind ?? '—'}/${row.bigBlind ?? '—'}` }}</template>
        </el-table-column>
        <el-table-column label="已进行" width="90">
          <template #default="{ row }">{{ fmtSec(row.elapsedSec) }}</template>
        </el-table-column>
        <el-table-column label="最近上报" width="110">
          <template #default="{ row }">{{ agoOf(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">{{ row.status === 2 ? '已暂停' : '进行中' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="110">
          <template #default="{ row }">
            <el-button
              type="danger" link :disabled="writesBlocked || !hasPermission('bar:clock:session:update')"
              @click="stopSession(row)"
            >应急停止</el-button>
          </template>
        </el-table-column>
      </el-table>
    </template>

    <!-- A 模板列表 -->
    <h3>盲注模板</h3>
    <div class="mb-8px">
      <el-button type="primary" :disabled="writesBlocked || busy || !shopId || !hasPermission('bar:clock:template:create')"
        @click="openEditor(null)">＋ 新建模板</el-button>
      <el-button :loading="busy" :disabled="!shopId" @click="reload">刷新</el-button>
      <span class="text-gray-500 ml-8px">进行中场次使用开赛瞬间的模板快照，编辑不影响进行中比赛。</span>
    </div>
    <el-table :data="templates" size="small" v-loading="busy" empty-text="暂无模板">
      <el-table-column prop="name" label="名称" min-width="140" />
      <el-table-column prop="code" label="编码" min-width="120" />
      <el-table-column label="级别数" width="80">
        <template #default="{ row }">{{ row.levelCount ?? '—' }}</template>
      </el-table-column>
      <el-table-column label="版本" width="70">
        <template #default="{ row }">v{{ row.version }}</template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag v-if="row.status === 1" type="success">启用</el-tag>
          <el-tag v-else-if="row.status === 0">草稿</el-tag>
          <el-tag v-else type="info">停用</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="更新时间" width="160">
        <template #default="{ row }">{{ row.updateTime || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="240">
        <template #default="{ row }">
          <el-button link type="primary" :disabled="writesBlocked || !hasPermission('bar:clock:template:update')"
            @click="openEditor(row)">编辑</el-button>
          <el-button link :disabled="writesBlocked || !hasPermission('bar:clock:template:update')"
            @click="toggleStatus(row)">{{ row.status === 1 ? '停用' : '启用' }}</el-button>
          <el-button link :disabled="writesBlocked || !hasPermission('bar:clock:template:create')"
            @click="copyTemplate(row)">复制</el-button>
          <el-button link type="danger" :disabled="writesBlocked || !hasPermission('bar:clock:template:delete')"
            @click="removeTemplate(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- C 设备与台号 -->
    <h3 class="mt-24px">电视设备与台号</h3>
    <div class="mb-8px">
      <el-button type="primary" :disabled="writesBlocked || busy || !shopId || !hasPermission('bar:clock:device:create')"
        @click="pairDialogVisible = true">生成配对码</el-button>
      <el-button :loading="deviceBusy" :disabled="!shopId" @click="loadDevices">刷新设备</el-button>
    </div>
    <el-table :data="devices" size="small" v-loading="deviceBusy" empty-text="暂无设备（电视端输入配对码后出现在此）">
      <el-table-column label="台号" width="100">
        <template #default="{ row }">{{ row.tableName || row.tableCode || '未绑定' }}</template>
      </el-table-column>
      <el-table-column prop="deviceNo" label="设备码" width="110" />
      <el-table-column prop="name" label="设备名" min-width="110" />
      <el-table-column label="在线" width="80">
        <template #default="{ row }">
          <el-tag v-if="row.online" type="success" size="small">在线</el-tag>
          <el-tag v-else type="info" size="small">离线</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="当前场次" min-width="150">
        <template #default="{ row }">
          <template v-if="row.currentSession">{{ row.currentSession.templateCode }} · 已进行 {{ fmtSec(row.currentSession.elapsedSec) }}</template>
          <span v-else class="text-gray-500">—</span>
        </template>
      </el-table-column>
      <el-table-column label="版本" width="80">
        <template #default="{ row }">{{ row.appVersion || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="90">
        <template #default="{ row }">
          <el-button
            v-if="row.status === 1" link type="danger"
            :disabled="writesBlocked || !hasPermission('bar:clock:device:delete')"
            @click="unbind(row)"
          >解绑</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- B 模板编辑抽屉 -->
    <el-drawer v-model="editorVisible" :title="editorForm.id ? `编辑模板 · v${editorForm.version}` : '新建模板'" size="640px" :close-on-click-modal="false">
      <el-form label-width="110px">
        <el-form-item label="模板名称" required>
          <el-input v-model="editorForm.name" maxlength="64" placeholder="如：周末深筹" />
        </el-form-item>
        <el-form-item label="模板编码" required>
          <el-input v-model="editorForm.code" maxlength="32" :disabled="!!editorForm.id"
            placeholder="字母数字下划线；新模板自动生成可改" />
        </el-form-item>
        <el-form-item label="自动升盲">
          <el-switch v-model="editorForm.autoAdvance" />
          <span class="text-gray-500 ml-8px">本级倒计时结束自动进入下一级</span>
        </el-form-item>
        <el-form-item label="批量生成">
          <el-input-number v-model="bulk.start" :min="1" :precision="0" controls-position="right" style="width: 90px" />
          <span class="mx-4px">起</span>
          <el-input-number v-model="bulk.ratio" :min="1" :max="10" :precision="0" controls-position="right" style="width: 80px" />
          <span class="mx-4px">倍增</span>
          <el-input-number v-model="bulk.count" :min="1" :max="60" :precision="0" controls-position="right" style="width: 80px" />
          <span class="mx-4px">级</span>
          <el-button class="ml-8px" @click="bulkGenerate">应用</el-button>
        </el-form-item>
      </el-form>
      <el-table :data="editorForm.levels" size="small" max-height="380">
        <el-table-column label="#" width="50">
          <template #default="{ $index }">{{ $index + 1 }}</template>
        </el-table-column>
        <el-table-column label="小盲" width="110">
          <template #default="{ row }">
            <el-input-number v-model="row.smallBlind" :min="0" :precision="0" controls-position="right" style="width: 90px"
              :disabled="row.isBreak" />
          </template>
        </el-table-column>
        <el-table-column label="大盲" width="110">
          <template #default="{ row }">
            <el-input-number v-model="row.bigBlind" :min="0" :precision="0" controls-position="right" style="width: 90px"
              :disabled="row.isBreak" />
          </template>
        </el-table-column>
        <el-table-column label="前注" width="100">
          <template #default="{ row }">
            <el-input-number v-model="row.ante" :min="0" :precision="0" controls-position="right" style="width: 80px" />
          </template>
        </el-table-column>
        <el-table-column label="分钟" width="110">
          <template #default="{ row }">
            <el-input-number v-model="row.durationSec" :min="60" :max="3599" :precision="0" controls-position="right"
              style="width: 90px" @change="row.durationSec = (row.durationSec ?? 60)" />
          </template>
        </el-table-column>
        <el-table-column label="休息" width="70">
          <template #default="{ row }">
            <el-switch v-model="row.isBreak" @change="onBreakToggle(row)" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150">
          <template #default="{ $index }">
            <el-button link :disabled="$index === 0" @click="moveLevel($index, -1)">上移</el-button>
            <el-button link :disabled="$index === editorForm.levels.length - 1" @click="moveLevel($index, 1)">下移</el-button>
            <el-button link type="danger" :disabled="editorForm.levels.length <= 1"
              @click="editorForm.levels.splice($index, 1)">删</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-button class="mt-8px" :disabled="editorForm.levels.length >= 60"
        @click="appendLevel()">＋ 插入级别</el-button>
      <p v-if="editorError" role="alert" class="text-red">{{ editorError }}</p>
      <template #footer>
        <el-button type="primary" :loading="editorBusy" @click="saveTemplate">保存（版本 +1）</el-button>
        <el-button @click="editorVisible = false">取消</el-button>
        <p class="text-gray-500 mt-8px">保存后模板版本 +1；进行中场次使用开赛快照，不受影响。</p>
      </template>
    </el-drawer>

    <!-- C 配对码弹层 -->
    <el-dialog v-model="pairDialogVisible" title="生成电视配对码" width="480px" :close-on-click-modal="false">
      <el-form label-width="110px">
        <el-form-item label="选择台号" required>
          <el-select v-model="pairForm.tableId" placeholder="选择桌位" style="width: 100%">
            <el-option
              v-for="t in tables" :key="t.id"
              :label="`${t.name}（${t.tableCode}）${boundTableIds.has(t.id) ? ' · 已绑定' : ''}`"
              :value="t.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="设备名称">
          <el-input v-model="pairForm.deviceName" maxlength="64" placeholder="如：1 号桌电视" />
        </el-form-item>
      </el-form>
      <p class="text-gray-500">配对码 10 分钟有效、一次一用。若该台号已绑定设备，将顶替旧设备（旧设备立即失效）。</p>
      <template #footer>
        <el-button type="primary" :loading="pairBusy" :disabled="!pairForm.tableId" @click="issuePairCode">生成配对码</el-button>
        <el-button @click="pairDialogVisible = false">取消</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="pairCodeVisible" title="请在电视端输入配对码" width="420px" :close-on-click-modal="false"
      @closed="stopPairCountdown">
      <div class="pair-code">{{ pairCode }}</div>
      <p class="text-center">剩余 {{ pairRemainSec }} 秒 · 一次性使用</p>
      <p class="text-gray-500 text-center">电视端：遥控进入「云同步」→ 输入配对码 → 确认</p>
    </el-dialog>
  </div>
</template>
<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useBarContext } from '../useBarContext'
import { ElMessageBox } from 'element-plus'
import * as api from '@/api/bar/clock'
import type { ClockLevelVO, ClockTemplateVO } from '@/api/bar/clock'
import { getTables } from '@/api/bar/tables'

const { shopId, hasPermission } = useBarContext()
const currentShopId = () => {
  if (!shopId.value) throw new Error('请先选择门店')
  return shopId.value
}
const writesBlocked = computed(() => !hasPermission('bar:clock:template:create')
  && !hasPermission('bar:clock:session:update'))

const busy = ref(false)
const deviceBusy = ref(false)
const notice = ref('')
const templates = ref<ClockTemplateVO[]>([])
const devices = ref<api.ClockDeviceVO[]>([])
const liveList = ref<api.ClockLiveVO[]>([])
const tables = ref<{ id: number; tableCode: string; name: string }[]>([])
const boundTableIds = computed(() =>
  new Set(devices.value.filter(d => d.status === 1 && d.tableId != null).map(d => d.tableId as number)))

// ---------- 数据加载 ----------
const reload = async () => {
  if (!shopId.value) return
  busy.value = true
  try {
    templates.value = await api.listClockTemplates(shopId.value)
    liveList.value = await api.listClockLive(shopId.value)
  } finally {
    busy.value = false
  }
}
const loadDevices = async () => {
  if (!shopId.value) return
  deviceBusy.value = true
  try {
    devices.value = await api.listClockDevices(shopId.value)
  } finally {
    deviceBusy.value = false
  }
}
const loadTables = async () => {
  if (!shopId.value) return
  try {
    tables.value = await getTables(shopId.value)
  } catch {
    tables.value = []
  }
}

// ---------- 模板 ----------
const editorVisible = ref(false)
const editorBusy = ref(false)
const editorError = ref('')
const editorForm = ref<{
  id: number | null; version: number; code: string; name: string; autoAdvance: boolean; levels: ClockLevelVO[]
}>({ id: null, version: 1, code: '', name: '', autoAdvance: true, levels: [] })
const bulk = ref({ start: 25, ratio: 2, count: 8 })

const newLevel = (small = 100, big = 200): ClockLevelVO => ({
  levelNo: 1, smallBlind: small, bigBlind: big, ante: 0, durationSec: 900, isBreak: false, note: '',
})

const openEditor = async (row: ClockTemplateVO | null) => {
  editorError.value = ''
  if (row) {
    const full = await api.getClockTemplate(currentShopId(), row.id)
    editorForm.value = {
      id: full.id, version: full.version, code: full.code, name: full.name,
      autoAdvance: full.autoAdvance,
      levels: (full.levels ?? []).map(l => ({ ...l, isBreak: !!l.isBreak })),
    }
  } else {
    editorForm.value = {
      id: null, version: 1, code: `blind_${Date.now().toString(36)}`,
      name: '', autoAdvance: true,
      levels: [newLevel(), newLevel(200, 400), newLevel(0, 0)],
    }
  }
  editorVisible.value = true
}

const bulkGenerate = () => {
  const rows: ClockLevelVO[] = []
  let blind = bulk.value.start
  for (let i = 0; i < bulk.value.count; i++) {
    rows.push({
      levelNo: i + 1, smallBlind: blind, bigBlind: blind * 2, ante: 0,
      durationSec: 900, isBreak: false, note: '',
    })
    blind *= bulk.value.ratio
  }
  editorForm.value.levels = rows
}

const appendLevel = () => {
  const last = editorForm.value.levels[editorForm.value.levels.length - 1]
  editorForm.value.levels.push(newLevel(last?.smallBlind ?? 100, last?.bigBlind ?? 200))
}
const moveLevel = (index: number, delta: number) => {
  const rows = editorForm.value.levels
  const target = index + delta
  if (target < 0 || target >= rows.length) return
  const tmp = rows[index]
  rows[index] = rows[target]
  rows[target] = tmp
}
const onBreakToggle = (row: ClockLevelVO) => {
  if (row.isBreak) {
    row.smallBlind = 0
    row.bigBlind = 0
  }
}

const validateLevels = (): string => {
  const rows = editorForm.value.levels
  if (!editorForm.value.name.trim()) return '模板名称不能为空'
  if (!editorForm.value.code.trim()) return '模板编码不能为空'
  if (!rows.length || rows.length > 60) return '级别数须在 1-60 之间'
  for (let i = 0; i < rows.length; i++) {
    const r = rows[i]
    if (!r.durationSec || r.durationSec < 60 || r.durationSec > 3599) return `第 ${i + 1} 级时长须在 1-59 分钟`
    if (r.isBreak) continue
    if (!r.smallBlind || r.smallBlind <= 0) return `第 ${i + 1} 级小盲须大于 0`
    if (!r.bigBlind || r.smallBlind >= r.bigBlind) return `第 ${i + 1} 级大盲必须大于小盲`
  }
  return ''
}

const saveTemplate = async () => {
  const err = validateLevels()
  if (err) {
    editorError.value = err
    return
  }
  editorBusy.value = true
  try {
    const levels = editorForm.value.levels.map((l, i) => ({
      ...l, levelNo: i + 1, note: l.note ?? null,
    }))
    if (editorForm.value.id) {
      await api.updateClockTemplate({
        shopId: currentShopId(), id: editorForm.value.id, name: editorForm.value.name,
        autoAdvance: editorForm.value.autoAdvance, levels,
      })
      notice.value = '模板已更新（版本 +1），进行中场次不受影响。'
    } else {
      await api.createClockTemplate({
        shopId: currentShopId(), code: editorForm.value.code.trim(), name: editorForm.value.name,
        autoAdvance: editorForm.value.autoAdvance, levels,
      })
      notice.value = '模板已创建并启用。'
    }
    editorVisible.value = false
    await reload()
  } finally {
    editorBusy.value = false
  }
}

const toggleStatus = async (row: ClockTemplateVO) => {
  const next = row.status === 1 ? 2 : 1
  await api.setClockTemplateStatus(currentShopId(), row.id, next as 1 | 2)
  await reload()
}

const copyTemplate = async (row: ClockTemplateVO) => {
  const full = await api.getClockTemplate(currentShopId(), row.id)
  await api.createClockTemplate({
    shopId: currentShopId(),
    code: `${row.code}_copy${Math.random().toString(36).slice(2, 5)}`.slice(0, 32),
    name: `${row.name}（副本）`,
    autoAdvance: full.autoAdvance,
    levels: (full.levels ?? []).map(l => ({ ...l, isBreak: !!l.isBreak })),
  })
  notice.value = '已复制为新模板（启用态），请编辑后使用。'
  await reload()
}

const removeTemplate = async (row: ClockTemplateVO) => {
  await ElMessageBox.confirm(`删除模板「${row.name}」？被进行中场次引用时将被拒绝。`, '删除确认', { type: 'warning' })
  await api.deleteClockTemplate(currentShopId(), row.id)
  await reload()
}

// ---------- 配对 ----------
const pairDialogVisible = ref(false)
const pairBusy = ref(false)
const pairForm = ref({ tableId: undefined as number | undefined, deviceName: '' })
const pairCodeVisible = ref(false)
const pairCode = ref('')
const pairRemainSec = ref(600)
let pairTimer: ReturnType<typeof setInterval> | null = null

const issuePairCode = async () => {
  if (!pairForm.value.tableId) return
  const table = tables.value.find(t => t.id === pairForm.value.tableId)
  const taken = boundTableIds.value.has(pairForm.value.tableId)
  if (taken) {
    await ElMessageBox.confirm(
      `台号「${table?.name ?? ''}」已绑定设备，生成新码并配对将顶替旧设备（旧设备立即失效）。继续？`,
      '顶替确认', { type: 'warning' })
  }
  pairBusy.value = true
  try {
    const created = await api.createClockPairCode({
      shopId: currentShopId(), tableId: pairForm.value.tableId,
      deviceName: pairForm.value.deviceName || table?.name,
    })
    pairCode.value = created.code
    pairRemainSec.value = created.expireSeconds ?? 600
    pairDialogVisible.value = false
    pairCodeVisible.value = true
    stopPairCountdown()
    pairTimer = setInterval(() => {
      pairRemainSec.value -= 1
      if (pairRemainSec.value <= 0) stopPairCountdown()
    }, 1000)
  } finally {
    pairBusy.value = false
  }
}
const stopPairCountdown = () => {
  if (pairTimer) {
    clearInterval(pairTimer)
    pairTimer = null
  }
}

// ---------- 设备 / 场次 ----------
const unbind = async (row: api.ClockDeviceVO) => {
  await ElMessageBox.confirm(
    `解绑「${row.tableName || row.tableCode || row.deviceNo}」？电视端令牌立即失效，需重新配对。`, '解绑确认',
    { type: 'warning' })
  await api.unbindClockDevice(currentShopId(), row.id)
  await loadDevices()
}

const stopSession = async (row: api.ClockLiveVO) => {
  await ElMessageBox.confirm(
    `应急停止「${row.tableName || row.tableCode}」的场次？电视端会立即结束本场。`, '应急停止',
    { type: 'error', confirmButtonText: '立即停止' })
  await api.stopClockSession(currentShopId(), row.sessionId)
  await reload()
}

// ---------- 工具 ----------
const fmtSec = (sec?: number | null) => {
  const s = Math.max(0, Math.floor((sec ?? 0)))
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`
}
const agoOf = (iso?: string | null) => {
  if (!iso) return '—'
  const diff = Math.floor((Date.now() - new Date(iso).getTime()) / 1000)
  if (diff < 60) return `${diff}s 前`
  if (diff < 3600) return `${Math.floor(diff / 60)}m 前`
  return '超 1h'
}

watch(shopId, () => {
  if (shopId.value) {
    reload()
    loadDevices()
    loadTables()
  }
})
onMounted(() => {
  if (shopId.value) {
    reload()
    loadDevices()
    loadTables()
  }
})
</script>
<style scoped>
.pair-code {
  font-size: 44px;
  letter-spacing: 12px;
  text-align: center;
  font-weight: 700;
  margin: 12px 0;
}
</style>
