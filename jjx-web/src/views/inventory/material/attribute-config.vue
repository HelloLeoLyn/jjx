<template>
  <div class="attribute-config-page">
    <el-card shadow="never">
      <template #header>
        <div class="page-header">
          <div class="heading">
            <span class="title">属性配置</span>
            <span v-if="category" class="meta">{{ category.pathName || category.categoryName }}（{{ category.categoryCode }}）</span>
          </div>
          <el-button @click="emit('back')">返回分类列表</el-button>
        </div>
      </template>

      <el-alert v-if="categoryError" :title="categoryError" type="error" :closable="false" />
      <template v-else>
        <section class="attribute-block">
          <div class="block-header">
            <div>
              <h3>公共属性</h3>
              <p class="hint">公共字段由系统固定，这里只配置各字段是否必填。</p>
            </div>
          </div>
          <el-alert v-if="requiredError" :title="requiredError" type="error" :closable="false" />
          <el-form v-else v-loading="requiredLoading || categoryLoading" label-width="90px">
            <el-form-item label="必填字段">
              <el-checkbox
                v-for="field in REQUIRED_FIELD_OPTIONS"
                :key="field.key"
                v-model="requiredFields[field.key]"
                :disabled="requiredLoading || savingRequired"
              >
                {{ field.label }}
              </el-checkbox>
            </el-form-item>
            <el-form-item v-if="isLeaf" label="颜色多选">
              <el-checkbox v-model="colorMulti" :disabled="requiredLoading || savingRequired">
                允许颜色多选（最多 5 个）
              </el-checkbox>
            </el-form-item>
            <el-form-item>
              <el-button
                type="primary"
                :loading="savingRequired"
                :disabled="requiredLoading || !requiredLoaded"
                @click="savePublicAttributes"
              >
                保存公共属性
              </el-button>
            </el-form-item>
          </el-form>
        </section>

        <section class="attribute-block">
          <div class="block-header">
            <div>
              <h3>私有属性与命名/规格</h3>
              <p class="hint">按当前分类维护私有属性字段、命名规则、型号规则和规格模板。</p>
            </div>
          </div>
          <el-alert v-if="categoryLoading" title="分类信息加载中..." type="info" :closable="false" />
          <template v-else-if="category && isLeaf">
            <MaterialMasterSettingsPanel
              :key="categoryId"
              single-section
              initial-tab="template"
              :locked-category-id="categoryId"
            />
          </template>
          <el-alert
            v-else-if="category"
            title="当前分类还有子分类，私有属性与命名/规格规则只能在末级分类配置。"
            type="warning"
            :closable="false"
          />
        </section>
      </template>
    </el-card>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: 'MaterialAttributeConfig' })
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import MaterialMasterSettingsPanel from '@/components/inventory/MaterialMasterSettingsPanel.vue'
import { materialMasterApi } from '@/api/inventory/materialMaster'
import type {
  MaterialMasterCategory,
  MaterialRequiredFields,
  MaterialRequiredFieldKey,
} from '@/types/inventory/materialMaster'

const props = defineProps<{ categoryId: number }>()
const emit = defineEmits<{ (e: 'back'): void }>()

const REQUIRED_FIELD_OPTIONS: { key: MaterialRequiredFieldKey; label: string }[] = [
  { key: 'material_grade', label: '材质' },
  { key: 'model', label: '型号' },
  { key: 'color', label: '颜色' },
  { key: 'specification', label: '规格' },
  { key: 'brand', label: '品牌' },
]

const categories = ref<MaterialMasterCategory[]>([])
const category = ref<MaterialMasterCategory>()
const categoryLoading = ref(false)
const categoryError = ref('')
const isLeaf = computed(
  () => !!category.value && !categories.value.some((item) => item.parentId === category.value!.categoryId)
)

const requiredFields = ref<MaterialRequiredFields>({
  material_grade: false,
  model: false,
  color: false,
  specification: false,
  brand: false,
})
const requiredLoading = ref(false)
const requiredError = ref('')
const requiredLoaded = ref(false)
const savingRequired = ref(false)
const colorMulti = ref(false)

async function loadCategory() {
  categoryLoading.value = true
  categoryError.value = ''
  try {
    const response = await materialMasterApi.categories(true)
    const list = response.data || []
    categories.value = list
    category.value = list.find((item) => item.categoryId === props.categoryId)
    colorMulti.value = category.value?.colorMulti === true
    if (!category.value) categoryError.value = '分类不存在或已停用，请返回分类列表重新选择'
  } catch (error) {
    categoryError.value = error instanceof Error ? error.message : '分类信息加载失败'
  } finally {
    categoryLoading.value = false
  }
}

async function loadRequiredFields() {
  requiredLoading.value = true
  requiredError.value = ''
  requiredLoaded.value = false
  try {
    const response = await materialMasterApi.requiredFields(props.categoryId)
    const data = response.data
    if (!data) throw new Error('公共属性加载结果为空')
    requiredFields.value = {
      material_grade: !!data.material_grade,
      model: !!data.model,
      color: !!data.color,
      specification: !!data.specification,
      brand: !!data.brand,
    }
    requiredLoaded.value = true
  } catch (error) {
    requiredError.value = error instanceof Error ? error.message : '公共属性加载失败'
  } finally {
    requiredLoading.value = false
  }
}

async function savePublicAttributes() {
  if (savingRequired.value || requiredLoading.value || !requiredLoaded.value || requiredError.value) return
  savingRequired.value = true
  try {
    await materialMasterApi.saveRequiredFields(props.categoryId, { ...requiredFields.value })
    if (isLeaf.value) await materialMasterApi.saveColorMulti(props.categoryId, colorMulti.value)
    ElMessage.success('公共属性已保存')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '公共属性保存失败')
  } finally {
    savingRequired.value = false
  }
}

onMounted(async () => {
  await loadCategory()
  if (category.value) await loadRequiredFields()
})
</script>

<style scoped>
.attribute-config-page {
  padding: 0;
}
.page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.heading {
  display: flex;
  align-items: baseline;
  gap: 12px;
  min-width: 0;
}
.title {
  font-size: 16px;
  font-weight: 600;
}
.meta {
  color: #606266;
  font-size: 13px;
  overflow-wrap: anywhere;
}
.attribute-block {
  margin-bottom: 20px;
}
.attribute-block:last-child {
  margin-bottom: 0;
}
.block-header {
  margin-bottom: 12px;
}
.block-header h3 {
  margin: 0 0 4px;
  font-size: 15px;
}
.hint {
  margin: 0;
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
}
</style>
