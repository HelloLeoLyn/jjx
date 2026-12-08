<template>
  <span v-if="!editing" class="spec-cell" :class="{ 'is-empty': !text }" :title="title" @click="start">
    {{ text || placeholder || '—' }}
  </span>
  <input
    v-else
    ref="inputRef"
    v-model="draft"
    class="spec-cell-input"
    :type="numeric ? 'number' : 'text'"
    @blur="commit"
    @keydown.enter.prevent="commit"
    @keydown.esc.prevent="cancel"
  />
</template>

<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'

/** 台账内联编辑单元格：点一下进入编辑，失焦/回车保存到 mock，Esc 取消。 */
const props = defineProps<{
  modelValue: string | number
  numeric?: boolean
  placeholder?: string
  title?: string
}>()

const emit = defineEmits<{
  (event: 'save', value: string | number): void
}>()

const editing = ref(false)
const draft = ref('')
const inputRef = ref<HTMLInputElement>()

const text = computed(() => String(props.modelValue ?? ''))

function start() {
  draft.value = text.value
  editing.value = true
  void nextTick(() => {
    inputRef.value?.focus()
    inputRef.value?.select()
  })
}

function commit() {
  if (!editing.value) return
  editing.value = false
  if (props.numeric) {
    const value = Number(draft.value)
    emit('save', Number.isFinite(value) && value >= 0 ? value : 0)
    return
  }
  emit('save', draft.value.trim())
}

function cancel() {
  editing.value = false
}
</script>

<style scoped>
.spec-cell {
  display: block;
  min-height: 20px;
  padding: 1px 4px;
  border-radius: 3px;
  cursor: text;
  line-height: 18px;
  word-break: break-all;
}
.spec-cell:hover {
  background: #ecf5ff;
  box-shadow: inset 0 0 0 1px #c6e2ff;
}
.spec-cell.is-empty {
  color: #c0c4cc;
}
.spec-cell-input {
  width: 100%;
  min-width: 0;
  padding: 1px 4px;
  border: 1px solid var(--el-color-primary);
  border-radius: 3px;
  outline: none;
  font: inherit;
  color: #303133;
  background: #fff;
}
</style>
