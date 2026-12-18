<template>
  <AppDialog v-model="visible" :title="previewTitle" width="min(1120px, 94vw)" maximizable>
    <div v-if="!page" class="preview-empty">
      <el-empty description="请选择要预览的页面" />
    </div>
    <template v-else>
      <div class="preview-tip">
        原型预览：按当前字段配置（控件、必填、只读、占位提示、最大长度、表单栅格）和页面表单布局渲染；不连接后端，也不写入数据。
      </div>
      <el-empty
        v-if="!isFormPage"
        description="当前原型只支持表单页 / 主子表表单页的可视化预览，其他模板请看代码预览"
      />
      <div v-else class="preview-frame">
        <div :class="['mock-surface', page.display === 'dialog' ? 'mock-dialog' : 'mock-page']">
          <div class="mock-head">
            <span class="mock-head__title">{{ page.title }}</span>
            <span v-if="page.display === 'dialog'" class="mock-close">×</span>
          </div>
          <div class="mock-body">
            <template v-for="block in visibleBlocks" :key="block.type">
              <el-card
                v-if="block.type === 'masterForm' || block.type === 'form'"
                shadow="never"
                class="preview-card"
              >
              <template #header>
                <span class="preview-card__title">
                  {{ page.template === 'masterDetail' ? '主表信息' : page.title }}
                </span>
              </template>
              <el-form :model="formData" :rules="rules" :label-width="`${page.labelWidth}px`">
                <el-row :gutter="20">
                  <el-col
                    v-for="field in masterFormFields"
                    :key="field.name"
                    :span="fieldSpan(field)"
                  >
                    <el-form-item :label="field.comment" :prop="camelCase(field.name)">
                      <FieldControlPreview
                        :model-value="formData[camelCase(field.name)]"
                        :field="field"
                        @update:model-value="setFormValue(field, $event)"
                      />
                    </el-form-item>
                  </el-col>
                </el-row>
              </el-form>
              </el-card>

              <el-card v-else-if="block.type === 'detailTable'" shadow="never" class="preview-card">
              <template #header>
                <div class="preview-card__head">
                  <span class="preview-card__title">{{ masterDetail?.detail.comment }}</span>
                  <div class="preview-card__actions">
                    <el-tag v-if="masterDetail?.detail.tree" type="info" effect="plain">
                      树形明细：{{ masterDetail.detail.treeField }}
                    </el-tag>
                    <el-button
                      v-if="showDetailActions"
                      type="primary"
                      size="small"
                      @click="addDetailRow"
                    >
                      新增行
                    </el-button>
                  </div>
                </div>
              </template>
              <el-table :data="detailRows" border size="small">
                <el-table-column type="index" label="序号" width="56" />
                <el-table-column
                  v-for="field in detailFields"
                  :key="field.name"
                  :label="field.comment"
                  min-width="140"
                >
                  <template #default="{ row }">
                    <FieldControlPreview
                      :model-value="row[camelCase(field.name)]"
                      :field="field"
                      @update:model-value="setDetailValue(row, field, $event)"
                    />
                  </template>
                </el-table-column>
                <el-table-column v-if="showDetailActions" label="操作" width="80" align="center">
                  <template #default="{ $index }">
                    <el-button link type="danger" @click="removeDetailRow($index)">删除</el-button>
                  </template>
                </el-table-column>
              </el-table>
              </el-card>
            </template>
          </div>
          <div class="mock-footer">
            <el-button>关闭</el-button>
            <el-button type="primary">保存</el-button>
          </div>
        </div>
      </div>
    </template>
    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import FieldControlPreview from './FieldControlPreview.vue'
import type { MasterDetailConfig, PageConfig, TableField } from '../types'
import { PAGE_TEMPLATE_OPTIONS, hasPageBlock, optionLabel } from '../types'

const props = defineProps<{
  modelValue: boolean
  page: PageConfig | null
  fields: TableField[]
  masterDetail: MasterDetailConfig | null
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const formData = reactive<Record<string, any>>({})
const detailRows = ref<Record<string, any>[]>([])

const isFormPage = computed(
  () => props.page?.template === 'form' || props.page?.template === 'masterDetail',
)

const previewTitle = computed(() => {
  const page = props.page
  if (!page) return '页面预览（原型）'
  return `页面预览：${page.title}（${optionLabel(PAGE_TEMPLATE_OPTIONS, page.template)}）`
})

const masterFormFields = computed(() => props.fields.filter((field) => field.inForm))

const detailFields = computed(() =>
  props.masterDetail
    ? props.masterDetail.detail.fields.filter((field) => field.inForm)
    : [],
)

const visibleBlocks = computed(() => {
  const page = props.page
  if (!page) return []
  return page.blocks.filter((block) => {
    if (!block.enabled) return false
    if (page.template === 'masterDetail') {
      return block.type === 'masterForm' || block.type === 'detailTable'
    }
    if (page.template === 'form') {
      return block.type === 'form'
    }
    return false
  })
})

const showDetailActions = computed(() =>
  Boolean(props.page && hasPageBlock(props.page.blocks, 'detailActions')),
)

function camelCase(name: string) {
  return name.replace(/_([a-z0-9])/g, (_, char: string) => char.toUpperCase())
}

function fieldSpan(field: TableField) {
  if (field.formSpan > 0) return Math.min(24, field.formSpan)
  const columns = props.page?.formColumns && props.page.formColumns > 0 ? props.page.formColumns : 1
  return Math.max(1, Math.floor(24 / columns))
}

const rules = computed(() => {
  const result: Record<string, any> = {}
  for (const field of masterFormFields.value) {
    if (field.required) {
      result[camelCase(field.name)] = [
        { required: true, message: `请输入${field.comment}`, trigger: 'blur' },
      ]
    }
  }
  return result
})

function defaultValueOf(field: TableField) {
  if (field.defaultValue !== '') {
    return field.control === 'number' ? Number(field.defaultValue) : field.defaultValue
  }
  if (field.control === 'switch') return false
  return undefined
}

function defaultRow(fields: TableField[]) {
  const row: Record<string, any> = {}
  for (const field of fields) {
    row[camelCase(field.name)] = defaultValueOf(field)
  }
  return row
}

function initPreview() {
  Object.keys(formData).forEach((key) => delete formData[key])
  Object.assign(formData, defaultRow(masterFormFields.value))
  detailRows.value = detailFields.value.length ? [defaultRow(detailFields.value)] : []
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) initPreview()
  },
)

watch(
  () => [props.page, props.fields, props.masterDetail],
  () => {
    if (props.modelValue) initPreview()
  },
)

function setFormValue(field: TableField, value: any) {
  formData[camelCase(field.name)] = value
}

function setDetailValue(row: Record<string, any>, field: TableField, value: any) {
  row[camelCase(field.name)] = value
}

function addDetailRow() {
  detailRows.value.push(defaultRow(detailFields.value))
}

function removeDetailRow(index: number) {
  detailRows.value.splice(index, 1)
}
</script>

<style scoped lang="scss">
.preview-empty {
  padding: 24px 0;
}

.preview-tip {
  margin-bottom: 12px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.preview-frame {
  max-height: 68vh;
  padding: 16px;
  overflow: auto;
  background: var(--el-fill-color-lighter);
  border-radius: 8px;
}

.mock-surface {
  overflow: hidden;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;

  &.mock-dialog {
    box-shadow: 0 8px 24px rgb(0 0 0 / 8%);
  }
}

.mock-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px;
  border-bottom: 1px solid var(--el-border-color-lighter);

  &__title {
    font-size: 15px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }
}

.mock-close {
  font-size: 18px;
  color: var(--el-text-color-secondary);
}

.mock-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px;
}

.preview-card {
  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
  }

  &__title {
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  &__actions {
    display: flex;
    align-items: center;
    gap: 8px;
  }
}

.mock-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  padding: 12px 16px;
  border-top: 1px solid var(--el-border-color-lighter);
}
</style>
