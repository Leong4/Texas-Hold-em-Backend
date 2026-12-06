<template>
  <ContentWrap>
    <el-alert
      title="商品关联管理暂不可用"
      description="当前后端没有提供 /product/store-product-relation 管理接口，因此无法查询、编辑或删除商品关联。"
      type="warning"
      :closable="false"
      show-icon
    />
  </ContentWrap>
</template>
