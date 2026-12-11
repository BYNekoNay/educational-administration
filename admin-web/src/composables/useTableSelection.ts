import { computed, ref, type Ref } from 'vue'
import type { TableInstance } from 'element-plus'

/** 行主键：字段名或取值函数 */
export type TableRowKey<T> = keyof T | ((row: T) => string | number)

export interface UseTableSelectionOptions<T> {
  /** 行唯一键，默认取 row.id */
  rowKey?: TableRowKey<T>
  /** 返回 false 的行不可勾选（对应 el-table-column 的 selectable） */
  canSelect?: (row: T) => boolean
}

/**
 * 表格多选状态管理。
 *
 * 页面用法：
 *   const { selectedRows, selectedIds, selectedCount, handleSelectionChange,
 *           toggle, clear, setTableRef, isSelected, canSelect } = useTableSelection<Row>()
 *
 *   <el-table :ref="setTableRef" @selection-change="handleSelectionChange">
 *     <el-table-column type="selection" :selectable="canSelect" />
 *   </el-table>
 *   <BatchActionBar :count="selectedCount" @clear="clear" />
 *
 * 分页/筛选变化时调用 clear()，避免把上一页已选项带入批量操作。
 */
export function useTableSelection<T extends object>(options: UseTableSelectionOptions<T> = {}) {
  const selectedRows = ref([]) as Ref<T[]>
  const tableRef = ref<TableInstance>()

  const rowKey: TableRowKey<T> = options.rowKey ?? ('id' as keyof T)
  const canSelect = options.canSelect

  /** 读取行主键值 */
  function getRowKey(row: T): string | number {
    if (typeof rowKey === 'function') return rowKey(row)
    const value = (row as Record<string, unknown>)[String(rowKey)]
    return value == null ? '' : (value as string | number)
  }

  const selectedIds = computed<Array<string | number>>(() => selectedRows.value.map(getRowKey))
  const selectedCount = computed(() => selectedRows.value.length)

  function isSelected(row: T): boolean {
    const key = getRowKey(row)
    return selectedRows.value.some((item) => getRowKey(item) === key)
  }

  /** el-table 的 @selection-change 回调 */
  function handleSelectionChange(rows: T[]) {
    selectedRows.value = rows || []
  }

  /** 供模板 :ref 使用，保存表格实例以便 clear / toggle 同步内部勾选态 */
  function setTableRef(instance: unknown) {
    tableRef.value = (instance as TableInstance) || undefined
  }

  /** 切换单行选中态；非 el-table 场景（如卡片列表）可直接调用 */
  function toggle(row: T, selected?: boolean) {
    const next = selected ?? !isSelected(row)
    if (next && canSelect && !canSelect(row)) return

    if (next) {
      if (!isSelected(row)) selectedRows.value = [...selectedRows.value, row]
    } else {
      const key = getRowKey(row)
      selectedRows.value = selectedRows.value.filter((item) => getRowKey(item) !== key)
    }
    tableRef.value?.toggleRowSelection?.(row, next)
  }

  /** 清空选择（表格内部勾选态一并清除） */
  function clear() {
    selectedRows.value = []
    tableRef.value?.clearSelection?.()
  }

  return {
    selectedRows,
    selectedIds,
    selectedCount,
    rowKey,
    canSelect,
    isSelected,
    getRowKey,
    handleSelectionChange,
    setTableRef,
    toggle,
    clear,
  }
}
