<template>
  <div class="attachment-type-page">
    <el-alert
      title="公共附件类型是一棵树：一级分类下可挂二级分组/类型，分组下再挂三级类型（支持任意层级），非一级节点单独勾选可用来源。历史附件按编码关联，编码创建后不可修改；删除只允许没有下级、且从未被附件引用的节点，其余用停用保留历史。"
      type="info"
      show-icon
      :closable="false"
      class="page-alert"
    />

    <div class="toolbar">
      <el-button type="primary" icon="Plus" :disabled="loading" @click="openCreate(null)" v-hasPermi="[permissions.edit]">
        新增一级分类
      </el-button>
      <el-button icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      <span class="count-tip">
        一级分类 {{ categoryCount }} 个 / 二级类型 {{ secondLevelCount }} 个 / 三级类型 {{ thirdLevelCount }} 个
      </span>
    </div>

    <el-table
      :data="tree"
      v-loading="loading"
      row-key="code"
      border
      default-expand-all
      :tree-props="{ children: 'children' }"
      empty-text="暂无附件类型"
    >
      <el-table-column label="名称" min-width="260">
        <template #default="{ row }">
          <span>{{ row.name }}</span>
          <el-tag v-if="row.hidden" type="info" size="small" class="hidden-tag">不上传下拉</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="图片大类/子图类型" min-width="170">
        <template #default="{ row }">
          <span v-if="row.categoryName || row.subTypeName">
            {{ [row.categoryName, row.subTypeName].filter(Boolean).join(' / ') }}
          </span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="编码" prop="code" width="230" />
      <el-table-column label="可用来源" min-width="240">
        <template #default="{ row }">
          <span v-if="row.parentCode">{{ sourceText(row.sources) }}</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="排序" prop="sortOrder" width="80" align="center" />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="row.isActive === CommonStatusEnum.NORMAL.value ? 'success' : 'danger'" size="small">
            {{ row.isActive === CommonStatusEnum.NORMAL.value ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="270" align="center">
        <template #default="{ row }">
          <!-- 任意层级都能新增下级：一级分类 → 二级分组/类型 → 三级类型 → … -->
          <el-button link type="primary" @click="openCreate(row)" v-hasPermi="[permissions.edit]">
            新增下级
          </el-button>
          <el-button link type="primary" @click="openEdit(row)" v-hasPermi="[permissions.edit]">修改</el-button>
          <el-button
            link
            :type="row.isActive === CommonStatusEnum.NORMAL.value ? 'warning' : 'success'"
            @click="toggleStatus(row)"
            v-hasPermi="[permissions.edit]"
          >
            {{ row.isActive === CommonStatusEnum.NORMAL.value ? '停用' : '启用' }}
          </el-button>
          <el-button link type="danger" @click="remove(row)" v-hasPermi="[permissions.edit]">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="720px" append-to-body>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="上级类型">
          <span>{{ form.parentCode ? parentName : '（一级分类）' }}</span>
        </el-form-item>
        <el-form-item label="编码" prop="code">
          <el-input
            v-model="form.code"
            :disabled="!!form.typeId"
            placeholder="如 CUSTOMER_DRAWING；创建后不可修改"
            maxlength="100"
          />
        </el-form-item>
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="如 客户图纸" maxlength="100" />
        </el-form-item>
        <el-form-item v-if="form.parentCode" label="可用来源" prop="sources">
          <el-checkbox-group v-model="form.sources" class="source-group">
            <el-checkbox v-for="code in sourceOptions" :key="code" :value="code">
              {{ sourceLabel(code) }}
            </el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item v-if="form.parentCode" label="上传下拉">
          <el-switch v-model="form.hidden" active-text="隐藏（仅内部类型，不在上传类型里选）" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.isActive">
            <el-radio :value="CommonStatusEnum.NORMAL.value">启用</el-radio>
            <el-radio :value="CommonStatusEnum.DISABLED.value">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="submitting" @click="submit">确 定</el-button>
          <el-button @click="dialogVisible = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: 'AttachmentType' })

import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { attachmentTypeApi, type AttachmentTypeNode, type AttachmentTypeSaveDTO } from '@/api/system/attachmentType'
import { AttachmentSourceTypeEnum } from '@/enums/system/AttachmentEnum'
import { CommonStatusEnum } from '@/enums/common/StatusEnum'

const permissions = { view: 'system:attachment-type:view', edit: 'system:attachment-type:edit' }
const SOURCE_LABELS: Record<string, string> = Object.fromEntries(
  AttachmentSourceTypeEnum.items.map((item) => [item.value, item.label]),
)
function sourceLabel(code: string) {
  return SOURCE_LABELS[code] || code
}
function sourceText(sources?: string[]) {
  if (!sources?.length) return '—'
  return sources.map(sourceLabel).join('、')
}

const loading = ref(false)
const tree = ref<AttachmentTypeNode[]>([])
const sourceOptions = ref<string[]>([])

/** 按层级统计（一级/二级/三级…），工具栏与行内标题共用。 */
function countByLevel(nodes: AttachmentTypeNode[], level: number, counts: Record<number, number>) {
  for (const node of nodes) {
    counts[level] = (counts[level] || 0) + 1
    countByLevel(node.children || [], level + 1, counts)
  }
}
const levelCounts = computed(() => {
  const counts: Record<number, number> = {}
  countByLevel(tree.value, 1, counts)
  return counts
})
const categoryCount = computed(() => levelCounts.value[1] || 0)
const secondLevelCount = computed(() => levelCounts.value[2] || 0)
const thirdLevelCount = computed(() => levelCounts.value[3] || 0)

/** 编码 → 名称/层级，供“新增下级/修改”标题与上级名称显示。 */
function indexNodes(
  nodes: AttachmentTypeNode[],
  level: number,
  index: Map<string, { name: string; level: number }>,
) {
  for (const node of nodes) {
    index.set(node.code, { name: node.name, level })
    indexNodes(node.children || [], level + 1, index)
  }
}
const nodeIndex = computed(() => {
  const index = new Map<string, { name: string; level: number }>()
  indexNodes(tree.value, 1, index)
  return index
})
function levelLabel(level: number) {
  return ['', '一级分类', '二级类型', '三级类型'][level] || `${level} 级类型`
}

async function load() {
  loading.value = true
  try {
    const res = await attachmentTypeApi.tree()
    tree.value = res.data || []
  } finally {
    loading.value = false
  }
}

async function loadSources() {
  const res = await attachmentTypeApi.sources()
  sourceOptions.value = res.data || []
}

// ===== 表单 =====
const dialogVisible = ref(false)
const dialogTitle = ref('')
const submitting = ref(false)
const formRef = ref<FormInstance>()
const form = ref<AttachmentTypeSaveDTO & { typeId?: number }>({
  parentCode: null,
  code: '',
  name: '',
  sortOrder: 0,
  isActive: CommonStatusEnum.NORMAL.value,
  hidden: false,
  sources: [],
})
const parentName = ref('')

const rules: FormRules = {
  code: [{ required: true, message: '编码不能为空', trigger: 'blur' }],
  name: [{ required: true, message: '名称不能为空', trigger: 'blur' }],
  sources: [
    {
      validator: (_rule: unknown, value: string[], callback: (error?: Error) => void) => {
        if (form.value.parentCode && (!value || value.length === 0)) callback(new Error('类型至少选择一个可用来源'))
        else callback()
      },
      trigger: 'change',
    },
  ],
}

function openCreate(parent: AttachmentTypeNode | null) {
  const level = parent ? (nodeIndex.value.get(parent.code)?.level || 1) + 1 : 1
  dialogTitle.value = parent ? `新增${levelLabel(level)}（${parent.name}）` : '新增一级分类'
  parentName.value = parent?.name || ''
  form.value = {
    typeId: undefined,
    parentCode: parent?.code || null,
    code: '',
    name: '',
    sortOrder: 0,
    isActive: CommonStatusEnum.NORMAL.value,
    hidden: false,
    sources: [],
  }
  if (!sourceOptions.value.length) loadSources()
  dialogVisible.value = true
}

function openEdit(row: AttachmentTypeNode) {
  const level = nodeIndex.value.get(row.code)?.level || (row.parentCode ? 2 : 1)
  dialogTitle.value = `修改${levelLabel(level)}（${row.name}）`
  parentName.value = row.parentCode
    ? nodeIndex.value.get(row.parentCode)?.name || row.parentCode
    : ''
  form.value = {
    typeId: row.typeId,
    parentCode: row.parentCode || null,
    code: row.code,
    name: row.name,
    sortOrder: row.sortOrder ?? 0,
    isActive: row.isActive ?? CommonStatusEnum.NORMAL.value,
    hidden: !!row.hidden,
    sources: [...(row.sources || [])],
  }
  if (!sourceOptions.value.length) loadSources()
  dialogVisible.value = true
}

async function submit() {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (!valid) return
    submitting.value = true
    try {
      const payload: AttachmentTypeSaveDTO = {
        parentCode: form.value.parentCode || null,
        code: form.value.code.trim(),
        name: form.value.name.trim(),
        sortOrder: form.value.sortOrder,
        isActive: form.value.isActive,
        hidden: !!form.value.hidden,
        sources: form.value.sources,
      }
      if (form.value.typeId) {
        await attachmentTypeApi.update(form.value.typeId, payload)
        ElMessage.success('修改成功')
      } else {
        await attachmentTypeApi.create(payload)
        ElMessage.success('新增成功')
      }
      dialogVisible.value = false
      load()
    } finally {
      submitting.value = false
    }
  })
}

async function toggleStatus(row: AttachmentTypeNode) {
  const next = row.isActive === CommonStatusEnum.NORMAL.value ? CommonStatusEnum.DISABLED.value : CommonStatusEnum.NORMAL.value
  const text = next === CommonStatusEnum.NORMAL.value ? '启用' : '停用'
  await ElMessageBox.confirm(`是否确认${text}「${row.name}」？`, '提示', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    type: 'warning',
  })
  await attachmentTypeApi.changeStatus(row.typeId, next)
  ElMessage.success(`${text}成功`)
  load()
}

async function remove(row: AttachmentTypeNode) {
  await ElMessageBox.confirm(
    `是否确认删除「${row.name}」？只有没有下级、且从未被附件引用的节点才能删除。`,
    '警告',
    { confirmButtonText: '确定', cancelButtonText: '取消', type: 'warning' },
  )
  await attachmentTypeApi.remove(row.typeId)
  ElMessage.success('删除成功')
  load()
}

onMounted(() => {
  load()
  loadSources()
})
</script>

<style scoped>
.attachment-type-page {
  padding: 20px;
}
.page-alert {
  margin-bottom: 16px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}
.count-tip {
  margin-left: auto;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.hidden-tag {
  margin-left: 8px;
}
.muted {
  color: var(--el-text-color-secondary);
}
.source-group {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  width: 100%;
}
</style>
