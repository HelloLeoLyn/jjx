<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="变更单"
      desc="一次改色只影响被选中的样式行；生效方式支持「立即切换」和「旧料用完」。提交后版本指针在台账按行变化。"
      active="changes"
    />

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span class="card-title">变更单列表</span>
          <div class="card-actions">
            <el-tag size="small" type="info">共 {{ rows.length }} 张（演示）</el-tag>
            <el-button type="primary" :icon="Plus" @click="openCreate()">新建变更</el-button>
          </div>
        </div>
      </template>
      <el-table :data="rows" border stripe size="small" row-key="id">
        <el-table-column prop="no" label="单号" width="126" />
        <el-table-column prop="title" label="标题" min-width="230" show-overflow-tooltip />
        <el-table-column label="产品" width="150">
          <template #default="{ row }">{{ productLabel(row.productId) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="88" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="changeStatusEnum.getTagProps(row.status).type">
              {{ changeStatusEnum.getLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="生效方式" width="104" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="effectiveModeEnum.getTagProps(row.mode).type">
              {{ effectiveModeEnum.getLabel(row.mode) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="影响行数" width="84" align="center">
          <template #default="{ row }">{{ row.lines.length }} 行</template>
        </el-table-column>
        <el-table-column prop="initiator" label="发起人" width="96" />
        <el-table-column label="时间" width="160">
          <template #default="{ row }">{{ row.appliedAt || row.createdAt }}</template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openImpact(row)">影响面</el-button>
          </template>
        </el-table-column>
      </el-table>
      <p class="table-note">
        演示值：单号、状态流转、发起人均为 mock；原型中「提交并生效」会跳过待审/已批，直接置为已生效。
      </p>
    </el-card>

    <el-drawer v-model="drawerVisible" title="新建变更" size="640px" append-to-body>
      <el-form label-width="100px" class="change-form">
        <el-form-item label="产品" required>
          <el-select v-model="form.productId" filterable placeholder="选择产品" style="width: 100%" @change="onProductChange">
            <el-option
              v-for="product in products"
              :key="product.id"
              :label="`${product.code} ${product.name}`"
              :value="product.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="样式行" required>
          <el-select v-model="form.styleId" placeholder="选择样式行" style="width: 100%" @change="onStyleChange">
            <el-option
              v-for="style in formStyles"
              :key="style.id"
              :label="`${style.styleNo} ${style.name} · 色号 ${style.colorNo} · V${style.effectiveVersion}`"
              :value="style.id"
            />
          </el-select>
          <div v-if="existingDraft" class="form-tip">
            该行已有草稿 {{ existingDraft.no }}，本次提交会覆盖草稿内容。
          </div>
        </el-form-item>
        <el-form-item label="当前色号">
          <template v-if="selectedStyle">
            <el-tag size="small">{{ selectedStyle.colorNo }}</el-tag>
            <span class="muted">{{ selectedStyle.name }} · V{{ selectedStyle.effectiveVersion }}</span>
          </template>
          <span v-else class="muted">先选择样式行</span>
        </el-form-item>
        <el-form-item label="新色号" required>
          <el-input v-model="form.newColorNo" maxlength="12" placeholder="如 9012" style="width: 220px" />
          <span class="muted">演示值：色号只写 mock，不校验色卡主数据</span>
        </el-form-item>
        <el-form-item label="新图">
          <div class="image-options">
            <div
              v-for="option in demoImages"
              :key="option.id"
              class="image-option"
              :class="{ 'is-active': form.newImage === option.image }"
              @click="form.newImage = option.image"
            >
              <el-image :src="option.image" fit="cover" class="image-thumb" />
              <span>{{ option.label }}</span>
            </div>
          </div>
          <div class="form-tip">演示图：本地 SVG 占位，不调用上传接口、不保存文件。</div>
        </el-form-item>
        <el-form-item label="生效方式">
          <el-radio-group v-model="form.mode">
            <el-radio :value="effectiveModeEnum.IMMEDIATE.value">立即切换</el-radio>
            <el-radio :value="effectiveModeEnum.USE_UP.value">旧料用完</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="影响面预览">
          <div v-if="selectedStyle" class="impact-preview">
            <el-descriptions :column="2" border size="small">
              <el-descriptions-item label="受影响路线">{{ preview.routes.length }} 条</el-descriptions-item>
              <el-descriptions-item label="在制/待产工单">{{ preview.workOrders.length }} 张</el-descriptions-item>
              <el-descriptions-item label="已晒网版">{{ preview.plates.length }} 块</el-descriptions-item>
              <el-descriptions-item label="旧片判定">
                <el-tag size="small" :type="judgmentEnum.getTagProps(preview.judgment).type">
                  {{ judgmentEnum.getLabel(preview.judgment) }}
                </el-tag>
              </el-descriptions-item>
            </el-descriptions>
            <p class="preview-reason">{{ preview.reason }}</p>
          </div>
          <span v-else class="muted">选择样式行后显示影响面</span>
        </el-form-item>
        <el-form-item label="提交后版本">
          <template v-if="selectedStyle">
            V{{ selectedStyle.effectiveVersion }} → V{{ nextVersion }}
            <el-tooltip content="演示值：本产品 mock 的最大版本号；只改被选中的行">
              <span class="dashed">说明</span>
            </el-tooltip>
          </template>
          <span v-else class="muted">—</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="drawerVisible = false">取消</el-button>
        <el-button @click="submit(false)">保存草稿</el-button>
        <el-button type="primary" @click="submit(true)">提交并生效</el-button>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import { FilmCenterChangeStatusEnum as changeStatusEnum } from '../enums'
import { FilmCenterCopyStateEnum as copyStateEnum } from '../enums'
import { FilmCenterEffectiveModeEnum as effectiveModeEnum } from '../enums'
import { FilmCenterImpactJudgmentEnum as judgmentEnum } from '../enums'
import {
  FILM_DEMO_IMAGE_OPTIONS,
  copiesCoveringStyle,
  draftChangeForStyle,
  filmCenterStore,
  latestVersionNo,
  productById,
  productPlates,
  productStyles,
  styleById,
  submitStyleChange,
} from '../mock'
import type { FilmChange } from '../mock'
import { useFilmCenterNav } from '../nav'

const { go } = useFilmCenterNav()
const drawerVisible = ref(false)
const products = computed(() => filmCenterStore.products)
const rows = computed(() =>
  filmCenterStore.changes.slice().sort((left, right) => (right.appliedAt || right.createdAt).localeCompare(left.appliedAt || left.createdAt))
)
const demoImages = FILM_DEMO_IMAGE_OPTIONS

const form = reactive({
  productId: filmCenterStore.ui.focusProductId || filmCenterStore.products[0]?.id || '',
  styleId: '',
  newColorNo: '',
  newImage: FILM_DEMO_IMAGE_OPTIONS[0]?.image || '',
  mode: effectiveModeEnum.IMMEDIATE.value as string,
  title: '',
})

const formStyles = computed(() => productStyles(form.productId))
const selectedStyle = computed(() => (form.styleId ? styleById(form.styleId) : undefined))
const existingDraft = computed(() => (form.styleId ? draftChangeForStyle(form.styleId) : undefined))
const nextVersion = computed(() => latestVersionNo(form.productId))

const preview = computed(() => {
  const style = selectedStyle.value
  if (!style) {
    return {
      routes: [],
      workOrders: [],
      plates: [],
      judgment: judgmentEnum.REMAKE.value,
      reason: '选择样式行后显示影响面',
    }
  }
  const routes = filmCenterStore.routes.filter(
    (route) => route.productId === style.productId && route.styleIds.includes(style.id)
  )
  const workOrders = filmCenterStore.workOrders.filter(
    (order) => order.productId === style.productId && order.styleIds.includes(style.id)
  )
  const plates = productPlates(style.productId).filter((plate) =>
    plate.covers.some((cover) => cover.styleId === style.id)
  )
  const oldCopy = copiesCoveringStyle(style.id, style.effectiveVersion, true).find(
    (copy) => copy.status === copyStateEnum.AVAILABLE.value
  )
  if (form.mode === effectiveModeEnum.IMMEDIATE.value) {
    return {
      routes,
      workOrders,
      plates,
      judgment: judgmentEnum.REMAKE.value,
      reason: `立即切换：${style.styleNo} 的 V${style.effectiveVersion} 旧片不可再投，影响面内需换新片/重晒版`,
    }
  }
  return {
    routes,
    workOrders,
    plates,
    judgment: oldCopy ? judgmentEnum.REUSABLE.value : judgmentEnum.REMAKE.value,
    reason: oldCopy
      ? `旧料用完：V${style.effectiveVersion} 旧片 ${oldCopy.no} 仍可用，先用完再切换`
      : `V${style.effectiveVersion} 旧片已用完或报废，需重制新片`,
  }
})

function productLabel(productId: string): string {
  const product = productById(productId)
  return product ? `${product.code} ${product.name}` : productId
}

function fillFromStyle(styleId: string) {
  const style = styleById(styleId)
  if (!style) return
  const draft = draftChangeForStyle(styleId)
  if (draft) {
    form.title = draft.title
    form.newColorNo = draft.lines[0]?.newColorNo || ''
    form.newImage = draft.lines[0]?.newImage || FILM_DEMO_IMAGE_OPTIONS[0]?.image || ''
    form.mode = draft.mode
    return
  }
  form.title = `${style.styleNo} ${style.name} 改色`
  form.newColorNo = ''
  form.newImage = FILM_DEMO_IMAGE_OPTIONS[0]?.image || ''
  form.mode = effectiveModeEnum.IMMEDIATE.value
}

function openCreate(presetStyleId?: string) {
  const preset = presetStyleId || filmCenterStore.ui.pendingChangeStyleId
  if (preset) {
    const style = styleById(preset)
    if (style) form.productId = style.productId
  }
  form.styleId = preset || productStyles(form.productId)[0]?.id || ''
  fillFromStyle(form.styleId)
  drawerVisible.value = true
  filmCenterStore.ui.pendingChangeStyleId = ''
}

function onProductChange() {
  form.styleId = formStyles.value[0]?.id || ''
  fillFromStyle(form.styleId)
}

function onStyleChange() {
  fillFromStyle(form.styleId)
}

function submit(applyNow: boolean) {
  const style = selectedStyle.value
  if (!style) {
    ElMessage.warning('请选择样式行')
    return
  }
  if (!form.newColorNo.trim()) {
    ElMessage.warning('请填写新色号')
    return
  }
  try {
    const change = submitStyleChange({
      styleId: style.id,
      newColorNo: form.newColorNo,
      newImage: form.newImage,
      mode: form.mode,
      applyNow,
      title: form.title,
    })
    ElMessage.success(
      applyNow
        ? `变更单 ${change.no} 已生效：${style.styleNo} 切到 V${change.lines[0]?.newVersion}，其它行不变`
        : `变更单 ${change.no} 已保存为草稿`
    )
    drawerVisible.value = false
  } catch (error) {
    ElMessage.error((error as Error).message)
  }
}

function openImpact(change: FilmChange) {
  filmCenterStore.ui.focusChangeId = change.id
  go('/film-center/impact')
}

onMounted(() => {
  const preset = filmCenterStore.ui.pendingChangeStyleId
  if (preset) openCreate(preset)
})

watch(
  () => filmCenterStore.ui.pendingChangeStyleId,
  (value) => {
    if (value) openCreate(value)
  }
)

defineExpose({ openCreate, submit, onProductChange, onStyleChange, form, preview, rows })
</script>

<style scoped>
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.card-title {
  font-weight: 600;
  color: #303133;
}
.card-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}
.table-note {
  margin: 10px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 18px;
}
.form-tip {
  margin-top: 6px;
  color: #e6a23c;
  font-size: 12px;
  line-height: 18px;
}
.image-options {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.image-option {
  width: 92px;
  padding: 6px;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  text-align: center;
  cursor: pointer;
  font-size: 12px;
  color: #606266;
}
.image-option.is-active {
  border-color: #409eff;
  background: #ecf5ff;
}
.image-thumb {
  width: 100%;
  height: 64px;
  border-radius: 4px;
  margin-bottom: 4px;
}
.impact-preview {
  width: 100%;
}
.preview-reason {
  margin: 8px 0 0;
  color: #606266;
  font-size: 12px;
  line-height: 18px;
}
.muted {
  margin-left: 6px;
  color: #909399;
  font-size: 12px;
}
.dashed {
  border-bottom: 1px dashed #c0c4cc;
  cursor: help;
}
</style>
