<template>
  <AppDialog v-model="visible" title="字段配置（原型）" width="min(760px, 92vw)">
    <el-form label-width="120px" class="dialog-form">
      <el-form-item label="字段">
        <span>
          <code>{{ form.name }}</code>
          <span class="muted"> {{ form.type }}</span>
        </span>
      </el-form-item>
      <el-form-item label="注释">
        <span>{{ form.comment }}</span>
      </el-form-item>
      <el-form-item label="控件类型">
        <el-select v-model="form.control" style="width: 100%">
          <el-option
            v-for="item in CONTROL_OPTIONS"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
        <div class="form-hint">人员、产品、客户、供应商、物料、附件使用现有公共选择器，不另拼下拉。</div>
      </el-form-item>
      <el-form-item label="字典/枚举">
        <el-input v-model="form.dict" placeholder="如 sales_order_status；选填" clearable />
      </el-form-item>
      <el-form-item label="占位提示">
        <el-input v-model="form.placeholder" placeholder="如 请输入BOM编码；选填" clearable />
      </el-form-item>
      <el-form-item label="最大长度">
        <el-input-number v-model="form.maxlength" :min="0" :max="2000" :step="10" />
        <div class="form-hint">0 表示不限制。</div>
      </el-form-item>
      <el-form-item label="查询方式">
        <el-select v-model="form.queryMode" :disabled="!form.inQuery" style="width: 100%">
          <el-option
            v-for="item in QUERY_MODE_OPTIONS"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
        <div class="form-hint">先在下方勾选「查询条件」，再选择精确、模糊或范围查询。</div>
      </el-form-item>
      <el-form-item label="字段选项">
        <div class="inline-checks">
          <el-checkbox v-model="form.required">必填</el-checkbox>
          <el-checkbox v-model="form.inQuery">查询条件</el-checkbox>
          <el-checkbox v-model="form.inList">列表显示</el-checkbox>
          <el-checkbox v-model="form.inForm">表单显示</el-checkbox>
        </div>
      </el-form-item>
      <el-form-item label="唯一校验">
        <el-switch v-model="form.unique" />
      </el-form-item>
      <el-form-item label="默认值">
        <el-input v-model="form.defaultValue" placeholder="选填" clearable />
      </el-form-item>
      <el-form-item label="只读">
        <el-switch v-model="form.readonly" />
      </el-form-item>
      <el-form-item label="表单栅格 span">
        <el-input-number v-model="form.formSpan" :min="0" :max="24" :step="1" />
        <div class="form-hint">0 = 按页面列数自动占一格（2 列为 12）；24 = 整行。</div>
      </el-form-item>
      <el-form-item label="隐藏条件">
        <el-input v-model="form.hiddenWhen" placeholder="如 form.status === '已审核'；选填" clearable />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" @click="handleSave">保存</el-button>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import { computed, reactive, watch } from 'vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import type { TableField } from '../types'
import { CONTROL_OPTIONS, QUERY_MODE_OPTIONS } from '../types'

const props = defineProps<{
  modelValue: boolean
  field: TableField | null
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'save', value: TableField): void
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const form = reactive<TableField>({
  name: '',
  type: '',
  comment: '',
  required: false,
  inQuery: false,
  inList: true,
  inForm: true,
  control: 'input',
  dict: '',
  queryMode: 'like',
  unique: false,
  defaultValue: '',
  readonly: false,
  hiddenWhen: '',
  formSpan: 0,
  placeholder: '',
  maxlength: 0,
})

watch(
  () => props.modelValue,
  (open) => {
    if (open && props.field) {
      Object.assign(form, props.field)
    }
  },
)

function handleSave() {
  emit('save', { ...form })
  emit('update:modelValue', false)
}
</script>

<style scoped>
.dialog-form {
  max-height: 65vh;
  padding-right: 4px;
  overflow-y: auto;
}

.muted {
  color: var(--el-text-color-secondary);
}

.form-hint {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

.inline-checks {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 16px;
}
</style>
