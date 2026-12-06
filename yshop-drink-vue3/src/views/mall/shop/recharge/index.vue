<template>
  <ContentWrap>
    <el-alert
      title="充值管理暂不可用"
      description="当前后端没有提供 /shop/recharge 管理接口，因此无法查询、编辑、保存或导出充值配置。"
      type="warning"
      :closable="false"
      show-icon
    />
  </ContentWrap>
</template>
