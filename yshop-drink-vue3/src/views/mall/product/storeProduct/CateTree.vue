<template>
  <div class="head-container">
    <el-input v-model="deptName" class="mb-20px" clearable placeholder="请输入分类名称">
      <template #prefix>
        <Icon icon="ep:search" />
      </template>
    </el-input>
  </div>
  <div class="head-container cate-ops">
    <el-button size="small" type="primary" plain :disabled="busy" @click="createNode(0, true)">新建顶级分类</el-button>
    <el-button size="small" plain :disabled="busy || !selected?.id" @click="createNode(selected.id!, false)">新增子分类</el-button>
  </div>
  <div class="head-container">
    <el-tree
      ref="treeRef"
      :data="deptList"
      :draggable="true"
      :expand-on-click-node="false"
      :filter-node-method="filterNode"
      :props="defaultProps"
      default-expand-all
      highlight-current
      node-key="id"
      @node-click="handleNodeClick"
      @node-drop="onDropNode"
    >
      <template #default="{ data }">
        <span class="cate-node">
          <span class="cate-node-name">{{ data.name }}</span>
          <span class="cate-node-sort">{{ data.sort }}</span>
          <span class="cate-node-ops">
            <el-icon class="cate-op" title="置顶" @click.stop="topNode(data)"><Icon icon="ep:top" /></el-icon>
            <el-icon class="cate-op" title="在此分类下新增" @click.stop="createNode(data.id, false)"><Icon icon="ep:plus" /></el-icon>
            <el-icon class="cate-op" title="改名" @click.stop="renameNode(data)"><Icon icon="ep:edit" /></el-icon>
            <el-icon class="cate-op cate-op--danger" title="删除" @click.stop="removeNode(data)"><Icon icon="ep:delete" /></el-icon>
          </span>
        </span>
      </template>
    </el-tree>
  </div>
</template>

<script lang="ts" name="StoreProductCateTree" setup>
// 分类管理（2026-11-10 店主反馈「商品目录无法编辑录入」）：目录面板内直接新增/改名/删除。
import { ElMessage, ElMessageBox, ElTree } from 'element-plus'
import { onMounted, ref, watch } from 'vue'
import * as ProductCategoryApi from '@/api/mall/product/category'
import { defaultProps, handleTree } from '@/utils/tree'

const deptName = ref('')
const deptList = ref<CategoryTreeNode[]>([]) // 树形结构
const treeRef = ref<InstanceType<typeof ElTree>>()
const selected = ref<{ id?: number }>({})
const busy = ref(false)

const emits = defineEmits(['node-click', 'changed'])

/** 树节点：全局 Tree 之外的分类字段（后端 ProductCategoryRespVO 返回） */
interface CategoryTreeNode extends Tree {
  parentId?: number
  sort?: number
  picUrl?: string
  status?: number
  shopId?: number | null
}

/** 获得分类树 */
const getTree = async () => {
  const res = await ProductCategoryApi.getCategoryList('')
  deptList.value = []
  deptList.value.push(...handleTree(res))
}

/** 基于名字过滤 */
const filterNode = (name: string, data: Tree) => {
  if (!name) return true
  return data.name.includes(name)
}

/** 处理分类被点击 */
const handleNodeClick = async (row: { [key: string]: any }) => {
  selected.value = row
  emits('node-click', row)
}

const askName = async (title: string, initial = '') => {
  try {
    const { value } = await ElMessageBox.prompt('分类名称（1-20 字）', title, {
      inputValue: initial,
      inputPattern: /^.{1,20}$/s,
      inputErrorMessage: '名称不能为空且不超过 20 字',
      type: 'info'
    })
    return (value || '').trim()
  } catch {
    return null
  }
}

const createNode = async (parentId: number, topLevel: boolean) => {
  const name = await askName(topLevel ? '新建顶级分类' : '新建子分类')
  if (!name) return
  busy.value = true
  try {
    await ProductCategoryApi.createCategory({
      shopId: null,
      parentId: topLevel ? 0 : parentId,
      name,
      picUrl: '',
      sort: 0,
      status: 0
    } as ProductCategoryApi.CategoryVO)
    ElMessage.success('分类已创建')
    await getTree()
    emits('changed')
  } catch {
    ElMessage.error('创建失败，请稍后重试')
  } finally {
    busy.value = false
  }
}

const renameNode = async (data: { id: number; name: string; parentId?: number }) => {
  const name = await askName('分类改名', data.name)
  if (!name || name === data.name) return
  busy.value = true
  try {
    await ProductCategoryApi.updateCategory({
      shopId: null,
      id: data.id,
      parentId: data.parentId ?? 0,
      name,
      picUrl: '',
      status: 0
    } as ProductCategoryApi.CategoryVO)
    ElMessage.success('已改名')
    await getTree()
    emits('changed')
  } catch {
    ElMessage.error('改名失败，请稍后重试')
  } finally {
    busy.value = false
  }
}

const removeNode = async (data: { id: number; name: string }) => {
  try {
    await ElMessageBox.confirm(
      `确认删除分类「${data.name}」？有商品或子分类时会被拒绝；删除不可恢复。`,
      '请核对后确认',
      { type: 'warning' }
    )
  } catch {
    return
  }
  busy.value = true
  try {
    await ProductCategoryApi.deleteCategory(data.id)
    ElMessage.success('已删除')
    if (selected.value?.id === data.id) {
      selected.value = {}
      emits('node-click', null)
    }
    await getTree()
    emits('changed')
  } catch {
    ElMessage.error('删除失败：该分类下有商品或子分类时不能删除')
  } finally {
    busy.value = false
  }
}

/** 在树中按 id 查找节点（带 visited 防环，parentId=0 的顶级节点不在树内） */
const findNodeById = (nodes: CategoryTreeNode[], id: number, visited = new Set<number>()): CategoryTreeNode | null => {
  for (const node of nodes) {
    if (visited.has(node.id)) continue
    visited.add(node.id)
    if (node.id === id) return node
    const children = (node.children || []) as CategoryTreeNode[]
    const found = children.length ? findNodeById(children, id, visited) : null
    if (found) return found
  }
  return null
}

/** 取指定父节点下当前视觉顺序的兄弟节点列表；parentId=0 为顶级列表（el-tree 拖拽后原数组已就地重排） */
const getSiblingList = (parentId: number): CategoryTreeNode[] => {
  if (!parentId) return deptList.value
  return ((findNodeById(deptList.value, parentId)?.children || []) as CategoryTreeNode[])
}

/** 按传入顺序持久化兄弟节点 sort=0,1,2...（复用于拖拽与置顶）；被拖节点 parentId 变化时一并提交 */
const saveSiblingOrder = async (parentId: number, siblings: CategoryTreeNode[]) => {
  for (let sort = 0; sort < siblings.length; sort++) {
    const node = siblings[sort]
    if (node.sort === sort && node.parentId === parentId) continue
    await ProductCategoryApi.updateCategory({
      shopId: node.shopId ?? null,
      id: node.id,
      parentId,
      name: node.name,
      picUrl: node.picUrl ?? '',
      sort,
      status: node.status ?? 0
    } as ProductCategoryApi.CategoryVO)
  }
}

/** 检查以 node 为根的子树内是否成环（防止把分类拖入自身子孙后写库形成死环） */
const subtreeHasCycle = (node: CategoryTreeNode): boolean => {
  const stack = [...((node.children || []) as CategoryTreeNode[])]
  const visited = new Set<number>([node.id])
  while (stack.length) {
    const current = stack.pop() as CategoryTreeNode
    if (visited.has(current.id)) return true
    visited.add(current.id)
    stack.push(...((current.children || []) as CategoryTreeNode[]))
  }
  return false
}

/** 拖拽落点：按新树结构重算受影响兄弟组的 sort 并保存；失败回滚视图 */
const onDropNode = async (
  draggingNode: { data: CategoryTreeNode },
  dropNode: { data: CategoryTreeNode; parent?: { data?: CategoryTreeNode } },
  dropType: string,
  _ev?: unknown
) => {
  if (busy.value || dropType === 'none') return
  const oldParentId = draggingNode.data.parentId ?? 0
  const newParentId = dropType === 'inner' ? dropNode.data.id : (dropNode.parent?.data?.id ?? 0)
  busy.value = true
  try {
    if (newParentId !== oldParentId && subtreeHasCycle(draggingNode.data)) {
      ElMessage.warning('不能将分类拖入其自身的子分类内')
      await getTree()
      return
    }
    if (newParentId !== oldParentId) await saveSiblingOrder(oldParentId, getSiblingList(oldParentId))
    await saveSiblingOrder(newParentId, getSiblingList(newParentId))
    ElMessage.success('分类顺序已保存')
    await getTree()
    emits('changed')
  } catch {
    ElMessage.error('分类顺序保存失败，请重试')
    await getTree()
  } finally {
    busy.value = false
  }
}

/** 置顶：该分类排到同级最前，其余兄弟按原顺序跟随 */
const topNode = async (data: CategoryTreeNode) => {
  const parentId = data.parentId ?? 0
  const siblings = getSiblingList(parentId)
  if (siblings.findIndex(item => item.id === data.id) <= 0) return
  busy.value = true
  try {
    await saveSiblingOrder(parentId, [data, ...siblings.filter(item => item.id !== data.id)])
    ElMessage.success('分类顺序已保存')
    await getTree()
    emits('changed')
  } catch {
    ElMessage.error('分类顺序保存失败，请重试')
    await getTree()
  } finally {
    busy.value = false
  }
}

watch(deptName, (name) => treeRef.value?.filter(name))

/** 初始化 */
onMounted(async () => {
  await getTree()
})
</script>

<style scoped>
.cate-ops { display: flex; flex-wrap: wrap; gap: 8px; }
.cate-node { display: flex; align-items: center; justify-content: space-between; width: 100%; padding-right: 4px; }
.cate-node-name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cate-node-sort { flex-shrink: 0; margin-left: 4px; color: var(--el-text-color-secondary); font-size: 11px; }
.cate-node-ops { display: none; gap: 6px; }
.cate-node:hover .cate-node-ops { display: inline-flex; }
.cate-op { color: #b98550; }
.cate-op--danger { color: #d86a6a; }
</style>
