<template>
  <AppDialog
    :model-value="modelValue"
    title="新建色号"
    width="460px"
    :close-on-click-modal="false"
    :show-close="!saving"
    :close-on-press-escape="!saving"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-form label-width="70px">
      <el-form-item label="色号" required data-field="色号">
        <el-input v-model="form.code" maxlength="50" placeholder="如 PANTONE 186 C" />
      </el-form-item>
      <el-form-item label="色卡" data-field="色卡">
        <el-select
          v-model="form.book"
          filterable
          allow-create
          clearable
          placeholder="选择或填写色卡"
          style="width: 100%"
        >
          <el-option v-for="book in COLOR_BOOKS" :key="book" :label="book" :value="book" />
        </el-select>
      </el-form-item>
      <el-form-item label="色组" data-field="色组">
        <ColorGroupSelect
          v-model="form.groups"
          :groups="groups"
          creatable
          placeholder="选择或填写色组"
          style="width: 100%"
        />
      </el-form-item>
      <el-form-item label="色值" data-field="色值">
        <el-input v-model="form.hex" maxlength="7" placeholder="#RRGGBB（可空）" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="saving" @click="close">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
    </template>
  </AppDialog>
</template>
<script setup lang="ts">
import { reactive, watch } from 'vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import ColorGroupSelect from './ColorGroupSelect.vue'
import { COLOR_BOOKS } from '@/api/engineering/colorSample'

defineOptions({ name: 'ColorCodeCreateDialog' })

const props = withDefaults(
  defineProps<{ modelValue: boolean; initialCode?: string; saving?: boolean; groups?: string[] }>(),
  { initialCode: '', saving: false, groups: () => [] }
)
const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'submit', input: { code: string; book: string; groups: string[]; hex: string }): void
}>()

const form = reactive<{ code: string; book: string; groups: string[]; hex: string }>({
  code: '',
  book: '',
  groups: [],
  hex: '',
})
function reset(code = '') {
  form.code = code.trim()
  form.book = ''
  form.groups = []
  form.hex = ''
}
watch(
  () => props.modelValue,
  (visible) => {
    if (visible) reset(props.initialCode)
  },
  { immediate: true }
)
function close() {
  if (!props.saving) emit('update:modelValue', false)
}
function submit() {
  emit('submit', {
    code: form.code.trim(),
    book: form.book.trim(),
    groups: [...new Set(form.groups.map((group) => group.trim()).filter(Boolean))],
    hex: form.hex.trim(),
  })
}
</script>
