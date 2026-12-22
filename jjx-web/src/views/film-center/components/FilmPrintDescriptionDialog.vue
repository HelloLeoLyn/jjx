<template>
  <AppDialog
    class="film-input-dialog"
    :model-value="modelValue"
    :title="title"
    width="min(640px, 94vw)"
    append-to-body
    destroy-on-close
    :close-on-click-modal="false"
    @update:model-value="onVisible"
  >
    <el-form size="large" label-width="90px">
      <el-form-item label="印刷方式">
        <el-radio-group v-model="method" :disabled="disabled">
          <el-radio v-for="option in PRINT_METHODS" :key="option" :label="option" :value="option">{{
            option
          }}</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="工艺要求">
        <el-checkbox-group v-model="tags" :disabled="disabled">
          <el-checkbox-button
            v-for="tag in PRINT_REQUIREMENT_TAGS"
            :key="tag"
            :label="tag"
            :value="tag"
            >{{ tag }}</el-checkbox-button
          >
        </el-checkbox-group>
      </el-form-item>
      <!-- <el-form-item label="备注">
        <el-input
          v-model="note"
          type="textarea"
          :rows="3"
          maxlength="100"
          show-word-limit
          :disabled="disabled"
          :placeholder="notePlaceholder"
        />
      </el-form-item> -->
    </el-form>
    <p class="table-note">
      {{ saveHint }}
    </p>
    <template #footer>
      <el-button @click="onVisible(false)">{{ disabled ? '关闭' : '取消' }}</el-button>
      <el-button v-if="!disabled" type="primary" @click="save">{{ confirmText }}</el-button>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import {
  PRINT_REQUIREMENT_TAGS,
  printMethodText,
  readPrintRequirements,
} from '@/utils/printRequirements'

const PRINT_METHODS = ['丝印', '柯印', '烫金'] as const
const props = withDefaults(
  defineProps<{
    modelValue: boolean
    printMethod?: string | null
    printOptions?: string | null
    note?: string | null
    disabled?: boolean
    title?: string
    notePlaceholder?: string
    saveHint?: string
    confirmText?: string
  }>(),
  {
    printMethod: '',
    printOptions: '',
    note: '',
    disabled: false,
    title: '印刷说明',
    notePlaceholder: '填写色版备注',
    confirmText: '保存',
    saveHint:
      '保存后写回当前色版行；取消不保留本次修改，整体仍由“保存草稿”或“建档并发布 V1”统一提交。',
  }
)
const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  save: [value: { printMethod: string; printOptions: string; note: string }]
}>()

const method = ref('')
const tags = ref<string[]>([])
const note = ref('')
let direction = ''
let originalMethod = ''

/** 打开时把当前行复制到本地草稿，取消时整份丢弃；保存才写回。 */
watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    originalMethod = props.printMethod || ''
    method.value = printMethodText(originalMethod)
    const requirements = readPrintRequirements(props.printOptions, originalMethod)
    direction = requirements.direction
    tags.value = PRINT_REQUIREMENT_TAGS.filter((tag) => requirements.tags.includes(tag))
    note.value = props.note || ''
  }
)

function onVisible(value: boolean) {
  emit('update:modelValue', value)
}

function save() {
  if (props.disabled) return
  const nextTags = PRINT_REQUIREMENT_TAGS.filter((tag) => tags.value.includes(tag))
  // 只改说明、未重选印刷方式时保留旧版方向字段，避免历史记录丢方向。
  const nextMethod =
    method.value || (['正印', '反印'].includes(originalMethod) ? originalMethod : '')
  const nextOptions =
    direction || nextTags.length ? JSON.stringify({ direction, tags: nextTags }) : ''
  emit('save', { printMethod: nextMethod, printOptions: nextOptions, note: note.value })
  emit('update:modelValue', false)
}
</script>

<style scoped>
.table-note {
  margin: 10px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 18px;
}
</style>
