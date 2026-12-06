<template>
  <section class="product-picker" aria-label="商品选择">
    <div class="picker-search">
      <el-input
        v-model="productName"
        maxlength="32"
        :disabled="disabled"
        clearable
        placeholder="输入商品名称搜索"
        @keyup.enter="search"
      />
      <el-button type="primary" :loading="searching" :disabled="disabled" @click="search">
        {{ searchState === 'success' || searchState === 'empty' ? '刷新结果' : '搜索商品' }}
      </el-button>
    </div>
    <p class="picker-hint">按商品名称查询本店商城商品；接口最多返回 50 条，请缩小名称范围。已选商品 {{ selectedCount }}/50，重复选择自动去重。</p>
    <el-alert v-if="searchState === 'error'" :title="searchError" type="error" :closable="false" show-icon />
    <el-alert v-else-if="searchState === 'empty'" title="没有找到匹配商品，请检查名称后重试。" type="info" :closable="false" show-icon />
    <div v-if="searchState === 'success' && results.length" class="result-table">
      <el-table :data="results" row-key="id" size="small" max-height="280">
        <el-table-column prop="storeName" label="商品名称" min-width="160" />
        <el-table-column prop="shopName" label="所属门店" min-width="120" />
        <el-table-column label="状态" width="100">
          <template #default="scope">
            <el-tag v-if="isSameShop(scope.row)" type="success" size="small">本店商品</el-tag>
            <el-tag v-else type="info" size="small">非本店</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="scope">
            <el-button link type="primary" :disabled="disabled || !isSameShop(scope.row) || isSelected(scope.row)" @click="selectProduct(scope.row)">
              {{ isSelected(scope.row) ? '已选' : '选择' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>
    <div v-if="selectedProducts.length" class="selected-products">
      <span>已选商品</span>
      <el-tag
        v-for="item in selectedProducts"
        :key="item.id"
        closable
        size="small"
        @close="removeProduct(item.id)"
      >
        {{ item.storeName }}
      </el-tag>
    </div>
  </section>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import * as ProductApi from '@/api/mall/product/product'
import { MAX_SCOPE_PRODUCT_COUNT, type CouponScopeProduct } from '@/api/mall/coupon/'

const props = defineProps<{
  modelValue: CouponScopeProduct[]
  /** 本店商城 id：仅本店商品可加入券适用范围 */
  mallShopId?: number
  disabled?: boolean
}>()
const emit = defineEmits<{
  (event: 'update:modelValue', products: CouponScopeProduct[]): void
}>()

/** 商品分页返回行（列表接口附带门店字段，用于本店过滤） */
type ProductRow = ProductApi.StoreProductVO & { shopId?: number; shopName?: string }

const productName = ref('')
const results = ref<ProductRow[]>([])
const searchState = ref<'idle' | 'loading' | 'success' | 'empty' | 'error'>('idle')
const searchError = ref('')
const searching = ref(false)
let searchVersion = 0

const selectedProducts = computed(() => props.modelValue)
const selectedCount = computed(() => props.modelValue.length)

/** 仅本店商城的商品允许加入适用范围 */
const isSameShop = (row: ProductRow) =>
  Number.isSafeInteger(props.mallShopId) && Number(props.mallShopId) > 0 && row.shopId === props.mallShopId

const isSelected = (row: ProductRow) => props.modelValue.some(item => item.id === row.id)

async function search() {
  if (props.disabled || searching.value) return
  const query = productName.value.trim()
  if (!query) {
    results.value = []
    searchState.value = 'error'
    searchError.value = '请先输入商品名称。'
    return
  }
  const version = ++searchVersion
  searching.value = true
  results.value = []
  searchError.value = ''
  searchState.value = 'loading'
  try {
    const data = await ProductApi.getStoreProductPage({ pageNo: 1, pageSize: 50, storeName: query })
    if (version !== searchVersion) return
    if (!data || !Array.isArray(data.list)) throw new Error('商品查询返回数据格式异常。')
    results.value = data.list.slice(0, 50)
    searchState.value = results.value.length ? 'success' : 'empty'
  } catch {
    if (version !== searchVersion) return
    searchError.value = '商品查询失败，请重试。'
    searchState.value = 'error'
  } finally {
    if (version === searchVersion) searching.value = false
  }
}

/** 选择商品：按 id 去重，超出上限时拒绝 */
function selectProduct(row: ProductRow) {
  if (props.disabled || !isSameShop(row) || isSelected(row)) return
  if (!Number.isSafeInteger(row.id) || row.id <= 0) return
  if (props.modelValue.length >= MAX_SCOPE_PRODUCT_COUNT) {
    searchError.value = `最多选择 ${MAX_SCOPE_PRODUCT_COUNT} 个商品。`
    searchState.value = 'error'
    return
  }
  emit('update:modelValue', [...props.modelValue, { id: row.id, storeName: row.storeName }])
}

function removeProduct(id: number) {
  if (props.disabled) return
  emit('update:modelValue', props.modelValue.filter(item => item.id !== id))
}

defineExpose({ search, selectProduct, removeProduct, results, searchState, searchError, productName, searching })
</script>

<style scoped>
.product-picker { display: grid; gap: 10px; }
.picker-search { display: flex; flex-wrap: wrap; gap: 8px; }
.picker-search .el-input { width: min(360px, 100%); }
.picker-hint { margin: 0; color: var(--el-text-color-secondary); font-size: 13px; }
.result-table { min-width: 0; }
.selected-products { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; padding: 10px 12px; border: 1px solid var(--el-border-color); border-radius: 6px; background: var(--el-fill-color-lighter); }
.selected-products span { color: var(--el-text-color-secondary); font-size: 13px; }
</style>
