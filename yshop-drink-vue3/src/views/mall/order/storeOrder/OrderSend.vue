<template>
  <Dialog :title="dialogTitle" v-model="dialogVisible">
    <el-alert
      title="餐饮出单已停用"
      description="上水当前不提供外卖、自取、叫号及小票打印。此旧入口不会读取或修改订单。"
      type="info"
      :closable="false"
      show-icon
    />
    <template #footer>
      <el-button @click="dialogVisible = false">知道了</el-button>
    </template>
  </Dialog>
</template>

<script setup lang="ts">
const dialogVisible = ref(false)
const dialogTitle = '订单出单已停用'

/** 保留旧调用点的安全兼容入口，不发起读取或写入请求。 */
const open = () => {
  dialogVisible.value = true
}

defineExpose({ open })
</script>
