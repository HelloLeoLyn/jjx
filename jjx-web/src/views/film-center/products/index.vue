<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="产品菲林"
      desc="一个产品一份菲林台账：左侧选产品，右侧一张色版明细表。一色一行、一色一版；改过的行保留原名/原色号。点行查看版本历史与关联底片、网版。"
      active="products"
    />

    <div class="ledger-layout">
      <el-card shadow="never" class="product-card">
        <template #header>
          <div class="card-title">
            产品 <span class="muted">演示 {{ products.length }} 个</span>
            <span class="card-title-actions">
              <el-button link type="primary" size="small" @click="openEditFilm">编辑菲林</el-button>
              <el-button link type="primary" size="small" @click="openCreate">+ 新建菲林</el-button>
            </span>
          </div>
        </template>
        <div class="product-list">
          <div
            v-for="item in products"
            :key="item.id"
            class="product-item"
            :class="{ 'is-active': item.id === selectedProductId }"
            @click="selectProduct(item.id)"
          >
            <div class="product-code">{{ item.code }}</div>
            <div class="product-name">{{ item.name }}</div>
            <div class="product-meta">菲林 {{ item.filmNo }} · {{ styleCount(item.id) }} 个色版行</div>
          </div>
        </div>
        <p class="card-hint">演示数据：产品、色版、底片与网版均为本地 mock，不查询后端。</p>
      </el-card>

      <div v-if="product" class="ledger-main">
        <el-card shadow="never" class="style-ledger-card">
          <template #header>
            <div class="card-title">
              色版明细 <span class="muted">共 {{ styles.length }} 行</span>
              <span class="card-title-actions">
                <el-button size="small" @click="addStyle">新建色版</el-button>
                <el-button size="small" @click="refreshStyles">刷新</el-button>
                <el-button size="small" type="success" @click="openPrintSpec">查看印刷规范</el-button>
              </span>
            </div>
          </template>
          <el-table
            :data="styles"
            border
            stripe
            size="small"
            row-key="id"
            class="style-ledger-table"
            @row-click="openStyleDetail"
          >
            <el-table-column label="缩略图" width="72" align="center">
              <template #default="{ row }">
                <el-image
                  :src="row.image"
                  :preview-src-list="[row.image]"
                  preview-teleported
                  fit="cover"
                  class="thumb"
                />
              </template>
            </el-table-column>
            <el-table-column prop="styleNo" label="色版号" width="132" />
            <el-table-column label="名称" min-width="96">
              <template #default="{ row }">
                <div>{{ row.name }}</div>
                <div v-if="row.previousName" class="muted">原 {{ row.previousName }}</div>
              </template>
            </el-table-column>
            <el-table-column label="色号" width="96">
              <template #default="{ row }">
                <div>{{ row.colorNo }}</div>
                <div v-if="row.previousColorNo" class="muted">原 {{ row.previousColorNo }}</div>
              </template>
            </el-table-column>
            <el-table-column prop="printMethod" label="印法" width="72" />
            <el-table-column prop="surface" label="表面效果" width="88" />
            <el-table-column label="目数" width="72" align="center">
              <template #default="{ row }">{{ row.mesh }} 目</template>
            </el-table-column>
            <el-table-column label="状态" width="86" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="styleStateEnum.getTagProps(row.status).type">
                  {{ styleStateEnum.getLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="生效版本" width="86" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.effectiveVersion > 1 ? 'warning' : 'info'">
                  V{{ row.effectiveVersion }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="可用底片" width="94" align="center">
              <template #default="{ row }">
                <DemoValue
                  :text="availableCopiesForStyle(row).length"
                  tip="演示值：mock 中状态=可用、且覆盖该行当前版本的底片数量"
                />
              </template>
            </el-table-column>
            <el-table-column label="可用网版" width="86" align="center">
              <template #default="{ row }">
                <DemoValue
                  :text="availablePlatesForStyle(row).length"
                  tip="演示值：mock 中状态=已放行、且覆盖该行当前版本的网版数量"
                />
              </template>
            </el-table-column>
            <el-table-column label="变更单号" width="150">
              <template #default="{ row }">{{ changeNoForStyle(row.id, row.effectiveVersion) || '—' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="430" fixed="right">
              <template #default="{ row }">
                <el-button v-if="isSelectableStyle(row)" link type="primary" @click.stop="openStyleEdit(row)">编辑</el-button>
                <el-button link type="primary" @click.stop="copyStyleRow(row)">复制</el-button>
                <el-button v-if="isSelectableStyle(row)" link type="primary" @click.stop="openChange(row)">发起变更</el-button>
                <el-button v-if="isSelectableStyle(row)" link type="success" @click.stop="openIssue(row)">出片</el-button>
                <el-button v-if="isDisabledStyle(row)" link type="primary" @click.stop="openActivate(row)">启用</el-button>
                <el-button v-if="isSelectableStyle(row)" link type="warning" @click.stop="openDisableImpact(row)">停用</el-button>
                <el-button v-if="!isVoidStyle(row)" link type="danger" @click.stop="openVoidStyle(row)">作废</el-button>
                <el-button link @click.stop="openDetail(row)">详情</el-button>
              </template>
            </el-table-column>
          </el-table>
          <p class="table-note">
            演示口径：色版行按生效版本出片；「可用底片 / 可用网版」按当前生效版本统计。点行打开右侧抽屉看版本历史与关联底片、网版。
          </p>
        </el-card>
      </div>
    </div>

    <el-drawer v-model="drawerVisible" title="色版详情" size="560px" class="style-detail-drawer">
      <template v-if="drawerStyle">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="色版号">{{ drawerStyle.styleNo }}</el-descriptions-item>
          <el-descriptions-item label="名称">
            {{ drawerStyle.name }}
            <span v-if="drawerStyle.previousName" class="muted">（原 {{ drawerStyle.previousName }}）</span>
          </el-descriptions-item>
          <el-descriptions-item label="色号">
            {{ drawerStyle.colorNo || '—' }}
            <span v-if="drawerStyle.previousColorNo" class="muted">（原 {{ drawerStyle.previousColorNo }}）</span>
          </el-descriptions-item>
          <el-descriptions-item label="印法">{{ drawerStyle.printMethod }}</el-descriptions-item>
          <el-descriptions-item label="表面效果">{{ drawerStyle.surface || '—' }}</el-descriptions-item>
          <el-descriptions-item label="目数">{{ drawerStyle.mesh }} 目</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag size="small" :type="styleStateEnum.getTagProps(drawerStyle.status).type">
              {{ styleStateEnum.getLabel(drawerStyle.status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="生效版本">
            <el-tag size="small" :type="drawerStyle.effectiveVersion > 1 ? 'warning' : 'info'">
              V{{ drawerStyle.effectiveVersion }}
            </el-tag>
          </el-descriptions-item>
        </el-descriptions>

        <div class="drawer-section">
          <div class="drawer-title">状态记录</div>
          <el-timeline>
            <el-timeline-item
              v-for="item in drawerLifecycle"
              :key="item.id"
              :timestamp="item.at"
              placement="top"
              :type="styleActionEnum.getTagProps(item.action).type"
            >
              <div class="timeline-row">
                <el-tag size="small" :type="styleActionEnum.getTagProps(item.action).type">
                  {{ styleActionEnum.getLabel(item.action) }}
                </el-tag>
                <span class="muted">{{ item.operator }}</span>
              </div>
              <div class="muted">{{ item.reason }}</div>
            </el-timeline-item>
          </el-timeline>
          <p v-if="!drawerLifecycle.length" class="muted">暂无状态记录</p>
        </div>

        <div class="drawer-section">
          <div class="drawer-title">版本历史</div>
          <el-timeline>
            <el-timeline-item
              v-for="item in drawerHistory"
              :key="item.versionNo"
              :timestamp="item.at"
              placement="top"
              :type="item.current ? 'primary' : 'info'"
            >
              <div class="timeline-row">
                <el-tag size="small" :type="item.current ? 'success' : 'info'">V{{ item.versionNo }}</el-tag>
                <strong>{{ item.title }}</strong>
                <el-tag v-if="item.current" size="small" type="warning">当前生效</el-tag>
              </div>
              <div class="muted">
                色号 {{ item.colorNo }}
                <template v-if="item.changeNo"> · 变更单 {{ item.changeNo }}</template>
              </div>
            </el-timeline-item>
          </el-timeline>
          <p v-if="!drawerHistory.length" class="muted">暂无版本记录</p>
        </div>

        <div class="drawer-section">
          <div class="drawer-title">
            关联底片 <span class="muted">{{ drawerCopies.length }} 张</span>
          </div>
          <el-table :data="drawerCopies" size="small" border>
            <el-table-column prop="no" label="片号" width="126" />
            <el-table-column label="覆盖版本" width="90" align="center">
              <template #default="{ row }">{{ copyCoverVersion(row) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="82" align="center">
              <template #default="{ row }">{{ copyStateEnum.getLabel(row.status) }}</template>
            </el-table-column>
          </el-table>
          <p v-if="!drawerCopies.length" class="muted">暂无关联底片</p>
        </div>

        <div class="drawer-section">
          <div class="drawer-title">
            关联网版 <span class="muted">{{ drawerPlates.length }} 张</span>
          </div>
          <el-table :data="drawerPlates" size="small" border>
            <el-table-column prop="no" label="网版号" width="126" />
            <el-table-column label="覆盖版本" width="90" align="center">
              <template #default="{ row }">{{ plateCoverVersion(row) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="92" align="center">
              <template #default="{ row }">{{ plateStateEnum.getLabel(row.status) }}</template>
            </el-table-column>
            <el-table-column prop="createdAt" label="晒版时间" />
          </el-table>
          <p v-if="!drawerPlates.length" class="muted">暂无关联网版</p>
        </div>

        <p class="table-note">
          演示摘要：关联底片/网版按色版行覆盖关系汇总；真实「色版行 ↔ 底片/网版」关系需后端按行建关系。
        </p>
      </template>
    </el-drawer>

    <AppDialog
      v-model="statusVisible"
      :title="statusTitle"
      width="min(620px, 94vw)"
      append-to-body
      :close-on-click-modal="false"
      destroy-on-close
    >
      <template v-if="statusTarget">
        <el-alert
          v-if="statusAction === styleActionEnum.VOID.value"
          type="warning"
          :closable="false"
          show-icon
          title="作废不可逆：作废后不能启用、不能编辑，记录与历史位置保留。"
          class="status-alert"
        />
        <template v-else-if="statusAction === styleActionEnum.DISABLE.value && statusImpact">
          <el-descriptions :column="2" border size="small" class="status-impact">
            <el-descriptions-item label="已出片底片">{{ statusImpact.copies.length }} 张</el-descriptions-item>
            <el-descriptions-item label="已晒版网版">{{ statusImpact.plates.length }} 张</el-descriptions-item>
            <el-descriptions-item label="历史路线">{{ statusImpact.routes.length }} 条</el-descriptions-item>
            <el-descriptions-item label="在制/待产工单">{{ statusImpact.workOrders.length }} 单</el-descriptions-item>
          </el-descriptions>
          <p v-if="statusImpact.copies.length" class="status-impact-item">
            已出片：{{ statusImpact.copies.map((item) => item.no).join('、') }}
          </p>
          <p v-if="statusImpact.plates.length" class="status-impact-item">
            已晒版：{{ statusImpact.plates.map((item) => item.no).join('、') }}
          </p>
          <p class="table-note">
            停用只影响新建路线与新建绑定：历史路线、历史网版与已发布版本快照保留，底片与网版实物不随停用失效，不自动换绑。
          </p>
        </template>
        <p v-else-if="statusAction === styleActionEnum.ACTIVATE.value" class="table-note">
          启用后该色版行重新可用于新建路线与出片；历史记录不变。
        </p>
        <el-form label-width="90px" class="status-form">
          <el-form-item
            :label="statusAction === styleActionEnum.ACTIVATE.value ? '启用原因' : '原因'"
            :required="statusAction !== styleActionEnum.ACTIVATE.value"
          >
            <el-input
              v-model="statusReason"
              type="textarea"
              :rows="3"
              maxlength="300"
              show-word-limit
              :placeholder="statusAction === styleActionEnum.VOID.value ? '必填：写清楚为什么作废，作废后不可启用' : '写清楚停用或启用原因'"
            />
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button @click="statusVisible = false">取消</el-button>
        <el-button :type="statusAction === styleActionEnum.VOID.value ? 'danger' : 'primary'" @click="submitStyleStatus">
          {{ statusConfirmLabel }}
        </el-button>
      </template>
    </AppDialog>

    <AppDialog
      class="film-input-dialog"
      v-model="createVisible"
      title="新建菲林"
      width="min(1180px, 96vw)"
      append-to-body
      :close-on-click-modal="false"
      destroy-on-close
    >
      <el-form size="large" label-width="110px">
        <el-form-item label="产品" required>
          <el-select
            popper-class="film-input-options"
            v-model="form.productCode"
            filterable
            :loading="candidatesLoading"
            placeholder="选一个尚未建立菲林的产品"
            style="width: 100%"
            @change="onProductChange"
          >
            <el-option
              v-for="candidate in candidates"
              :key="candidate.code"
              :label="`${candidate.code} ${candidate.name}`"
              :value="candidate.code"
              :disabled="hasFilm(candidate.code)"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="菲林名称">
          <el-input v-model="form.filmName" maxlength="100" placeholder="默认取产品名称" />
        </el-form-item>
        <el-form-item label="完整设计图" required>
          <FilmImageUpload v-model="form.designImage" choose-label="选择设计图" replace-label="重新上传">
            <span class="muted">母图必填；色版图案可从母图裁剪（下一版做）</span>
          </FilmImageUpload>
        </el-form-item>
        <el-form-item label="色版行" required>
          <el-table :data="form.rows" size="large" border row-key="key" class="create-style-table">
            <el-table-column label="名称" min-width="165">
              <template #default="{ row }">
                <el-tag v-if="row.styleId" size="large" type="info">库中复制</el-tag>
                <el-input v-model="row.name" size="large" placeholder="必填，例如：覆黑" />
              </template>
            </el-table-column>
            <el-table-column label="色号" min-width="110">
              <template #default="{ row }">
                <el-input v-model="row.colorNo" size="large" placeholder="如 9001" @change="loadInkHistory(row)" />
              </template>
            </el-table-column>
            <el-table-column label="历史油墨记录" width="115">
              <template #default="{ row }">
                <el-dropdown
                  v-if="row.inkHistory?.length"
                  trigger="click"
                  popper-class="film-ink-history-popover"
                  @command="applyInk(row, $event)"
                >
                  <span class="ink-history-current is-pickable" :title="row.inkNo || ''">
                    {{ row.inkNo || '选择' }}
                  </span>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item
                        v-for="item in row.inkHistory"
                        :key="`${item.batchId}-${item.inkNo}`"
                        :command="item.inkNo"
                      >
                        <span class="ink-history-name">{{ item.inkNo }}</span>
                        <span class="ink-history-meta">{{ item.usedAt }}</span>
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
                <span v-else-if="row.inkLoading" class="muted">…</span>
                <span v-else class="ink-history-current" :title="row.inkNo || ''">{{ row.inkNo || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="印法" min-width="110">
              <template #default="{ row }">
                <el-select popper-class="film-input-options" v-model="row.printMethod" size="large">
                  <el-option label="丝印" value="丝印" />
                  <el-option label="柯印" value="柯印" />
                  <el-option label="烫金" value="烫金" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="表面效果" min-width="120">
              <template #default="{ row }">
                <el-input v-model="row.surface" size="large" placeholder="哑光/亮光" />
              </template>
            </el-table-column>
            <el-table-column label="目数" min-width="120">
              <template #default="{ row }">
                <el-input-number v-model="row.mesh" size="large" :min="0" :max="10000" controls-position="right" style="width: 100%" />
              </template>
            </el-table-column>
            <el-table-column label="色版图片" width="140" align="center">
              <template #default="{ row }">
                <FilmImageUpload v-model="row.image" compact />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="130" align="center">
              <template #default="{ row, $index }">
                <el-button link type="primary" size="large" @click="copyRow(row)">复制</el-button>
                <el-button link type="danger" size="large" @click="removeStyleRow($index)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div class="create-add-row">
            <el-button size="large" @click="addStyleRow">+ 加一行</el-button>
            <el-button size="large" @click="pickVisible = true">从色版库挑选</el-button>
            <el-button size="large" @click="batchVisible = true">批量上传图片</el-button>
          </div>
        </el-form-item>
      </el-form>
      <p class="table-note">
        建档后真实生成菲林档案、主档与首版 V1（PUBLISHED），所有色版行的生效指针都指向 V1；
        设计图与色版图案随单上传，任一步失败整单回滚。
      </p>
      <FilmStylePickerDialog v-model="pickVisible" :selected-ids="pickedStyleIds" @pick="pickStyles" />
      <FilmBatchImagesDialog v-model="batchVisible" :rows="form.rows" :images="batchImages" @apply="applyBatchImages" />
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitCreate">建档并发布 V1</el-button>
      </template>
    </AppDialog>

    <AppDialog
      v-model="styleEditVisible"
      title="编辑色版"
      append-to-body
      :close-on-click-modal="false"
      destroy-on-close
    >
      <el-form label-width="110px">
        <el-form-item label="色版名称" required>
          <el-input v-model="styleEditForm.name" maxlength="100" />
        </el-form-item>
        <el-form-item label="色号">
          <el-input v-model="styleEditForm.colorNo" maxlength="50" />
        </el-form-item>
        <el-form-item label="印法">
          <el-select v-model="styleEditForm.printMethod" style="width: 100%">
            <el-option label="丝印" value="丝印" />
            <el-option label="柯印" value="柯印" />
            <el-option label="烫金" value="烫金" />
          </el-select>
        </el-form-item>
        <el-form-item label="目数">
          <el-input-number v-model="styleEditForm.mesh" :min="0" :max="10000" controls-position="right" />
        </el-form-item>
        <el-form-item label="表面效果">
          <el-input v-model="styleEditForm.surface" maxlength="100" />
        </el-form-item>
        <el-form-item label="色版图案">
          <FilmImageUpload v-model="styleEditForm.image" compact />
        </el-form-item>
      </el-form>
      <p class="table-note">原型：编辑只改当前行的主数据与图案，不产生新版本；改版要走变更单。</p>
      <template #footer>
        <el-button @click="styleEditVisible = false">取消</el-button>
        <el-button type="primary" @click="submitStyleEdit">保存</el-button>
      </template>
    </AppDialog>

    <AppDialog
      v-model="filmEditVisible"
      title="编辑菲林"
      append-to-body
      :close-on-click-modal="false"
      destroy-on-close
    >
      <el-form label-width="110px">
        <el-form-item label="菲林名称">
          <el-input v-model="filmEditForm.name" maxlength="100" />
        </el-form-item>
        <el-form-item label="类别">
          <el-input v-model="filmEditForm.category" maxlength="50" />
        </el-form-item>
        <el-form-item label="完整设计图">
          <FilmImageUpload v-model="filmEditForm.designImage" choose-label="选择设计图" replace-label="重新上传" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="filmEditVisible = false">取消</el-button>
        <el-button type="primary" @click="submitFilmEdit">保存</el-button>
      </template>
    </AppDialog>
  </div>
</template>

<script setup lang="ts">
import '../components/filmFormControls.css'
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import DemoValue from '../components/DemoValue.vue'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import FilmImageUpload from '../components/FilmImageUpload.vue'
import FilmStylePickerDialog from '../components/FilmStylePickerDialog.vue'
import FilmBatchImagesDialog from '../components/FilmBatchImagesDialog.vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import { listProductPage } from '@/api/product'
import { filmModelApi } from '@/api/product/film'
import {
  activateDemoStyle,
  applyFilmBatchImages,
  availableCopiesForStyle,
  availablePlatesForStyle,
  copyDemoStyle,
  copyFilmStyleInput,
  createDemoStyle,
  disableDemoStyle,
  filmCenterStore,
  changeNoForStyle,
  productById,
  productStyles,
  styleDisableImpact,
  styleLifecycleOf,
  styleVersionHistory,
  updateDemoFilm,
  updateDemoStyle,
  voidDemoStyle,
} from '../mock'
import type { FilmBatchApplied, FilmBatchImage, FilmCopy, FilmDraftStyle, FilmPlate, FilmStyle } from '../mock'
import {
  FilmCenterCopyStateEnum as copyStateEnum,
  FilmCenterPlateStateEnum as plateStateEnum,
  FilmCenterStyleActionEnum as styleActionEnum,
  FilmCenterStyleStateEnum as styleStateEnum,
} from '../enums'
import { useFilmCenterNav } from '../nav'

const { go } = useFilmCenterNav()
const products = computed(() => filmCenterStore.products)
const selectedProductId = ref(filmCenterStore.ui.focusProductId || filmCenterStore.products[0]?.id || '')

const product = computed(() => productById(selectedProductId.value))
const styles = computed(() => productStyles(selectedProductId.value))

function styleCount(productId: string): number {
  return productStyles(productId).length
}

function selectProduct(productId: string) {
  selectedProductId.value = productId
  filmCenterStore.ui.focusProductId = productId
}

/* 工具栏：新建色版 / 刷新（演示只动模块内 mock） */
function addStyle() {
  try {
    const row = createDemoStyle(selectedProductId.value)
    ElMessage.success(`已新增色版 ${row.styleNo}`)
  } catch (error: any) {
    ElMessage.warning(error?.message || '新建色版失败')
  }
}

function refreshStyles() {
  ElMessage.success(`已刷新色版明细（${styles.value.length} 行，演示数据）`)
}

/* 跳作业规范：印刷规范属于产品作业规范的一部分，复用工程模块页面与打印路由。 */
const erpProductNo = computed(() => product.value?.erpProductId || 0)

function openPrintSpec() {
  if (!erpProductNo.value) {
    ElMessage.warning('演示：该产品没有 ERP 产品主键，无法跳作业规范')
    return
  }
  go(`/engineering/product-spec?productId=${erpProductNo.value}`)
}

/* 行详情抽屉：版本历史 + 关联底片/网版 */
const drawerVisible = ref(false)
const drawerStyle = ref<FilmStyle | null>(null)
const drawerHistory = computed(() =>
  drawerStyle.value ? styleVersionHistory(drawerStyle.value).slice().reverse() : []
)
const drawerCopies = computed<FilmCopy[]>(() => {
  const style = drawerStyle.value
  if (!style) return []
  return filmCenterStore.copies.filter((copy) => copy.covers.some((cover) => cover.styleId === style.id))
})
const drawerPlates = computed<FilmPlate[]>(() => {
  const style = drawerStyle.value
  if (!style) return []
  return filmCenterStore.plates.filter((plate) => plate.covers.some((cover) => cover.styleId === style.id))
})
const drawerLifecycle = computed(() => (drawerStyle.value ? styleLifecycleOf(drawerStyle.value.id) : []))

function openStyleDetail(style: FilmStyle) {
  drawerStyle.value = style
  drawerVisible.value = true
}

function copyCoverVersion(copy: FilmCopy): string {
  const style = drawerStyle.value
  if (!style) return '—'
  return (
    copy.covers
      .filter((cover) => cover.styleId === style.id)
      .map((cover) => `V${cover.versionNo}`)
      .join(' / ') || '—'
  )
}

function plateCoverVersion(plate: FilmPlate): string {
  const style = drawerStyle.value
  if (!style) return '—'
  return (
    plate.covers
      .filter((cover) => cover.styleId === style.id)
      .map((cover) => `V${cover.versionNo}`)
      .join(' / ') || '—'
  )
}

function isVoidStyle(style: FilmStyle): boolean {
  return style.status === styleStateEnum.VOID.value
}

function isDisabledStyle(style: FilmStyle): boolean {
  return style.status === styleStateEnum.DISABLED.value
}

/** 停用与作废都是终态；新建路线、编辑与出片只对未终结的行开放。 */
function isSelectableStyle(style: FilmStyle): boolean {
  return !isVoidStyle(style) && !isDisabledStyle(style)
}

/** 变更业务由统一需求管理承接，菲林中心只保留入口。 */
function openChange(style: FilmStyle) {
  if (!isSelectableStyle(style)) {
    ElMessage.warning('已停用或已作废的色版行不能发起变更')
    return
  }
  go('/biz/requirement')
}

function openIssue(style: FilmStyle) {
  if (!isSelectableStyle(style)) {
    ElMessage.warning('已停用或已作废的色版行不能出片，请先启用')
    return
  }
  filmCenterStore.ui.pendingIssueStyleId = style.id
  filmCenterStore.ui.focusProductId = style.productId
  filmCenterStore.ui.focusStyleId = style.id
  go('/film-center/copies')
}

function openDetail(style: FilmStyle) { openStyleDetail(style) }

/* 新建菲林（dev-20261208-121）：一张表单真实建档并发布首版 V1 */
interface ProductCandidate { productId: number; code: string; name: string }
const candidates = ref<ProductCandidate[]>([])
const candidatesLoading = ref(false)
const saving = ref(false)
async function loadCandidates() {
  candidatesLoading.value = true
  try {
    const result: any = await listProductPage({ pageNum: 1, pageSize: 50 })
    const rows = result?.data?.records || result?.data?.list || []
    candidates.value = rows
      .map((row: any) => ({
        productId: Number(row.productId),
        code: String(row.productCode || ''),
        name: String(row.productName || ''),
      }))
      .filter((item: ProductCandidate) => item.productId > 0 && item.code)
  } catch (error: any) {
    ElMessage.warning(error?.message || '产品选项加载失败')
  } finally {
    candidatesLoading.value = false
  }
}
const createVisible = ref(false)
const form = reactive({
  productCode: '',
  filmName: '',
  designImage: '',
  rows: [] as FilmDraftStyle[],
})
let rowSeq = 0
const pickVisible = ref(false)
const batchVisible = ref(false)
const batchImages = ref<FilmBatchImage[]>([])
let batchApplied: FilmBatchApplied[] = []
const pickedStyleIds = computed(() => form.rows.flatMap((row) => row.styleId ? [row.styleId] : []))
watch(createVisible, (open) => {
  if (!open) { pickVisible.value = false; batchVisible.value = false }
})

function pickStyles(ids: string[]) {
  const added = new Set(pickedStyleIds.value)
  try {
    for (const id of ids) {
      if (added.has(id)) continue
      const row: FilmDraftStyle = { ...copyFilmStyleInput(id), key: ++rowSeq }
      form.rows.push(row)
      added.add(id)
      void loadInkHistory(row)
    }
  } catch (error: any) {
    ElMessage.warning(error?.message || '挑选色版失败')
  }
}

function applyBatchImages(images: FilmBatchImage[]) {
  try {
    batchApplied = applyFilmBatchImages(form.rows, images, batchApplied)
    batchImages.value = images.map((item) => ({ ...item, rowKeys: [...item.rowKeys] }))
    batchVisible.value = false
    ElMessage.success('已按指定行应用图片；可重新打开批量上传修改归属')
  } catch (error: any) {
    ElMessage.warning(error?.message || '分配失败')
  }
}

function hasFilm(productCode: string): boolean {
  return filmCenterStore.products.some((product) => product.id === productCode)
}

function addStyleRow() {
  rowSeq += 1
  form.rows.push({ key: rowSeq, name: '', colorNo: '', inkNo: '', printMethod: '丝印', surface: '', mesh: 300, image: '' })
}

function copyRow(row: FilmDraftStyle) {
  rowSeq += 1
  form.rows.push({
    ...row,
    styleId: undefined,
    key: rowSeq,
    name: `${row.name || '色版'}副本`,
    inkHistory: row.inkHistory ? [...row.inkHistory] : undefined,
  })
}

/** 历史油墨：按色号精确取最近 5 条；只展示与一键填入，空色号不发请求、无记录不报错。 */
const inkRequestSeq = new Map<number, number>()

async function loadInkHistory(row: FilmDraftStyle) {
  const colorNo = (row.colorNo || '').trim()
  const seq = (inkRequestSeq.get(row.key) || 0) + 1
  inkRequestSeq.set(row.key, seq)
  row.inkHistory = []
  row.inkLoading = false
  if (!colorNo) return
  row.inkLoading = true
  try {
    const result: any = await filmModelApi.inkHistory(colorNo)
    if (inkRequestSeq.get(row.key) !== seq) return
    row.inkHistory = Array.isArray(result?.data) ? result.data : []
  } catch {
    if (inkRequestSeq.get(row.key) === seq) row.inkHistory = []
  } finally {
    if (inkRequestSeq.get(row.key) === seq) row.inkLoading = false
  }
}

function applyInk(row: FilmDraftStyle, inkNo: string) {
  row.inkNo = inkNo || ''
}

function removeStyleRow(index: number) {
  const removed = form.rows.splice(index, 1)[0]
  if (!removed) return
  for (const image of batchImages.value) image.rowKeys = image.rowKeys.filter((key) => key !== removed.key)
  batchApplied = batchApplied.filter((item) => item.rowKey !== removed.key)
}

function openCreate() {
  pickVisible.value = false
  batchVisible.value = false
  batchImages.value = []
  batchApplied = []
  form.productCode = ''
  form.filmName = ''
  form.designImage = ''
  form.rows = []
  addStyleRow()
  createVisible.value = true
  void loadCandidates()
}

function onProductChange(productCode: string) {
  const candidate = candidates.value.find((item) => item.code === productCode)
  form.filmName = candidate ? candidate.name : ''
}

/** 图片对话框交回的是 dataURL；真接口需要 File 才能同一请求上传。 */
function fileFromDataUrl(dataUrl: string, name: string): File {
  const match = /^data:([^;,]+);base64,(.*)$/s.exec(dataUrl)
  if (!match) throw new Error('图片读取失败，请重新选择')
  const mime = match[1] || 'image/png'
  const binary = atob(match[2])
  const bytes = new Uint8Array(binary.length)
  for (let index = 0; index < binary.length; index += 1) bytes[index] = binary.charCodeAt(index)
  return new File([bytes], name, { type: mime })
}

async function submitCreate() {
  if (saving.value) return
  if (!form.productCode) {
    ElMessage.warning('请选择产品')
    return
  }
  const candidate = candidates.value.find((item) => item.code === form.productCode)
  if (!candidate) {
    ElMessage.warning('请选择产品')
    return
  }
  if (!form.designImage) {
    ElMessage.warning('请上传完整设计图')
    return
  }
  // 完全空白的行不参与建档；有任何字段就要满足必填项。
  const rows = form.rows.filter((row) => row.name.trim() || row.colorNo.trim() || row.image)
  if (!rows.length) {
    ElMessage.warning('至少录一个色版行')
    return
  }
  for (let index = 0; index < rows.length; index += 1) {
    const row = rows[index]
    if (!row.name.trim()) { ElMessage.warning(`第 ${index + 1} 行请填写色版名称`); return }
    if (!row.colorNo.trim()) { ElMessage.warning(`第 ${index + 1} 行请填写色号`); return }
    if (!row.image) { ElMessage.warning(`第 ${index + 1} 行请上传色版图案`); return }
  }
  saving.value = true
  try {
    const body = new FormData()
    body.append('command', JSON.stringify({
      productId: candidate.productId,
      filmName: form.filmName.trim() || undefined,
      styles: rows.map((row) => ({
        name: row.name.trim(),
        colorNo: row.colorNo.trim(),
        inkNo: row.inkNo?.trim() || undefined,
        printSide: row.printMethod || undefined,
        finish: row.surface.trim() || undefined,
        mesh: Number(row.mesh) > 0 ? Number(row.mesh) : undefined,
      })),
    }))
    body.append('design', fileFromDataUrl(form.designImage, 'design.png'))
    const slots: number[] = []
    rows.forEach((row, index) => {
      body.append('images', fileFromDataUrl(row.image, `style-${index + 1}.png`))
      slots.push(index)
    })
    body.append('imageSlots', JSON.stringify(slots))
    const result: any = await filmModelApi.createProductArchive(body)
    const data = result?.data || {}
    ElMessage.success(`已建档：${data.filmNo || ''}，首版 V1 已发布`)
    createVisible.value = false
  } catch (error: any) {
    ElMessage.warning(error?.message || '建档失败')
  } finally {
    saving.value = false
  }
}

/* 编辑色版（原型）：只改主数据与图案，不产生新版本 */
const styleEditVisible = ref(false)
const styleEditForm = reactive({
  styleId: '',
  name: '',
  colorNo: '',
  printMethod: '丝印',
  mesh: 300,
  surface: '',
  image: '',
})

function openStyleEdit(style: FilmStyle) {
  if (!isSelectableStyle(style)) {
    ElMessage.warning('已停用或已作废的色版行不能编辑')
    return
  }
  styleEditForm.styleId = style.id
  styleEditForm.name = style.name
  styleEditForm.colorNo = style.colorNo
  styleEditForm.printMethod = style.printMethod || '丝印'
  styleEditForm.mesh = style.mesh
  styleEditForm.surface = style.surface || ''
  styleEditForm.image = style.image
  styleEditVisible.value = true
}

function submitStyleEdit() {
  try {
    updateDemoStyle(styleEditForm.styleId, {
      name: styleEditForm.name,
      colorNo: styleEditForm.colorNo,
      printMethod: styleEditForm.printMethod,
      surface: styleEditForm.surface,
      mesh: styleEditForm.mesh,
      image: styleEditForm.image,
    })
    ElMessage.success('色版已更新')
    styleEditVisible.value = false
  } catch (error: any) {
    ElMessage.warning(error?.message || '保存失败')
  }
}

/* 色版行状态：启用 / 停用（影响提示） / 作废（不可逆），任务码 dev-20261208-122 */
const statusVisible = ref(false)
const statusTarget = ref<FilmStyle | null>(null)
const statusAction = ref('')
const statusReason = ref('')
const statusImpact = ref<ReturnType<typeof styleDisableImpact> | null>(null)
const statusTitle = computed(() => {
  if (statusAction.value === styleActionEnum.VOID.value) return '作废色版行'
  if (statusAction.value === styleActionEnum.ACTIVATE.value) return '启用色版行'
  return '停用色版行'
})
const statusConfirmLabel = computed(() => {
  if (statusAction.value === styleActionEnum.VOID.value) return '确认作废（不可逆）'
  if (statusAction.value === styleActionEnum.ACTIVATE.value) return '确认启用'
  return '继续停用'
})

function openStyleStatus(style: FilmStyle, action: string) {
  statusTarget.value = style
  statusAction.value = action
  statusReason.value = ''
  statusImpact.value = action === styleActionEnum.DISABLE.value ? styleDisableImpact(style.id) : null
  statusVisible.value = true
}

/** 停用前先看影响：已出片/已晒版与历史路线只提示，不自动换绑。 */
function openDisableImpact(style: FilmStyle) {
  openStyleStatus(style, styleActionEnum.DISABLE.value)
}

function openActivate(style: FilmStyle) {
  openStyleStatus(style, styleActionEnum.ACTIVATE.value)
}

/** 作废是终态：必须填原因，提交后进入状态记录，不可再启用。 */
function openVoidStyle(style: FilmStyle) {
  openStyleStatus(style, styleActionEnum.VOID.value)
}

function submitStyleStatus() {
  const style = statusTarget.value
  if (!style) return
  const reason = statusReason.value.trim()
  if (statusAction.value !== styleActionEnum.ACTIVATE.value && !reason) {
    ElMessage.warning(statusAction.value === styleActionEnum.VOID.value ? '请填写作废原因' : '请填写停用原因')
    return
  }
  try {
    if (statusAction.value === styleActionEnum.VOID.value) voidDemoStyle(style.id, reason)
    else if (statusAction.value === styleActionEnum.DISABLE.value) disableDemoStyle(style.id, reason)
    else activateDemoStyle(style.id, reason)
    ElMessage.success(`${styleActionEnum.getLabel(statusAction.value)}成功：${style.styleNo}`)
    statusVisible.value = false
    statusTarget.value = null
  } catch (error: any) {
    ElMessage.warning(error?.message || '操作失败')
  }
}

function copyStyleRow(style: FilmStyle) {
  try {
    const copy = copyDemoStyle(style.id)
    ElMessage.success(`已复制为 ${copy.styleNo}`)
  } catch (error: any) {
    ElMessage.warning(error?.message || '复制失败')
  }
}

/* 编辑菲林（原型）：名称/类别/母图 */
const filmEditVisible = ref(false)
const filmEditForm = reactive({ name: '', category: '', designImage: '' })

function openEditFilm() {
  const current = product.value
  if (!current) {
    ElMessage.warning('请先选择产品')
    return
  }
  filmEditForm.name = current.name
  filmEditForm.category = current.category
  filmEditForm.designImage = current.designImage || ''
  filmEditVisible.value = true
}

function submitFilmEdit() {
  const current = product.value
  if (!current) return
  try {
    updateDemoFilm(current.id, {
      name: filmEditForm.name,
      category: filmEditForm.category,
      designImage: filmEditForm.designImage || undefined,
    })
    ElMessage.success('菲林已更新')
    filmEditVisible.value = false
  } catch (error: any) {
    ElMessage.warning(error?.message || '保存失败')
  }
}

defineExpose({
  selectProduct,
  openChange,
  openIssue,
  openDetail,
  openStyleDetail,
  openCreate,
  submitCreate,
  openStyleEdit,
  submitStyleEdit,
  copyStyleRow,
  openDisableImpact,
  openActivate,
  openVoidStyle,
  submitStyleStatus,
  openEditFilm,
  submitFilmEdit,
  copyRow,
  addStyle,
  refreshStyles,
  openPrintSpec,
})
</script>

<style scoped>
.ledger-layout {
  display: grid;
  grid-template-columns: 260px minmax(0, 1fr);
  gap: 14px;
  align-items: start;
}
.product-card {
  position: sticky;
  top: 12px;
}
.card-title {
  font-weight: 600;
  color: #303133;
}
.card-title-actions {
  float: right;
  display: inline-flex;
  gap: 8px;
  font-weight: 400;
}
.card-title-actions .el-button + .el-button {
  margin-left: 0;
}
.create-style-table { width: 100%; min-width: 0; }
.ink-history-current { display: inline-block; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: middle; }
.ink-history-current.is-pickable { color: var(--el-color-primary); cursor: pointer; }
.create-style-table :deep(.el-input),
.create-style-table :deep(.el-select),
.create-style-table :deep(.el-input-number) { width: 100%; }
:deep(.el-form-item__content) { min-width: 0; }
:deep(.el-form-item__label) { flex-shrink: 0; }
.create-add-row {
  margin-top: 6px;
}
.card-hint,
.table-note {
  margin: 10px 0 0;
  color: #909399;
  font-size: 12px;
  line-height: 18px;
}
.product-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.product-item {
  padding: 10px 12px;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  cursor: pointer;
  transition: all 0.15s;
}
.product-item:hover {
  border-color: #c6e2ff;
  background: #f5faff;
}
.product-item.is-active {
  border-color: #409eff;
  background: #ecf5ff;
}
.product-code {
  font-weight: 600;
  color: #303133;
}
.product-name {
  margin-top: 2px;
  color: #606266;
}
.product-meta {
  margin-top: 6px;
  color: #909399;
  font-size: 12px;
}
.ledger-main {
  min-width: 0;
}
.style-ledger-card {
  margin-bottom: 4px;
}
.style-ledger-card :deep(.el-table__row) {
  cursor: pointer;
}
.drawer-section {
  margin-top: 16px;
}
.drawer-title {
  margin-bottom: 8px;
  font-weight: 600;
  color: #303133;
}
.timeline-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.thumb {
  width: 44px;
  height: 44px;
  border-radius: 4px;
}
.muted {
  color: #909399;
  font-size: 12px;
}
.status-alert {
  margin-bottom: 12px;
}
.status-impact {
  margin-bottom: 8px;
}
.status-impact-item {
  margin: 0 0 6px;
  color: #606266;
  font-size: 13px;
}
.status-form {
  margin-top: 12px;
}
</style>
