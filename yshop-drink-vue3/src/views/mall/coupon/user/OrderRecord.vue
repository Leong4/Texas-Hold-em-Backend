<template>
  <el-drawer v-model="drawer" :title="dialogTitle" size="50%">
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <el-table v-loading="loading" :data="tableData" style="width: 100%">
      <el-table-column label="id" align="center" prop="id" />
      <el-table-column label="店铺名称" align="center" prop="shopName" width="150" />
      <el-table-column label="优惠券名称" align="center" prop="title" width="150" />
      <el-table-column label="消费多少可用" align="center" prop="least" width="150" />
      <el-table-column label="优惠券金额" align="center" prop="value" width="150" />
      <el-table-column label="可用类型" align="center" prop="type">
        <template #default="scope">
          <span>{{ scope.row.type === 2 ? '历史范围未启用' : '店内消费' }}</span>
         </template>
      </el-table-column>
      <el-table-column label="会员编号" align="center" prop="userId" />
      <el-table-column label="是否使用" align="center" prop="status">
        <template #default="scope">
          <span v-if="scope.row.status == 1">已使用</span>
          <span v-if="scope.row.status == 0">未使用</span>
         </template>
      </el-table-column>
      <el-table-column
        label="领取时间"
        align="center"
        prop="createTime"
        :formatter="dateFormatter"
        width="170"
      />
    </el-table>
  </el-drawer>

</template>
<script setup lang="ts">
import * as UserApi from '@/api/mall/coupon/user'
import { dateFormatter } from '@/utils/formatTime'

const { t } = useI18n() // 国际化
const dialogTitle = ref('') // 弹窗的标题
const drawer = ref(false)
const tableData = ref<UserApi.UserVO[]>([])
const loading = ref(false), error = ref('')
let version = 0
/** 打开弹窗 */
const open = async (type: string, id?: number) => {
  drawer.value = true
  dialogTitle.value = t('action.' + type)
  await getList(id)
}
defineExpose({ open }) // 提供 open 方法，用于打开弹窗

const getList = async (id?: number) => {
  const token = ++version
  tableData.value = []; error.value=''
  if (!Number.isSafeInteger(id) || !id || id <= 0) return
  loading.value=true
  try {
    const rows=await UserApi.getUserList(id)
    if(token!==version) return
    if(!Array.isArray(rows)) throw Error('invalid records')
    tableData.value=rows
  } catch { if(token===version) error.value='领取记录读取失败，请重新打开后核对。' }
  finally { if(token===version) loading.value=false }
}
watch(drawer, open => { if(!open){ version++;tableData.value=[];loading.value=false;error.value='' } })
onBeforeUnmount(() => {version++})
</script>
<style scoped>
</style>