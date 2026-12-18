<template>
  <div class="measurement-policy-editor">
    <template v-if="modelValue">
      <el-row :gutter="12">
        <el-col :span="12"
          ><el-form-item label="实物单位" required>
            <el-select
              :model-value="modelValue.physicalUnit"
              :disabled="gramPricing"
              filterable
              @update:model-value="changePhysical($event)"
            >
              <el-option
                v-for="o in physicalOptions"
                :key="o.code"
                :label="`${o.label}/${o.code}`"
                :value="o.code"
              />
            </el-select> </el-form-item
        ></el-col>
        <el-col :span="12"
          ><el-form-item label="计价单位" required>
            <el-select
              :model-value="modelValue.priceUnit"
              filterable
              @update:model-value="changePrice($event)"
            >
              <el-option
                v-for="o in priceOptions"
                :key="o.code"
                :label="`${o.label}/${o.code}`"
                :value="o.code"
              />
            </el-select> </el-form-item
        ></el-col>
      </el-row>
      <el-form-item v-if="!gramPricing" label="换算方式" required>
        <el-select
          :model-value="modelValue.mode"
          style="width: 100%"
          @update:model-value="changeMode($event)"
        >
          <el-option
            v-for="o in MeasurementModeEnum.items"
            :key="o.value"
            :label="o.label"
            :value="o.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item
        v-if="modelValue.mode === MeasurementModeEnum.PIECE_WEIGHT.value"
        label="默认单重(g)"
      >
        <el-input-number
          :model-value="modelValue.unitWeightG"
          :min="0"
          :precision="8"
          @update:model-value="patch({ unitWeightG: $event })"
        />
      </el-form-item>
      <div v-if="validationError" class="measurement-error">{{ validationError }}</div>
      <div class="measurement-hint">
        <template v-if="gramPricing">库存按克（G）记账；计价可选克或公斤，公斤按 1 KG = 1000 G 固定换算。</template>
        <template v-else>宽、长、克重取档案尺寸。收货、余卷退料按当次实际尺寸或净重换算。克→公斤固定按 1 KG = 1000 G 换算。</template>
      </div>
    </template>
    <el-alert v-else title="双单位未配置，不按规格猜测卷数或片数" type="info" :closable="false" />
    <el-button v-if="!modelValue" link type="primary" @click="enable">配置双单位</el-button>
  </div>
</template>
<script setup lang="ts">
import { computed } from 'vue'
import { MeasurementModeEnum } from '@/enums/inventory/MeasurementEnum'
import {
  allowedPhysicalUnits,
  allowedPriceUnits,
  areaMeasurementPolicy,
  measurementPolicyError,
  normalizePolicy,
} from '@/utils/measurementPolicy'
import type { MeasurementPolicy } from '@/types/inventory/measurement'
import type { DictionaryOption } from '@/types/inventory/materialMaster'
const props = defineProps<{
  modelValue?: MeasurementPolicy | null
  units: DictionaryOption[]
  gramPricing?: boolean
  defaultUnit?: string
  defaultPolicy?: MeasurementPolicy | null
}>()
const emit = defineEmits<{ (e: 'update:modelValue', policy: MeasurementPolicy): void }>()
const physicalOptions = computed(() => {
  if (props.gramPricing) return props.units.filter(unit => unit.code === 'G')
  if (props.modelValue?.priceUnit === '㎡') {
    return props.units.filter(unit => areaMeasurementPolicy(unit.code) !== null)
  }
  const allowed = allowedPhysicalUnits(props.modelValue?.mode)
  return props.units.filter((unit) => allowed.includes(unit.code))
})
const priceOptions = computed(() => {
  if (props.gramPricing) return props.units.filter(unit => ['G', 'KG'].includes(unit.code))
  const allowed = allowedPriceUnits(props.modelValue?.mode, props.modelValue?.physicalUnit)
  return props.units.filter((unit) => allowed.includes(unit.code))
})
const validationError = computed(() => measurementPolicyError(props.modelValue))
function patch(value: Partial<MeasurementPolicy>) {
  if (props.modelValue) emit('update:modelValue', { ...props.modelValue, ...value })
}
function changePrice(unit: string) {
  if (!props.modelValue) return
  if (props.gramPricing) {
    if (!['G', 'KG'].includes(unit)) return
    emit('update:modelValue', { physicalUnit: 'G', priceUnit: unit,
      mode: unit === 'KG' ? MeasurementModeEnum.GRAM_KILOGRAM.value : MeasurementModeEnum.SAME.value })
  } else patch({ priceUnit: unit, ...(props.modelValue.mode === MeasurementModeEnum.SAME.value ? { physicalUnit: unit } : {}) })
}
function changePhysical(unit: string) {
  if (props.gramPricing) return
  if (!props.modelValue) return
  if (props.modelValue.priceUnit === '㎡') {
    const area = areaMeasurementPolicy(unit)
    if (area) emit('update:modelValue', { ...props.modelValue, ...area })
    return
  }
  patch(props.modelValue.mode === MeasurementModeEnum.SAME.value
    ? { physicalUnit: unit, priceUnit: unit }
    : { physicalUnit: unit })
}
function changeMode(mode: MeasurementPolicy['mode']) {
  if (!props.modelValue) return
  emit('update:modelValue', normalizePolicy({ ...props.modelValue, mode }))
}
function enable() {
  const unit = props.units.some((item) => item.code === props.defaultUnit)
    ? (props.defaultUnit as string)
    : 'PCS'
  const preset = props.defaultPolicy
  if (preset) {
    const policy = preset.priceUnit === '㎡' ? areaMeasurementPolicy(unit) : { ...preset }
    if (policy) return emit('update:modelValue', policy)
  }
  emit('update:modelValue', {
    physicalUnit: unit,
    priceUnit: unit,
    mode: MeasurementModeEnum.SAME.value,
  })
}
</script>
<style scoped>
.measurement-error {
  color: var(--el-color-danger);
  font-size: 12px;
  margin-bottom: 8px;
}
.measurement-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  margin-bottom: 12px;
}
</style>
