<template>
  <section class="member-picker" aria-label="会员选择">
    <div class="picker-search">
      <el-input
        v-model="nickname"
        maxlength="32"
        :disabled="disabled || !shopId"
        clearable
        placeholder="输入会员昵称（2–32字符）"
        @keyup.enter="search"
      />
      <el-button type="primary" :loading="searching" :disabled="disabled || !shopId" @click="search">
        {{ searchState === 'success' || searchState === 'empty' ? '刷新结果' : '搜索会员' }}
      </el-button>
      <el-button v-if="modelValue" :disabled="disabled" @click="clearSelection">更换会员</el-button>
    </div>
    <p class="picker-hint">按昵称查询真实会员；接口最多返回 50 位，请缩小昵称范围。系统不会接受手填会员 ID。</p>
    <el-alert v-if="searchState === 'error'" :title="searchError" type="error" :closable="false" show-icon />
    <el-alert v-else-if="searchState === 'empty'" title="没有找到匹配会员，请检查昵称后重试。" type="info" :closable="false" show-icon />
    <div v-if="searchState === 'success' && results.length" class="result-table">
      <el-table :data="results" row-key="id" size="small" max-height="280">
        <el-table-column prop="nickname" label="昵称" min-width="140" />
        <el-table-column prop="id" label="会员编号" width="120" />
        <el-table-column label="状态" width="100">
          <template #default="scope">{{ statusLabel(scope.row.status) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="scope">
            <el-button link type="primary" :disabled="disabled || scope.row.status !== 0" @click="selectMember(scope.row)">
              选择
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>
    <div v-if="modelValue" class="selected-member">
      <span>当前会员</span>
      <strong>{{ modelValue.nickname || '未设置昵称' }}</strong>
      <span>ID {{ modelValue.id }}</span>
      <el-tag :type="modelValue.status === 0 ? 'success' : 'danger'" size="small">{{ statusLabel(modelValue.status) }}</el-tag>
    </div>
  </section>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import * as MemberApi from '@/api/bar/members'
import type { BarMember } from '@/api/bar/members'

const props = defineProps<{
  modelValue: BarMember | null
  shopId?: number
  disabled?: boolean
}>()
const emit = defineEmits<{
  (event: 'update:modelValue', member: BarMember | null): void
}>()

const nickname = ref('')
const results = ref<BarMember[]>([])
const searchState = ref<'idle' | 'loading' | 'success' | 'empty' | 'error'>('idle')
const searchError = ref('')
let searchVersion = 0
const searching = ref(false)

const validNickname = (value: string) => {
  const trimmed = value.trim()
  return trimmed.length >= 2 && trimmed.length <= 32 ? trimmed : null
}
const statusLabel = (status: number) => status === 0 ? '启用' : status === 1 ? '停用' : `未知（${status}）`

watch(() => props.shopId, () => {
  searchVersion++
  nickname.value = ''
  results.value = []
  searchError.value = ''
  searchState.value = 'idle'
  searching.value = false
  emit('update:modelValue', null)
}, { flush: 'sync' })

async function search() {
  if (props.disabled || !Number.isSafeInteger(props.shopId) || (props.shopId ?? 0) <= 0 || searching.value) return
  const query = validNickname(nickname.value)
  if (!query) {
    results.value = []
    searchState.value = 'error'
    searchError.value = '昵称长度需为 2–32 个字符。'
    return
  }
  const version = ++searchVersion
  const shopId = props.shopId!
  searching.value = true
  results.value = []
  searchError.value = ''
  searchState.value = 'loading'
  try {
    const data = await MemberApi.searchMembers(shopId, query)
    if (version !== searchVersion || shopId !== props.shopId) return
    if (!Array.isArray(data) || data.some(member => !Number.isSafeInteger(member?.id) || member.id <= 0 || typeof member.nickname !== 'string')) {
      throw new Error('会员查询返回数据格式异常。')
    }
    results.value = data.slice(0, 50)
    searchState.value = results.value.length ? 'success' : 'empty'
  } catch {
    if (version !== searchVersion || shopId !== props.shopId) return
    searchError.value = '会员查询失败，请重试。'
    searchState.value = 'error'
  } finally {
    if (version === searchVersion) searching.value = false
  }
}

function selectMember(member: BarMember) {
  if (props.disabled || member.status !== 0 || !Number.isSafeInteger(member.id) || member.id <= 0) return
  const returned = searchState.value === 'success' && results.value.find(item => item.id === member.id && item.status === 0)
  if (returned) emit('update:modelValue', returned)
}

function clearSelection() {
  if (props.disabled) return
  emit('update:modelValue', null)
}

defineExpose({ search, selectMember, validNickname, results, searchState, searchError, nickname, searching })
</script>

<style scoped>
.member-picker { display: grid; gap: 10px; }
.picker-search { display: flex; flex-wrap: wrap; gap: 8px; }
.picker-search .el-input { width: min(360px, 100%); }
.picker-hint { margin: 0; color: var(--el-text-color-secondary); font-size: 13px; }
.result-table { min-width: 0; }
.selected-member { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; padding: 10px 12px; border: 1px solid var(--el-border-color); border-radius: 6px; background: var(--el-fill-color-lighter); }
.selected-member span { color: var(--el-text-color-secondary); font-size: 13px; }
</style>
