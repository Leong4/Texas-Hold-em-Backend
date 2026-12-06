<template>
  <header class="coupon-page-heading"><h1>优惠券设置与发放</h1><p>先配置券的面值、有效期和发行数量，再在列表为指定会员发放；水卡与入场券在独立账本管理。</p></header>
  <el-alert v-if="listError" title="优惠券读取失败，请重新加载；当前列表已清空。" type="error" :closable="false" show-icon><el-button link @click="getList">重新加载</el-button></el-alert>
  <ContentWrap>
    <!-- 搜索工作栏 -->
    <el-form
      class="-mb-15px"
      :model="queryParams"
      ref="queryFormRef"
      :inline="true"
      label-width="100px"
    >
      <el-form-item label="店铺名称" prop="shopName">
        <el-input
          v-model="queryParams.shopName"
          placeholder="请输入店铺名称"
          clearable
          @keyup.enter="handleQuery"
          class="!w-240px"
        />
      </el-form-item>
      <el-form-item label="优惠券名称" prop="title">
        <el-input
          v-model="queryParams.title"
          placeholder="请输入优惠券名称"
          clearable
          @keyup.enter="handleQuery"
          class="!w-240px"
        />
      </el-form-item>
      <el-form-item>
        <el-button @click="handleQuery"><Icon icon="ep:search" class="mr-5px" /> 搜索</el-button>
        <el-button @click="resetQuery"><Icon icon="ep:refresh" class="mr-5px" /> 重置</el-button>
        <el-button type="primary" @click="openForm('create')" v-hasPermi="['coupon::create']">
          <Icon icon="ep:plus" class="mr-5px" /> 新建优惠券
        </el-button>
      </el-form-item>
    </el-form>
  </ContentWrap>

  <!-- 列表 -->
  <ContentWrap>
    <el-table v-loading="loading" :data="list">
      <el-table-column label="id" align="center" prop="id" />
      <el-table-column label="可用店铺" align="center" prop="shopName"  width="150" />
      <el-table-column label="优惠券名称" align="center" prop="title"  width="150" />
      <el-table-column label="是否上架" align="center" prop="isSwitch">
        <template #default="scope">
          <span v-if="scope.row.isSwitch == 1">上架</span>
          <span v-else>下架</span>
         </template>
      </el-table-column>
      <!-- 内测 #009：折扣券不显示门槛/面额空值；满减券展示金额 -->
      <el-table-column label="消费多少可用" align="center" width="150">
        <template #default="scope">
          <span v-if="scope.row.discountType === 1">—</span>
          <span v-else>￥{{ scope.row.least ?? 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="优惠券金额" align="center" width="150">
        <template #default="scope">
          <span v-if="scope.row.discountType === 1">—</span>
          <span v-else>￥{{ scope.row.value ?? 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column label="可用类型" align="center" prop="type">
        <template #default="scope">
          <span>{{ scope.row.type === 2 ? '历史范围未启用' : '店内消费' }}</span>
         </template>
      </el-table-column>
      <!-- 优惠方式：满减（默认）／折扣；折扣券附带折扣率与单笔封顶详情 -->
      <el-table-column label="优惠方式" align="center" width="130">
        <template #default="scope">
          <el-tag v-if="scope.row.discountType === 1" type="warning">折扣</el-tag>
          <el-tag v-else type="info">满减</el-tag>
          <div v-if="scope.row.discountType === 1" class="cell-sub">{{ discountDetail(scope.row) }}</div>
         </template>
      </el-table-column>
      <!-- 适用范围：整单（默认）／指定商品（展示已配置商品数） -->
      <el-table-column label="适用范围" align="center" width="110">
        <template #default="scope">
          <span v-if="scope.row.scopeType === 1">{{ scopeCount(scope.row) }} 个商品</span>
          <span v-else>整单</span>
         </template>
      </el-table-column>
      <el-table-column label="兑换码" align="center" prop="exchangeCode" />
      <el-table-column label="已领" align="center" prop="receive" />
      <!-- 内测 #007：发行数量 0 = 不限量 -->
      <el-table-column label="发行数量" align="center" width="110">
        <template #default="scope">
          <span v-if="scope.row.distribute === 0">不限量</span>
          <span v-else>{{ scope.row.distribute }}</span>
        </template>
      </el-table-column>
      <el-table-column label="限领数量" align="center" prop="limit" />
      <el-table-column
        label="开始时间"
        align="center"
        prop="startTime"
        :formatter="dateFormatter"
        width="170"
      />
      <!-- 内测 #007：结束时间为空 = 券有效期长期有效 -->
      <el-table-column label="结束时间" align="center" width="170">
        <template #default="scope">
          <span v-if="scope.row.endTime == null">长期有效</span>
          <span v-else>{{ formatDate(scope.row.endTime) }}</span>
        </template>
      </el-table-column>
      <!-- 内测 #007：发行/投放期（null=不限） -->
      <el-table-column label="投放期" align="center" width="200">
        <template #default="scope">
          <span v-if="scope.row.grantStartTime == null && scope.row.grantEndTime == null">不限</span>
          <span v-else>{{ formatDate(scope.row.grantStartTime) }} ~ {{ scope.row.grantEndTime == null ? '长期' : formatDate(scope.row.grantEndTime) }}</span>
        </template>
      </el-table-column>
      <el-table-column
        label="创建时间"
        align="center"
        prop="createTime"
        :formatter="dateFormatter"
        width="170"
      />

      <el-table-column label="操作" align="center" fixed="right" width="230">
        <template #default="scope">
          <span v-if="scope.row.score != null && scope.row.score !== 0">积分券未启用</span>
          <el-button v-if="scope.row.type !== 2 && scope.row.isSwitch === 1 && (scope.row.score == null || scope.row.score === 0) && checkPermi(['coupon:user:create'])" link type="primary" @click="issueRef?.open(scope.row)">发放给会员</el-button>
          <el-button
            link
            type="primary"
            @click="openForm('update', scope.row.id)"
            v-hasPermi="['coupon::update']"
          >
            编辑
          </el-button>
          <el-button
            link
            type="danger"
            @click="handleDelete(scope.row.id)"
            v-hasPermi="['coupon::delete']"
          >
            删除
          </el-button>
          <el-button
            link
            type="primary"
            @click="openForm('couponRecord', scope.row.id)"
            v-hasPermi="['coupon:user:query']"
          >
            领取记录
          </el-button>
        </template>
      </el-table-column>
    </el-table>
    <!-- 分页 -->
    <Pagination
      :total="total"
      v-model:page="queryParams.pageNo"
      v-model:limit="queryParams.pageSize"
      @pagination="getList"
    />
  </ContentWrap>

  <!-- 表单弹窗：添加/修改 -->
  <Form ref="formRef" @success="getList" />
  <OrderRecord ref="formRef5" />
  <IssueDialog ref="issueRef" @success="getList" />
</template>

<script setup lang="ts" name="Coupon">
// 内测 #007/#009：空值显示为长期/不限；日期统一 yyyy-MM-dd HH:mm 展示
const formatDate = (value: number | string | null | undefined): string => {
  if (value == null || value === '') return '—'
  const ms = Number(value)
  if (!Number.isSafeInteger(ms)) return String(value)
  const d = new Date(ms)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

import { checkPermi } from '@/utils/permission'
import IssueDialog from './IssueDialog.vue'
import { dateFormatter } from '@/utils/formatTime'
import * as Api from '@/api/mall/coupon/'
import Form from './Form.vue'
import OrderRecord from './user/OrderRecord.vue'
const message = useMessage() // 消息弹窗
const { t } = useI18n() // 国际化

/** 折扣券详情文案：折扣率（×100 存储，50=半价即 5 折）与单笔封顶 */
const discountDetail = (row: { discountPercent?: number | null; maxDiscountFen?: number | null }) => {
  const percent = Number.isSafeInteger(row.discountPercent) && (row.discountPercent ?? 0) >= 1 ? row.discountPercent! : null
  const rate = percent ? `${(percent / 10).toFixed(1).replace(/\.0$/, '')}折` : '折扣率待确认'
  const fen = Number.isSafeInteger(row.maxDiscountFen) && (row.maxDiscountFen ?? 0) > 0 ? row.maxDiscountFen! : 0
  const cap = fen > 0 ? `封顶￥${(fen / 100).toFixed(2)}` : '不封顶'
  return `${rate} · ${cap}`
}
/** 指定商品数量（旧券或整单券无此字段时为 0） */
const scopeCount = (row: { scopeProductIds?: number[] | null }) =>
  Array.isArray(row.scopeProductIds) ? row.scopeProductIds.length : 0

const issueRef = ref<InstanceType<typeof IssueDialog>>()
const loading = ref(true) // 列表的加载中
const total = ref(0) // 列表的总页数
const list = ref([]) // 列表的数据
const listError = ref(false)
let listVersion = 0
onBeforeUnmount(() => { listVersion++ })
const queryParams = reactive({
  pageNo: 1,
  pageSize: 10,
  shopId: null,
  shopName: null,
  title: null,
  switch: null,
  least: null,
  value: null,
  startTime: [],
  endtIme: [],
  createTime: [],
  weigh: null,
  type: null,
  exchangeCode: null,
  receive: null,
  distribute: null,
  score: null,
  instructions: null,
  image: null,
  limit: null
})
const queryFormRef = ref() // 搜索的表单

/** 查询列表 */
const getList = async () => {
  const version = ++listVersion
  loading.value = true
  listError.value = false
  try {
    const data = await Api.getCouponPage({ ...queryParams })
    if (version !== listVersion) return
    if (!Array.isArray(data?.list) || !Number.isSafeInteger(data?.total) || data.total < 0) throw new Error('invalid coupon list')
    list.value = data.list
    total.value = data.total
  } catch {
    if (version === listVersion) { list.value = []; total.value = 0; listError.value = true }
  } finally {
    if (version === listVersion) loading.value = false
  }
}

/** 搜索按钮操作 */
const handleQuery = () => {
  queryParams.pageNo = 1
  getList()
}

/** 重置按钮操作 */
const resetQuery = () => {
  queryFormRef.value.resetFields()
  handleQuery()
}

/** 添加/修改操作 */
const formRef = ref()
const formRef5 = ref()
const openForm = (type: string, id?: number) => {
  if (type == 'couponRecord') {
    formRef5.value.open(type, id)
  }else{
    formRef.value.open(type, id)
  }
  
}

/** 删除按钮操作 */
const handleDelete = async (id: number) => {
  try {
    // 删除的二次确认
    await message.delConfirm()
    // 发起删除
    await Api.deleteCoupon(id)
    message.success(t('common.delSuccess'))
    // 刷新列表
    await getList()
  } catch {}
}


/** 初始化 **/
onMounted(() => {
  getList()
})
</script>

<style scoped>
.coupon-page-heading{margin:0 0 22px}.coupon-page-heading h1{font-size:24px;margin:0 0 10px}.coupon-page-heading p{color:var(--el-text-color-secondary);line-height:1.7}
.cell-sub{color:var(--el-text-color-secondary);font-size:12px;line-height:1.4;margin-top:2px}
</style>
