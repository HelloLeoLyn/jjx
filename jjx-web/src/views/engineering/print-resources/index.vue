<template>
  <div class="print-resources-page">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input
            v-model="query.keyword"
            placeholder="框号/型号/位置"
            clearable
            style="width: 220px"
            @keyup.enter="load(1)"
          />
        </el-form-item>
        <el-form-item label="框体状态">
          <el-select
            v-model="query.status"
            clearable
            placeholder="全部"
            style="width: 140px"
            @change="load(1)"
          >
            <el-option
              v-for="s in statusOptions"
              :key="s.value"
              :label="statusLabel(s.value)"
              :value="s.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="当前网版">
          <el-select v-model="query.plateStatus" clearable placeholder="全部状态" style="width:150px" @change="load(1)"><el-option v-for="item in [ScreenPlateStatusEnum.PENDING,ScreenPlateStatusEnum.FAILED,ScreenPlateStatusEnum.RELEASED]" :key="item.value" :label="item.label" :value="item.value" /></el-select>
        </el-form-item>
        <el-form-item><el-checkbox v-model="query.emptyOnly" @change="load(1)">空框</el-checkbox></el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load(1)">查询</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
          <el-button v-hasPermi="['engineering:resource:edit']" type="success" @click="openFrameCreate">新增网框</el-button>
          <el-button v-hasPermi="['engineering:screen-resource:view']" @click="openUsablePlates">开工找版</el-button>
        </el-form-item>
      </el-form>
      <div class="tip">
        一行一个网框，展示框上当前网版。框体正常不代表网版已放行；洗版后可在同一网框重新制版。
      </div>
      <el-alert v-if="carriedVersion" :title="`当前菲林：${carriedVersion.artworkNo} / ${carriedVersion.versionNo}，打开制版后可直接勾选实体片`" type="info" :closable="false" style="margin-top:12px" />
      <el-alert v-if="contextError" :title="contextError" type="error" :closable="false" style="margin-top:12px" />
    </el-card>

    <el-card shadow="never">
      <el-alert v-if="listError" :title="listError" type="error" :closable="false"><el-button link @click="load()">重试</el-button></el-alert>
      <el-table :data="rows" v-loading="loading" border stripe>
        <el-table-column prop="frameNo" label="网框" width="160">
          <template #default="{ row }">
            <el-link type="primary" @click="openDetail(row)">{{ row.frameNo }}</el-link>
            <div class="muted">{{ row.frameType || '型号未记录' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="框体状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)" size="small">{{
              statusLabel(row.status)
            }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="当前网版" width="180">
          <template #default="{ row }">
            <el-link v-if="row.plateId" type="primary" @click="openDetail(row)">{{ row.plateNo || `网版 #${row.plateId}` }}</el-link>
            <span v-else class="muted">无当前网版</span>
          </template>
        </el-table-column>
        <el-table-column label="网版状态" width="110" align="center">
          <template #default="{ row }">
            <span v-if="!row.plateId" class="muted">未制版</span>
            <span v-else-if="!currentPlates.states.value[row.plateId] || currentPlates.states.value[row.plateId]?.loading" class="muted">读取中</span>
            <el-button v-else-if="currentPlates.states.value[row.plateId]?.error" link type="danger" @click="currentPlates.retry(row)">读取失败，重试</el-button>
            <el-tag v-else :type="ScreenPlateStatusEnum.getTagProps(currentPlates.states.value[row.plateId]?.plate?.status).type" size="small">{{ ScreenPlateStatusEnum.getLabel(currentPlates.states.value[row.plateId]?.plate?.status) || '未知' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="菲林 / 样式" min-width="220">
          <template #default="{ row }">
            <CurrentPlateInfo v-if="currentPlates.states.value[row.plateId]?.plate" :plate="currentPlates.states.value[row.plateId].plate" compact />
            <span v-else class="muted">{{ row.plateId ? '网版资料待读取' : '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="mesh" label="目数" width="80" align="center" />
        <el-table-column label="张力(N/cm)" width="110" align="center">
          <template #default="{ row }">
            <span v-if="!row.stretchId">—</span>
            <span v-else-if="!currentPlates.stretches.value[row.frameId] || currentPlates.stretches.value[row.frameId]?.loading" class="muted">读取中</span>
            <el-button v-else-if="currentPlates.stretches.value[row.frameId]?.error" link type="danger" @click="currentPlates.retryStretch(row)">读取失败，重试</el-button>
            <span v-else>{{ currentPlates.stretches.value[row.frameId]?.stretch?.tensionNcm ?? '未记录' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="location" label="存放位置" min-width="110" />
        <TableActionColumn
          :actions="frameActions"
          :max-visible="3"
          width="270"
          fixed="right"
          align="center"
          display="text"
          @action="handleFrameAction"
        />
      </el-table>
      <el-pagination
        v-model:current-page="page.pageNum"
        v-model:page-size="page.pageSize"
        :total="page.total"
        :page-sizes="[20, 50, 100]"
        layout="total, sizes, prev, pager, next"
        style="margin-top: 12px; justify-content: flex-end"
        @current-change="(p: number) => load(p)"
        @size-change="() => load(1)"
      />
    </el-card>

    <el-dialog v-model="frameCreateVisible" title="新增网框" width="520px" destroy-on-close :show-close="!submitting" :close-on-click-modal="!submitting" :close-on-press-escape="!submitting">
      <el-alert v-if="frameCreateError" :title="frameCreateError" type="error" :closable="false" />
      <el-form label-width="90px" :disabled="submitting" @submit.prevent="submitFrameCreate">
        <el-form-item label="网框编号" required><el-input v-model="frameForm.frameNo" maxlength="50" aria-label="网框编号" placeholder="填写实物网框编号" /></el-form-item>
        <el-form-item label="编码系列"><el-input v-model="frameForm.frameSeries" maxlength="64" placeholder="如 YL1025 或 GY，实物框号保持原号" /></el-form-item><el-form-item label="型号"><el-input v-model="frameForm.frameType" maxlength="30" /></el-form-item>
        <el-form-item label="存放位置"><el-input v-model="frameForm.location" maxlength="200" /></el-form-item>
      </el-form>
      <template #footer><el-button :disabled="submitting" @click="frameCreateVisible=false">取消</el-button><el-button type="primary" :loading="submitting" @click="submitFrameCreate">保存网框</el-button></template>
    </el-dialog>

    <el-dialog v-model="inspectionVisible" title="网版检验 / 放行" width="600px" destroy-on-close :show-close="!submitting" :close-on-click-modal="!submitting" :close-on-press-escape="!submitting">
      <el-alert v-if="inspectionError" :title="inspectionError" type="error" :closable="false" />
      <el-form label-width="90px" :disabled="submitting || !canInspect">
        <el-form-item label="网版">{{ inspectionForm.plateNo }}（{{ ScreenPlateStatusEnum.getLabel(inspectionForm.status) }}）</el-form-item>
        <el-form-item label="检验结果"><el-radio-group v-model="inspectionForm.passed"><el-radio :value="true">合格，放行</el-radio><el-radio :value="false">不合格</el-radio></el-radio-group></el-form-item>
        <el-form-item label="检验记录" required><el-input v-model="inspectionForm.inspection" type="textarea" :rows="4" maxlength="500" placeholder="填写实际检验结果" /></el-form-item>
      </el-form>
      <p class="tip">放行须由具有检验放行权限的另一位操作员完成，制版人不能放行本人制版。</p>
      <template #footer><el-button :disabled="submitting" @click="inspectionVisible=false">关闭</el-button><el-button type="primary" :disabled="!canInspect" :loading="submitting" @click="submitInspection">确认检验结果</el-button></template>
    </el-dialog>

    <el-drawer v-model="noticeVisible" size="min(940px,96vw)" title="通知对应网版" destroy-on-close>
      <div v-loading="noticeLoading"><el-alert v-if="noticeError" :title="noticeError" type="error" :closable="false" /><CurrentPlateInfo v-if="noticePlate" :plate="noticePlate" />
      <el-button v-if="noticePlate && [ScreenPlateStatusEnum.PENDING.value,ScreenPlateStatusEnum.FAILED.value].includes(noticePlate.status)" v-hasPermi="['engineering:screen-resource:release']" @click="openInspection(noticePlate)">办理检验</el-button></div>
    </el-drawer>
    <el-drawer v-model="detailVisible" size="min(940px, 96vw)" title="网框与当前网版" destroy-on-close>
      <div v-loading="detailLoading">
        <el-alert v-if="detailError" :title="detailError" type="error" :closable="false"><el-button link type="primary" @click="openDetail(detailTarget)">重新读取</el-button></el-alert>
        <template v-if="detail">
          <div class="detail-heading"><strong>{{ detail.frameNo }}</strong><span>框体：{{ statusLabel(detail.status) }}</span><span class="muted">{{ detail.location || '存放位置未记录' }}</span></div>
          <div class="section-head">当前网版</div>
          <div v-if="detailPlateLoading" class="muted">正在读取当前网版…</div>
          <el-alert v-else-if="detailPlateError" :title="detailPlateError" type="error" :closable="false"><el-button link type="primary" @click="openDetail(detailTarget)">重新读取</el-button></el-alert>
          <CurrentPlateInfo v-else-if="detailPlate" ref="detailPlateInfo" :plate="detailPlate" allow-attach @attach="openAttachPatterns" />
          <el-empty v-else description="该网框当前没有网版，绷网合格后可制版" :image-size="56" />
          <div class="section-head">网框与当前绷网</div>
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="框号">{{ detail.frameNo }}</el-descriptions-item>
            <el-descriptions-item label="型号">{{ detail.frameType || '-' }}</el-descriptions-item>
            <el-descriptions-item label="框体状态">{{
              statusLabel(detail.status)
            }}</el-descriptions-item>
            <el-descriptions-item label="存放位置">{{ detail.location || '-' }}</el-descriptions-item>
            <el-descriptions-item label="目数">{{ currentStretch?.mesh ?? '-' }}</el-descriptions-item>
            <el-descriptions-item label="张力">{{ currentStretch?.tensionNcm != null ? `${currentStretch.tensionNcm} N/cm` : '-' }}</el-descriptions-item>
            <el-descriptions-item label="网纱">{{ currentStretch?.material || '-' }}</el-descriptions-item>
            <el-descriptions-item label="绷网检验">{{ currentStretch ? (currentStretch.qualified ? '合格' : '不合格') : '未绷网' }}</el-descriptions-item>
            <el-descriptions-item label="备注" :span="2">{{
              detail.remark || '-'
            }}</el-descriptions-item>
          </el-descriptions>
          <el-collapse class="history-collapse">
          <el-collapse-item title="绷网与框体维护历史" name="frame-history">
          <div class="section-head">绷网记录</div>
          <el-table :data="detail.stretches || []" size="small" border>
            <el-table-column prop="mesh" label="目数" width="90" />
            <el-table-column prop="tensionNcm" label="张力(N/cm)" width="110" />
            <el-table-column prop="material" label="网纱" min-width="120" />
            <el-table-column label="合格" width="80">
              <template #default="{ row }">{{ row.qualified ? '是' : '否' }}</template>
            </el-table-column>
            <el-table-column prop="stretchNo" label="绷网编号" min-width="150" />
            <el-table-column prop="stretchTime" label="绷网时间" width="160" />
            <el-table-column prop="endTime" label="结束时间" width="160" />
          </el-table>
          <div class="section-head">维护历史</div>
          <el-table :data="detail.history || []" size="small" border>
            <el-table-column prop="actionType" label="动作" width="110" />
            <el-table-column label="原状态" width="100"><template #default="{ row }">{{ statusLabel(row.beforeStatus) }}</template></el-table-column>
            <el-table-column label="新状态" width="100"><template #default="{ row }">{{ statusLabel(row.afterStatus) }}</template></el-table-column>
            <el-table-column prop="description" label="说明" min-width="160" />
            <el-table-column prop="operator" label="操作人" width="100" />
            <el-table-column prop="operateTime" label="时间" width="160" />
          </el-table>
          </el-collapse-item>
          </el-collapse>
        </template>
      </div>
    </el-drawer>

    <el-dialog v-model="remarkVisible" title="编辑网框备注" width="520px" append-to-body>
      <el-form label-width="80px">
        <el-form-item label="网框">{{ remarkForm.frameNo }}</el-form-item>
        <el-form-item label="备注">
          <el-input
            v-model="remarkForm.remark"
            type="textarea"
            :rows="4"
            maxlength="500"
            show-word-limit
            placeholder="存放或使用注意事项，可留空"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="remarkVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="saveRemark">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="stretchVisible" title="绷网 / 重绷" width="520px" append-to-body>
      <el-form label-width="100px">
        <el-form-item label="目数"
          ><el-input-number v-model="stretchForm.mesh" :min="1" :precision="0"
        /></el-form-item>
        <el-form-item label="张力(N/cm)"
          ><el-input-number v-model="stretchForm.tensionNcm" :min="0" :precision="2"
        /></el-form-item>
        <el-form-item label="网纱"
          ><el-input v-model="stretchForm.material" maxlength="200"
        /></el-form-item>
        <el-form-item label="合格"><el-switch v-model="stretchForm.qualified" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="stretchVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitStretch">确认</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="plateVisible" title="制版" width="800px" append-to-body>
      <el-form label-width="110px">
        <el-form-item label="选择菲林" required>
          <PrintFilmMultiSelector v-if="plateVisible" v-model="plateSources" :initial-keyword="carriedVersion ? `${carriedVersion.artworkNo} ${carriedVersion.versionNo}` : ''" :disabled="submitting" @loading="selectionLoading = $event" />
        </el-form-item>
        <el-form-item :label="`已选菲林（${plateSources.length}）`">
          <div v-if="!plateSources.length" class="tip">勾选上方搜索结果即可加入。</div>
          <el-collapse v-else class="selected-films">
            <el-collapse-item v-for="source in plateSources" :key="source.filmId" :name="source.filmId">
              <template #title><div class="selected-film-heading">
                <span>{{ source.artworkName || source.artworkNo }} · {{ source.versionNo }} · {{ source.filmNo }}</span>
                <span class="tip">已选 {{ source.styleNos?.length || 0 }}/{{ source.styles.length }} 个样式</span>
                <el-button link type="danger" :disabled="submitting" @click.stop="plateSources = plateSources.filter(item => item.filmId !== source.filmId)">移除</el-button>
              </div></template>
              <el-checkbox-group v-model="source.styleNos" :disabled="submitting"><el-checkbox v-for="style in source.styles" :key="style.styleNo" :value="style.styleNo">{{ style.styleNo }} {{ style.name }} · {{ style.inkColor }}</el-checkbox></el-checkbox-group>
            </el-collapse-item>
          </el-collapse>
        </el-form-item>
        <el-form-item :label="`挂到网版的图案（${plateForm.artworkIds.length}）`">
          <div v-if="!plateArtworks.length" class="tip">所选菲林没有记录覆盖图案（或还在读取），将按整片覆盖处理。</div>
          <el-checkbox-group v-else v-model="plateForm.artworkIds" :disabled="submitting">
            <el-checkbox v-for="art in plateArtworks" :key="art.artworkId" :value="art.artworkId">{{ art.artworkNo }} {{ art.artworkName }}</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item label="实际制版排布"><el-input v-model="plateForm.layout" type="textarea" maxlength="2000" placeholder="记录实际排布，与菲林样式定义分开" /></el-form-item>
        <el-form-item label="版号"
          ><el-input v-model="plateForm.plateNo" maxlength="80" placeholder="留空自动生成（网框号-YYMMDD-##）"
        /></el-form-item>
        <el-form-item label="印刷位置" required
          ><el-input v-model="plateForm.position" maxlength="100"
        /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="plateVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" :disabled="selectionLoading" @click="submitPlate">确认制版</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="attachVisible" title="挂图案到网版" width="720px" destroy-on-close :show-close="!attachSaving" :close-on-click-modal="!attachSaving">
      <el-alert v-if="attachError" :title="attachError" type="error" :closable="false" />
      <el-input v-model="attachKeyword" clearable placeholder="搜索图案号、名称或关联产品，回车查询" aria-label="搜索图案" @keyup.enter="searchAttachArtworks" @clear="searchAttachArtworks" />
        <div v-loading="attachLoading" class="attach-results" aria-label="图案搜索结果">
          <el-checkbox-group v-model="attachSelected">
            <div v-for="row in attachRows" :key="row.artworkId" class="attach-row">
              <el-checkbox :value="row.artworkId" :disabled="attachSaving || attachedIds.has(row.artworkId)">
                <span class="attach-no">{{ row.artworkNo || `图案 #${row.artworkId}` }}</span>
                <span>{{ row.name || '未命名图案' }}</span>
                <span class="muted">{{ row.family || '' }}</span>
                <span v-if="attachedIds.has(row.artworkId)" class="muted">已挂</span>
              </el-checkbox>
            </div>
          </el-checkbox-group>
          <p v-if="!attachLoading && !attachRows.length" class="tip">没有匹配的图案，换个关键词试试。</p>
        </div>
        <p class="tip">已挂的图案置灰、不会重复提交；保存后详情里的覆盖图案立即刷新。</p>
      <template #footer>
        <el-button :disabled="attachSaving" @click="attachVisible = false">取消</el-button>
        <el-button type="primary" :loading="attachSaving" @click="submitAttachPatterns">保存挂图案</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="usableVisible" title="开工找版" width="760px" destroy-on-close>
      <el-alert v-if="usableError" :title="usableError" type="error" :closable="false" />
      <el-alert v-if="usableArtworkError" :title="usableArtworkError" type="warning" :closable="false" />
      <el-form inline label-width="70px">
          <el-form-item label="图案" required>
            <el-select v-model="usableForm.artworkId" filterable remote clearable :remote-method="remoteArtworks" :loading="usableArtworkLoading" placeholder="搜索图案号或名称" style="width: 260px">
              <el-option v-for="row in usableArtworks" :key="row.artworkId" :label="`${row.artworkNo || '图案 #' + row.artworkId} ${row.name || ''}`" :value="row.artworkId" />
            </el-select>
          </el-form-item>
          <el-form-item label="目数"><el-input-number v-model="usableForm.mesh" :min="1" :precision="0" placeholder="可空" style="width: 130px" /></el-form-item>
          <el-form-item label="印法"><el-input v-model="usableForm.printSide" maxlength="10" clearable placeholder="如 正印（可空）" style="width: 150px" /></el-form-item>
          <el-form-item><el-button type="primary" :loading="usableLoading" :disabled="!usableForm.artworkId" @click="searchUsablePlates">查询可用网版</el-button></el-form-item>
        </el-form>
        <el-alert type="info" :closable="false" title="只返回已检验放行、在框、未洗版且绷网合格的网版；目数按当前绷网目数精确匹配，印法按版本样式印法精确匹配。" />
        <el-table v-if="usableRows.length" :data="usableRows" border size="small" style="margin-top: 12px">
          <el-table-column prop="plateNo" label="版号" min-width="150" />
          <el-table-column prop="frameNo" label="框号" width="140" />
          <el-table-column prop="mesh" label="目数" width="90" align="center" />
          <el-table-column label="张力(N/cm)" width="110" align="center"><template #default="{ row }">{{ row.tensionNcm ?? '未记录' }}</template></el-table-column>
          <el-table-column prop="position" label="印刷位置" min-width="120" />
        </el-table>
        <el-empty v-else-if="usableSearched && !usableLoading" :description="usableEmptyText" :image-size="64" />
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { type PlateSource } from '@/components/printing/printStyles'
/** 网版作业列表页（dev-20261126-001）：网框分页 + 绷网/制版/洗版/维护。 */
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh } from '@element-plus/icons-vue'
import { ScreenFrameStatusEnum, ScreenPlateStatusEnum } from '@/enums/engineering/resource'
import { ArtworkVersionStatusEnum } from '@/enums/product/film'
import { engineeringResourceApi } from '@/api/engineering/resource'
import { filmLayoutApi, printingArtworkApi, screenPlatePatternApi } from '@/api/product/film'
import PrintFilmMultiSelector from '@/components/printing/PrintFilmMultiSelector.vue'
import CurrentPlateInfo from './CurrentPlateInfo.vue'
import { useCurrentPlates } from './useCurrentPlates'
import type { PrintSearchRow } from '@/api/engineering/printingSearch'
import TableActionColumn from '@/components/common-ui/TableActionColumn/index.vue'
import type { TableAction } from '@/components/common-ui/TableActionColumn/types'

defineOptions({ name: 'PrintResources' })
const route = useRoute()
const carriedVersion = ref<PrintSearchRow | null>(null)
const contextError = ref('')
let contextGeneration = 0
watch(() => [route.query.artworkId, route.query.versionId], async () => {
  const generation = ++contextGeneration
  carriedVersion.value = null; contextError.value = ''
  const artworkId = Number(route.query.artworkId), versionId = Number(route.query.versionId)
  if (!artworkId || !versionId) return
  try {
    const result: any = await printingArtworkApi.detail(artworkId)
    if (generation !== contextGeneration) return
    const version = result.data?.versions?.find((item: any) => item.versionId === versionId)
    if (!version) throw new Error('来源菲林版本不存在，请重新从菲林管理进入')
    if (version.status !== ArtworkVersionStatusEnum.RELEASED.value) throw new Error('来源菲林版本尚未发布或已停用')
    carriedVersion.value = { artworkId, artworkNo: result.data.artworkNo, name: result.data.name, versionId, versionNo: version.versionNo }
  } catch (error: any) { if (generation === contextGeneration) contextError.value = error.message || '来源菲林加载失败' }
}, { immediate: true })

const frameActions: TableAction<any>[] = [
  { key: 'inspect', label: '检验 / 放行', type: 'success', permission: 'engineering:screen-resource:release', visible: ({ row }) => !!row.plateId && (!currentPlates.states.value[row.plateId]?.plate || [ScreenPlateStatusEnum.PENDING.value, ScreenPlateStatusEnum.FAILED.value].some(status => status === currentPlates.states.value[row.plateId]?.plate.status)) },
  { key: 'plate', label: '制版', type: 'success', permission: 'engineering:resource:edit', visible: ({ row }) => !row.plateId && !!row.stretchId && row.status === ScreenFrameStatusEnum.READY.value },
  { key: 'stretch', label: '绷网', type: 'primary', permission: 'engineering:resource:maintain', visible: ({ row }) => !row.plateId && row.status === ScreenFrameStatusEnum.READY.value },
  { key: 'wash', label: '洗版', type: 'warning', permission: 'engineering:screen-resource:wash', visible: ({ row }) => !!row.plateId },
  { key: 'plateScrap', label: '报废网版', type: 'danger', permission: 'engineering:resource:maintain', visible: ({ row }) => !!row.plateId },
  { key: 'remark', label: '编辑备注', type: 'primary', permission: 'engineering:resource:edit' },
  { key: 'maintain', label: '送修', type: 'info', permission: 'engineering:resource:maintain', visible: ({ row }) => !row.plateId && row.status === ScreenFrameStatusEnum.READY.value },
  { key: 'resume', label: '恢复使用', type: 'info', permission: 'engineering:resource:maintain', visible: ({ row }) => row.status === ScreenFrameStatusEnum.MAINTENANCE.value },
  { key: 'scrap', label: '报废', type: 'info', permission: 'engineering:resource:maintain', visible: ({ row }) => !row.plateId && row.status !== ScreenFrameStatusEnum.SCRAPPED.value },
]

function handleFrameAction(key: string, row: any) {
  switch (key) {
    case 'remark': return openRemark(row)
    case 'stretch': return openStretch(row)
    case 'plate': return openPlate(row)
    case 'inspect': return openInspection(row)
    case 'wash': return wash(row)
    case 'plateScrap': return wash(row,'scrap')
    case 'maintain':
    case 'resume':
    case 'scrap': return maintain(row, key)
  }
}

const statusOptions = [
  ScreenFrameStatusEnum.READY,
  ScreenFrameStatusEnum.MAINTENANCE,
  ScreenFrameStatusEnum.SCRAPPED,
]

const query = reactive({ keyword: '', status: '',plateStatus:'',emptyOnly:false })
const rows = ref<any[]>([])
const page = reactive({ pageNum: 1, pageSize: 20, total: 0 })
const loading = ref(false)
const noticeVisible=ref(false),noticeLoading=ref(false),noticeError=ref(''),noticePlate=ref<any>(null)
let noticeGeneration=0
async function openNotifiedPlate(value:unknown) {
  const id=Number(value),generation=++noticeGeneration
  if(!Number.isSafeInteger(id) || id<=0) return
  noticeVisible.value=true;noticeLoading.value=true;noticePlate.value=null;noticeError.value=''
  try {
    const result=await engineeringResourceApi.getPrintPlate(id)
    if(generation!==noticeGeneration) return
    if(Number(result.data?.plateId)!==id) throw new Error('通知网版身份不匹配')
    noticePlate.value=result.data
  } catch(failure:any) {if(generation===noticeGeneration) noticeError.value=failure?.message || '通知网版加载失败'}
  finally {if(generation===noticeGeneration) noticeLoading.value=false}
}
watch(()=>route.query.plateId,value=>{if(value) void openNotifiedPlate(value);else noticeGeneration++},{immediate:true})
const listError=ref('')
const currentPlates = useCurrentPlates()
let listGeneration = 0
const submitting = ref(false)
const frameCreateVisible = ref(false), frameCreateError = ref('')
const frameForm = reactive({ frameNo: '', frameType: '', location: '', frameSeries: '' })
let frameCreateRequestId = ''
function openFrameCreate() {
  if (submitting.value) return
  Object.assign(frameForm, { frameNo: '', frameType: '', location: '', frameSeries: '' })
  frameCreateError.value = ''; frameCreateRequestId = newRequestId(); frameCreateVisible.value = true
}
async function submitFrameCreate() {
  if (submitting.value) return
  if (!frameForm.frameNo.trim()) return ElMessage.warning('请填写实物网框编号')
  submitting.value = true; frameCreateError.value = ''
  try {
    await engineeringResourceApi.createPrintFrame({ requestId: frameCreateRequestId, expectedRevision: 0, frameNo: frameForm.frameNo.trim(), frameSeries: frameForm.frameSeries.trim() || undefined, frameType: frameForm.frameType.trim() || undefined, location: frameForm.location.trim() || undefined })
    frameCreateVisible.value = false; query.keyword = frameForm.frameNo.trim(); query.status = ''
    ElMessage.success('网框已新增，请在该网框行登记绷网'); await load(1)
  } catch (error: any) { frameCreateError.value = error.response?.data?.message || error.message || '网框新增失败，输入已保留' }
  finally { submitting.value = false }
}

const inspectionVisible = ref(false), inspectionError = ref('')
const inspectionForm = reactive({ plateId: 0, plateNo: '', status: '', revision: 0, passed: true, inspection: '' })
let inspectionRequestId = ''
const canInspect = computed(() => [ScreenPlateStatusEnum.PENDING.value, ScreenPlateStatusEnum.FAILED.value].some(status => status === inspectionForm.status))
async function openInspection(row: any) {
  if (submitting.value || !row.plateId) return
  try {
    const result: any = await engineeringResourceApi.getPrintPlate(Number(row.plateId))
    const plate = result.data
    Object.assign(inspectionForm, { plateId: plate.plateId, plateNo: plate.plateNo, status: plate.status, revision: plate.revision, passed: true, inspection: '' })
    inspectionError.value = ''; inspectionRequestId = newRequestId(); inspectionVisible.value = true
  } catch { /* 拦截器已提示 */ }
}
async function submitInspection() {
  if (submitting.value || !canInspect.value) return
  if (!inspectionForm.inspection.trim()) return ElMessage.warning('请填写实际检验记录')
  submitting.value = true; inspectionError.value = ''
  const command = { requestId: inspectionRequestId, expectedRevision: inspectionForm.revision, inspection: inspectionForm.inspection.trim() }
  try {
    if (inspectionForm.passed) await engineeringResourceApi.releasePrintPlate(inspectionForm.plateId, command)
    else await engineeringResourceApi.failPrintPlate(inspectionForm.plateId, command)
    inspectionVisible.value = false; ElMessage.success(inspectionForm.passed ? '网版已检验放行' : '已登记检验不合格'); await load()
    if(noticeVisible.value && Number(noticePlate.value?.plateId)===inspectionForm.plateId) await openNotifiedPlate(inspectionForm.plateId)
  } catch (error: any) { inspectionError.value = error.response?.data?.message || error.message || '检验保存失败，输入已保留' }
  finally { submitting.value = false }
}

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<any>(null)
const detailPlate = ref<any>(null)
const detailError = ref(''), detailPlateError = ref(''), detailPlateLoading = ref(false)
const detailTarget = ref<any>(null)
let detailGeneration = 0
const currentStretch = computed(() => detail.value?.stretches?.find((item: any) => Number(item.stretchId) === Number(detail.value?.stretchId)))
watch(detailVisible, visible => { if (!visible) detailGeneration++ })
onBeforeUnmount(() => { detailGeneration++; listGeneration++ })

const stretchVisible = ref(false)
const stretchForm = reactive<any>({
  mesh: undefined,
  tensionNcm: undefined,
  material: '',
  qualified: true,
})

const plateVisible = ref(false)
const plateForm = reactive({ plateNo: '', position: '', layout: '', artworkIds: [] as number[] })
const plateArtworks = ref<{ artworkId: number; artworkNo?: string | null; artworkName?: string | null }[]>([])
const plateSources = ref<PlateSource[]>([])
const selectionLoading = ref(false)
let stretchRequestId = '', plateRequestId = ''

const remarkVisible = ref(false)
const remarkForm = reactive({ frameId: 0, frameNo: '', revision: 0, remark: '' })
let remarkRequestId = ''

async function openRemark(row: any) {
  try {
    const res: any = await engineeringResourceApi.getPrintFrame(row.frameId)
    const frame = res.data
    Object.assign(remarkForm, {
      frameId: frame.frameId,
      frameNo: frame.frameNo,
      revision: frame.revision,
      remark: frame.remark || '',
    })
    remarkRequestId = newRequestId()
    remarkVisible.value = true
  } catch {
    /* 拦截器已提示 */
  }
}

async function saveRemark() {
  if (submitting.value) return
  submitting.value = true
  try {
    await engineeringResourceApi.editPrintFrameRemark(remarkForm.frameId, {
      requestId: remarkRequestId,
      expectedRevision: remarkForm.revision,
      remark: remarkForm.remark,
    })
    ElMessage.success('网框备注已保存')
    remarkVisible.value = false
    await load()
  } catch {
    /* 失败保留输入和原 revision，不静默覆盖并发修改 */
  } finally {
    submitting.value = false
  }
}

let currentFrame: any = null

function statusLabel(status?: string) {
  if (status === ScreenFrameStatusEnum.READY.value) return '正常'
  return ScreenFrameStatusEnum.getLabel(status || '') || status || '-'
}
function statusTag(status?: string) {
  return ScreenFrameStatusEnum.getTagProps(status || '').type
}
function newRequestId() {
  return 'm1-' + Date.now() + '-' + Math.random().toString(36).slice(2, 8)
}

async function load(pageNo = page.pageNum) {
  const generation = ++listGeneration
  currentPlates.invalidate()
  page.pageNum = pageNo
  loading.value = true
  listError.value=''
  try {
    const res: any = await engineeringResourceApi.listPrintFrames({
      keyword: query.keyword.trim() || undefined,
      status: query.status || undefined,
      plateStatus:query.plateStatus || undefined,
      emptyOnly:query.emptyOnly || undefined,
      pageNum: page.pageNum,
      pageSize: page.pageSize,
    })
    if (generation !== listGeneration) return
    rows.value = res?.data?.records || []
    page.total = res?.data?.total || 0
    void currentPlates.load(rows.value)
  } catch (failure:any) {
    if (generation !== listGeneration) return
    rows.value = []
    page.total = 0
    listError.value=failure?.message || '网版列表加载失败，请重试'
  } finally {
    if (generation === listGeneration) loading.value = false
  }
}

function reset() {
  query.keyword = ''
  query.status = ''
  query.plateStatus='';query.emptyOnly=false
  load(1)
}

async function loadFrame(row: any) {
  const res: any = await engineeringResourceApi.getPrintFrame(row.frameId)
  currentFrame = res?.data || null
  return currentFrame
}

async function openDetail(row: any) {
  if (!row?.frameId) return
  const generation = ++detailGeneration
  detailTarget.value = row
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null; detailPlate.value = null
  detailError.value = ''; detailPlateError.value = ''; detailPlateLoading.value = false
  try {
    const res: any = await engineeringResourceApi.getPrintFrame(row.frameId)
    if (generation !== detailGeneration) return
    if (!res.data || Number(res.data.frameId) !== Number(row.frameId)) throw new Error('网框资料不一致，请重新读取')
    detail.value = res.data
    detailLoading.value = false
    if (detail.value.plateId) {
      detailPlateLoading.value = true
      try {
        const result: any = await engineeringResourceApi.getPrintPlate(Number(detail.value.plateId))
        if (generation !== detailGeneration) return
        if (!result.data || Number(result.data.frameId) !== Number(row.frameId) || Number(result.data.plateId) !== Number(detail.value.plateId)) throw new Error('当前网版关联资料不一致')
        detailPlate.value = result.data
      } catch (error: any) {
        if (generation === detailGeneration) detailPlateError.value = error.message || '当前网版读取失败'
      } finally { if (generation === detailGeneration) detailPlateLoading.value = false }
    }
  } catch (error: any) {
    if (generation === detailGeneration) detailError.value = error.message || '网框详情读取失败'
  } finally {
    if (generation === detailGeneration) detailLoading.value = false
  }
}

async function openStretch(row: any) {
  if (submitting.value) return
  try {
    await loadFrame(row)
  } catch {
    return
  }
  const stretch = (currentFrame?.stretches || [])[0]
  stretchForm.mesh = stretch?.mesh ?? (row.mesh ? Number(row.mesh) : undefined)
  stretchForm.tensionNcm = stretch?.tensionNcm ?? undefined
  stretchForm.material = stretch?.material || ''
  stretchForm.qualified = true
  stretchRequestId = newRequestId()
  stretchVisible.value = true
}

async function submitStretch() {
  if (submitting.value || !currentFrame) return
  if (!stretchForm.mesh || !stretchForm.tensionNcm) {
    ElMessage.warning('请填写目数与张力')
    return
  }
  submitting.value = true
  try {
    await engineeringResourceApi.stretchPrintFrame(Number(currentFrame.frameId), {
      requestId: stretchRequestId,
      expectedRevision: Number(currentFrame.revision ?? 0),
      mesh: stretchForm.mesh,
      tensionNcm: stretchForm.tensionNcm,
      material: stretchForm.material || undefined,
      qualified: Boolean(stretchForm.qualified),
    })
    ElMessage.success('绷网已记录')
    stretchVisible.value = false
    await load()
  } catch {
    /* 拦截器已提示 */
  } finally {
    submitting.value = false
  }
}

async function openPlate(row: any) {
  if (submitting.value) return
  try {
    await loadFrame(row)
  } catch {
    return
  }
  if (!currentFrame?.stretchId) {
    ElMessage.warning('该网框没有进行中的绷网，请先绷网')
    return
  }
  if (currentFrame?.plateId) {
    ElMessage.warning('该网框已有在用网版，请先洗版')
    return
  }
  plateSources.value = []; selectionLoading.value = false; plateForm.layout = ''
  plateArtworks.value = []; plateForm.artworkIds = []
  plateForm.plateNo = ''
  plateForm.position = '居中'
  plateVisible.value = true
  plateRequestId = newRequestId()
}

/** 选定菲林后取其覆盖图案并默认全选（dev-20261201-022：可只挂部分图案到网版）。 */
watch(() => plateSources.value.map(source => source.filmId).join(','), async () => {
  const merged = new Map<number, { artworkId: number; artworkNo?: string | null; artworkName?: string | null }>()
  for (const source of plateSources.value) {
    try {
      const result: any = await filmLayoutApi.copyPatterns(Number(source.filmId))
      for (const art of result?.data || []) merged.set(Number(art.artworkId), { artworkId: Number(art.artworkId), artworkNo: art.artworkNo, artworkName: art.artworkName })
    } catch { /* 单个片读取失败不阻断制版，按整片处理 */ }
  }
  plateArtworks.value = [...merged.values()]
  plateForm.artworkIds = plateArtworks.value.map(art => art.artworkId)
})

async function submitPlate() {
  if (submitting.value || selectionLoading.value) return
  if (!currentFrame || !plateSources.value.length) {
    ElMessage.warning('请至少勾选一张实体菲林')
    return
  }
  if (plateSources.value.some(source => !source.styleNos?.length)) {
    ElMessage.warning('每张实体菲林至少选择一个样式')
    return
  }
  if (!plateForm.position) {
    ElMessage.warning('请填写印刷位置')
    return
  }
  submitting.value = true
  try {
    await engineeringResourceApi.createPrintPlate({
      requestId: plateRequestId,
      expectedRevision: Number(currentFrame.revision ?? 0),
      frameId: Number(currentFrame.frameId),
      stretchId: Number(currentFrame.stretchId),
      sourcesJson: JSON.stringify(plateSources.value.map(({ filmId, versionId, styleNos }) => ({ filmId, versionId, styleNos }))),
      artworkIds: plateForm.artworkIds.length ? [...plateForm.artworkIds] : undefined,
      layout: plateForm.layout || undefined,
      plateNo: plateForm.plateNo.trim() || undefined,
      position: plateForm.position,
    })
    ElMessage.success('制版已登记，待另一位有权限的操作员检验放行')
    plateVisible.value = false
    await load()
  } catch {
    /* 拦截器已提示 */
  } finally {
    submitting.value = false
  }
}

async function wash(row: any,action:'wash'|'scrap'='wash') {
  const label=action==='wash'?'洗版':'报废网版'
  let frame:any,plate:any,impact:any
  try {
    frame=await loadFrame(row)
    if(!frame?.plateId){ElMessage.warning('该网框当前没有网版');return}
    plate=(await engineeringResourceApi.getPrintPlate(Number(frame.plateId))).data
    if(Number(plate?.plateId)!==Number(frame.plateId) || Number(plate?.frameId)!==Number(row.frameId)) throw new Error('处置网版身份已变化，请刷新')
    impact=(await engineeringResourceApi.printPlateImpact(Number(plate.plateId))).data
    if(impact?.plateRevision!=null && Number(impact.plateRevision)!==Number(plate.revision)) throw new Error('网版资料已变化，请重新预览')
  } catch(failure:any) {
    ElMessage.error(failure?.message || '处置影响读取失败')
    return
  }
  let reason = ''
  try {
    const orders=Array.from(new Set((impact?.gaps || []).map((gap:any)=>gap.orderNo))).join('、')
    const summary=`计入合格备用版后，新增缺版工单 ${impact?.orderIds?.length || 0} 张${orders?`（${orders}）`:''}；${impact?.unverified?.length || 0} 道工序要求无法核对。`
    const { value } = await ElMessageBox.prompt(`${summary} 请填写${label}原因`, label, {
      inputPlaceholder: label+'原因（必填）',
      inputValidator: (v: string) => (v && v.trim() ? true : '原因不能为空'),
    })
    reason = value.trim()
  } catch {
    return
  }
  try {
    await (action==='wash'?engineeringResourceApi.washPrintPlate:engineeringResourceApi.scrapPrintPlate)(Number(plate.plateId), {
      requestId: newRequestId(),
      expectedRevision: Number(plate.revision ?? 0),
      impactToken:impact?.impactToken,
      reason,
    })
    ElMessage.success(label+'已办理，网框释放')
    await load()
  } catch(failure:any) {
    ElMessage.error(failure?.response?.data?.message || failure?.message || '处置失败，请重新预览')
  }
}

async function maintain(row: any, action: string) {
  const label = action === 'maintain' ? '送修' : action === 'resume' ? '恢复使用' : '报废'
  let reason = ''
  try {
    const { value } = await ElMessageBox.prompt('请填写' + label + '原因', label, {
      inputPlaceholder: '原因（必填）',
      inputValidator: (v: string) => (v && v.trim() ? true : '原因不能为空'),
    })
    reason = value.trim()
  } catch {
    return
  }
  try {
    await loadFrame(row)
    const command = {
      requestId: newRequestId(),
      expectedRevision: Number(currentFrame?.revision ?? 0),
      reason,
    }
    if (action === 'maintain')
      await engineeringResourceApi.maintainPrintFrame(Number(row.frameId), command)
    else if (action === 'resume')
      await engineeringResourceApi.resumePrintFrame(Number(row.frameId), command)
    else await engineeringResourceApi.scrapPrintFrame(Number(row.frameId), command)
    ElMessage.success(label + '成功')
    await load()
  } catch {
    /* 拦截器已提示 */
  }
}

const detailPlateInfo = ref<any>(null)

const attachVisible = ref(false)
const attachLoading = ref(false)
const attachSaving = ref(false)
const attachError = ref('')
const attachKeyword = ref('')
const attachRows = ref<any[]>([])
const attachSelected = ref<number[]>([])
const attachedIds = ref<Set<number>>(new Set())
let attachPlateId = 0

async function openAttachPatterns() {
  if (!detailPlate.value?.plateId) return
  attachPlateId = Number(detailPlate.value.plateId)
  attachVisible.value = true
  attachError.value = ''
  attachKeyword.value = ''
  attachSelected.value = []
  attachRows.value = []
  attachedIds.value = new Set()
  await Promise.all([loadAttachedPatternIds(), searchAttachArtworks()])
}

async function loadAttachedPatternIds() {
  try {
    const response: any = await screenPlatePatternApi.patterns(attachPlateId)
    const rows = Array.isArray(response?.data) ? response.data : []
    attachedIds.value = new Set(rows.map((row: any) => Number(row?.artworkId)).filter((id: number) => id > 0))
  } catch (error: any) {
    attachError.value = error?.response?.data?.message || error?.message || '已挂图案读取失败'
  }
}

async function searchAttachArtworks() {
  attachLoading.value = true
  attachError.value = ''
  try {
    const response: any = await printingArtworkApi.list({ keyword: attachKeyword.value.trim() || undefined, pageNum: 1, pageSize: 50 })
    const rows = Array.isArray(response?.data?.records) ? response.data.records : []
    attachRows.value = rows
    attachSelected.value = attachSelected.value.filter((id: number) => rows.some((row: any) => Number(row?.artworkId) === id))
  } catch (error: any) {
    attachRows.value = []
    attachError.value = error?.response?.data?.message || error?.message || '图案列表读取失败'
  } finally {
    attachLoading.value = false
  }
}

async function submitAttachPatterns() {
  if (attachSaving.value || !attachPlateId) return
  const artworkIds = attachSelected.value.filter((id: number) => !attachedIds.value.has(id))
  if (!artworkIds.length) return ElMessage.warning('请勾选至少一个尚未挂的图案')
  attachSaving.value = true
  attachError.value = ''
  try {
    const response: any = await screenPlatePatternApi.attach(attachPlateId, artworkIds)
    const added = Number(response?.data?.added ?? artworkIds.length)
    ElMessage.success(added > 0 ? `已挂 ${added} 个图案` : '所选图案此前已挂在该网版上，未新增')
    attachVisible.value = false
    await detailPlateInfo.value?.reload?.()
  } catch (error: any) {
    attachError.value = error?.response?.data?.message || error?.message || '挂图案失败，已选内容保留'
  } finally {
    attachSaving.value = false
  }
}

const usableVisible = ref(false)
const usableLoading = ref(false)
const usableSearched = ref(false)
const usableError = ref('')
const usableRows = ref<any[]>([])
const usableArtworks = ref<any[]>([])
const usableArtworkLoading = ref(false)
const usableArtworkError = ref('')
const usableForm = reactive<{ artworkId: number | undefined; mesh: number | undefined; printSide: string }>({
  artworkId: undefined,
  mesh: undefined,
  printSide: '',
})
let usableGeneration = 0

const usableEmptyText = computed(() => {
  const mesh = usableForm.mesh ? `目数 ${usableForm.mesh}` : '不限目数'
  const side = usableForm.printSide.trim() ? `印法 ${usableForm.printSide.trim()}` : '不限印法'
  return `该图案在${mesh}、${side}下没有可用网版：需网版已检验放行、在框、未洗版且绷网合格，可放宽目数或印法再查。`
})

function openUsablePlates() {
  usableVisible.value = true
  usableError.value = ''
  usableArtworkError.value = ''
  usableSearched.value = false
  usableRows.value = []
  Object.assign(usableForm, { artworkId: undefined, mesh: undefined, printSide: '' })
  void searchUsableArtworks('')
}

async function searchUsableArtworks(keyword: string) {
  usableArtworkLoading.value = true
  usableArtworkError.value = ''
  try {
    const response: any = await printingArtworkApi.list({ keyword: keyword?.trim() || undefined, pageNum: 1, pageSize: 20 })
    usableArtworks.value = Array.isArray(response?.data?.records) ? response.data.records : []
  } catch (error: any) {
    usableArtworks.value = []
    usableArtworkError.value = error?.response?.data?.message || error?.message || '图案档案读取失败，无法按图案找版'
  } finally {
    usableArtworkLoading.value = false
  }
}

function remoteArtworks(keyword: string) {
  void searchUsableArtworks(keyword)
}

async function searchUsablePlates() {
  const artworkId = Number(usableForm.artworkId)
  if (!artworkId) return ElMessage.warning('请先选择图案')
  const generation = ++usableGeneration
  usableLoading.value = true
  usableError.value = ''
  usableRows.value = []
  usableSearched.value = true
  try {
    const response: any = await screenPlatePatternApi.usable({
      artworkId,
      mesh: usableForm.mesh ?? undefined,
      printSide: usableForm.printSide.trim() || undefined,
    })
    if (generation !== usableGeneration) return
    usableRows.value = Array.isArray(response?.data) ? response.data : []
  } catch (error: any) {
    if (generation !== usableGeneration) return
    usableRows.value = []
    usableError.value = error?.response?.data?.message || error?.message || '开工找版查询失败，请重试'
  } finally {
    if (generation === usableGeneration) usableLoading.value = false
  }
}

onMounted(() => load(1))
</script>

<style scoped>
.selected-films { width: 100%; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.detail-heading { display: flex; align-items: center; flex-wrap: wrap; gap: 16px; }
.detail-heading strong { font-size: 18px; }
.history-collapse { margin-top: 16px; }
.selected-film-heading { display: flex; gap: 12px; align-items: center; flex-wrap: wrap; }
.search-card {
  margin-bottom: 16px;
}
.tip {
  color: #909399;
  font-size: 12px;
}
.section-head {
  margin: 16px 0 8px;
  font-weight: 600;
}
.attach-results { margin-top: 8px; max-height: 260px; overflow-y: auto; border: 1px solid var(--el-border-color); border-radius: 4px; padding: 8px 12px; }
.attach-row { padding: 2px 0; }
.attach-no { font-weight: 600; margin-right: 8px; }

</style>
