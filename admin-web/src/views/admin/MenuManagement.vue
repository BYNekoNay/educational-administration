<template>
  <div class="menu-page">
    <div style="margin-bottom: 12px; display: flex; justify-content: space-between; align-items: center">
      <span style="color: #606266; font-size: 14px">菜单树管理（调整层级、排序、图标、路由）</span>
      <el-button v-if="canManageMenu" type="primary" @click="showDialog()" :icon="Plus">新增顶级菜单</el-button>
    </div>
    <div class="drag-tip">拖拽行首 ⠿ 图标可调整同级菜单顺序，松开后自动保存</div>

    <div
      class="menu-drag-wrap"
      @dragstart="onDragStart"
      @dragover="onDragOver"
      @drop="onDrop"
      @dragend="onDragEnd"
    >
    <el-table
      :data="menuTree"
      row-key="id"
      border
      stripe
      v-loading="loading"
      size="small"
      default-expand-all
      :row-class-name="rowClassName"
      :tree-props="{ children: 'children', hasChildren: 'hasChildren' }"
    >
      <el-table-column label="排序" width="60" align="center">
        <template #default>
          <span class="drag-handle" draggable="true" title="拖拽调整同级排序">⠿</span>
        </template>
      </el-table-column>
      <el-table-column prop="menuName" label="菜单名称" min-width="140" />
      <el-table-column prop="icon" label="图标" width="100" align="center">
        <template #default="{ row }">
          <el-icon v-if="row.icon && iconMap[row.icon]" style="font-size: 18px">
            <component :is="iconMap[row.icon]" />
          </el-icon>
          <el-icon v-else-if="row.icon" style="color:#e6a23c"><WarningFilled /></el-icon>
          <span v-else style="color: #c0c4cc">—</span>
        </template>
      </el-table-column>
      <el-table-column prop="path" label="路由路径" min-width="160">
        <template #default="{ row }">
          <span v-if="row.path">{{ row.path }}</span>
          <span v-else style="color: #c0c4cc">(分组)</span>
        </template>
      </el-table-column>
      <el-table-column prop="permissionCode" label="权限码" width="140">
        <template #default="{ row }">
          {{ row.permissionCode || '—' }}
        </template>
      </el-table-column>
      <el-table-column prop="sortOrder" label="排序" width="70" align="center" />
      <el-table-column prop="visible" label="可见" width="70" align="center">
        <template #default="{ row }">
          <el-tag :type="row.visible === 1 ? 'success' : 'info'" size="small">
            {{ row.visible === 1 ? '显示' : '隐藏' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="240" align="center" fixed="right">
        <template #default="{ row }">
          <div style="display: flex; gap: 4px; white-space: nowrap; align-items: center">
            <el-button v-if="canManageMenu" link type="primary" size="small" @click="showDialog(row)">
              新增子菜单
            </el-button>
            <el-button v-if="canManageMenu" link type="primary" size="small" @click="showDialog(row, true)">编辑</el-button>
            <el-popconfirm v-if="canManageMenu" width="320"
                           title="确定删除该菜单？所有子菜单也将被删除。注意：接口鉴权读的是角色权限，删菜单只隐藏入口，如需收权请到「角色权限」页取消勾选"
                           @confirm="handleDelete(row.id)">
              <template #reference>
                <el-button link type="danger" size="small">删除</el-button>
              </template>
            </el-popconfirm>
          </div>
        </template>
      </el-table-column>
    </el-table>
    </div>

    <!-- 菜单表单弹窗 -->
    <el-dialog
      :title="editing?.id ? '编辑菜单' : parentForChild ? `新增「${parentForChild.menuName}」子菜单` : '新增顶级菜单'"
      v-model="dialogVisible"
      width="460px"
      @closed="onDialogClosed"
    >
      <el-form :model="form" label-width="100px">
        <el-form-item label="菜单名称" required>
          <el-input v-model="form.menuName" placeholder="如 角色管理" />
        </el-form-item>
        <el-form-item label="图标名称">
          <el-input v-model="form.icon" placeholder="如 Monitor, Setting, Document, Money" />
        </el-form-item>
        <el-form-item label="路由路径">
          <el-input v-model="form.path" placeholder="如 /admin/roles（分组留空）" />
        </el-form-item>
        <el-form-item label="权限码">
          <el-input v-model="form.permissionCode" placeholder="如 menu:role" />
        </el-form-item>
        <el-form-item label="排序号">
          <el-input-number v-model="form.sortOrder" :min="0" :max="99" controls-position="right" />
        </el-form-item>
        <el-form-item label="可见状态">
          <el-switch v-model="form.visibleBool" active-text="可见" inactive-text="隐藏" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSave" :loading="saving">
          {{ editing?.id ? '保存修改' : '确认新增' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { showError } from '@/utils/error'
import { Plus, WarningFilled, Monitor, Setting, Document, Money, DataAnalysis, Reading, User, UserFilled } from '@element-plus/icons-vue'
import { menuApi } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import type { MenuItem } from '@/types'

// 按钮级权限：仅持有菜单管理权限的角色可见行内编辑/删除按钮（防御性隐藏，避免点击后 403）
const canManageMenu = computed(() => {
  try { return useAuthStore().canWrite('menu:menu') } catch { return true }
})

const menuTree = ref<MenuItem[]>([])
const loading = ref(false)

/** 已注册图标映射表——须与 AppLayout.vue 侧栏 iconMap 保持同步；
    模板不能直接把字符串传给 <component :is>，必须映射为实际图标组件 */
const iconMap: Record<string, any> = { Monitor, Setting, Document, Money, DataAnalysis, Reading, User, UserFilled }
const knownIcons = new Set(Object.keys(iconMap))
const dialogVisible = ref(false)
const saving = ref(false)
const editing = ref<MenuItem | null>(null)
const parentForChild = ref<MenuItem | null>(null)

function defaultForm() {
  return reactive({
    menuName: '',
    icon: '',
    path: '',
    permissionCode: '',
    sortOrder: 0,
    visibleBool: true,
  })
}
const form = defaultForm()

/** 弹窗关闭后复位编辑状态与表单（避免在模板中对 const 绑定直接赋值） */
function onDialogClosed() {
  editing.value = null
  parentForChild.value = null
  Object.assign(form, defaultForm())
}

async function loadTree() {
  loading.value = true
  try {
    const res = await menuApi.tree()
    menuTree.value = res.data || []
  } catch (e) { showError(e, '加载菜单树失败') }
  finally { loading.value = false }
}

function showDialog(row?: MenuItem, isEdit?: boolean) {
  editing.value = null
  parentForChild.value = null

  if (row && isEdit) {
    // 编辑模式
    editing.value = row
    form.menuName = row.menuName
    form.icon = row.icon || ''
    form.path = row.path || ''
    form.permissionCode = row.permissionCode || ''
    form.sortOrder = row.sortOrder ?? 0
    form.visibleBool = row.visible === 1
  } else if (row && !isEdit) {
    // 新增子菜单模式
    parentForChild.value = row
    Object.assign(form, {
      menuName: '',
      icon: '',
      path: '',
      permissionCode: '',
      sortOrder: 0,
      visibleBool: true,
    })
  } else {
    // 新增顶级菜单
    Object.assign(form, {
      menuName: '',
      icon: '',
      path: '',
      permissionCode: '',
      sortOrder: 0,
      visibleBool: true,
    })
  }
  dialogVisible.value = true
}

async function handleSave() {
  const menuName = String(form.menuName || '').trim()
  if (!menuName) {
    ElMessage.warning('菜单名称不能为空')
    return
  }
  saving.value = true
  try {
    const payload: Partial<MenuItem> = {
      menuName,
      icon: form.icon || null,
      path: form.path || null,
      permissionCode: form.permissionCode || null,
      sortOrder: form.sortOrder,
      visible: form.visibleBool ? 1 : 0,
    }

    if (editing.value?.id) {
      await menuApi.update(editing.value.id, payload)
      ElMessage.success('菜单已更新')
    } else {
      payload.parentId = parentForChild.value?.id || 0
      await menuApi.create(payload)
      ElMessage.success('菜单已创建')
    }
    dialogVisible.value = false
    await loadTree()
  } catch (e) {
    showError(e, '操作失败')
  } finally { saving.value = false }
}

async function handleDelete(id: number) {
  try {
    const res = await menuApi.delete(id)
    // INC-133：明确告知本次真正回收了哪些权限码，以及「删菜单不等于收回接口权限」
    const revoked = res.data?.revokedPermissionCodes ?? []
    if (revoked.length) {
      ElMessage.success(`菜单已删除（含子节点），回收孤儿权限码：${revoked.join('、')}`)
    } else {
      ElMessage.warning(res.data?.warning || '菜单已删除（含子节点）；接口权限未变动，如需收权请到「角色权限」页取消勾选')
    }
    await loadTree()
  } catch (e) {
    showError(e, '删除失败')
  }
}

// ---- 同级菜单拖拽排序（HTML5 draggable，无新依赖） ----
const draggingId = ref<number | null>(null)
const dragOverId = ref<number | null>(null)

function rowClassName({ row }: { row: MenuItem }) {
  return `menu-row menu-row-${row.id}${dragOverId.value === row.id ? ' drag-over' : ''}`
}

function rowIdFromEl(target: EventTarget | null): number | null {
  const tr = (target as HTMLElement | null)?.closest?.('tr')
  if (!tr) return null
  const cls = Array.from(tr.classList).find(c => c.startsWith('menu-row-'))
  if (!cls) return null
  const id = Number(cls.slice('menu-row-'.length))
  return Number.isFinite(id) ? id : null
}

function onDragStart(e: DragEvent) {
  const target = e.target as HTMLElement | null
  // 仅拖拽手柄可发起排序，避免误拖整行
  if (!target?.classList?.contains('drag-handle')) {
    e.preventDefault()
    return
  }
  const id = rowIdFromEl(target)
  if (id == null) { e.preventDefault(); return }
  draggingId.value = id
  e.dataTransfer?.setData('text/plain', String(id))
  if (e.dataTransfer) e.dataTransfer.effectAllowed = 'move'
}

function onDragOver(e: DragEvent) {
  if (draggingId.value == null) return
  const id = rowIdFromEl(e.target)
  if (id == null) return
  e.preventDefault()
  if (dragOverId.value !== id) dragOverId.value = id
  if (e.dataTransfer) e.dataTransfer.dropEffect = 'move'
}

function onDragEnd() {
  draggingId.value = null
  dragOverId.value = null
}

function findNodeWithSiblings(id: number): { list: MenuItem[]; index: number } | null {
  const walk = (nodes: MenuItem[]): { list: MenuItem[]; index: number } | null => {
    for (let i = 0; i < nodes.length; i += 1) {
      if (nodes[i].id === id) return { list: nodes, index: i }
      const children = nodes[i].children || []
      const hit = walk(children)
      if (hit) return hit
    }
    return null
  }
  return walk(menuTree.value)
}

async function onDrop(e: DragEvent) {
  e.preventDefault()
  const sourceId = draggingId.value
  const targetId = rowIdFromEl(e.target)
  onDragEnd()
  if (sourceId == null || targetId == null || sourceId === targetId) return
  const src = findNodeWithSiblings(sourceId)
  const dst = findNodeWithSiblings(targetId)
  if (!src || !dst) return
  if (src.list !== dst.list) {
    ElMessage.warning('仅支持同级菜单排序，跨层级请使用「编辑 / 新增子菜单」')
    return
  }
  const [moved] = src.list.splice(src.index, 1)
  // 拖到目标行位置：向下拖时目标下标因移除前移一位
  const insertIndex = src.index < dst.index ? dst.index - 1 : dst.index
  dst.list.splice(insertIndex, 0, moved)
  const items = dst.list.map((m, i) => ({ id: m.id, sortOrder: i }))
  try {
    await menuApi.reorder(items)
    ElMessage.success('菜单排序已保存')
    await loadTree()
  } catch (err) {
    showError(err, '菜单排序保存失败')
    // 保存失败时以服务端数据回滚前端乐观更新
    await loadTree()
  }
}

onMounted(() => loadTree())
</script>

<style scoped>
.drag-tip {
  margin-bottom: 12px;
  padding: 8px 12px;
  border-radius: 4px;
  background: #f4f4f5;
  color: #606266;
  font-size: 13px;
}
.drag-handle {
  cursor: grab;
  color: #909399;
  font-size: 16px;
  letter-spacing: -2px;
  user-select: none;
}
.drag-handle:active { cursor: grabbing; }
:deep(.menu-row.drag-over) > td {
  background: #ecf5ff !important;
}
</style>
