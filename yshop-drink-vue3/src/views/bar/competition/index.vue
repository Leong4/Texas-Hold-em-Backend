<template>
  <ContentWrap title="赛季与赛事">
    <BarShopPanel />
    <el-alert title="赛季、规则、赛事结算和人工调分均由后端最终核算。请按营业日和赛事时间顺序操作；本页不收款、不自动认定报名或入座。" type="info" :closable="false" show-icon />
    <el-button class="mt-16px" :loading="loading" :disabled="busy || !shopId" @click="loadAll">刷新并核对后台记录</el-button>
    <el-alert v-if="uncertain" class="mt-16px" :title="uncertainMessage" type="warning" :closable="false" show-icon />
    <p v-if="canShowUncertainDetails && uncertainOperation" role="status">待核对操作：{{ uncertainOperation }}<span v-if="uncertainUserId">（会员ID {{ uncertainUserId }}）</span></p>
    <el-button v-if="uncertain" class="mt-16px" :disabled="busy || !reviewReady || !canShowUncertainDetails" @click="acknowledge">我已核对记录，确认继续</el-button>
    <p v-if="notice" role="status">{{ notice }}</p>

    <el-tabs class="mt-16px">
      <el-tab-pane label="赛季">
        <p v-if="errors.seasons" role="alert">{{ errors.seasons }}</p>
        <el-table v-if="seasonsReady" :data="seasons" empty-text="暂无赛季">
          <el-table-column prop="name" label="赛季名称" /><el-table-column label="开始"><template #default="{row}">{{ formatBarDateTime(row.startTime) }}</template></el-table-column>
          <el-table-column label="结束"><template #default="{row}">{{ formatBarDateTime(row.endTime) }}</template></el-table-column>
          <el-table-column label="状态"><template #default="{row}">{{ row.status === 0 ? '开放（是否当前赛季由时间判定）' : '已结束' }}</template></el-table-column>
          <el-table-column label="操作"><template #default="{row}"><el-button type="warning" link :disabled="writesBlocked || row.status !== 0 || !hasPermission('bar:season:write')" @click="end(row)">结束赛季</el-button></template></el-table-column>
        </el-table>
        <h3>创建赛季</h3>
        <p>开始和结束固定为所选日期的北京时间12:00。继承比例为0表示不继承；上限0表示不限制。未结束旧季不能提前冻结继承。</p>
        <el-form label-width="110px" @submit.prevent="createSeason">
          <el-form-item label="名称"><el-input v-model="seasonForm.name" maxlength="64" :disabled="busy" /></el-form-item>
          <el-form-item label="开始日期"><el-date-picker v-model="seasonForm.start" value-format="YYYY-MM-DD" :disabled="busy" /></el-form-item>
          <el-form-item label="结束日期"><el-date-picker v-model="seasonForm.end" value-format="YYYY-MM-DD" :disabled="busy" /></el-form-item>
          <el-form-item label="继承比例%"><el-input-number v-model="seasonForm.ratio" :min="0" :max="100" :precision="0" :disabled="busy" /></el-form-item>
          <el-form-item label="继承分上限"><el-input-number v-model="seasonForm.cap" :min="0" :max="2147483647" :precision="0" :disabled="busy" /></el-form-item>
          <el-form-item><el-button type="primary" native-type="submit" :disabled="writesBlocked || !seasonsReady || !hasPermission('bar:season:write')">确认创建</el-button></el-form-item>
        </el-form>
      </el-tab-pane>
      <el-tab-pane label="计分规则">
        <p v-if="errors.rules" role="alert">
          {{ errors.rules }}
          <el-button link type="primary" :disabled="writesBlocked" @click="loadAll">重试</el-button>
        </p>
        <div v-if="rulesReady" class="rules-toolbar">
          <span class="rules-toolbar-tip">同门店＋同赛季范围＋同赛制代码视为同一规则；已创建赛事继续使用原冻结快照。</span>
          <el-button type="primary" :disabled="writesBlocked || !hasPermission('bar:rule:write')" @click="openRuleDialog(null)">＋ 新增计分规则</el-button>
        </div>
        <el-table v-if="rulesReady" :data="rules" empty-text="暂无计分规则，点右上角「＋ 新增计分规则」创建">
          <el-table-column prop="formatName" label="赛制" /><el-table-column prop="formatCode" label="赛制代码" />
          <el-table-column label="范围"><template #default="{row}">{{ row.seasonId === 0 ? '本店默认' : seasons.find(s => s.id === row.seasonId)?.name || `赛季${row.seasonId}` }}</template></el-table-column>
          <el-table-column prop="seatPoint" label="参赛分" /><el-table-column prop="firstPoint" label="第一名" /><el-table-column prop="secondPoint" label="第二名" /><el-table-column prop="thirdPoint" label="第三名" /><el-table-column prop="firstWinPoint" label="首胜分" />
          <el-table-column label="计分日/时间"><template #default="{row}">{{ scoreScheduleLabel(row) }}</template></el-table-column>
          <el-table-column label="状态"><template #default="{row}">{{ row.status === 0 ? '启用' : '停用' }}</template></el-table-column>
          <el-table-column label="操作">
            <template #default="{row}">
              <el-button link :disabled="writesBlocked || !hasPermission('bar:rule:write')" @click="openRuleDialog(row)">编辑</el-button>
              <el-button link type="danger" :disabled="writesBlocked || !hasPermission('bar:rule:write')" @click="removeRule(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
      <el-tab-pane label="赛事">
        <p v-if="errors.tournaments" role="alert">{{ errors.tournaments }}</p>
        <el-table v-if="tournamentsReady" :data="tournaments" empty-text="暂无赛事">
          <el-table-column prop="name" label="赛事" /><el-table-column prop="formatCode" label="赛制" /><el-table-column label="开局时间"><template #default="{row}">{{ formatBarDateTime(row.startTime) }}</template></el-table-column>
          <el-table-column label="状态"><template #default="{row}">{{ statuses[row.status] || '未知' }}</template></el-table-column>
          <el-table-column label="操作"><template #default="{row}"><el-button link :disabled="busy" @click="openTournament(row)">详情/结算</el-button><el-button type="warning" link :disabled="writesBlocked || row.status >= 2 || !hasPermission('bar:tournament:write')" @click="voidGame(row)">作废</el-button></template></el-table-column>
        </el-table>
        <div class="mt-16px"><el-button :disabled="busy || page <= 1" @click="changePage(-1)">上一页</el-button><span class="mx-12px">第{{ page }}页，共{{ total }}条</span><el-button :disabled="busy || page * 10 >= total" @click="changePage(1)">下一页</el-button></div>
        <h3>登记新赛事</h3><p>按开局时间选实际赛季并冻结计分规则；未来开局不可提前结算。</p>
        <el-form label-width="110px" @submit.prevent="createGame">
          <el-form-item label="名称"><el-input v-model="gameForm.name" maxlength="64" :disabled="busy" /></el-form-item>
          <el-form-item label="赛制"><el-select v-model="gameForm.formatCode" :disabled="busy" :loading="busy" placeholder="先填开局时间，再选择赛制" no-data-text="暂无可选赛制：需先填写开局时间且该时间落在某个赛季内，并有启用的规则">
            <el-option v-for="rule in formats" :key="rule.formatCode" :label="rule.formatName" :value="rule.formatCode" />
          </el-select></el-form-item>
          <el-form-item label="开局时间"><el-date-picker v-model="gameForm.startTime" type="datetime" value-format="x" :disabled="busy" /><small>按当前设备时间选择；保存前确认窗口显示北京时间。</small></el-form-item>
          <el-form-item><el-button type="primary" native-type="submit" :disabled="writesBlocked || !tournamentsReady || !rulesReady || !hasPermission('bar:tournament:write')">确认登记</el-button></el-form-item>
        </el-form>
        <el-card v-if="detail" shadow="never" class="mt-20px">
          <template #header>{{ detail.name }} · {{ statuses[detail.status] }}</template>
          <h4>本场冻结规则</h4><pre>{{ detail.ruleSnapshot }}</pre>
          <template v-if="detail.status >= 2"><h4>已存结算结果</h4><pre>{{ detail.resultJson || '无结算结果' }}</pre></template>
          <template v-else>
            <el-alert v-if="!hasPermission('bar:asset:read')" title="选择结算会员需要酒馆资产查询权限，请店主配置后操作。" type="warning" :closable="false" />
            <MemberPicker v-model="newParticipant" :shop-id="shopId" :disabled="writesBlocked || !hasPermission('bar:asset:read')" />
            <el-button class="mt-12px" :disabled="writesBlocked || !newParticipant" @click="addParticipant">加入本场结算名单</el-button>
            <el-table :data="participants" class="mt-16px">
              <el-table-column prop="nickname" label="会员" /><el-table-column label="实际参赛"><template #default="{row}"><el-checkbox v-model="row.participated" :disabled="busy">已核对</el-checkbox></template></el-table-column>
              <el-table-column label="再入场次数"><template #default="{row}"><el-input-number v-model="row.rebuyCount" :min="0" :max="1000" :precision="0" :disabled="busy" /></template></el-table-column>
              <el-table-column label="前三名"><template #default="{row}"><el-select v-model="row.rank" clearable :disabled="busy" @clear="row.rank = null"><el-option v-for="rank in [1,2,3]" :key="rank" :label="`第${rank}名`" :value="rank" /></el-select></template></el-table-column>
              <el-table-column label="操作"><template #default="{row}"><el-button link :disabled="busy" @click="participants = participants.filter(p => p.userId !== row.userId)">移除</el-button></template></el-table-column>
            </el-table>
            <el-button class="mt-16px" type="primary" :disabled="writesBlocked || !hasPermission('bar:tournament:write')" @click="settle">确认由后端结算</el-button>
          </template>
        </el-card>
      </el-tab-pane>
      <el-tab-pane label="人工调分">
        <p>此操作可能触发段位礼包。先查询真实会员的积分流水，填写原因；结果不确定时必须先核对流水，不能重复点击调分。</p>
        <p>此处展示最近20条积分流水，完整流水可在会员资产页面分页查看。</p>
        <el-alert v-if="!hasPermission('bar:asset:read')" title="选择调分会员需要酒馆资产查询权限，请店主配置后操作。" type="warning" :closable="false" />
        <MemberPicker v-model="scoreMember" :shop-id="shopId" :disabled="busy || !hasPermission('bar:asset:read')" />
        <el-button class="mt-12px" :loading="scoreLoading" :disabled="busy || !scoreMember || !hasPermission('bar:score:read')" @click="loadScore">刷新积分流水</el-button>
        <p v-if="scoreError" role="alert">{{ scoreError }}</p>
        <el-table v-if="scoreReady" :data="scoreFlows" empty-text="暂无积分流水"><el-table-column prop="seasonId" label="赛季" /><el-table-column prop="delta" label="变动积分" /><el-table-column prop="afterScore" label="结果积分" /><el-table-column prop="reason" label="原因" /><el-table-column label="时间"><template #default="{row}">{{ formatBarDateTime(row.createTime) }}</template></el-table-column></el-table>
        <el-form label-width="110px" class="mt-16px" @submit.prevent="adjust">
          <el-form-item label="赛季"><el-select v-model="scoreForm.seasonId" :disabled="busy"><el-option v-for="season in seasons" :key="season.id" :label="season.name" :value="season.id" /></el-select></el-form-item>
          <el-form-item label="积分增减"><el-input-number v-model="scoreForm.delta" :min="-2147483648" :max="2147483647" :precision="0" :disabled="busy" /></el-form-item>
          <el-form-item label="原因"><el-input v-model="scoreForm.reason" maxlength="200" :disabled="busy" /></el-form-item>
          <el-form-item><el-button type="primary" native-type="submit" :disabled="writesBlocked || !scoreReady || !seasonsReady || !hasPermission('bar:score:write')">确认调分</el-button></el-form-item>
        </el-form>
      </el-tab-pane>
      <el-tab-pane v-if="hasPermission('bar:clock:template:query')" label="盲注模板" lazy><BlindTemplatePanel /></el-tab-pane>
      <el-tab-pane v-if="hasPermission('bar:format:write')" label="赛制与奖励" lazy><DealerFormatPanel /></el-tab-pane>
      <el-tab-pane v-if="hasPermission('bar:staffbind:write')" label="工作人员绑定" lazy><DealerStaffBindPanel /></el-tab-pane>
      <el-tab-pane v-if="hasPermission('bar:tournament:write')" label="结算审批" lazy><DealerApprovalPanel /></el-tab-pane>
    </el-tabs>
    <!-- 内测 #013：新增/编辑计分规则独立弹窗；保存/取消固定弹窗底部 -->
    <el-dialog v-model="ruleDialogVisible" :title="ruleDialogMode === 'edit' ? '编辑计分规则' : '新增计分规则'" width="min(560px, 94vw)" append-to-body>
      <el-form label-width="110px" @submit.prevent="submitRuleDialog">
        <el-form-item label="生效范围"><el-select v-model="ruleForm.seasonId" :disabled="busy"><el-option label="本店默认" :value="0" /><el-option v-for="season in seasons" :key="season.id" :label="season.name" :value="season.id" /></el-select></el-form-item>
        <el-form-item label="赛制代码"><el-input v-model="ruleForm.formatCode" maxlength="50" :disabled="busy" /></el-form-item>
        <el-form-item label="赛制名称"><el-input v-model="ruleForm.formatName" maxlength="50" :disabled="busy" /></el-form-item>
        <el-form-item v-for="field in pointFields" :key="field.key" :label="field.label"><el-input-number v-model="ruleForm[field.key]" :min="0" :max="10000" :precision="0" :disabled="busy" /></el-form-item>
        <el-form-item label="再入场分"><el-input-number v-model="ruleForm.rebuyPoint" :min="0" :max="10000" :precision="0" :disabled="busy" /></el-form-item>
        <el-form-item label="状态"><el-radio-group v-model="ruleForm.status" :disabled="busy"><el-radio :label="0">启用</el-radio><el-radio :label="1">停用</el-radio></el-radio-group></el-form-item>
        <el-form-item label="计分日"><el-select v-model="ruleScoreDayMode" :disabled="busy" clearable placeholder="未指定（跟随营业日）">
          <el-option v-for="day in WEEKDAY_OPTIONS" :key="day.value" :label="day.label" :value="day.value" />
          <el-option label="指定日期" value="DATE" />
        </el-select></el-form-item>
        <el-form-item v-if="ruleScoreDayMode === 'DATE'" label="指定日期"><el-date-picker v-model="ruleScoreDate" type="date" value-format="YYYY-MM-DD" :disabled="busy" /></el-form-item>
        <el-form-item label="计分时间"><el-time-picker :model-value="ruleScoreTime ?? undefined" format="HH:mm" placeholder="未指定" :disabled="busy || !ruleScoreDayMode" @update:model-value="value => ruleScoreTime = (value as Date | undefined) ?? null" /></el-form-item>
        <p class="rule-dialog-hint">保存后同范围同代码规则会被覆盖；已创建赛事继续使用原冻结快照。计分日/时间未指定时按营业日切分点归属（内测 #012）。</p>
      </el-form>
      <template #footer>
        <div class="rule-dialog-footer">
          <el-button @click="ruleDialogVisible = false" :disabled="busy">取 消</el-button>
          <el-button type="primary" :disabled="busy || !rulesReady || !hasPermission('bar:rule:write')" @click="submitRuleDialog">保 存</el-button>
        </div>
      </template>
    </el-dialog>
  </ContentWrap>
</template>
<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import BarShopPanel from '../BarShopPanel.vue'
import MemberPicker from '../members/MemberPicker.vue'
import DealerFormatPanel from './DealerFormatPanel.vue'
import BlindTemplatePanel from './BlindTemplatePanel.vue'
import DealerStaffBindPanel from './DealerStaffBindPanel.vue'
import DealerApprovalPanel from './DealerApprovalPanel.vue'
import { useBarContext } from '../useBarContext'
import { formatBarDateTime } from '../format'
import { useUserStore } from '@/store/modules/user'
import { seasonNoon, settlementItems, type Participant } from './validation'
import * as api from '@/api/bar/competition'
import * as membersApi from '@/api/bar/members'
const { shopId, hasPermission, loadContext } = useBarContext()
const userStore = useUserStore()
const loading = ref(false), busy = ref(false), uncertain = ref(false), reviewReady = ref(false), uncertainShopId = ref<number>(), uncertainUserId = ref<number>(), uncertainOperation = ref(''), notice = ref('')
const uncertainOwnerId = ref<number>()
const seasons = ref<api.Season[]>([]), seasonsReady = ref(false), rules = ref<api.ScoreRule[]>([]), rulesReady = ref(false)
const tournaments = ref<api.Tournament[]>([]), tournamentsReady = ref(false), page = ref(1), total = ref(0)
const errors = reactive({ seasons: '', rules: '', tournaments: '' })
const seasonForm = reactive({ name: '', start: '', end: '', ratio: 0, cap: 0 })
const pointFields = [{ key: 'seatPoint', label: '参赛分' }, { key: 'firstPoint', label: '第一名' }, { key: 'secondPoint', label: '第二名' }, { key: 'thirdPoint', label: '第三名' }, { key: 'firstWinPoint', label: '首胜分' }] as const
const ruleForm = reactive({ seasonId: 0, formatCode: '', formatName: '', seatPoint: 0, rebuyPoint: 0, firstPoint: 0, secondPoint: 0, thirdPoint: 0, firstWinPoint: 0, status: 0 })
// 内测 #013：新增/编辑共用弹窗；#012：计分日（周几或指定日期）+ 计分时间
const WEEKDAY_OPTIONS = [
  { value: 'SUN', label: '每周日' }, { value: 'MON', label: '每周一' }, { value: 'TUE', label: '每周二' },
  { value: 'WED', label: '每周三' }, { value: 'THU', label: '每周四' }, { value: 'FRI', label: '每周五' },
  { value: 'SAT', label: '每周六' }
] as const
const ruleDialogVisible = ref(false)
const ruleDialogMode = ref<'create' | 'edit'>('create')
const ruleDialogId = ref<number | null>(null)
const ruleScoreDayMode = ref<string>('')
const ruleScoreDate = ref<string>('')
const ruleScoreTime = ref<Date | null>(null)
const scoreScheduleLabel = (row: api.ScoreRule): string => {
  if (!row.scoreDay) return '未指定（按营业日）'
  const day = WEEKDAY_OPTIONS.find(item => item.value === row.scoreDay)
  const dayLabel = day ? day.label : row.scoreDay.startsWith('DATE:') ? `日期 ${row.scoreDay.slice(5)}` : row.scoreDay
  return row.scoreTime ? `${dayLabel} ${row.scoreTime}` : dayLabel
}
const timeToHHmm = (value: Date | null): string | null => {
  if (!value || !(value instanceof Date) || Number.isNaN(value.getTime())) return null
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(value.getHours())}:${pad(value.getMinutes())}`
}
const gameForm = reactive({ name: '', formatCode: '', startTime: '' })
const detail = ref<api.Tournament | null>(null), participants = ref<Participant[]>([]), newParticipant = ref<membersApi.BarMember | null>(null)
const scoreMember = ref<membersApi.BarMember | null>(null), scoreFlows = ref<membersApi.BarScoreFlow[]>([]), scoreReady = ref(false), scoreLoading = ref(false), scoreError = ref('')
const scoreForm = reactive({ seasonId: undefined as number | undefined, delta: 0, reason: '' })
const writesBlocked = computed(() => busy.value || loading.value || uncertain.value || !shopId.value)
const uncertainPermission = ref('')
const uncertainReadPermission = computed(() => uncertainPermission.value.endsWith(':write') ? uncertainPermission.value.replace(/:write$/, ':read') : '')
const canShowUncertainDetails = computed(() => {
  const currentUserId = userStore.getUser.id
  return uncertain.value && Number.isSafeInteger(currentUserId) && currentUserId > 0 && currentUserId === uncertainOwnerId.value &&
    shopId.value === uncertainShopId.value && Boolean(uncertainReadPermission.value) && hasPermission(uncertainReadPermission.value)
})
const uncertainMessage = computed(() => canShowUncertainDetails.value
  ? `门店${uncertainShopId.value}有一次写入结果待核对。请刷新并核对后台记录后再解除门禁。`
  : '有一次写入结果待核对。请由原操作账号切回原授权门店刷新并核对，当前上下文不能解除门禁。')
const formats = computed(() => {
  const start = Number(gameForm.startTime)
  const season = seasons.value.find(s => typeof s.startTime === 'number' && typeof s.endTime === 'number' && s.startTime <= start && start < s.endTime)
  if (!season) return []
  const defaults = rules.value.filter(r => r.status === 0 && r.seasonId === 0)
  const overrides = rules.value.filter(r => r.status === 0 && r.seasonId === season.id)
  return [...new Map([...defaults, ...overrides].map(r => [r.formatCode, r])).values()]
})
const statuses: Record<number, string> = { 0: '待开赛', 1: '进行中', 2: '已结算', 3: '已作废' }
let generation = 0, request = 0, detailRequest = 0, scoreRequest = 0

async function loadAll() {
  const shop = shopId.value, version = ++request, context = generation
  seasonsReady.value = rulesReady.value = tournamentsReady.value = reviewReady.value = false
  seasons.value = []; rules.value = []; tournaments.value = []; total.value = 0
  errors.seasons = errors.rules = errors.tournaments = ''
  if (!shop) return
  loading.value = true
  const results = await Promise.allSettled([
    hasPermission('bar:season:read') ? api.listSeasons(shop) : Promise.reject(Error()),
    hasPermission('bar:rule:read') ? api.listRules(shop) : Promise.reject(Error()),
    hasPermission('bar:tournament:read') ? api.listTournaments({ shopId: shop, pageNo: page.value, pageSize: 10 }) : Promise.reject(Error())
  ])
  if (context !== generation || version !== request) return
  const [s, r, t] = results
  if (s.status === 'fulfilled' && Array.isArray(s.value) && s.value.every(x => x.shopId === shop)) { seasons.value = s.value; seasonsReady.value = true }
  else errors.seasons = '赛季读取失败：可能是接口异常或无查询权限，请核对后重试。'
  if (r.status === 'fulfilled' && Array.isArray(r.value) && r.value.every(x => x.shopId === shop)) { rules.value = r.value; rulesReady.value = true }
  else errors.rules = '计分规则读取失败：可能是接口异常或无查询权限，请核对后重试。'
  if (t.status === 'fulfilled' && Array.isArray(t.value?.list) && Number.isSafeInteger(t.value.total) && t.value.list.every(x => x.shopId === shop)) { tournaments.value = t.value.list; total.value = t.value.total; tournamentsReady.value = true }
  else errors.tournaments = '赛事读取失败：可能是接口异常或无查询权限，请核对后重试。'
  loading.value = false
  if (detail.value && hasPermission('bar:tournament:read')) await openTournament(detail.value)
  if (scoreMember.value) await loadScore()
  if (context === generation && version === request) reviewReady.value = canShowUncertainDetails.value && shop === uncertainShopId.value && (uncertainPermission.value === 'bar:season:write' ? seasonsReady.value : uncertainPermission.value === 'bar:rule:write' ? rulesReady.value : uncertainPermission.value === 'bar:score:write' ? scoreReady.value && scoreMember.value?.id === uncertainUserId.value : tournamentsReady.value)
}
function markUncertain(permission: string, shop: number, operation: string, userId: number | undefined, ownerId: number) {
  if (!uncertain.value) {
    uncertain.value = true
    uncertainShopId.value = shop
    uncertainPermission.value = permission
    uncertainOperation.value = operation
    uncertainUserId.value = userId
    uncertainOwnerId.value = ownerId
  }
  reviewReady.value = false
  request++; loading.value = false
  detailRequest++; detail.value = null; participants.value = []
  scoreRequest++; scoreReady.value = false; scoreLoading.value = false; scoreFlows.value = []
  seasonsReady.value = rulesReady.value = tournamentsReady.value = false
  seasons.value = []; rules.value = []; tournaments.value = []; total.value = 0
  notice.value = '写入结果未确认，请由原操作账号切回原授权门店刷新并核对后台记录后再决定。'
}
async function performWrite(permission: string, description: string, guard: () => boolean, action: () => Promise<unknown>, reviewOperation = description, reviewUserId?: number) {
  const shop = shopId.value
  if (!shop || writesBlocked.value || !hasPermission(permission) || !guard()) return
  const version = generation
  const ownerId = userStore.getUser.id
  let submitted = false
  busy.value = true
  try {
    await ElMessageBox.confirm(description, '请核对后确认', { type: 'warning' })
    if (version !== generation || shop !== shopId.value || !hasPermission(permission) || !guard()) return
    submitted = true
    const result = await action()
    if (result == null || result === false) throw Error()
    if (version !== generation || shop !== shopId.value) { markUncertain(permission, shop, reviewOperation, reviewUserId, ownerId); return }
    notice.value = '后端已返回，正在读取真实记录确认。'
    await loadAll()
    if (version !== generation || shop !== shopId.value) markUncertain(permission, shop, reviewOperation, reviewUserId, ownerId)
  } catch (e) {
    if (submitted && e !== 'cancel' && e !== 'close') markUncertain(permission, shop, reviewOperation, reviewUserId, ownerId)
  } finally { busy.value = false }
}
async function acknowledge() {
  if (busy.value || !uncertain.value || !reviewReady.value || !canShowUncertainDetails.value) return
  const version = generation, shop = uncertainShopId.value, userId = uncertainUserId.value
  busy.value = true
  try {
    await ElMessageBox.confirm(`确认已切回门店${shop}，刷新并核对${uncertainOperation.value}${userId ? `（会员ID ${userId}）` : ''}对应的后台记录和流水？若已执行，请勿再次提交同一操作。`, '确认核对结果', { type: 'warning' })
    if (version === generation && shop === shopId.value && shop === uncertainShopId.value && reviewReady.value && canShowUncertainDetails.value &&
        (uncertainPermission.value !== 'bar:score:write' || (scoreMember.value?.id === userId && scoreReady.value))) {
      uncertain.value = false; uncertainShopId.value = undefined; uncertainUserId.value = undefined; uncertainOwnerId.value = undefined; uncertainOperation.value = ''; uncertainPermission.value = ''; notice.value = ''
    }
  } catch { /* Keep the uncertain state. */ } finally { busy.value = false }
}
async function createSeason() {
  if (!shopId.value) return
  const start = seasonNoon(seasonForm.start), end = seasonNoon(seasonForm.end)
  if (!seasonForm.name.trim() || seasonForm.name.trim().length > 64 || start == null || end == null || end <= start || !Number.isInteger(seasonForm.ratio) || seasonForm.ratio < 0 || seasonForm.ratio > 100 || !Number.isInteger(seasonForm.cap) || seasonForm.cap < 0 || seasonForm.cap > 2147483647) { ElMessage.warning('请填写有效赛季、起止日期与继承范围'); return }
  const data = { shopId: shopId.value, name: seasonForm.name.trim(), startTime: start, endTime: end, inheritRatio: seasonForm.ratio, inheritCap: seasonForm.cap }
  await performWrite('bar:season:write', `确认创建 ${data.name}，${seasonForm.start}12:00 至 ${seasonForm.end}12:00（北京时间），继承${data.inheritRatio}%、上限${data.inheritCap}分？`, () => seasonsReady.value, () => api.createSeason(data))
}
async function end(row: api.Season) {
  const shop = shopId.value
  if (!shop || row.shopId !== shop || row.status !== 0 || !seasons.value.some(s => s.id === row.id)) return
  await performWrite('bar:season:write', `确认结束赛季 ${row.name}？后端将检查结束时间与结算状态。`, () => seasonsReady.value, () => api.endSeason(shop, row.id))
}
function openRuleDialog(row: api.ScoreRule | null) {
  if (writesBlocked.value || !hasPermission('bar:rule:write')) return
  ruleDialogMode.value = row ? 'edit' : 'create'
  ruleDialogId.value = row ? row.id : null
  if (row) {
    Object.assign(ruleForm, {
      seasonId: row.seasonId, formatCode: row.formatCode, formatName: row.formatName,
      seatPoint: row.seatPoint, rebuyPoint: row.rebuyPoint, firstPoint: row.firstPoint,
      secondPoint: row.secondPoint, thirdPoint: row.thirdPoint, firstWinPoint: row.firstWinPoint,
      status: row.status
    })
    ruleScoreDayMode.value = row.scoreDay?.startsWith('DATE:') ? 'DATE' : (row.scoreDay || '')
    ruleScoreDate.value = row.scoreDay?.startsWith('DATE:') ? row.scoreDay.slice(5) : ''
    if (row.scoreTime) {
      const [h, m] = row.scoreTime.split(':').map(Number)
      const d = new Date(); d.setHours(h || 0, m || 0, 0, 0)
      ruleScoreTime.value = d
    } else ruleScoreTime.value = null
  } else {
    Object.assign(ruleForm, { seasonId: 0, formatCode: '', formatName: '', seatPoint: 0, rebuyPoint: 0, firstPoint: 0, secondPoint: 0, thirdPoint: 0, firstWinPoint: 0, status: 0 })
    ruleScoreDayMode.value = ''; ruleScoreDate.value = ''; ruleScoreTime.value = null
  }
  ruleDialogVisible.value = true
}
async function submitRuleDialog() {
  if (!shopId.value || !ruleForm.formatCode.trim() || ruleForm.formatCode.trim().length > 50 || !ruleForm.formatName.trim() || ruleForm.formatName.trim().length > 50 || pointFields.some(f => !Number.isInteger(ruleForm[f.key]) || ruleForm[f.key] < 0 || ruleForm[f.key] > 10000) || (ruleForm.seasonId !== 0 && !seasons.value.some(s => s.id === ruleForm.seasonId))) { ElMessage.warning('请完整填写规则、有效范围及0–10000的整数积分'); return }
  // 内测 #012：计分日/时间组装
  let scoreDay: string | null = null
  if (ruleScoreDayMode.value === 'DATE') {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(ruleScoreDate.value)) { ElMessage.warning('请选择计分日期'); return }
    scoreDay = `DATE:${ruleScoreDate.value}`
  } else if (ruleScoreDayMode.value) scoreDay = ruleScoreDayMode.value
  const scoreTime = scoreDay ? timeToHHmm(ruleScoreTime.value) : null
  if (scoreDay && ruleScoreTime.value && !scoreTime) { ElMessage.warning('计分时间格式无效'); return }
  const data = { ...ruleForm, shopId: shopId.value, formatCode: ruleForm.formatCode.trim(), formatName: ruleForm.formatName.trim(), scoreDay, scoreTime }
  // 内测 #013：同范围同代码冲突时明确提示覆盖或取消（编辑本行除外）
  const conflict = rules.value.find(r => r.seasonId === data.seasonId && r.formatCode === data.formatCode && r.id !== ruleDialogId.value)
  if (conflict && ruleDialogMode.value === 'create') {
    try {
      await ElMessageBox.confirm(`同范围已有同代码赛制「${conflict.formatName}」。确认覆盖？覆盖后新赛事使用新规则；已创建赛事继续使用原冻结快照。`, '赛制代码冲突', { type: 'warning', confirmButtonText: '覆盖', cancelButtonText: '取消' })
    } catch { return }
  }
  ruleDialogVisible.value = false
  await performWrite('bar:rule:write', `确认保存赛制 ${data.formatName}（${data.formatCode}）${data.status === 0 ? '并启用' : '为停用'}？同范围同代码规则会覆盖，已创建赛事不重算。`, () => rulesReady.value, () => api.saveRule(data))
}
async function removeRule(row: api.ScoreRule) {
  const shop = shopId.value
  if (!shop || writesBlocked.value || !hasPermission('bar:rule:write') || row.shopId !== shop) return
  try {
    await ElMessageBox.confirm(`确认删除赛制规则「${row.formatName}」（${row.formatCode}）？这是软删除：历史赛事记录保留，已创建赛事继续使用原冻结快照。`, '请核对后确认', { type: 'warning' })
  } catch { return }
  await performWrite('bar:rule:write', `确认删除赛制 ${row.formatName}？`, () => rulesReady.value, () => api.deleteRule(shop, row.id))
}
async function createGame() {
  const start = Number(gameForm.startTime)
  if (!shopId.value || !gameForm.name.trim() || gameForm.name.trim().length > 64 || !formats.value.some(r => r.formatCode === gameForm.formatCode) || !Number.isSafeInteger(start) || start <= 0) { ElMessage.warning('请先填写开局时间，再选择真实赛制和赛事名称'); return }
  const data = { shopId: shopId.value, name: gameForm.name.trim(), formatCode: gameForm.formatCode, startTime: start }
  await performWrite('bar:tournament:write', `确认登记 ${data.name}，开局时间 ${formatBarDateTime(start)}（北京时间）？后端按开局时间匹配赛季并冻结规则。`, () => tournamentsReady.value && rulesReady.value && seasonsReady.value, () => api.createTournament(data))
}
async function openTournament(row: api.Tournament) {
  const shop = shopId.value, version = ++detailRequest, context = generation
  if (!shop || row.shopId !== shop || !hasPermission('bar:tournament:read')) return
  if (detail.value?.id !== row.id) { detail.value = null; participants.value = []; newParticipant.value = null }
  try { const data = await api.getTournament(row.id); if (context !== generation || version !== detailRequest) return; if (data.shopId !== shop || data.id !== row.id) throw Error(); detail.value = data }
  catch { if (context === generation && version === detailRequest) { detail.value = null; notice.value = '赛事详情读取失败，结算已禁用。' } }
}
function addParticipant() {
  const member = newParticipant.value
  if (writesBlocked.value || !member || member.status !== 0 || participants.value.length >= 100 || participants.value.some(p => p.userId === member.id)) return
  participants.value.push({ userId: member.id, nickname: member.nickname, participated: false, rebuyCount: 0, rank: null }); newParticipant.value = null
}
async function settle() {
  const game = detail.value, items = settlementItems(participants.value)
  if (!game || game.shopId !== shopId.value || game.status >= 2 || !items) { ElMessage.warning('请核对有效参赛名单、再入场次数和不重复的前三名'); return }
  await performWrite('bar:tournament:write', `确认结算 ${game.name}，共${items.length}位已核对参赛会员？积分、任务和礼包由后端计算，不能重复结算。`, () => tournamentsReady.value && detail.value?.id === game.id && detail.value.status < 2, () => api.settleTournament(game.id, items))
}
async function voidGame(row: api.Tournament) {
  if (row.shopId !== shopId.value || row.status >= 2 || !tournaments.value.some(t => t.id === row.id)) return
  await performWrite('bar:tournament:write', `确认作废赛事 ${row.name}？作废后不能结算，不自动退款或回退已结算积分。`, () => tournamentsReady.value, () => api.voidTournament(row.id))
}
function changePage(delta: number) { if (!busy.value && !loading.value && page.value + delta >= 1 && ((page.value + delta - 1) * 10 < total.value)) { page.value += delta; loadAll() } }
async function loadScore() {
  const shop = shopId.value, member = scoreMember.value, version = ++scoreRequest, context = generation
  scoreReady.value = false; scoreFlows.value = []; scoreError.value = ''
  if (uncertain.value && uncertainPermission.value === 'bar:score:write') reviewReady.value = false
  if (!shop || !member || !hasPermission('bar:score:read')) return
  scoreLoading.value = true
  try { const data = await membersApi.getMemberScoreRecords({ shopId: shop, userId: member.id, pageNo: 1, pageSize: 20 }); if (context !== generation || version !== scoreRequest) return; if (!Array.isArray(data?.list)) throw Error(); scoreFlows.value = data.list; scoreReady.value = true; if (canShowUncertainDetails.value && uncertainPermission.value === 'bar:score:write' && shop === uncertainShopId.value && member.id === uncertainUserId.value) reviewReady.value = true }
  catch { if (context === generation && version === scoreRequest) scoreError.value = '积分流水读取失败，调分已禁用。' }
  finally { if (context === generation && version === scoreRequest) scoreLoading.value = false }
}
async function adjust() {
  const shop = shopId.value, member = scoreMember.value, season = scoreForm.seasonId, delta = scoreForm.delta, reason = scoreForm.reason.trim()
  if (!shop || !member || !season || !seasons.value.some(s => s.id === season) || !Number.isInteger(delta) || delta === 0 || delta < -2147483648 || delta > 2147483647 || !reason || reason.length > 200) { ElMessage.warning('请选真实会员与赛季，填写非零整数积分和原因'); return }
  const data = { shopId: shop, userId: member.id, seasonId: season, delta, reason }
  await performWrite('bar:score:write', `确认将 ${member.nickname} 在选定赛季的积分${delta > 0 ? '增加' : '扣减'}${Math.abs(delta)}分？可能触发礼包。原因：${reason}`, () => scoreReady.value && seasonsReady.value && scoreMember.value?.id === member.id, () => api.adjustScore(data), '人工调分', member.id)
}
watch(scoreMember, () => { scoreRequest++; scoreReady.value = false; scoreLoading.value = false; scoreFlows.value = []; scoreError.value = ''; if (uncertain.value && uncertainPermission.value === 'bar:score:write') reviewReady.value = false; if (scoreMember.value) loadScore() }, { flush: 'sync' })
watch(shopId, () => {
  generation++; request++; detailRequest++; scoreRequest++; loading.value = false; page.value = 1; detail.value = null; participants.value = []; newParticipant.value = null; scoreMember.value = null
  Object.assign(seasonForm, { name: '', start: '', end: '', ratio: 0, cap: 0 })
  Object.assign(ruleForm, { seasonId: 0, formatCode: '', formatName: '', seatPoint: 0, rebuyPoint: 0, firstPoint: 0, secondPoint: 0, thirdPoint: 0, firstWinPoint: 0 })
  Object.assign(gameForm, { name: '', formatCode: '', startTime: '' }); Object.assign(scoreForm, { seasonId: undefined, delta: 0, reason: '' })
  if (!uncertain.value) notice.value = ''
  loadAll()
}, { flush: 'sync' })
onMounted(async () => { await loadContext(); if (!loading.value && !seasonsReady.value) await loadAll() })
</script>
<style scoped>
.rules-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin: 12px 0 8px; }
.rules-toolbar-tip { color: var(--el-text-color-secondary); font-size: 12px; }
.rule-dialog-hint { margin: 0; color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.6; }
.rule-dialog-footer { display: flex; justify-content: flex-end; gap: 8px; }
</style>
<style scoped>pre { white-space: pre-wrap; overflow-wrap: anywhere; font-size: 13px; padding: 12px; border-radius: 8px; background: var(--el-fill-color-light); } h3 { margin-top: 28px; } small { color: var(--el-text-color-secondary); } .el-form { max-width: 800px; }</style>
