<template>
  <el-alert v-if="contextError" class="mt-16px" :title="contextError" type="warning" :closable="false" show-icon />
  <p v-if="notice" role="status">{{ notice }}</p>
  <el-alert
    v-if="apiMissing"
    class="mt-16px"
    title="候选服务器暂未部署公告接口（T5 部署后可用）；本页管理功能将随部署生效。"
    type="info"
    :closable="false"
    show-icon
  />
  <el-card class="mt-16px" shadow="never">
    <div class="flex items-center justify-between mb-12px">
      <div>
        <span class="section-kicker">NOTICE BOARD</span>
        <h2 class="m-0 text-16px">店内活动公告</h2>
        <p class="m-0 text-12px text-[var(--el-text-color-secondary)]">
          发布后小程序「公告栏」实时拉取展示；海报经文件上传存储，删除不可恢复。
        </p>
      </div>
      <el-button type="primary" :disabled="busy || !canWrite || !shopId" @click="openCreate">新建公告</el-button>
    </div>
    <el-table v-if="loaded" :data="items" empty-text="暂无公告，点右上角新建">
      <el-table-column label="海报" width="120">
        <template #default="{ row }">
          <el-image :src="row.img" :preview-src-list="[row.img]" preview-teleported fit="cover" style="width: 88px; height: 52px; border-radius: 8px" />
        </template>
      </el-table-column>
      <el-table-column prop="title" label="标题" min-width="160" show-overflow-tooltip />
      <el-table-column prop="kicker" label="眉题" width="110" />
      <el-table-column prop="sortNo" label="排序" width="80" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 0 ? 'success' : 'info'" size="small">{{ row.status === 0 ? '上架' : '下架' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="200">
        <template #default="{ row }">
          <el-button link :disabled="busy || !canWrite" @click="openEdit(row)">编辑</el-button>
          <el-button link type="warning" :disabled="busy || !canWrite" @click="toggleShelf(row)">
            {{ row.status === 0 ? '下架' : '上架' }}
          </el-button>
          <el-button link type="danger" :disabled="busy || !canWrite" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div v-else class="text-12px text-[var(--el-text-color-secondary)] py-8px">{{ loadingText }}</div>
  </el-card>

  <el-dialog v-model="formOpen" :title="form.id ? '编辑公告' : '新建公告'" width="520px" :close-on-click-modal="false">
    <el-form label-width="88px">
      <el-form-item label="标题" required>
        <el-input v-model="form.title" maxlength="60" show-word-limit placeholder="如：周六 老友带新 · 新客首杯半价" />
      </el-form-item>
      <el-form-item label="眉题">
        <el-input v-model="form.kicker" maxlength="20" placeholder="默认 POSTER；如 本周活动" />
      </el-form-item>
      <el-form-item label="海报图" required>
        <UploadImg v-model="form.img" :limit="1" />
      </el-form-item>
      <el-form-item label="排序">
        <el-input-number v-model="form.sortNo" :min="0" :max="999" />
        <span class="ml-8px text-12px text-[var(--el-text-color-secondary)]">数字越大越靠前</span>
      </el-form-item>
      <el-form-item label="状态">
        <el-radio-group v-model="form.status">
          <el-radio :value="0">上架</el-radio>
          <el-radio :value="1">下架</el-radio>
        </el-radio-group>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="formOpen = false">取消</el-button>
      <el-button type="primary" :loading="busy" @click="submit">确认保存</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
// 店主拍板（2026-11-10 卡点1）：公告管理页。写入/删除均带确认后果说明；接口随 T5 部署生效。
import { onMounted, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import { UploadImg } from '@/components/UploadFile'
import { useBarContext } from '@/views/bar/useBarContext'
import { createNotice, deleteNotice, getNoticeAdminList, updateNotice, type NoticeItem } from '@/api/bar/notice'

const { shopId, hasPermission, loadContext, error: contextError } = useBarContext()
const canWrite = ref(false)
const items = ref<NoticeItem[]>([])
const loaded = ref(false)
const busy = ref(false)
const notice = ref('')
const apiMissing = ref(false)
const loadingText = ref('正在读取管理范围…')
const formOpen = ref(false)
const form = ref<{ id?: number; title: string; kicker: string; img: string; sortNo: number; status: number }>({
  id: undefined,
  title: '',
  kicker: 'POSTER',
  img: '',
  sortNo: 0,
  status: 0,
})

const refresh = async () => {
  if (!shopId.value) return
  loadingText.value = '正在读取公告…'
  try {
    items.value = (await getNoticeAdminList(shopId.value)) || []
    apiMissing.value = false
  } catch (error) {
    const message = (error as { message?: string })?.message || ''
    if (String(message).includes('404') || String(message).includes('不存在')) {
      apiMissing.value = true
      items.value = []
    } else {
      notice.value = '公告读取失败，请重新加载。'
      items.value = []
    }
  } finally {
    loaded.value = true
  }
}

const openCreate = () => {
  form.value = { id: undefined, title: '', kicker: 'POSTER', img: '', sortNo: 0, status: 0 }
  formOpen.value = true
}

const openEdit = (row: NoticeItem) => {
  form.value = { id: row.id, title: row.title, kicker: row.kicker, img: row.img, sortNo: row.sortNo, status: row.status }
  formOpen.value = true
}

const submit = async () => {
  if (!shopId.value) return
  if (!form.value.title.trim()) {
    notice.value = '请填写标题。'
    return
  }
  if (!form.value.img) {
    notice.value = '请上传海报图。'
    return
  }
  busy.value = true
  try {
    const payload = { shopId: shopId.value, ...form.value }
    if (form.value.id) await updateNotice(payload)
    else await createNotice(payload)
    notice.value = form.value.id ? '公告已更新，小程序端下次进入公告栏即见。' : '公告已发布，小程序端下次进入公告栏即见。'
    formOpen.value = false
    await refresh()
  } catch {
    notice.value = '保存失败，请稍后重试或核对接口已部署。'
  } finally {
    busy.value = false
  }
}

const toggleShelf = async (row: NoticeItem) => {
  const toShelf = row.status !== 0
  try {
    await ElMessageBox.confirm(
      toShelf ? `确认上架「${row.title}」？上架后小程序公告栏立即展示。` : `确认下架「${row.title}」？下架后小程序不再展示，海报与配置保留。`,
      '请核对后确认',
      { type: 'warning' }
    )
  } catch {
    return
  }
  busy.value = true
  try {
    await updateNotice({ shopId: shopId.value!, id: row.id, title: row.title, kicker: row.kicker, img: row.img, sortNo: row.sortNo, status: toShelf ? 0 : 1 })
    notice.value = toShelf ? '已上架。' : '已下架，小程序不再展示。'
    await refresh()
  } catch {
    notice.value = '操作失败，请稍后重试。'
  } finally {
    busy.value = false
  }
}

const remove = async (row: NoticeItem) => {
  try {
    await ElMessageBox.confirm(`确认删除「${row.title}」？删除后不可恢复；如需临时隐藏请用「下架」。`, '请核对后确认', { type: 'warning' })
  } catch {
    return
  }
  busy.value = true
  try {
    await deleteNotice(shopId.value!, row.id)
    notice.value = '已删除。'
    await refresh()
  } catch {
    notice.value = '删除失败，请稍后重试。'
  } finally {
    busy.value = false
  }
}

onMounted(async () => {
  await loadContext()
  canWrite.value = hasPermission('bar:notice:write')
  loadingText.value = canWrite.value || hasPermission('bar:season:read') ? '正在读取公告…' : '当前账号没有公告读取权限，请联系店主配置。'
  await refresh()
})
</script>
