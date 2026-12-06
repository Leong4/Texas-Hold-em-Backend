<template>
  <div class="river-product-workspace">
    <header class="workspace-heading">
      <div>
        <div class="workspace-eyebrow">商城运营 / 商品</div>
        <h1>商品管理</h1>
        <p>维护商城商品、SKU 规格与库存；商品售价、水卡兑换价与套餐赠送数量分别配置。</p>
      </div>
      <div class="heading-count">
        <span class="heading-count__value">{{ total }}</span>
        <span>条符合条件</span>
      </div>
    </header>

    <div class="product-layout">
      <aside class="category-panel">
        <div class="category-heading">
          <span class="section-kicker">商品目录</span>
          <h2>分类筛选</h2>
        </div>
        <CateTree @node-click="handleDeptNodeClick" />
      </aside>

      <main class="product-main">
        <ContentWrap class="workspace-panel">
          <el-form
            ref="queryFormRef"
            :model="queryParams"
            class="search-form"
            label-position="top"
            @submit.prevent
          >
            <div class="search-grid">
              <el-form-item label="商品名称" prop="storeName">
                <el-input
                  v-model="queryParams.storeName"
                  placeholder="搜索商品名称"
                  clearable
                  @keyup.enter="handleQuery"
                />
              </el-form-item>
              <el-form-item label="商城门店" prop="shopName">
                <el-input
                  v-model="queryParams.shopName"
                  placeholder="搜索商城门店名称"
                  clearable
                  @keyup.enter="handleQuery"
                />
              </el-form-item>
              <div class="search-actions">
                <el-button type="primary" @click="handleQuery">
                  <Icon icon="ep:search" class="mr-5px" />
                  搜索商品
                </el-button>
                <el-button @click="resetQuery">
                  <Icon icon="ep:refresh" class="mr-5px" />
                  重置条件
                </el-button>
                <el-button
                  type="primary"
                  plain
                  @click="openForm('create')"
                  v-hasPermi="['shop:store-product:create']"
                >
                  <Icon icon="ep:plus" class="mr-5px" />
                  新增商品
                </el-button>
              </div>
            </div>
          </el-form>
        </ContentWrap>

        <el-alert
          v-if="queryError"
          class="query-error"
          title="商品读取失败，当前列表已清空。请检查网络或权限后重试。"
          type="error"
          show-icon
          :closable="false"
        >
          <el-button link type="primary" @click="getList">重新读取</el-button>
        </el-alert>

        <ContentWrap class="workspace-panel table-panel">
          <div class="table-toolbar">
            <div class="product-tabs">
              <el-tabs v-model="activeName" class="state-tabs" @tab-click="handleClick">
                <el-tab-pane
                  v-for="item in tableTabs"
                  :key="item.name"
                  :label="item.title"
                  :name="item.name"
                />
              </el-tabs>
              <span class="result-count">当前 {{ total }} 条</span>
            </div>
            <el-button :loading="loading" @click="getList">
              <Icon icon="ep:refresh" class="mr-5px" />
              刷新
            </el-button>
          </div>

          <el-table
            v-loading="loading"
            :data="list"
            class="products-table"
            row-key="id"
            empty-text="暂无符合条件的商品"
          >
            <el-table-column label="商品" min-width="250">
              <template #default="{ row }">
                <div class="product-identity">
                  <el-image
                    v-if="row.image"
                    :src="productImageSrc(row.image)"
                    :preview-src-list="[row.image]"
                    :initial-index="0"
                    :preview-teleported="true"
                    fit="cover"
                    class="product-image"
                    @error="markProductImageError(row.image)"
                  >
                    <template #error>
                      <div class="product-image-error">
                        <span>图片加载失败</span>
                        <el-button link type="primary" size="small" @click="retryProductImage(row.image)">
                          重试
                        </el-button>
                      </div>
                    </template>
                  </el-image>
                  <div class="product-copy">
                    <strong>{{ row.storeName || '商品名称待确认' }}</strong>
                    <span>ID {{ row.id }}</span>
                    <el-tag v-if="row.specType" size="small" effect="plain">多规格 SKU</el-tag>
                    <el-tag v-else size="small" effect="plain" type="info">单规格</el-tag>
                  </div>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="商城门店" min-width="145">
              <template #default="{ row }">
                <div class="cell-primary">{{ row.shopName || '门店信息待确认' }}</div>
                <div v-if="row.shopId != null" class="cell-secondary">门店 ID {{ row.shopId }}</div>
              </template>
            </el-table-column>

            <el-table-column label="商城售价" min-width="120">
              <template #default="{ row }">
                <span class="price-value">{{ formatMoney(row.price) }}</span>
                <span v-if="row.unitName" class="cell-secondary"> / {{ row.unitName }}</span>
              </template>
            </el-table-column>

            <el-table-column label="销量 / 库存" min-width="140">
              <template #default="{ row }">
                <div class="cell-primary">{{ formatCount(row.sales) }} 件已售</div>
                <div class="cell-secondary">
                  <el-tag
                    v-if="stockBadge(row.stock) === 'soldout'"
                    type="danger"
                    size="small"
                    effect="light"
                  >
                    已售罄
                  </el-tag>
                  <el-tag
                    v-else-if="stockBadge(row.stock) === 'low'"
                    type="warning"
                    size="small"
                    effect="light"
                  >
                    低库存
                  </el-tag>
                  <template v-else>库存 {{ formatCount(row.stock) }}</template>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="上架状态" min-width="110">
              <template #default="{ row }">
                <el-tag
                  :type="isListed(row.isShow) ? 'success' : 'info'"
                  effect="light"
                  class="sale-state"
                  v-hasPermi="['shop:store-product:update']"
                  @click="onSale(row.id, row.isShow)"
                >
                  {{ isListed(row.isShow) ? '已上架 · 点击下架' : '未上架 · 点击上架' }}
                </el-tag>
              </template>
            </el-table-column>

            <el-table-column
              label="创建时间"
              align="left"
              min-width="155"
              prop="createTime"
              :formatter="dateFormatter"
            />

            <el-table-column label="操作" fixed="right" width="240">
              <template #default="{ row }">
                <div class="action-area">
                  <el-button
                    link
                    type="primary"
                    @click="openForm('update', row.id)"
                    v-hasPermi="['shop:store-product:update']"
                  >
                    编辑 SKU
                  </el-button>
                  <el-button
                    link
                    type="primary"
                    @click="openCateDialog(row)"
                    v-hasPermi="['shop:store-product:update']"
                  >
                    分类挂载
                  </el-button>
                  <el-button
                    link
                    type="danger"
                    @click="handleDelete(row.id)"
                    v-hasPermi="['shop:store-product:delete']"
                  >
                    删除
                  </el-button>
                  <el-button
                    link
                    type="primary"
                    @click="openGrantForm(row)"
                    v-hasPermi="['bar:asset:read']"
                  >
                    套餐自动赠送
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>

          <Pagination
            :total="total"
            v-model:page="queryParams.pageNo"
            v-model:limit="queryParams.pageSize"
            @pagination="getList"
          />
        </ContentWrap>
      </main>
    </div>

    <StoreProductForm ref="formRef" @success="getList" />
    <ProductGrantForm ref="grantFormRef" />

    <!-- 内测 #005：分类挂载弹窗 —— 从列表直接选择分类并写回 cate_id -->
    <el-dialog v-model="cateDialogVisible" title="分类挂载" width="420px" append-to-body>
      <div v-if="cateProduct" class="cate-mount-info">
        商品：{{ cateProduct.storeName || `ID ${cateProduct.id}` }}
      </div>
      <el-select
        v-model="cateSelectedId"
        class="cate-mount-select"
        placeholder="请选择要挂载的分类"
        filterable
      >
        <el-option
          v-for="item in cateOptions"
          :key="item.id"
          :label="item.name"
          :value="String(item.id)"
        />
      </el-select>
      <template #footer>
        <el-button @click="cateDialogVisible = false">取 消</el-button>
        <el-button type="primary" :loading="cateSaving" @click="saveCateMount">保 存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts" name="StoreProduct">
import { checkPermi } from '@/utils/permission'
import { dateFormatter } from '@/utils/formatTime'
import * as StoreProductApi from '@/api/mall/product/product'
import * as ProductCategoryApi from '@/api/mall/product/category'
import StoreProductForm from './StoreProductForm.vue'
import ProductGrantForm from './ProductGrantForm.vue'
import CateTree from './CateTree.vue'
import type { TabsPaneContext } from 'element-plus'

type StoreProductRow = StoreProductApi.StoreProductVO & {
  shopId?: number
  shopName?: string
}

const message = useMessage()
const { t } = useI18n()
const loading = ref(true)
const queryError = ref(false)
const total = ref(0)
const list = ref<StoreProductRow[]>([])
const queryParams = reactive<StoreProductApi.StoreProductPageReqVO>({
  pageNo: 1,
  pageSize: 10,
  storeName: null,
  isPostage: null,
  isShow: '1',
  stock: '1',
  cateId: null,
  shopName: null
})
const queryFormRef = ref()
const activeName = ref('1')
const tableTabs = [
  { title: '已上架', name: '1' },
  { title: '待上架', name: '2' },
  { title: '已售罄', name: '3' }
] as const

let requestVersion = 0

const isListed = (value: unknown) => value === true || value === 1 || value === '1'
const formatMoney = (value: unknown) => {
  if (typeof value === 'number' && Number.isFinite(value)) return '￥' + value.toFixed(2)
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value)
    if (Number.isFinite(parsed)) return '￥' + parsed.toFixed(2)
  }
  return '售价待确认'
}
// 内测 #005：库存 null/undefined 表示不限库存，显示「不限」
const formatCount = (value: unknown) => {
  if (value === null || value === undefined) return '不限'
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value < 0) return '待确认'
  return String(value)
}
/** 内测 #005：库存标识 —— 0=已售罄（红）、1-5=低库存（橙），其余不加标识 */
const stockBadge = (value: unknown): '' | 'soldout' | 'low' => {
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value < 0) return ''
  if (value === 0) return 'soldout'
  if (value <= 5) return 'low'
  return ''
}

// 商品缩略图加载失败重试：重试时附加缓存穿透参数重新加载
const failedImageUrls = ref<string[]>([])
const retryImageMap = ref<Record<string, string>>({})
const productImageSrc = (url: string) => retryImageMap.value[url] || url
const markProductImageError = (url: string) => {
  if (!url || failedImageUrls.value.includes(url)) return
  failedImageUrls.value.push(url)
}
const retryProductImage = (url: string) => {
  if (!url) return
  retryImageMap.value = {
    ...retryImageMap.value,
    [url]: url + (url.includes('?') ? '&' : '?') + 'r=' + Date.now()
  }
  failedImageUrls.value = failedImageUrls.value.filter((item) => item !== url)
}

const getList = async () => {
  const currentVersion = ++requestVersion
  const params: StoreProductApi.StoreProductPageReqVO = { ...queryParams }
  loading.value = true
  queryError.value = false
  try {
    const data = await StoreProductApi.getStoreProductPage(params)
    if (currentVersion !== requestVersion) return
    if (!data || !Array.isArray(data.list) || typeof data.total !== 'number') {
      throw new Error('商品列表响应格式无效')
    }
    list.value = data.list
    total.value = data.total
  } catch {
    if (currentVersion === requestVersion) {
      list.value = []
      total.value = 0
      queryError.value = true
    }
  } finally {
    if (currentVersion === requestVersion) loading.value = false
  }
}

const handleDeptNodeClick = async (row: { id?: string | number } | null | undefined) => {
  if (row?.id == null) return
  queryParams.cateId = String(row.id)
  queryParams.pageNo = 1
  return getList()
}

const handleClick = (tab: TabsPaneContext) => {
  if (tab.paneName === '1') {
    queryParams.isShow = '1'
    queryParams.stock = '1'
  } else if (tab.paneName === '2') {
    queryParams.isShow = '0'
    queryParams.stock = '1'
  } else if (tab.paneName === '3') {
    queryParams.isShow = '1'
    queryParams.stock = '0'
  } else {
    return
  }
  queryParams.pageNo = 1
  return getList()
}

const handleQuery = () => {
  queryParams.pageNo = 1
  return getList()
}
const resetQuery = () => {
  queryFormRef.value?.resetFields()
  return handleQuery()
}

const formRef = ref()
const openForm = (type: string, id?: number) => {
  const permission = type === 'create'
    ? 'shop:store-product:create'
    : type === 'update'
      ? 'shop:store-product:update'
      : undefined
  if (permission && !checkPermi([permission])) return
  formRef.value.open(type, id)
}
const grantFormRef = ref()
const openGrantForm = (row: StoreProductRow) => {
  grantFormRef.value.open(row)
}

/** 内测 #005：分类挂载 —— 选择分类后调用商品更新接口把 cate_id 写回 */
const cateDialogVisible = ref(false)
const cateSaving = ref(false)
const cateOptions = ref<ProductCategoryApi.CategoryVO[]>([])
const cateProduct = ref<StoreProductRow | null>(null)
const cateSelectedId = ref('')

const openCateDialog = async (row: StoreProductRow) => {
  if (!checkPermi(['shop:store-product:update'])) return
  cateProduct.value = row
  // 行数据 cate_id 为逗号分隔字符串，取第一个 id 匹配当前分类回显
  cateSelectedId.value = row.cateId != null ? (String(row.cateId).split(',')[0]?.trim() ?? '') : ''
  cateDialogVisible.value = true
  if (cateOptions.value.length) return
  try {
    cateOptions.value = await ProductCategoryApi.getCategoryList('')
  } catch {
    cateOptions.value = []
  }
}

const saveCateMount = async () => {
  const row = cateProduct.value
  if (!row) return
  if (!cateSelectedId.value) {
    message.warning('请选择要挂载的分类')
    return
  }
  cateSaving.value = true
  try {
    // 最小 payload：PUT /update 是按非空字段 updateById，只带 id + cateId 避免覆盖其他列
    await StoreProductApi.updateStoreProduct({ id: row.id, cateId: cateSelectedId.value } as never)
    message.success('分类挂载已保存')
    cateDialogVisible.value = false
    await getList()
  } finally {
    cateSaving.value = false
  }
}

/** 保留商品上下架确认和成功后刷新行为。 */
const onSale = async (id: number, isShow: unknown) => {
  if (!checkPermi(['shop:store-product:update'])) return
  try {
    await message.confirm('确定要上下架？')
    await StoreProductApi.saleStoreProduct(id, isShow)
    message.success('操作成功')
    await getList()
  } catch {}
}

const handleDelete = async (id: number) => {
  if (!checkPermi(['shop:store-product:delete'])) return
  try {
    await message.delConfirm()
    await StoreProductApi.deleteStoreProduct(id)
    message.success(t('common.delSuccess'))
    await getList()
  } catch {}
}

onMounted(() => {
  void getList()
})
</script>

<style scoped>
.river-product-workspace {
  display: grid;
  gap: 16px;
  color: var(--el-text-color-primary);
}

.workspace-heading {
  display: flex;
  align-items: end;
  justify-content: space-between;
  gap: 24px;
  padding: 4px 2px 2px;
}

.workspace-eyebrow,
.section-kicker {
  margin-bottom: 6px;
  color: var(--el-color-primary);
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.08em;
}

.workspace-heading h1,
.category-heading h2 {
  margin: 0;
  color: var(--el-text-color-primary);
  font-weight: 700;
}

.workspace-heading h1 {
  font-size: 25px;
  line-height: 1.25;
}

.workspace-heading p {
  margin: 7px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.heading-count {
  display: flex;
  align-items: baseline;
  gap: 8px;
  white-space: nowrap;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.heading-count__value {
  color: var(--el-text-color-primary);
  font-size: 22px;
  font-weight: 700;
}

.product-layout {
  display: grid;
  grid-template-columns: minmax(190px, 230px) minmax(0, 1fr);
  align-items: start;
  gap: 16px;
}

.category-panel,
.workspace-panel {
  min-width: 0;
  border: 1px solid var(--el-border-color);
  border-radius: 10px;
}

.category-panel {
  padding: 16px;
  background: var(--el-bg-color);
}

.category-heading {
  margin-bottom: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--el-border-color);
}

.section-kicker {
  display: block;
  margin-bottom: 5px;
}

.category-heading h2 {
  font-size: 15px;
}

.product-main {
  display: grid;
  min-width: 0;
  gap: 16px;
}

.search-form {
  margin-bottom: -4px;
}

.search-grid {
  display: grid;
  grid-template-columns: minmax(190px, 1fr) minmax(190px, 1fr) auto;
  align-items: end;
  gap: 0 16px;
}

.search-grid :deep(.el-form-item) {
  margin-bottom: 5px;
}

.search-grid :deep(.el-form-item__label) {
  padding-bottom: 4px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.search-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: end;
  gap: 8px;
  padding-bottom: 5px;
}

.query-error {
  border: 1px solid var(--el-color-danger-light-5);
  border-radius: 10px;
}

.table-panel {
  overflow: hidden;
}

.table-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 11px;
}

.product-tabs {
  display: flex;
  align-items: center;
  gap: 18px;
  min-width: 0;
}

.state-tabs :deep(.el-tabs__header) {
  margin: 0;
}

.state-tabs :deep(.el-tabs__content) {
  display: none;
}

.state-tabs :deep(.el-tabs__nav-wrap::after) {
  background-color: var(--el-border-color);
}

.result-count {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  white-space: nowrap;
}

.cate-mount-info {
  margin-bottom: 12px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.cate-mount-select {
  width: 100%;
}

.products-table {
  width: 100%;
}

.products-table :deep(.el-table__header th) {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  font-weight: 650;
}

.products-table :deep(.el-table__cell) {
  padding: 12px 0;
}

.product-identity {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.product-image {
  flex: 0 0 52px;
  width: 52px;
  height: 52px;
  border-radius: 8px;
}

.product-image-error {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  font-size: 11px;
  text-align: center;
  color: var(--el-text-color-secondary);
}

.product-copy {
  display: grid;
  min-width: 0;
  justify-items: start;
  gap: 4px;
}

.product-copy strong,
.cell-primary {
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 650;
}

.product-copy strong {
  overflow-wrap: anywhere;
}

.product-copy > span,
.cell-secondary {
  color: var(--el-text-color-secondary);
  font-size: 11px;
  line-height: 1.5;
}

.price-value {
  color: var(--el-text-color-primary);
  font-size: 14px;
  font-weight: 700;
}

.sale-state {
  cursor: pointer;
  border-radius: 8px;
}

.action-area {
  display: flex;
  flex-wrap: wrap;
  gap: 2px 8px;
}

@media (max-width: 1100px) {
  .product-layout {
    grid-template-columns: 180px minmax(0, 1fr);
    gap: 12px;
  }

  .search-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .search-actions {
    grid-column: 1 / -1;
    justify-content: flex-start;
    padding-top: 4px;
  }
}

@media (max-width: 760px) {
  .workspace-heading {
    align-items: flex-start;
  }

  .workspace-heading h1 {
    font-size: 22px;
  }

  .heading-count {
    gap: 4px;
    font-size: 11px;
  }

  .heading-count__value {
    font-size: 18px;
  }

  .product-layout {
    grid-template-columns: 1fr;
  }

  .category-panel {
    padding: 12px;
  }

  .category-heading {
    margin-bottom: 8px;
    padding-bottom: 8px;
  }

  .table-toolbar,
  .product-tabs {
    align-items: flex-start;
  }

  .product-tabs {
    flex-direction: column;
    gap: 2px;
  }

  .search-grid {
    grid-template-columns: 1fr;
  }

  .search-actions {
    grid-column: auto;
  }

  .products-table {
    min-width: 900px;
  }
}
</style>
