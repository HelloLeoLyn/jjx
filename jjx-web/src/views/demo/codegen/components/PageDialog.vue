<template>
  <AppDialog v-model="visible" :title="isEdit ? '编辑页面（原型）' : '新增页面（原型）'" width="min(760px, 92vw)">
    <el-form label-width="120px" class="dialog-form">
      <el-form-item label="页面标识">
        <el-input v-model="form.key" placeholder="如 index / add / edit / stats" />
        <div class="form-hint">字母开头，英文/数字/下划线/短横线；生成的文件名。</div>
      </el-form-item>
      <el-form-item label="页面标题">
        <el-input v-model="form.title" placeholder="如 销售订单" />
      </el-form-item>
      <el-form-item label="页面模板">
        <el-select v-model="form.template" style="width: 100%" @change="handleTemplateChange">
          <el-option
            v-for="item in templateOptions"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="形态">
        <el-select
          v-model="form.display"
          :disabled="displayOptions.length <= 1"
          style="width: 100%"
          @change="handleDisplayChange"
        >
          <el-option
            v-for="item in displayOptions"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
        <div class="form-hint">表单页、主子表表单可选路由页面或弹窗；列表、详情、导入、看板固定为路由页；纯组件固定为组件。</div>
      </el-form-item>
      <el-form-item
        v-if="form.template === 'form' || form.template === 'masterDetail'"
        label="表单布局"
      >
        <div class="layout-line">
          <span class="layout-label">列数</span>
          <el-select v-model="form.formColumns" style="width: 96px">
            <el-option :value="1" label="1 列" />
            <el-option :value="2" label="2 列" />
            <el-option :value="3" label="3 列" />
          </el-select>
          <span class="layout-label">label-width</span>
          <el-input-number v-model="form.labelWidth" :min="60" :max="240" :step="10" />
        </div>
        <div class="form-hint">字段可在字段配置里设置「表单栅格 span」，0 表示按列数自动占一格。</div>
      </el-form-item>
      <el-form-item v-if="form.display === 'route'" label="路由 path">
        <el-input v-model="form.routePath" placeholder="如 /sales/order" />
      </el-form-item>
      <el-form-item label="权限动作">
        <el-input v-model="form.permissionAction" placeholder="如 list / add / edit" />
        <div class="form-hint">权限码：{{ permissionCode }}</div>
      </el-form-item>
      <el-form-item label="菜单">
        <el-switch v-model="form.menu" :disabled="form.display !== 'route'" />
        <div class="form-hint">只有路由页面能加入菜单；add/edit 子页面一般不入菜单。</div>
      </el-form-item>
      <el-form-item label="组件化">
        <el-switch v-model="form.componentized" :disabled="form.template !== 'form'" />
        <div class="form-hint">表单页勾选后生成共用表单组件，页面只做壳。</div>
      </el-form-item>
      <el-form-item v-if="blockOptions.length" label="布局块">
        <div class="block-editor">
          <div class="block-list">
            <div v-for="(block, index) in form.blocks" :key="block.type" class="block-row">
              <el-switch v-model="block.enabled" size="small" />
              <span class="block-name">{{ pageBlockOptionLabel(block.type) }}</span>
              <el-button link size="small" :disabled="index === 0" @click="moveBlock(index, -1)">
                上移
              </el-button>
              <el-button
                link
                size="small"
                :disabled="index === form.blocks.length - 1"
                @click="moveBlock(index, 1)"
              >
                下移
              </el-button>
              <el-button link type="danger" size="small" @click="removeBlock(index)">删除</el-button>
            </div>
            <div v-if="!form.blocks.length" class="form-hint">暂无区块，点右侧「添加区块」</div>
          </div>
          <el-dropdown trigger="click" @command="addBlock">
            <el-button size="small" :disabled="availableBlocks.length === 0">添加区块</el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item
                  v-for="item in availableBlocks"
                  :key="item.value"
                  :command="item.value"
                >
                  {{ item.label }}
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
        <div class="form-hint">
          区块可增删、上移下移、启停；停用的区块不出现在预览和生成代码里。查询条件 = SearchForm，功能按钮工具栏 = Toolbar，主列表/分页 = DataTable，行操作 = TableActionColumn；主子表：主表表单 = el-form + 公共选择器，明细表格 = el-table 行内编辑 + 公共选择器。
        </div>
      </el-form-item>
      <el-form-item label="绑定接口">
        <el-select v-model="form.boundOps" multiple style="width: 100%" placeholder="选择页面使用的接口">
          <el-option
            v-for="op in operations"
            :key="op.key"
            :label="`${op.label}（${op.key}）${op.enabled ? '' : ' · 停用'}`"
            :value="op.key"
          />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" @click="handleSave">保存</el-button>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import type { OperationRow, PageBlock, PageConfig, PageDisplay, PageTemplate } from '../types'
import {
  PAGE_BLOCK_OPTIONS,
  PAGE_DISPLAY_OPTIONS,
  PAGE_TEMPLATE_OPTIONS,
  createPageBlocks,
  optionLabel,
} from '../types'

interface PageDialogContext {
  module: string
  object: string
  tableComment: string
  permBase: string
}

const props = defineProps<{
  modelValue: boolean
  page: PageConfig | null
  context: PageDialogContext
  operations: OperationRow[]
  existingKeys: string[]
  masterDetailAvailable: boolean
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'save', value: PageConfig): void
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

interface TemplateDefaults {
  permissionAction: string
  boundOps: string[]
  display: PageDisplay
  componentized: boolean
  menu: boolean
  blocks: PageBlock[]
  formColumns: number
  labelWidth: number
}

const TEMPLATE_DEFAULTS: Record<PageTemplate, TemplateDefaults> = {
  list: {
    permissionAction: 'list',
    boundOps: ['list', 'detail', 'update', 'delete', 'export'],
    display: 'route',
    componentized: false,
    menu: true,
    blocks: ['search', 'toolbar', 'table', 'rowActions', 'pagination'],
    formColumns: 2,
    labelWidth: 100,
  },
  form: {
    permissionAction: 'add',
    boundOps: ['detail', 'create', 'update'],
    display: 'route',
    componentized: true,
    menu: false,
    blocks: ['form'],
    formColumns: 2,
    labelWidth: 100,
  },
  masterDetail: {
    permissionAction: 'save',
    boundOps: ['detail', 'create', 'update'],
    display: 'route',
    componentized: false,
    menu: false,
    blocks: ['masterForm', 'detailTable', 'detailActions'],
    formColumns: 2,
    labelWidth: 120,
  },
  detail: {
    permissionAction: 'query',
    boundOps: ['detail'],
    display: 'route',
    componentized: false,
    menu: false,
    blocks: [],
    formColumns: 2,
    labelWidth: 100,
  },
  import: {
    permissionAction: 'import',
    boundOps: ['import'],
    display: 'route',
    componentized: false,
    menu: false,
    blocks: [],
    formColumns: 2,
    labelWidth: 100,
  },
  stats: {
    permissionAction: 'stats',
    boundOps: [],
    display: 'route',
    componentized: false,
    menu: false,
    blocks: [],
    formColumns: 2,
    labelWidth: 100,
  },
  component: {
    permissionAction: 'view',
    boundOps: [],
    display: 'component',
    componentized: false,
    menu: false,
    blocks: [],
    formColumns: 2,
    labelWidth: 100,
  },
}

function emptyForm(): PageConfig {
  return {
    key: '',
    title: '',
    template: 'list',
    display: 'route',
    routePath: '',
    menu: true,
    permissionAction: 'list',
    componentized: false,
    boundOps: ['list', 'detail', 'update', 'delete', 'export'],
    blocks: createPageBlocks(['search', 'toolbar', 'table', 'rowActions', 'pagination']),
    formColumns: 2,
    labelWidth: 100,
  }
}

const isEdit = ref(false)
const form = reactive<PageConfig>(emptyForm())

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    if (props.page) {
      isEdit.value = true
      Object.assign(form, {
        ...props.page,
        boundOps: [...props.page.boundOps],
        blocks: props.page.blocks.map((block) => ({ ...block })),
      })
    } else {
      isEdit.value = false
      Object.assign(form, emptyForm())
    }
  },
)

const templateOptions = computed(() =>
  PAGE_TEMPLATE_OPTIONS.filter(
    (item) => props.masterDetailAvailable || item.value !== 'masterDetail',
  ),
)

const displayOptions = computed(() => {
  if (form.template === 'form' || form.template === 'masterDetail') {
    return PAGE_DISPLAY_OPTIONS.filter((item) => item.value === 'route' || item.value === 'dialog')
  }
  if (form.template === 'component') {
    return PAGE_DISPLAY_OPTIONS.filter((item) => item.value === 'component')
  }
  return PAGE_DISPLAY_OPTIONS.filter((item) => item.value === 'route')
})

const blockOptions = computed(() => {
  if (form.template === 'list') {
    return PAGE_BLOCK_OPTIONS.filter((item) =>
      ['search', 'toolbar', 'table', 'rowActions', 'pagination'].includes(item.value),
    )
  }
  if (form.template === 'form') {
    return PAGE_BLOCK_OPTIONS.filter((item) => item.value === 'form')
  }
  if (form.template === 'masterDetail') {
    return PAGE_BLOCK_OPTIONS.filter(
      (item) =>
        item.value === 'masterForm' ||
        item.value === 'detailTable' ||
        item.value === 'detailActions',
    )
  }
  return []
})

const availableBlocks = computed(() =>
  blockOptions.value.filter(
    (option) => !form.blocks.some((block) => block.type === option.value),
  ),
)

function pageBlockOptionLabel(type: PageBlock) {
  return optionLabel(PAGE_BLOCK_OPTIONS, type)
}

function addBlock(type: unknown) {
  const option = blockOptions.value.find((item) => item.value === type)
  if (!option) return
  form.blocks.push({ type: option.value, enabled: true })
}

function removeBlock(index: number) {
  form.blocks.splice(index, 1)
}

function moveBlock(index: number, direction: -1 | 1) {
  const target = index + direction
  if (target < 0 || target >= form.blocks.length) return
  const [item] = form.blocks.splice(index, 1)
  if (item) form.blocks.splice(target, 0, item)
}

const permissionCode = computed(() => {
  const action = form.permissionAction.trim() || form.key.trim()
  return action ? `${props.context.permBase}:${action}` : '-'
})

function defaultRoute(key: string) {
  if (!key) return ''
  if (form.template === 'list' && key === 'index') {
    return `/${props.context.module}/${props.context.object}`
  }
  return `/${props.context.module}/${props.context.object}/${key}`
}

function handleTemplateChange() {
  const defaults = TEMPLATE_DEFAULTS[form.template]
  form.permissionAction = defaults.permissionAction
  form.boundOps = [...defaults.boundOps]
  form.display = defaults.display
  form.componentized = defaults.componentized
  form.menu = defaults.menu
  form.blocks = createPageBlocks(defaults.blocks)
  form.formColumns = defaults.formColumns
  form.labelWidth = defaults.labelWidth
  if (!form.routePath.trim()) {
    form.routePath = defaultRoute(form.key.trim())
  }
}

function handleDisplayChange() {
  if (form.display !== 'route') form.menu = false
}

function handleSave() {
  const key = form.key.trim()
  const title = form.title.trim()
  if (!/^[A-Za-z][A-Za-z0-9_-]*$/.test(key)) {
    ElMessage.warning('页面标识需为字母开头的英文、数字、下划线或短横线')
    return
  }
  if (!title) {
    ElMessage.warning('请填写页面标题')
    return
  }
  if (props.existingKeys.includes(key)) {
    ElMessage.warning(`页面标识 ${key} 已存在`)
    return
  }
  const payload: PageConfig = {
    ...form,
    key,
    title,
    permissionAction: form.permissionAction.trim() || key,
    routePath: form.display === 'route' ? form.routePath.trim() || defaultRoute(key) : '',
    menu: form.display === 'route' && form.menu,
    componentized: form.template === 'form' && form.componentized,
    boundOps: [...form.boundOps],
    blocks: form.blocks.map((block) => ({ ...block })),
  }
  emit('save', payload)
  emit('update:modelValue', false)
}
</script>

<style scoped>
.dialog-form {
  max-height: 65vh;
  padding-right: 4px;
  overflow-y: auto;
}

.layout-line {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
}

.layout-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.block-editor {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.block-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.block-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 8px;
  background: var(--el-fill-color-lighter);
  border-radius: 4px;

  .block-name {
    flex: 1;
    font-size: 13px;
  }
}

.form-hint {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}
</style>
