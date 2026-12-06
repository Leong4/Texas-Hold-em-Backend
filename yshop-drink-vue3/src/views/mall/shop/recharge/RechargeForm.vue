<template>
  <Dialog title="充值管理暂不可用" v-model="dialogVisible">
    <el-alert
      title="后台接口尚未实现"
      description="当前后端没有提供 /shop/recharge 管理接口，未提交任何充值配置。"
      type="warning"
      :closable="false"
      show-icon
    />
    <template #footer>
      <el-button @click="dialogVisible = false">关闭</el-button>
    </template>
  </Dialog>
</template>

<script setup lang="ts">
const dialogVisible = ref(false)

const open = () => {
  dialogVisible.value = true
}

defineExpose({ open })
</script>
