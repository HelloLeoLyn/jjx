<template>
  <div class="app-container film-center-page">
    <div class="page-actions">
      <el-button type="primary" class="issue-button" :loading="issueLoading" @click="openIssue"
        >出片申请</el-button
      >
    </div>
    <FilmSplitDialog v-model="splitVisible" :copy="splitCopy" @split="onSplitDone" />
    <AppDialog
      v-model="issueVisible"
      title="出片申请"
      width="min(1180px, 96vw)"
      class="issue-dialog"
      destroy-on-close
    >
      <div v-loading="issueLoading" class="issue-dialog-body">
        <section class="issue-section">
          <div class="issue-section-title">产品菲林规范</div>
          <div class="issue-spec-toolbar">
            <el-input
              v-model="issueSpecKeyword"
              clearable
              placeholder="产品编码/机种号"
              style="width: 240px"
              @keyup.enter="searchIssueSpecs"
              @clear="searchIssueSpecs"
            />
            <el-button type="primary" @click="searchIssueSpecs">查询</el-button>
            <el-button
              type="primary"
              :plain="issueSpecIssueState !== issueSpecFilterEnum.ALL.value"
              @click="setIssueSpecFilter(issueSpecFilterEnum.ALL.value)"
              >全部</el-button
            >
            <el-button
              type="primary"
              :plain="issueSpecIssueState !== issueSpecFilterEnum.MISSING.value"
              @click="setIssueSpecFilter(issueSpecFilterEnum.MISSING.value)"
              >缺片产品菲林</el-button
            >
          </div>
          <el-table
            v-loading="issueSpecLoading"
            :data="issueSpecs"
            row-key="productId"
            border
            size="small"
            class="issue-spec-table"
          >
            <el-table-column label="选择" width="56" align="center">
              <template #default="{ row }">
                <el-checkbox
                  :model-value="isIssueSpecSelected(row.productId)"
                  :disabled="!canSelectIssueSpec(row)"
                  @change="toggleIssueSpec(row)"
                />
              </template>
            </el-table-column>
            <el-table-column prop="productCode" label="产品编码" min-width="140" />
            <el-table-column prop="productName" label="产品名称" min-width="140" />
            <el-table-column label="机种号" width="110">
              <template #default="{ row }">{{ row.machineModel || '—' }}</template>
            </el-table-column>
            <el-table-column label="当前版本" width="90" align="center">
              <template #default="{ row }">
                {{ row.currentVersionNo ? `V${row.currentVersionNo}` : '—' }}
              </template>
            </el-table-column>
            <el-table-column prop="styleCount" label="色版数" width="80" align="center" />
            <el-table-column label="可用底片" width="90" align="center">
              <template #default="{ row }">{{ row.availableCopyCount }} 张</template>
            </el-table-column>
            <el-table-column label="色版覆盖" width="110" align="center">
              <template #default="{ row }"
                >{{ row.coveredStyleCount }}/{{ row.styleCount }}</template
              >
            </el-table-column>
            <el-table-column label="底片齐备情况" width="125" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="issueStateEnum.getTagProps(row.issueState).type">
                  {{ issueStateEnum.getLabel(row.issueState) || row.issueState }}
                </el-tag>
                <div v-if="row.issueState === issueStateEnum.PARTIAL.value" class="muted">
                  缺 {{ row.styleCount - row.coveredStyleCount }} 色版
                </div>
              </template>
            </el-table-column>
          </el-table>
          <p class="muted">可用底片按实体张数去重；色版覆盖按当前有效色版统计，包含共版资源。</p>
          <el-pagination
            v-if="issueSpecsTotal > 0"
            class="issue-spec-pagination"
            :current-page="issueSpecPageNum"
            :page-size="issueSpecPageSize"
            :total="issueSpecsTotal"
            layout="total, prev, pager, next"
            @current-change="changeIssueSpecPage"
          />
          <p v-if="!issueSpecLoading && !issueSpecs.length" class="muted">
            没有符合条件的产品菲林规范。
          </p>
        </section>

        <section class="issue-section">
          <div class="issue-section-title">
            已选产品菲林规范
            <span class="muted">共 {{ issueSelections.length }} 个</span>
          </div>
          <div v-if="issueSelections.length" class="issue-selected-grid">
            <div v-for="spec in issueSelections" :key="spec.productId" class="issue-selected-spec">
              <span class="issue-selected-code">{{ spec.productCode }}</span>
              <span class="muted"
                >当前版本 {{ spec.currentVersionNo ? `V${spec.currentVersionNo}` : '—' }}</span
              >
              <span class="muted"
                >已选 {{ spec.selectedStyleIds.length }}/{{ spec.rows.length }} 色版</span
              >
              <el-button
                link
                type="danger"
                class="issue-selected-remove"
                @click="removeSelectedSpec(spec.productId)"
                >移除</el-button
              >
            </div>
          </div>
          <p v-else class="muted">在区域一勾选产品菲林规范后，会在此紧凑显示已选规范。</p>
        </section>

        <section class="issue-section">
          <div class="issue-style-toolbar">
            <div class="issue-section-title">已选色版与出片信息</div>
            <el-button
              size="small"
              :disabled="!canSelectMissingStyles"
              @click="selectMissingIssueStyles"
              >只选缺片</el-button
            >
          </div>
          <el-table
            :data="issueStyleRows"
            row-key="styleKey"
            border
            size="small"
            max-height="220"
            class="issue-style-table"
          >
            <el-table-column label="选择" width="56" align="center">
              <template #default="{ row }">
                <el-checkbox
                  :model-value="isIssueStyleSelected(row)"
                  @change="toggleIssueStyle(row)"
                />
              </template>
            </el-table-column>
            <el-table-column label="产品" width="140">
              <template #default="{ row }">{{ row.productCode }}</template>
            </el-table-column>
            <el-table-column prop="styleNo" label="色版号" width="140" />
            <el-table-column prop="name" label="名称" min-width="130" />
            <el-table-column prop="colorNo" label="色号" width="90" />
            <el-table-column label="版本" width="70" align="center">
              <template #default="{ row }">V{{ row.effectiveVersionNo }}</template>
            </el-table-column>
            <el-table-column label="底片情况" min-width="155">
              <template #default="{ row }"
                ><FilmStyleCopyStatus :summary="row.copySummary" @view="showIssueCopyStatus(row)"
              /></template>
            </el-table-column>
            <el-table-column label="共版组" min-width="150">
              <template #default="{ row }">
                <el-tag v-if="row.coPlateLabel" size="small" type="info">{{
                  row.coPlateLabel
                }}</el-tag>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="70" align="center">
              <template #default="{ row }">
                <el-button
                  link
                  type="danger"
                  :disabled="!isIssueStyleSelected(row)"
                  @click="removeIssueStyle(row)"
                  >移除</el-button
                >
              </template>
            </el-table-column>
          </el-table>
          <p v-if="!issueStyleRows.length" class="muted">
            请先在区域一勾选产品菲林规范，再按色版勾选出片。
          </p>
          <el-form label-width="96px" class="issue-form">
            <el-form-item label="出片数量" required>
              <el-input-number
                v-model="issueQuantity"
                :min="1"
                :max="5000"
                controls-position="right"
              />
              <span class="muted unit">张</span>
            </el-form-item>
            <el-form-item label="底片图" required>
              <div v-if="issueDesignAuto" class="issue-design-auto">
                <el-tag type="success">使用档案设计图</el-tag>
                <span class="muted"
                  >单产品且当前生效版本色版全选，直接使用该产品菲林档案的完整设计图。</span
                >
              </div>
              <div v-else class="issue-design-upload">
                <FilmImageUpload
                  v-model="issueDesignImage"
                  choose-label="上传本次底片图"
                  replace-label="重新上传"
                />
                <p class="muted">多产品或未全选时，必须上传本次出片的底片图。</p>
              </div>
            </el-form-item>
            <el-form-item label="说明">
              <el-input
                v-model="issueRemark"
                maxlength="500"
                show-word-limit
                placeholder="选填"
                style="width: 420px"
              />
            </el-form-item>
          </el-form>
        </section>
      </div>
      <template #footer>
        <el-button :disabled="issueSubmitting" @click="issueVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="issueSubmitting"
          :disabled="!canIssue"
          @click="submitIssue"
          >提交申请</el-button
        >
      </template>
    </AppDialog>

    <AppDialog
      v-model="issueCopyStatusVisible"
      :title="`${issueCopyStatusStyle?.styleNo || ''} 底片情况`"
      width="min(760px, 96vw)"
      append-to-body
      destroy-on-close
    >
      <FilmStyleResources
        v-if="issueCopyStatusVisible && issueCopyStatusStyle"
        :key="issueCopyStatusStyle.styleId"
        :style-id="issueCopyStatusStyle.styleId"
        kind="COPY"
      />
    </AppDialog>

    <AppDialog v-model="receiveVisible" title="回片登记" width="min(560px, 96vw)" destroy-on-close>
      <el-form label-width="96px" class="receive-form">
        <el-form-item label="片号">
          <span>{{ receiveTarget?.copyNo }}</span>
          <span class="muted">申请时已确定，回片不改片号</span>
        </el-form-item>
        <el-form-item label="尺寸" required>
          <FilmSizeInput v-model="receiveForm.size" :disabled="receiving" />
        </el-form-item>
        <el-form-item label="材质">
          <el-input v-model="receiveForm.material" maxlength="200" placeholder="如 PET" />
        </el-form-item>
        <el-form-item label="厚度(mm)">
          <el-input-number
            v-model="receiveForm.thicknessMm"
            :min="0.001"
            :max="9999999.999"
            :precision="3"
            :step="0.001"
            controls-position="right"
          />
        </el-form-item>
        <el-form-item label="位置" required>
          <FilmLocationPicker
            v-model="receiveForm.locationId"
            v-model:slotNo="receiveForm.slotNo"
            :disabled="receiving"
          />
          <span class="muted"
            >仅可选菲林仓 WH-FLM 的启用末级格；小格号 1-99 可留空（空=整个大格）。</span
          >
        </el-form-item>
        <p class="muted">
          回片登记后这张底片转「可用」，才能用于晒版与齐套；出片/回片时间与操作人进追溯。
        </p>
      </el-form>
      <template #footer>
        <el-button :disabled="receiving" @click="receiveVisible = false">取消</el-button>
        <el-button type="primary" :loading="receiving" @click="submitReceive">确认回片</el-button>
      </template>
    </AppDialog>

    <el-card shadow="never" class="filter-card">
      <el-form inline>
        <el-form-item label="产品">
          <el-select
            v-model="productFilter"
            clearable
            filterable
            placeholder="全部产品"
            style="width: 240px"
            @change="searchCopies"
          >
            <el-option
              v-for="product in products"
              :key="product.productId"
              :label="`${product.productCode} ${product.productName}`"
              :value="product.productId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select
            v-model="statusFilter"
            clearable
            placeholder="全部状态"
            style="width: 150px"
            @change="searchCopies"
          >
            <el-option
              v-for="item in copyStatusEnum.items"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="关键字">
          <el-input
            v-model="keyword"
            clearable
            placeholder="片号 / 色版号 / 请求单"
            style="width: 220px"
            @keyup.enter="searchCopies"
            @clear="searchCopies"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="searchCopies">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" v-loading="loading">
      <template #header>
        <div class="card-title">
          底片列表
          <span class="muted">共 {{ copiesTotal }} 张</span>
        </div>
      </template>
      <el-table :data="filtered" border stripe size="small" row-key="copyId">
        <el-table-column prop="copyNo" label="片号" width="150" />
        <el-table-column label="产品" width="150">
          <template #default="{ row }">{{ coveredProductLabel(row.covers) }}</template>
        </el-table-column>
        <el-table-column label="档案" width="190">
          <template #default="{ row }">
            <template v-if="row.impositionNo">
              <span>{{ row.impositionNo }}</span>
              <el-tag size="small" type="primary" class="source-tag">拼版</el-tag>
              <span v-if="row.impositionName" class="muted block">{{ row.impositionName }}</span>
            </template>
            <template v-else-if="row.filmNo || row.filmName">
              <span>{{ row.filmNo || '—' }}</span>
              <span v-if="row.filmName" class="muted block">{{ row.filmName }}</span>
            </template>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="覆盖色版" min-width="290">
          <template #default="{ row }">
            <div class="cover-list">
              <el-tag
                v-for="cover in row.covers"
                :key="`${row.copyId}-${cover.styleId}`"
                size="small"
                class="cover-tag"
              >
                {{ cover.styleNo || `#${cover.styleId}` }}
                <template v-if="row.filmVersionNo"> · V{{ row.filmVersionNo }}</template>
              </el-tag>
              <span v-if="!row.covers.length" class="muted">未记录覆盖色版</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="来源版本" width="100" align="center">
          <template #default="{ row }">
            <template v-if="row.impositionNo">拼版</template>
            <template v-else>{{ row.filmVersionNo ? `V${row.filmVersionNo}` : '—' }}</template>
          </template>
        </el-table-column>
        <el-table-column label="请求单" width="160">
          <template #default="{ row }">{{ row.requestNo || '—' }}</template>
        </el-table-column>
        <el-table-column label="存放位置" min-width="220">
          <template #default="{ row }">{{ copyLocationLabel(row) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="copyStatusEnum.getTagProps(row.status).type">
              {{ copyStatusEnum.getLabel(row.status) || row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="登记时间" width="160">
          <template #default="{ row }">{{ row.createTime || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="{ row }">
            <template v-if="row.status === copyStatusEnum.REQUESTED.value">
              <el-button
                link
                type="primary"
                :disabled="actingCopyId === row.copyId"
                @click="issueCopy(row)"
                >出片</el-button
              >
            </template>
            <template v-else-if="row.status === copyStatusEnum.ISSUED.value">
              <el-button
                link
                type="warning"
                :disabled="actingCopyId === row.copyId"
                @click="openReceive(row)"
                >回片</el-button
              >
            </template>
            <template v-else>
              <el-button v-if="canSplit(row)" link type="warning" @click="openSplit(row)"
                >拆片</el-button
              >
              <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        class="list-pagination"
        :current-page="pageNum"
        :page-size="pageSize"
        :page-sizes="[20, 50, 100]"
        :total="copiesTotal"
        layout="total, sizes, prev, pager, next, jumper"
        @current-change="changePage"
        @size-change="changePageSize"
      />
      <p v-if="!loading && !filtered.length" class="muted empty">
        没有符合条件的底片；可用「出片申请」按产品与色版行提交申请，再按状态出片、回片。
      </p>
    </el-card>

    <el-drawer
      v-model="detailVisible"
      title="底片详情"
      size="640px"
      append-to-body
      destroy-on-close
    >
      <template v-if="activeCopy">
        <el-descriptions :column="2" border size="small" v-loading="detailLoading">
          <el-descriptions-item label="片号">{{ activeCopy.copyNo }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag size="small" :type="copyStatusEnum.getTagProps(activeCopy.status).type">
              {{ copyStatusEnum.getLabel(activeCopy.status) || activeCopy.status }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="来源版本">{{ detailVersionLabel }}</el-descriptions-item>
          <el-descriptions-item label="来源">
            <el-tag size="small" :type="detailSourceLabel === '拼版' ? 'primary' : 'info'">{{
              detailSourceLabel
            }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="底片图来源">
            <el-tag size="small" :type="detailDesignSourceType">{{
              detailDesignSourceLabel
            }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item v-if="detailDesignUrl" label="设计图 / 拼版图">
            <el-image
              :src="detailDesignUrl"
              :preview-src-list="[detailDesignUrl]"
              preview-teleported
              fit="contain"
              class="detail-design-image"
            />
          </el-descriptions-item>
          <el-descriptions-item label="所属档案">{{ detailFilmLabel }}</el-descriptions-item>
          <el-descriptions-item label="请求单">{{
            activeCopy.requestNo || '—'
          }}</el-descriptions-item>
          <el-descriptions-item label="登记时间">{{
            activeCopy.createTime || '—'
          }}</el-descriptions-item>
          <el-descriptions-item label="回片时间">{{
            activeCopy.receivedTime || '—'
          }}</el-descriptions-item>
          <el-descriptions-item label="存放位置">{{
            copyLocationLabel(activeCopy)
          }}</el-descriptions-item>
        </el-descriptions>

        <div v-if="activeCopy.parentCopyId" class="copy-design-edit">
          <h4>子片图</h4>
          <p class="muted">
            换图会新增附件并保留旧图，旧/新附件 ID、操作人、时间与原因记入维护履历。
          </p>
          <el-input
            v-if="hasCopyDesign"
            v-model="copyDesignReason"
            maxlength="200"
            show-word-limit
            placeholder="换图原因（换图必填）"
            class="copy-design-reason"
          />
          <AttachmentUploader
            :key="`${activeCopy.copyId}-${detail?.designFileId || 'none'}`"
            biz-type="film_copy"
            :biz-id="activeCopy.copyId"
            :multiple="false"
            :accept="['.png', '.jpg', '.jpeg', '.tiff', '.tif']"
            :disabled="hasCopyDesign && !copyDesignReason.trim()"
            :button-text="hasCopyDesign ? '更换子片图' : '上传子片图'"
            tip="只收 PNG/JPG/TIFF，大小沿用附件上限 10MB"
            @success="onCopyDesignUploaded"
          />
        </div>

        <h4>覆盖色版行</h4>
        <CoverageStyleTable :rows="detailCovers" />

        <h4>已晒网版</h4>
        <el-table :data="copyPlates" size="small" border v-loading="platesLoading">
          <el-table-column prop="plateNo" label="网版号" width="150" />
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <el-tag size="small" :type="plateStatusEnum.getTagProps(row.status).type">
                {{ plateStatusEnum.getLabel(row.status) || row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="拼版号" width="140">
            <template #default="{ row }">{{ row.impositionNos.join('、') || '—' }}</template>
          </el-table-column>
          <el-table-column label="实际覆盖色版" min-width="180">
            <template #default="{ row }">{{ row.coveredStyleLabels.join('、') || '—' }}</template>
          </el-table-column>
        </el-table>
        <p v-if="!platesLoading && !copyPlates.length" class="muted">尚未用这张片晒版。</p>

        <div class="drawer-actions">
          <el-button type="primary" plain @click="openTrace">整链追溯</el-button>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import CoverageStyleTable from '@/components/printing/CoverageStyleTable.vue'
import AttachmentUploader from '@/components/AttachmentUploader/index.vue'
import FilmSplitDialog from '../components/FilmSplitDialog.vue'
import FilmStyleResources from '../components/FilmStyleResources.vue'
import FilmStyleCopyStatus from '@/components/printing/FilmStyleCopyStatus.vue'
import FilmImageUpload from '../components/FilmImageUpload.vue'
import FilmLocationPicker from '@/components/FilmLocationPicker.vue'
import FilmSizeInput from '@/components/FilmSizeInput.vue'
import { FILM_SIZE_REQUIRED_MESSAGE } from '@/components/filmSize'
import { attachmentApi } from '@/api/system/attachment'
import { listProductPage } from '@/api/product'
import { filmModelApi, filmVersionApi, parseFilmPlateSources } from '@/api/product/film'
import type {
  FilmIssueProductSpec,
  FilmPlateRow,
  FilmPlateSource,
  FilmStyleCopySummary,
} from '@/api/product/film'
import {
  FilmCopyStatusEnum as copyStatusEnum,
  FilmStyleCopyAvailabilityEnum as copyAvailabilityEnum,
  StyleStatusEnum as styleStatusEnum,
  FilmIssueStateEnum as issueStateEnum,
  FilmIssueSpecFilterEnum as issueSpecFilterEnum,
  FilmVersionStatusEnum as versionStatusEnum,
} from '@/enums/product/film'
import { ScreenPlateStatusEnum as plateStatusEnum } from '@/enums/engineering/resource'
import { filmCenterStore } from '../mock'
import { useFilmCenterNav } from '../nav'

interface ProductLite {
  productId: number
  productCode: string
  productName: string
}
interface CopyCover {
  styleId: number
  styleNo?: string
  name?: string | null
  colorNo?: string | null
  productId?: number
  productCode?: string | null
  productName?: string | null
}
interface CopyRow {
  copyId: number
  copyNo: string
  status: string
  location?: string | null
  locationId?: number | null
  locationCode?: string | null
  locationName?: string | null
  slotNo?: number | null
  filmId?: number | null
  filmNo?: string | null
  filmName?: string | null
  parentCopyId?: number | null
  filmVersionId?: number | null
  filmVersionNo?: number | null
  impositionId?: number | null
  impositionNo?: string | null
  impositionName?: string | null
  designFileId?: number | null
  designSourceJson?: any
  requestId?: number | null
  requestNo?: string | null
  revision: number
  createTime?: string | null
  receivedTime?: string | null
  covers: CopyCover[]
}
interface IssueStyleRow {
  copySummary?: FilmStyleCopySummary | null
  styleId: number
  styleNo: string
  name: string
  colorNo: string
  effectiveVersionNo: number
  effectiveVersionId?: number | null
  coPlateGroupId?: number | null
  coPlateLabel?: string | null
}
interface IssueSpecSelection {
  productId: number
  productCode: string
  productName: string
  machineModel?: string | null
  currentVersionId: number | null
  currentVersionNo: number | null
  rows: IssueStyleRow[]
  selectedStyleIds: number[]
}
interface IssueStyleTableRow extends IssueStyleRow {
  styleKey: string
  productId: number
  productCode: string
  productName: string
}
interface PlateWithSources extends FilmPlateRow {
  sources: FilmPlateSource[]
  coveredStyleLabels: string[]
  impositionNos: string[]
}

const route = useRoute()
const router = useRouter()
const pageNum = ref(1)
const pageSize = ref(20)
let listSequence = 0
const { go } = useFilmCenterNav()

const products = ref<ProductLite[]>([])
const copies = ref<CopyRow[]>([])
const copiesTotal = ref(0)
const loading = ref(false)
const productFilter = ref<number | ''>(routeProductId())
const statusFilter = ref('')
const keyword = ref('')
const pendingStyleId = ref(Number(filmCenterStore.ui.pendingIssueStyleId || 0) || 0)
filmCenterStore.ui.pendingIssueStyleId = ''

// 产品/状态/关键字由后端在分页前筛选，不再二次过滤当前页。
const filtered = computed(() => copies.value)
function routeProductId(): number | '' {
  const value = typeof route.query.productId === 'string' ? Number(route.query.productId) : NaN
  return Number.isSafeInteger(value) && value > 0 ? value : ''
}

function productLabelOf(productId?: number): string {
  if (!productId) return '—'
  const product = products.value.find((row) => row.productId === productId)
  return product ? `${product.productCode} ${product.productName}` : `#${productId}`
}

function coverProductLabel(cover: CopyCover): string {
  if (cover.productCode) return cover.productCode
  return productLabelOf(cover.productId)
}

function coveredProductLabel(covers: CopyCover[]): string {
  const labels = Array.from(
    new Set(
      covers.map((cover) => coverProductLabel(cover)).filter((label) => label && label !== '—')
    )
  )
  return labels.length ? labels.join(' / ') : '—'
}

function normalizeCopy(row: any): CopyRow {
  return {
    ...row,
    copyId: Number(row.copyId),
    locationId: row.locationId != null ? Number(row.locationId) : null,
    locationCode: row.locationCode || null,
    locationName: row.locationName || null,
    slotNo: row.slotNo != null && row.slotNo !== '' ? Number(row.slotNo) : null,
    filmId: row.filmId != null ? Number(row.filmId) : null,
    parentCopyId: row.parentCopyId != null ? Number(row.parentCopyId) : null,
    filmVersionId: row.filmVersionId != null ? Number(row.filmVersionId) : null,
    filmVersionNo:
      row.filmVersionNo != null && row.filmVersionNo !== '' ? Number(row.filmVersionNo) : null,
    impositionId: row.impositionId != null ? Number(row.impositionId) : null,
    impositionNo: row.impositionNo || null,
    impositionName: row.impositionName || null,
    designFileId: row.designFileId != null ? Number(row.designFileId) : null,
    designSourceJson: row.designSourceJson || null,
    revision: Number(row.revision ?? 0),
    covers: Array.isArray(row.covers)
      ? row.covers.map((cover: any) => ({
          ...cover,
          styleId: Number(cover.styleId),
          productId: cover.productId != null ? Number(cover.productId) : undefined,
        }))
      : [],
  }
}

async function loadProducts() {
  try {
    const result: any = await listProductPage({ pageNum: 1, pageSize: 200 })
    const rows = result?.data?.records || result?.data?.list || []
    products.value = rows
      .map((row: any) => ({
        productId: Number(row.productId),
        productCode: String(row.productCode || ''),
        productName: String(row.productName || ''),
      }))
      .filter((row: ProductLite) => row.productId > 0)
  } catch (error: any) {
    ElMessage.warning(error?.message || '产品列表加载失败')
  }
}

async function loadCopies() {
  const current = ++listSequence
  loading.value = true
  try {
    const result: any = await filmModelApi.copies({
      productId: productFilter.value || undefined,
      status: statusFilter.value || undefined,
      keyword: keyword.value.trim() || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    if (current !== listSequence) return
    copies.value = (result?.data?.records || []).map(normalizeCopy)
    copiesTotal.value = Number(result?.data?.total || 0)
    if (!copies.value.length && copiesTotal.value > 0 && pageNum.value > 1) {
      const lastPage = Math.max(1, Math.ceil(copiesTotal.value / pageSize.value))
      if (lastPage !== pageNum.value) {
        pageNum.value = lastPage
        return await loadCopies()
      }
    }
  } catch (error: any) {
    if (current !== listSequence) return
    copies.value = []
    copiesTotal.value = 0
    ElMessage.warning(error?.message || '底片列表加载失败')
  } finally {
    if (current === listSequence) loading.value = false
  }
}
function searchCopies() {
  pageNum.value = 1
  return loadCopies()
}
function changePage(page: number) {
  if (page === pageNum.value) return
  pageNum.value = page
  void loadCopies()
}
function changePageSize(size: number) {
  if (size === pageSize.value) return
  pageSize.value = size
  void searchCopies()
}
watch(
  () => [route.path, route.query.productId],
  () => {
    if (route.path !== '/film-center/copies') return
    const id = routeProductId()
    if (id !== productFilter.value) {
      productFilter.value = id
      void searchCopies()
    }
  }
)
onBeforeUnmount(() => listSequence++)

/* ---------- 出片：产品菲林规范分页 + 已选规范/色版三段式（dev-20261222-013） ---------- */
const ISSUE_SPEC_PAGE_SIZE = 5
const issueVisible = ref(false)
const issueLoading = ref(false)
const issueSubmitting = ref(false)
const issueSpecs = ref<FilmIssueProductSpec[]>([])
const issueSpecsTotal = ref(0)
const issueSpecPageNum = ref(1)
const issueSpecPageSize = ISSUE_SPEC_PAGE_SIZE
const issueSpecKeyword = ref('')
const issueSpecIssueState = ref<string>(issueSpecFilterEnum.ALL.value)
const issueSpecLoading = ref(false)
const issueSelections = ref<IssueSpecSelection[]>([])
let issueSpecSequence = 0
const issueDesignImage = ref('')
const issueQuantity = ref(1)
const issueRemark = ref('')
const issueCopyStatusVisible = ref(false)
const issueCopyStatusStyle = ref<{ styleId: number; styleNo: string } | null>(null)
watch(issueVisible, (visible) => {
  if (!visible) {
    issueCopyStatusVisible.value = false
    issueCopyStatusStyle.value = null
  }
})

const issueSelectedSpecs = computed(() =>
  issueSelections.value.filter((spec) => spec.selectedStyleIds.length > 0)
)
const issueSelectedIds = computed(() =>
  issueSelectedSpecs.value.flatMap((spec) => spec.selectedStyleIds)
)
const issueStyleRows = computed<IssueStyleTableRow[]>(() =>
  issueSelections.value.flatMap((spec) =>
    spec.rows.map((row) => ({
      ...row,
      styleKey: `${spec.productId}-${row.styleId}`,
      productId: spec.productId,
      productCode: spec.productCode,
      productName: spec.productName,
    }))
  )
)
const canSelectMissingStyles = computed(
  () =>
    issueStyleRows.value.length > 0 &&
    issueStyleRows.value.every(
      (row) =>
        row.copySummary &&
        copyAvailabilityEnum.items.some((item) => item.value === row.copySummary?.availability)
    ) &&
    issueStyleRows.value.some(
      (row) => row.copySummary?.availability === copyAvailabilityEnum.MISSING.value
    )
)
function selectMissingIssueStyles() {
  if (!canSelectMissingStyles.value) return
  for (const spec of issueSelections.value)
    spec.selectedStyleIds = spec.rows
      .filter((row) => row.copySummary?.availability === copyAvailabilityEnum.MISSING.value)
      .map((row) => row.styleId)
}
function showIssueCopyStatus(row: { styleId: number; styleNo: string }) {
  issueCopyStatusStyle.value = { styleId: row.styleId, styleNo: row.styleNo }
  issueCopyStatusVisible.value = true
}
/** 单产品且该产品当前生效版本的行全选时，后端直接用档案设计图；其余必须上传。 */
const issueDesignAuto = computed(() => {
  if (issueSelectedSpecs.value.length !== 1) return false
  const spec = issueSelectedSpecs.value[0]
  if (!spec.rows.length) return false
  const selected = new Set(spec.selectedStyleIds)
  return spec.rows.every((row) => selected.has(row.styleId))
})
const canIssue = computed(() => {
  if (!issueSelectedSpecs.value.length || !issueSelectedIds.value.length) return false
  if (!issueDesignAuto.value && !issueDesignImage.value) return false
  const quantity = Number(issueQuantity.value)
  return Number.isInteger(quantity) && quantity >= 1 && quantity <= 5000
})

function isIssueSpecSelected(productId: number): boolean {
  return issueSelections.value.some((spec) => spec.productId === productId)
}

function canSelectIssueSpec(
  spec: Pick<FilmIssueProductSpec, 'hasArchive' | 'currentVersionId' | 'styleCount'>
): boolean {
  return Boolean(spec.hasArchive && spec.currentVersionId && spec.styleCount > 0)
}

function fileFromDataUrl(dataUrl: string, name: string): File {
  const match = /^data:([^;,]+);base64,(.*)$/s.exec(dataUrl)
  if (!match) throw new Error('底片图读取失败，请重新上传')
  const mime = match[1] || 'image/png'
  const binary = atob(match[2])
  const bytes = new Uint8Array(binary.length)
  for (let index = 0; index < binary.length; index += 1) bytes[index] = binary.charCodeAt(index)
  return new File([bytes], name, { type: mime })
}

function newOperationId(): string {
  return 'fc-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 8)
}

async function loadIssueSpecs() {
  const current = ++issueSpecSequence
  issueSpecLoading.value = true
  try {
    const result: any = await filmModelApi.issueProductSpecs({
      keyword: issueSpecKeyword.value.trim() || undefined,
      issueState: issueSpecIssueState.value,
      pageNum: issueSpecPageNum.value,
      pageSize: issueSpecPageSize,
    })
    if (current !== issueSpecSequence) return
    const data = result?.data || {}
    issueSpecs.value = Array.isArray(data.records)
      ? data.records.map((row: any) => ({
          ...row,
          productId: Number(row.productId),
          productCode: String(row.productCode || ''),
          productName: String(row.productName || ''),
          machineModel: row.machineModel ?? null,
          hasArchive: Boolean(row.hasArchive),
          currentVersionId: row.currentVersionId != null ? Number(row.currentVersionId) : null,
          currentVersionNo: row.currentVersionNo != null ? Number(row.currentVersionNo) : null,
          styleCount: Number(row.styleCount || 0),
          availableCopyCount: Number(row.availableCopyCount || 0),
          coveredStyleCount: Number(row.coveredStyleCount || 0),
          hasAvailableCopy: Boolean(row.hasAvailableCopy),
          issueState: String(row.issueState || ''),
        }))
      : []
    issueSpecsTotal.value = Number(data.total || 0)
    if (!issueSpecs.value.length && issueSpecsTotal.value > 0 && issueSpecPageNum.value > 1) {
      const lastPage = Math.max(1, Math.ceil(issueSpecsTotal.value / issueSpecPageSize))
      if (lastPage !== issueSpecPageNum.value) {
        issueSpecPageNum.value = lastPage
        return await loadIssueSpecs()
      }
    }
  } catch (error: any) {
    if (current !== issueSpecSequence) return
    issueSpecs.value = []
    issueSpecsTotal.value = 0
    ElMessage.warning(error?.message || '产品菲林规范加载失败')
  } finally {
    if (current === issueSpecSequence) issueSpecLoading.value = false
  }
}
function searchIssueSpecs() {
  issueSpecPageNum.value = 1
  return loadIssueSpecs()
}
function setIssueSpecFilter(state: string) {
  issueSpecIssueState.value = state
  issueSpecPageNum.value = 1
  return loadIssueSpecs()
}
function changeIssueSpecPage(page: number) {
  if (page === issueSpecPageNum.value) return
  issueSpecPageNum.value = page
  void loadIssueSpecs()
}

function buildIssueSelection(
  ledger: any,
  fallback: {
    productId: number
    productCode?: string
    productName?: string
    machineModel?: string | null
  },
  presetStyleId = 0
): IssueSpecSelection | null {
  const product = ledger?.product || {}
  const rows: IssueStyleRow[] = (Array.isArray(ledger?.styles) ? ledger.styles : [])
    .filter((row: any) => row.status === styleStatusEnum.ACTIVE.value && row.effectiveVersionId)
    .map((row: any) => ({
      styleId: Number(row.styleId),
      styleNo: String(row.styleNo || ''),
      name: String(row.name || ''),
      colorNo: String(row.colorNo || ''),
      effectiveVersionNo: Number(row.effectiveVersionNo || 0),
      effectiveVersionId: row.effectiveVersionId != null ? Number(row.effectiveVersionId) : null,
      coPlateGroupId: row.coPlateGroupId != null ? Number(row.coPlateGroupId) : null,
      coPlateLabel: row.coPlateLabel || null,
      copySummary:
        row.copySummary &&
        copyAvailabilityEnum.items.some((item) => item.value === row.copySummary.availability)
          ? row.copySummary
          : null,
    }))
  if (!ledger?.hasArchive || !rows.length) return null
  const currentVersion = ledger.currentVersion || {}
  const currentVersionId =
    currentVersion.versionId != null ? Number(currentVersion.versionId) : null
  if (!currentVersionId) return null
  const selectedStyleIds =
    presetStyleId && rows.some((row) => row.styleId === presetStyleId)
      ? [presetStyleId]
      : rows.map((row) => row.styleId)
  return {
    productId: Number(product.productId ?? fallback.productId),
    productCode: String(product.productCode ?? fallback.productCode ?? ''),
    productName: String(product.productName ?? fallback.productName ?? ''),
    machineModel: fallback.machineModel ?? null,
    currentVersionId,
    currentVersionNo: currentVersion.versionNo != null ? Number(currentVersion.versionNo) : null,
    rows,
    selectedStyleIds,
  }
}

async function selectIssueSpec(spec: FilmIssueProductSpec, presetStyleId = 0) {
  if (isIssueSpecSelected(spec.productId)) return
  if (!canSelectIssueSpec(spec)) {
    ElMessage.warning('该产品当前没有可出片的生效菲林规范')
    return
  }
  try {
    const result: any = await filmModelApi.productFilmLedger(spec.productId)
    const selection = buildIssueSelection(result?.data, spec, presetStyleId)
    if (!selection) {
      ElMessage.warning('该产品当前没有可出片的生效色版')
      return
    }
    if (!isIssueSpecSelected(spec.productId))
      issueSelections.value = [...issueSelections.value, selection]
  } catch (error: any) {
    ElMessage.warning(error?.message || '色版行加载失败')
  }
}

async function toggleIssueSpec(spec: FilmIssueProductSpec) {
  if (isIssueSpecSelected(spec.productId)) {
    removeSelectedSpec(spec.productId)
    return
  }
  await selectIssueSpec(spec)
}

function removeSelectedSpec(productId: number) {
  issueSelections.value = issueSelections.value.filter((spec) => spec.productId !== productId)
}

function isIssueStyleSelected(row: { productId: number; styleId: number }): boolean {
  const spec = issueSelections.value.find((item) => item.productId === row.productId)
  return Boolean(spec?.selectedStyleIds.includes(row.styleId))
}

function toggleIssueStyle(row: { productId: number; styleId: number }) {
  const spec = issueSelections.value.find((item) => item.productId === row.productId)
  if (!spec) return
  spec.selectedStyleIds = spec.selectedStyleIds.includes(row.styleId)
    ? spec.selectedStyleIds.filter((id) => id !== row.styleId)
    : [...spec.selectedStyleIds, row.styleId]
}

function removeIssueStyle(row: { productId: number; styleId: number }) {
  const spec = issueSelections.value.find((item) => item.productId === row.productId)
  if (!spec) return
  spec.selectedStyleIds = spec.selectedStyleIds.filter((id) => id !== row.styleId)
}

async function selectFocusProduct(productId: number, presetStyleId = 0) {
  const row = issueSpecs.value.find((spec) => spec.productId === productId)
  if (row) {
    await selectIssueSpec(row, presetStyleId)
    return
  }
  try {
    const result: any = await filmModelApi.productFilmLedger(productId)
    const selection = buildIssueSelection(result?.data, { productId }, presetStyleId)
    if (!selection) return
    if (!isIssueSpecSelected(productId))
      issueSelections.value = [...issueSelections.value, selection]
  } catch (error: any) {
    ElMessage.warning(error?.message || '色版行加载失败')
  }
}

async function openIssue() {
  issueVisible.value = true
  issueLoading.value = true
  try {
    issueSelections.value = []
    issueDesignImage.value = ''
    issueQuantity.value = 1
    issueRemark.value = ''
    issueSpecKeyword.value = ''
    issueSpecIssueState.value = issueSpecFilterEnum.ALL.value
    issueSpecPageNum.value = 1
    const focus = Number(filmCenterStore.ui.focusProductId || 0)
    const preset = pendingStyleId.value
    pendingStyleId.value = 0
    await loadIssueSpecs()
    if (focus) await selectFocusProduct(focus, preset)
  } catch (error: any) {
    ElMessage.warning(error?.message || '出片数据加载失败')
  } finally {
    issueLoading.value = false
  }
}

async function submitIssue() {
  if (!issueSelectedSpecs.value.length || !issueSelectedIds.value.length) {
    ElMessage.warning('请至少选择一个色版行')
    return
  }
  if (!issueDesignAuto.value && !issueDesignImage.value) {
    ElMessage.warning('请上传本次出片的底片图')
    return
  }
  const quantity = Number(issueQuantity.value)
  if (!Number.isInteger(quantity) || quantity < 1 || quantity > 5000) {
    ElMessage.warning('出片数量必须为 1 至 5000 的整数张')
    return
  }
  issueSubmitting.value = true
  try {
    const body = new FormData()
    body.append(
      'command',
      JSON.stringify({
        products: issueSelectedSpecs.value.map((spec) => ({
          productId: spec.productId,
          styleIds: [...spec.selectedStyleIds],
        })),
        quantity,
        unit: '张',
        remark: issueRemark.value.trim() || undefined,
        operationId: newOperationId(),
      })
    )
    if (!issueDesignAuto.value)
      body.append('design', fileFromDataUrl(issueDesignImage.value, 'film-copy-design.png'))
    const result: any = await filmModelApi.applyIssue(body)
    const data = result?.data || {}
    const copyIds: number[] = Array.isArray(data.copyIds) ? data.copyIds.map(Number) : []
    ElMessage.success(
      `已提交出片申请 ${copyIds.length || quantity} 张（${data.styleCount ?? 0} 个色版行），待出片`
    )
    issueVisible.value = false
    await loadCopies()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '出片申请失败')
  } finally {
    issueSubmitting.value = false
  }
}

/* ---------- 拆片（dev-20261209-002）：实物层，历史拼版片也可拆 ---------- */
const splitVisible = ref(false)
const splitCopy = ref<CopyRow | null>(null)

function canSplit(row: CopyRow): boolean {
  return [copyStatusEnum.AVAILABLE.value, copyStatusEnum.REMAINING.value].some(
    (status) => status === row.status
  )
}

function openSplit(row: CopyRow) {
  splitCopy.value = row
  splitVisible.value = true
}

async function onSplitDone(result: any) {
  const childIds = Array.isArray(result?.childCopyIds) ? result.childCopyIds.map(Number) : []
  await loadCopies()
  const first = copies.value.find((row) => childIds.includes(row.copyId))
  if (first) await openDetail(first)
}

/* ---------- 列表详情 ---------- */
const detailVisible = ref(false)
const activeCopyId = ref<number | null>(null)
const detail = ref<any>(null)
const detailLoading = ref(false)
const receiving = ref(false)
const copyDesignReason = ref('')
const copyPlates = ref<PlateWithSources[]>([])
const platesLoading = ref(false)
const activeCopy = computed(
  () => copies.value.find((row) => row.copyId === activeCopyId.value) || null
)
const detailImpositionLabel = computed(() => {
  const impositionNo = detail.value?.impositionNo || activeCopy.value?.impositionNo
  if (!impositionNo) return ''
  const name = detail.value?.impositionName || activeCopy.value?.impositionName
  return [impositionNo, name].filter(Boolean).join(' ')
})
const detailVersionLabel = computed(() => {
  if (detailImpositionLabel.value) return '拼版（各行自带版本）'
  const versionNo = detail.value?.filmVersionNo ?? activeCopy.value?.filmVersionNo
  return versionNo
    ? `V${versionNo}`
    : detail.value?.versionSource === 'FILM'
      ? '历史档案（无版本）'
      : '—'
})
const detailFilmLabel = computed(() => {
  // 拼版片 film_id 为空属正常：所属档案位置显示拼版号，来源另标「拼版」。
  if (detailImpositionLabel.value) return detailImpositionLabel.value
  const film = detail.value?.film
  const filmNo = film?.filmNo || activeCopy.value?.filmNo
  const filmName = film?.filmName || film?.name || activeCopy.value?.filmName
  return [filmNo, filmName].filter(Boolean).join(' ') || '—'
})
const detailSourceLabel = computed(() => (detailImpositionLabel.value ? '拼版' : '档案'))
const detailDesignSourceLabel = computed(() => {
  const source = detail.value?.designSource || activeCopy.value?.designSourceJson
  const code = source?.source
  if (code === 'ARCHIVE') return '档案设计图'
  if (code === 'UPLOAD') return '本次上传'
  if (code === 'CROP') return '母图裁剪'
  return code ? String(code) : '—'
})
const detailDesignSourceType = computed<'success' | 'primary' | 'info'>(() => {
  if (detailDesignSourceLabel.value === '档案设计图') return 'success'
  if (detailDesignSourceLabel.value === '—') return 'info'
  return 'primary'
})
const hasCopyDesign = computed(() =>
  Boolean(detail.value?.designFileId ?? activeCopy.value?.designFileId)
)
/** 实体片自己的设计图/拼版图（film_copy.design_file_id）：出片时由拼版图写入。 */
const detailDesignUrl = computed(() => {
  const fileId = detail.value?.designFileId ?? activeCopy.value?.designFileId
  return fileId ? attachmentApi.downloadUrl(Number(fileId)) : ''
})
const detailCovers = computed(() => {
  const copy = activeCopy.value
  if (!copy) return []
  const styles =
    Array.isArray(detail.value?.styles) && detail.value.styles.length
      ? detail.value.styles
      : copy.covers
  return styles.map((style: any) => {
    const styleId = Number(style.styleId)
    const cover = copy.covers.find((row) => row.styleId === styleId)
    // 拼版片每行版本不同：优先用详情快照里的行版本号，单产品片沿用整片版本。
    const versionNo = style.versionNo != null ? Number(style.versionNo) : copy.filmVersionNo
    return {
      key: String(styleId),
      styleId,
      styleNo: style.styleNo || cover?.styleNo || `#${styleId}`,
      name: style.name || cover?.name || '—',
      colorNo: style.colorNo || style.inkColor || cover?.colorNo || '—',
      productLabel: cover ? coverProductLabel(cover) : '—',
      versionLabel: versionNo ? `V${versionNo}` : '—',
    }
  })
})

async function openDetail(row: CopyRow) {
  activeCopyId.value = row.copyId
  copyDesignReason.value = ''
  detailVisible.value = true
  await Promise.all([loadCopyDetail(row.copyId), loadCopyPlates(row.copyId)])
}

async function loadCopyDetail(copyId: number) {
  detailLoading.value = true
  detail.value = null
  try {
    const result: any = await filmModelApi.copyEngineering(copyId)
    if (activeCopyId.value !== copyId) return
    detail.value = result?.data || null
  } catch (error: any) {
    if (activeCopyId.value === copyId) ElMessage.warning(error?.message || '底片详情加载失败')
  } finally {
    if (activeCopyId.value === copyId) detailLoading.value = false
  }
}

async function loadCopyPlates(copyId: number) {
  platesLoading.value = true
  try {
    const result: any = await filmModelApi.plates({ pageNum: 1, pageSize: 200 })
    copyPlates.value = ((result?.data?.records || []) as FilmPlateRow[])
      .map((row) => {
        const sources = parseFilmPlateSources(row)
        const matched = sources.filter((source) => source.copyId === copyId)
        const coveredStyleLabels = Array.from(
          new Set(
            matched.flatMap((source) =>
              source.styles.map((style) => style.styleNo || `#${style.styleId}`)
            )
          )
        )
        const impositionNos = Array.from(
          new Set(matched.map((source) => source.impositionNo).filter((no): no is string => !!no))
        )
        return { ...row, sources, coveredStyleLabels, impositionNos }
      })
      .filter((row) => row.sources.some((source) => source.copyId === copyId))
  } catch {
    copyPlates.value = []
  } finally {
    platesLoading.value = false
  }
}

/* ---------- 出片登记 / 回片登记（dev-20261209-013） ---------- */
const actingCopyId = ref<number | null>(null)
const receiveVisible = ref(false)
const receiveTarget = ref<CopyRow | null>(null)
const receiveForm = ref<{
  size: string
  material: string
  thicknessMm: number | undefined
  locationId: string | undefined
  slotNo: number | null
}>({ size: '', material: '', thicknessMm: undefined, locationId: '', slotNo: null })

/** 存放位置展示：`编码 · 标准名-序号`；空序号到格；历史记录仅有旧文本时回退显示旧文本。 */
function copyLocationLabel(
  row: Pick<CopyRow, 'locationId' | 'locationCode' | 'locationName' | 'slotNo' | 'location'>
): string {
  const code = (row.locationCode || '').trim()
  const name = (row.locationName || '').trim()
  const base = code && name ? `${code} · ${name}` : code || name
  if (base) return row.slotNo != null ? `${base}-${row.slotNo}` : base
  return row.location || '—'
}

const USABLE_COPY_STATUSES: readonly string[] = [
  copyStatusEnum.AVAILABLE.value,
  copyStatusEnum.REMAINING.value,
]

function isUsable(row: CopyRow): boolean {
  return USABLE_COPY_STATUSES.includes(row.status)
}

/** 出片是纯登记动作：确认片子已做出来，状态待出片 → 待回片，不驱动外部系统。 */
async function issueCopy(row: CopyRow) {
  if (!row.requestId) {
    ElMessage.warning('该底片没有关联出片申请，无法登记出片')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认 ${row.copyNo} 已经做出来？登记后状态转「待回片」，回片登记后才可用。`,
      '出片登记',
      { type: 'warning', confirmButtonText: '确认出片', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  actingCopyId.value = row.copyId
  try {
    await filmModelApi.issueCopy(row.copyId, {
      expectedRevision: row.revision,
      operationId: newOperationId(),
    })
    ElMessage.success('已登记出片，等待回片')
    await loadCopies()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '出片登记失败')
  } finally {
    actingCopyId.value = null
  }
}

function openReceive(row: CopyRow) {
  receiveTarget.value = row
  receiveForm.value = {
    size: '',
    material: '',
    thicknessMm: undefined,
    locationId: '',
    slotNo: null,
  }
  receiveVisible.value = true
}

/** 回片登记：字段与 005 一致（片号/尺寸/材质/厚度/位置），登记后转「可用」。 */
async function submitReceive() {
  const copy = receiveTarget.value
  if (!copy) return
  if (!receiveForm.value.size) {
    ElMessage.warning(FILM_SIZE_REQUIRED_MESSAGE)
    return
  }
  const locationId = Number(receiveForm.value.locationId)
  if (!receiveForm.value.locationId || !Number.isFinite(locationId) || locationId <= 0) {
    ElMessage.warning('请选择菲林仓（WH-FLM）的末级库位')
    return
  }
  const slotNo = receiveForm.value.slotNo
  if (slotNo != null && (!Number.isInteger(slotNo) || slotNo < 1 || slotNo > 99)) {
    ElMessage.warning('小格号须为 1-99 的整数，或留空')
    return
  }
  const thickness = receiveForm.value.thicknessMm
  if (thickness != null && (!Number.isFinite(thickness) || thickness <= 0)) {
    ElMessage.warning('厚度必须大于0（单位 mm）')
    return
  }
  receiving.value = true
  try {
    await filmModelApi.receiveCopy(copy.copyId, {
      copyNo: copy.copyNo,
      size: receiveForm.value.size.trim() || undefined,
      material: receiveForm.value.material.trim() || undefined,
      thicknessMm: thickness,
      locationId,
      slotNo: slotNo ?? null,
      expectedRevision: copy.revision,
      operationId: newOperationId(),
    })
    ElMessage.success('回片已登记，这张底片现在可用')
    receiveVisible.value = false
    await loadCopies()
    if (activeCopyId.value === copy.copyId) await loadCopyDetail(copy.copyId)
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '回片登记失败')
  } finally {
    receiving.value = false
  }
}

/** 拆片子片换图（dev-20261209-003）：附件已上传，按附件ID绑定并刷新详情。 */
async function onCopyDesignUploaded(attachmentId: number) {
  const copy = activeCopy.value
  if (!copy) return
  const reason = copyDesignReason.value.trim()
  if (hasCopyDesign.value && !reason) {
    ElMessage.warning('换图必须填写原因')
    return
  }
  try {
    await filmModelApi.bindCopyDesign(copy.copyId, {
      attachmentId: Number(attachmentId),
      expectedRevision: Number(detail.value?.revision ?? copy.revision),
      reason: reason || undefined,
    })
    copyDesignReason.value = ''
    ElMessage.success('子片图已更新，旧图保留')
    await loadCopies()
    await loadCopyDetail(copy.copyId)
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || '子片图更换失败')
  }
}

function reset() {
  productFilter.value = ''
  statusFilter.value = ''
  keyword.value = ''
  if (route.query.productId !== undefined) {
    const { productId, ...query } = route.query
    void router.replace({ query })
  }
  void searchCopies()
}

function openTrace() {
  const copy = activeCopy.value
  if (!copy) return
  filmCenterStore.ui.focusProductId = String(copy.covers[0]?.productId || '')
  filmCenterStore.ui.focusCopyId = String(copy.copyId)
  detailVisible.value = false
  go('/film-center/trace')
}

onMounted(async () => {
  await Promise.all([loadProducts(), loadCopies()])
  if (pendingStyleId.value) await openIssue()
})

defineExpose({
  pageNum,
  pageSize,
  copiesTotal,
  searchCopies,
  changePage,
  changePageSize,
  reset,
  products,
  copies,
  productFilter,
  statusFilter,
  keyword,
  filtered,
  issueVisible,
  issueSpecs,
  issueSpecsTotal,
  issueSpecPageNum,
  issueSpecPageSize,
  issueSpecKeyword,
  issueSpecIssueState,
  issueSpecLoading,
  issueSelections,
  canSelectMissingStyles,
  selectMissingIssueStyles,
  showIssueCopyStatus,
  issueCopyStatusVisible,
  issueSelectedSpecs,
  issueSelectedIds,
  issueStyleRows,
  issueQuantity,
  issueDesignImage,
  issueDesignAuto,
  issueRemark,
  canIssue,
  splitVisible,
  splitCopy,
  detailVisible,
  detail,
  detailVersionLabel,
  detailFilmLabel,
  detailImpositionLabel,
  detailSourceLabel,
  detailDesignSourceLabel,
  hasCopyDesign,
  copyDesignReason,
  activeCopy,
  detailCovers,
  copyPlates,
  copyLocationLabel,
  openIssue,
  loadIssueSpecs,
  searchIssueSpecs,
  setIssueSpecFilter,
  changeIssueSpecPage,
  toggleIssueSpec,
  removeSelectedSpec,
  toggleIssueStyle,
  removeIssueStyle,
  isIssueSpecSelected,
  isIssueStyleSelected,
  canSelectIssueSpec,
  canSplit,
  isUsable,
  openSplit,
  onSplitDone,
  submitIssue,
  issueCopy,
  openReceive,
  submitReceive,
  actingCopyId,
  receiveVisible,
  receiveTarget,
  receiveForm,
  openDetail,
  onCopyDesignUploaded,
  detailDesignUrl,
})
</script>

<style scoped>
.list-pagination {
  margin-top: 16px;
  justify-content: flex-end;
}
.page-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.issue-button {
  margin-bottom: 16px;
}
.issue-design {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}
.issue-design-image {
  width: 132px;
  height: 96px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 4px;
  background: var(--el-fill-color-lighter);
}
.issue-design-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.issue-design-meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.detail-design-image {
  width: 120px;
  height: 86px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 4px;
}
.danger-text {
  width: 100%;
  margin: 4px 0 0;
  color: var(--el-color-danger);
  font-size: 12px;
  line-height: 18px;
}
.issue-form {
  margin-bottom: 8px;
}
/* 产品分组与表单内容列对齐（label-width 96px）；窄屏只换行，不横向滚动。 */
.issue-product-group {
  margin-left: 96px;
  margin-bottom: 18px;
  min-width: 0;
}
.issue-product-group:last-child {
  margin-bottom: 0;
}
.issue-product-group .el-checkbox-group {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
}
.issue-product-group :deep(.el-checkbox) {
  margin-right: 0;
}
.unit {
  margin-left: 8px;
}
.cover-title {
  margin: 6px 0 10px;
  font-weight: 600;
  color: #303133;
}
.issue-covers {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 18px;
}
.receive-form .muted {
  margin-left: 8px;
}
.filter-card {
  margin-bottom: 14px;
}
.card-title {
  font-weight: 600;
  color: #303133;
}
.cover-list {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.block {
  display: block;
}
.imposition-lines {
  margin-bottom: 8px;
}
.cover-tag {
  margin: 0;
}
.source-tag {
  margin-left: 6px;
}
.copy-design-edit {
  margin-top: 14px;
  padding: 10px 12px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
}
.copy-design-reason {
  max-width: 360px;
  margin-bottom: 8px;
}
h4 {
  margin: 18px 0 8px;
  font-weight: 600;
  color: #303133;
}
.muted {
  color: #909399;
  font-size: 12px;
}
.empty {
  margin: 12px 0 0;
}
.drawer-actions {
  display: flex;
  gap: 8px;
  margin-top: 18px;
}
.issue-section {
  margin-bottom: 16px;
}
.issue-section:last-child {
  margin-bottom: 0;
}
.issue-section-title {
  margin-bottom: 8px;
  font-weight: 600;
  color: #303133;
}
.issue-spec-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-bottom: 8px;
}
.issue-spec-table {
  margin-bottom: 8px;
}
.issue-spec-pagination {
  justify-content: flex-end;
}
.issue-selected-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 6px 12px;
  max-height: 116px;
  overflow-y: auto;
  padding-right: 4px;
}
.issue-selected-spec {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  padding: 4px 8px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 4px;
  background: var(--el-fill-color-lighter);
}
.issue-selected-code {
  font-weight: 600;
  white-space: nowrap;
}
.issue-selected-remove {
  margin-left: auto;
  padding: 0;
}
.issue-style-table {
  margin-bottom: 12px;
}
.issue-style-toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}
.issue-style-toolbar .issue-section-title {
  margin: 0;
}
.issue-operation-form {
  margin-bottom: 0;
}
/* 弹窗整体限高：内容区滚动，头部/底部按钮固定可见。 */
:global(.issue-dialog) {
  display: flex;
  flex-direction: column;
  max-height: calc(100vh - 10vh);
  margin-bottom: 16px;
}
:global(.issue-dialog .el-dialog__header) {
  flex: none;
}
:global(.issue-dialog .el-dialog__body) {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
}
:global(.issue-dialog .el-dialog__footer) {
  flex: none;
}
</style>
