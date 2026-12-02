<template>
  <div class="app-container film-records">
    <el-card shadow="never" class="search-card">
      <el-form inline>
        <el-form-item label="关键字">
          <el-input v-model="keyword" clearable placeholder="档案编号 / 名称" style="width: 220px" @keyup.enter="load" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="status" clearable placeholder="全部" style="width: 130px">
            <el-option v-for="item in statusEnum.items" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="load">查询</el-button>
          <el-button :icon="Refresh" @click="reset">重置</el-button>
          <el-button type="success" :icon="Plus" @click="openCreate">新建档案</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <el-table :data="rows" v-loading="loading" border stripe size="small">
        <el-table-column prop="filmNo" label="档案编号" width="150" />
        <el-table-column prop="name" label="名称" min-width="150" show-overflow-tooltip />
        <el-table-column label="类型" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="kindEnum.getTagProps(row.kind).type">{{ kindEnum.getLabel(row.kind) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="样式数" width="80" align="center">
          <template #default="{ row }">{{ row.styleCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="成员数" width="80" align="center">
          <template #default="{ row }">{{ row.childCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="实体片数" width="90" align="center">
          <template #default="{ row }">{{ row.copyCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusEnum.getTagProps(row.status).type">{{ statusEnum.getLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="300" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
            <el-button link type="primary" size="small" :disabled="row.kind !== 'LEAF'" @click="openEdit(row)">编辑</el-button>
            <el-button link type="success" size="small" @click="openIssue(row)">出片</el-button>
            <el-button link type="warning" size="small" @click="openReceive(row)">回片</el-button>
            <el-button link type="danger" size="small" :disabled="!row.copyCount" @click="openSplit(row)">拆片</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="pageNum"
        :page-size="pageSize"
        :total="total"
        layout="total, prev, pager, next"
        style="margin-top: 12px; justify-content: flex-end"
        @current-change="load"
      />
    </el-card>

    <AppDialog
      v-model="createVisible"
      title="新建档案"
      width="min(920px, 92vw)"
      append-to-body
      destroy-on-close
      :close-on-click-modal="false"
    >
      <el-form label-width="110px">
        <el-form-item label="类型">
          <el-radio-group v-model="createForm.kind">
            <el-radio value="LEAF">单图案（含样式）</el-radio>
            <el-radio value="COMPOSITE">组合（由多个单图案组成）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="档案编号"><el-input v-model="createForm.filmNo" maxlength="64" placeholder="留空自动生成 FL-" /></el-form-item>
        <el-form-item label="名称"><el-input v-model="createForm.name" maxlength="200" /></el-form-item>
        <el-form-item label="完整设计图" required>
          <el-upload :auto-upload="false" :limit="1" :on-change="onCreateDesign" :on-remove="() => (createForm.designFile = null)">
            <el-button>选择设计图</el-button>
          </el-upload>
          <span v-if="createForm.designFile" class="picked">已选：{{ createForm.designFile.name }}</span>
        </el-form-item>
        <template v-if="createForm.kind === 'LEAF'">
          <el-form-item label="样式">
            <el-table :data="createForm.newStyles" size="small" border style="width: 100%">
              <el-table-column label="名称" min-width="150">
                <template #default="{ row }">
                  <span v-if="row.styleId"><el-tag size="small" type="info">引用</el-tag> {{ row.styleNo }} {{ row.name }}</span>
                  <el-input v-else v-model="row.name" maxlength="200" placeholder="必填" />
                </template>
              </el-table-column>
              <el-table-column label="色号" width="150">
                <template #default="{ row }">
                  <span v-if="row.styleId">{{ row.colorNo || '-' }}</span>
                  <PrintFieldAutocomplete v-else v-model="row.colorNo" field="colorNo" width="100%" />
                </template>
              </el-table-column>
              <el-table-column label="油墨" width="170">
                <template #default="{ row }">
                  <span v-if="row.styleId">{{ row.inkNo || '-' }}</span>
                  <InkInput v-else :ink-no="row.inkNo" :ink-material-id="row.inkMaterialId" @change="v => onRowInk(row, v)" />
                </template>
              </el-table-column>
              <el-table-column label="印法" width="100">
                <template #default="{ row }">
                  <span v-if="row.styleId">{{ row.printSide || '-' }}</span>
                  <el-select v-else v-model="row.printSide" clearable placeholder="选择">
                    <el-option label="正印" value="正印" />
                    <el-option label="反印" value="反印" />
                  </el-select>
                </template>
              </el-table-column>
              <el-table-column label="表面效果" width="110">
                <template #default="{ row }">
                  <span v-if="row.styleId">{{ row.finish || '-' }}</span>
                  <el-input v-else v-model="row.finish" maxlength="100" />
                </template>
              </el-table-column>
              <el-table-column label="目数" width="110">
                <template #default="{ row }">
                  <span v-if="row.styleId">{{ row.mesh ?? '-' }}</span>
                  <el-input-number v-else v-model="row.mesh" :min="1" :max="10000" controls-position="right" style="width: 100%" />
                </template>
              </el-table-column>
              <el-table-column label="样式图片" width="120" align="center">
                <template #default="{ row }">
                  <span v-if="row.styleId" class="muted">随样式</span>
                  <div v-else class="row-image">
                    <el-image
                      v-if="row.image"
                      :src="row.image.preview"
                      fit="cover"
                      style="width: 40px; height: 40px; border-radius: 4px"
                      :preview-src-list="[row.image.preview]"
                    />
                    <el-upload :auto-upload="false" :show-file-list="false" accept="image/*" :on-change="file => onRowImage(row, file)">
                      <el-button link type="primary" size="small">{{ row.image ? '换图' : '上传' }}</el-button>
                    </el-upload>
                    <el-button v-if="row.image" link type="danger" size="small" @click="row.image = null">移除</el-button>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="160" align="center">
                <template #default="{ row, $index }">
                  <el-button v-if="row.styleId" link type="primary" size="small" @click="openStyleEdit(row)">编辑</el-button>
                  <el-button link type="primary" size="small" @click="copyStyleRow(row)">复制</el-button>
                  <el-button link type="danger" size="small" @click="createForm.newStyles.splice($index, 1)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
            <div class="style-actions">
              <el-button size="small" @click="addStyleRow">＋ 加一行样式</el-button>
              <el-button size="small" @click="openStylePicker">从样式库挑选</el-button>
              <el-button size="small" @click="openBatchImages">批量上传图片</el-button>
            </div>
            <span class="muted" style="margin-left: 8px">一行一个样式；引用行不可改字段，新建行名称必填</span>
          </el-form-item>
        </template>
        <el-form-item v-else label="组合成员" required>
          <el-select v-model="createForm.childFilmIds" multiple filterable placeholder="选择至少两个单图案档案" style="width: 100%">
            <el-option v-for="film in memberOptions" :key="film.filmId" :value="film.filmId" :label="`${film.filmNo} ${film.name || ''}`" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveCreate">保存</el-button>
      </template>
    </AppDialog>

    <el-dialog v-model="batchVisible" title="批量上传样式图片" width="760px" append-to-body destroy-on-close>
      <el-alert type="info" :closable="false" show-icon title="先选图片，再为每张图选择归属的样式行；一张图可以同时归给多行。" />
      <el-upload :auto-upload="false" :show-file-list="false" accept="image/*" multiple :on-change="onBatchFiles">
        <el-button :icon="Plus">选择图片（可多选）</el-button>
      </el-upload>
      <el-table :data="batchItems" size="small" border style="margin-top: 10px">
        <el-table-column label="图片" width="90">
          <template #default="{ row }"><el-image :src="row.preview" fit="cover" style="width: 40px; height: 40px; border-radius: 4px" /></template>
        </el-table-column>
        <el-table-column prop="name" label="文件名" min-width="160" show-overflow-tooltip />
        <el-table-column label="归属样式行" min-width="260">
          <template #default="{ row }">
            <el-select v-model="row.rows" multiple collapse-tags placeholder="选择样式行" style="width: 100%">
              <el-option v-for="(style, index) in styleRowsForBatch" :key="index" :value="index" :label="style.name || `第 ${index + 1} 行（未填名称）`" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="70" align="center">
          <template #default="{ $index }"><el-button link type="danger" @click="batchItems.splice($index, 1)">删除</el-button></template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="batchVisible = false">取消</el-button>
        <el-button type="primary" @click="applyBatchImages">应用到样式行</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="pickVisible" title="从样式库挑选" width="820px" append-to-body destroy-on-close>
    <el-dialog v-model="styleEditVisible" title="编辑引用样式" width="560px" append-to-body>
      <el-alert type="warning" :closable="false" show-icon title="修改会同步影响引用该样式的其他档案；已被实体片或网版引用时后端会拒绝。" style="margin-bottom: 12px" />
      <el-form label-width="90px">
        <el-form-item label="样式编号"><span>{{ styleEdit.styleNo }}</span></el-form-item>
        <el-form-item label="名称" required><el-input v-model="styleEdit.name" maxlength="200" /></el-form-item>
        <el-form-item label="色号"><PrintFieldAutocomplete v-model="styleEdit.colorNo" field="colorNo" width="100%" /></el-form-item>
        <el-form-item label="油墨"><InkInput :ink-no="styleEdit.inkNo" :ink-material-id="styleEdit.inkMaterialId" @change="onStyleEditInk" /></el-form-item>
        <el-form-item label="印法">
          <el-select v-model="styleEdit.printSide" clearable placeholder="选择" style="width: 100%">
            <el-option label="正印" value="正印" />
            <el-option label="反印" value="反印" />
          </el-select>
        </el-form-item>
        <el-form-item label="表面效果"><el-input v-model="styleEdit.finish" maxlength="100" /></el-form-item>
        <el-form-item label="目数"><el-input-number v-model="styleEdit.mesh" :min="1" :max="10000" controls-position="right" style="width: 100%" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="styleEditVisible = false">取消</el-button>
        <el-button type="primary" :loading="styleEditSaving" @click="saveStyleEdit">保存</el-button>
      </template>
    </el-dialog>

      <el-alert type="info" :closable="false" show-icon title="挑中的样式以「引用」行加入表格，字段不可改；同一档案里一个样式只能出现一次。" />
      <el-form inline style="margin-top: 8px">
        <el-form-item label="关键字">
          <el-input v-model="pickKeyword" clearable placeholder="样式号 / 名称 / 色号" style="width: 220px" @keyup.enter="loadPickStyles(1)" />
        </el-form-item>
        <el-form-item><el-button type="primary" @click="loadPickStyles(1)">查询</el-button></el-form-item>
      </el-form>
      <el-table :data="pickRows" size="small" border v-loading="pickLoading" @selection-change="onPickSelection">
        <el-table-column type="selection" width="46" :selectable="canPickStyle" />
        <el-table-column prop="styleNo" label="样式号" width="130" />
        <el-table-column prop="name" label="名称" min-width="150" show-overflow-tooltip />
        <el-table-column prop="colorNo" label="色号" width="110" />
        <el-table-column prop="inkNo" label="油墨" width="130" show-overflow-tooltip />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">{{ styleStatusEnum.getLabel(row.status) }}</template>
        </el-table-column>
        <el-table-column label="已在表格" width="90" align="center">
          <template #default="{ row }">{{ pickedStyleIds.has(Number(row.styleId)) ? '已加入' : '' }}</template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination
          v-model:current-page="pickPageNum"
          :page-size="pickPageSize"
          :total="pickTotal"
          layout="total, prev, pager, next"
          small
          @current-change="(p: number) => loadPickStyles(p)"
        />
      </div>
      <template #footer>
        <el-button @click="pickVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!pickSelection.length" @click="confirmPick">加入表格</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="editVisible" title="编辑档案" width="680px" append-to-body destroy-on-close>
      <el-form label-width="110px">
        <el-form-item label="名称"><el-input v-model="editForm.name" maxlength="200" /></el-form-item>
        <el-form-item label="完整设计图">
          <template v-if="!editForm.designLocked">
            <el-upload :auto-upload="false" :limit="1" :on-change="onEditDesign" :on-remove="() => (editForm.designFile = null)">
              <el-button>重新上传</el-button>
            </el-upload>
            <span v-if="editForm.designFile" class="picked">已选：{{ editForm.designFile.name }}</span>
          </template>
          <el-alert v-else type="warning" :closable="false" show-icon title="已出片，设计图已锁定，不能更换" />
        </el-form-item>
        <el-form-item label="样式">
          <el-select v-model="editForm.styleIds" multiple filterable style="width: 100%">
            <el-option v-for="style in styleOptions" :key="style.styleId" :value="style.styleId" :label="`${style.styleNo} ${style.name || ''}${style.status !== StyleStatusEnum.ACTIVE.value ? '（已停用）' : ''}`" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="detailVisible" title="档案详情" size="620px">
      <template v-if="detail">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="档案编号">{{ detail.filmNo }}</el-descriptions-item>
          <el-descriptions-item label="名称">{{ detail.name || '-' }}</el-descriptions-item>
          <el-descriptions-item label="类型">{{ kindEnum.getLabel(detail.kind) }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ statusEnum.getLabel(detail.status) }}</el-descriptions-item>
          <el-descriptions-item label="设计图">{{ detail.designFileId ? '已上传' : '未上传' }}</el-descriptions-item>
        </el-descriptions>
        <h4>样式（{{ detail.styles?.length || 0 }}）</h4>
        <el-table :data="detail.styles || []" size="small" border>
          <el-table-column prop="styleNo" label="编号" width="140" />
          <el-table-column prop="name" label="名称" />
          <el-table-column prop="colorNo" label="色号" width="100" />
          <el-table-column prop="printSide" label="印法" width="80" />
        </el-table>
        <h4>实体片（{{ detail.copies?.length || 0 }}）</h4>
        <el-table :data="detail.copies || []" size="small" border>
          <el-table-column prop="copyNo" label="编号" width="140" />
          <el-table-column label="状态" width="100">
            <template #default="{ row }">{{ copyStatusEnum.getLabel(row.status) }}</template>
          </el-table-column>
          <el-table-column prop="location" label="位置" />
        </el-table>
        <h4>出片申请（{{ detail.requests?.length || 0 }}）</h4>
        <el-table :data="detail.requests || []" size="small" border>
          <el-table-column prop="requestNo" label="申请单号" width="150" />
          <el-table-column prop="quantity" label="数量" width="80" align="center" />
          <el-table-column label="状态" width="100">
            <template #default="{ row }">{{ requestStatusEnum.getLabel(row.status) }}</template>
          </el-table-column>
          <el-table-column prop="dueDate" label="期望日期" width="120" />
        </el-table>
      </template>
    </el-drawer>

    <el-dialog v-model="issueVisible" title="出片申请" width="520px" append-to-body>
      <el-form label-width="96px">
        <el-form-item label="数量" required><el-input-number v-model="issueForm.quantity" :min="1" :max="5000" /></el-form-item>
        <el-form-item label="单位"><el-input v-model="issueForm.unit" placeholder="张" maxlength="20" /></el-form-item>
        <el-form-item label="期望日期">
          <el-date-picker v-model="issueForm.dueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="说明"><el-input v-model="issueForm.remark" type="textarea" :rows="2" maxlength="500" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="issueVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveIssue">提交申请</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="receiveVisible" title="回片登记" width="640px" append-to-body>
      <el-form label-width="96px">
        <el-form-item label="申请单" required>
          <el-select v-model="receiveForm.requestId" style="width: 100%" placeholder="选择未回齐的申请">
            <el-option v-for="request in openRequests" :key="request.requestId" :value="request.requestId" :label="`${request.requestNo}（申请 ${request.quantity}）`" />
          </el-select>
        </el-form-item>
        <el-form-item v-for="(copy, index) in receiveForm.copies" :key="index" :label="`第 ${index + 1} 张`">
          <el-input v-model="copy.copyNo" placeholder="编号留空自动生成" style="width: 38%" />
          <el-input v-model="copy.location" placeholder="存放位置" style="width: 38%; margin-left: 6px" />
          <el-button link type="danger" style="margin-left: 6px" @click="receiveForm.copies.splice(index, 1)">删除</el-button>
        </el-form-item>
        <el-form-item label=" ">
          <el-button :icon="Plus" @click="receiveForm.copies.push({ copyNo: '', location: '' })">加一张</el-button>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="receiveVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveReceive">确认回片</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="splitVisible" title="拆片" width="780px" append-to-body destroy-on-close>
      <el-form label-width="96px">
        <el-form-item label="母片" required>
          <el-select v-model="splitForm.copyId" style="width: 100%" placeholder="选择要拆的实体片">
            <el-option v-for="copy in splittableCopies" :key="copy.copyId" :value="copy.copyId" :label="`${copy.copyNo}（${copyStatusEnum.getLabel(copy.status)}）`" />
          </el-select>
        </el-form-item>
        <el-form-item v-for="(child, index) in splitForm.children" :key="index" :label="`子档案 ${index + 1}`">
          <div class="split-child">
            <el-input v-model="child.name" placeholder="名称（可空）" style="width: 32%" />
            <el-upload :auto-upload="false" :limit="1" :on-change="(file: any) => onSplitDesign(child, file)" :on-remove="() => (child.file = null)" style="margin-left: 8px">
              <el-button size="small">子档案设计图</el-button>
            </el-upload>
            <span v-if="child.file" class="picked">{{ child.file.name }}</span>
            <el-select v-model="child.styleIds" multiple placeholder="分配样式（一个样式只能给一个子档案）" style="width: 100%; margin-top: 6px">
              <el-option v-for="style in assignableStyles(index)" :key="style.styleId" :value="Number(style.styleId)" :label="`${style.styleNo} ${style.name || ''}`" />
            </el-select>
            <el-button link type="danger" style="margin-left: 6px" @click="splitForm.children.splice(index, 1)">删除</el-button>
          </div>
        </el-form-item>
        <el-form-item label=" ">
          <el-button :icon="Plus" @click="splitForm.children.push({ name: '', file: null, styleIds: [] })">加一个子档案</el-button>
        </el-form-item>
      </el-form>
      <el-alert type="info" :closable="false" show-icon title="子档案设计图必填；一个样式只能分配给一个子档案，未分配的样式留在母档案。" />
      <template #footer>
        <el-button @click="splitVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveSplit">确认拆片</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
/** 印刷档案列表（dev-20261202-003）：叶子与组合同一列表；新建/编辑/出片/回片。 */
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import { attachmentApi } from '@/api/system/attachment'
import { filmModelApi } from '@/api/product/film'
import { BizRequestStatusEnum, FilmCopyStatusEnum, FilmKindEnum, FilmRecordStatusEnum, StyleStatusEnum } from '@/enums/product/film'
import PrintFieldAutocomplete from '@/components/print/PrintFieldAutocomplete.vue'
import InkInput from '@/components/printing/InkInput.vue'

defineOptions({ name: 'FilmRecords' })

const statusEnum = FilmRecordStatusEnum
const kindEnum = FilmKindEnum
const copyStatusEnum = FilmCopyStatusEnum
const requestStatusEnum = BizRequestStatusEnum

const keyword = ref('')
const status = ref('')
const loading = ref(false)
const saving = ref(false)
const rows = ref<any[]>([])
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
const styleOptions = ref<any[]>([])
const memberOptions = ref<any[]>([])

const createVisible = ref(false)
const createForm = reactive({
  kind: 'LEAF',
  filmNo: '',
  name: '',
  styleIds: [] as number[],
  newStyles: [] as any[],
  childFilmIds: [] as number[],
  designFile: null as File | null,
})
const newStyle = reactive({ name: '', colorNo: '', inkNo: '', mesh: undefined as number | undefined })
const pickVisible = ref(false)
const pickKeyword = ref('')
const pickRows = ref<any[]>([])
const pickLoading = ref(false)
const pickPageNum = ref(1)
const pickPageSize = ref(10)
const pickTotal = ref(0)
const pickSelection = ref<any[]>([])
const pickedStyleIds = computed(() => {
  const ids = new Set<number>()
  for (const row of createForm.newStyles as any[]) if (row.styleId) ids.add(Number(row.styleId))
  return ids
})
const styleStatusEnum = StyleStatusEnum

const batchVisible = ref(false)
const batchItems = ref<{ name: string; preview: string; file: File; rows: number[] }[]>([])
const styleRowsForBatch = computed(() => createForm.newStyles || [])

const editVisible = ref(false)
const editForm = reactive({ filmId: 0, name: '', styleIds: [] as number[], revision: 0, designLocked: false, designFile: null as File | null })

const detailVisible = ref(false)
const detail = ref<any>(null)
const current = ref<any>(null)

const issueVisible = ref(false)
const issueForm = reactive({ quantity: 2, unit: '张', dueDate: '', remark: '' })

const receiveVisible = ref(false)
const receiveForm = reactive({ requestId: undefined as number | undefined, copies: [{ copyNo: '', location: '' }] })
const openRequests = computed<any[]>(() => (detail.value?.requests || []).filter((item: any) => item.status !== 'DONE' && item.status !== 'CANCELLED'))

async function load() {
  loading.value = true
  try {
    const result: any = await filmModelApi.films({ keyword: keyword.value.trim() || undefined, status: status.value || undefined, pageNum: pageNum.value, pageSize: pageSize.value })
    rows.value = result?.data?.records || []
    total.value = Number(result?.data?.total || 0)
  } catch (error: any) {
    rows.value = []
    ElMessage.error(error?.message || '档案加载失败')
  } finally {
    loading.value = false
  }
}

function reset() {
  keyword.value = ''
  status.value = ''
  pageNum.value = 1
  load()
}

async function loadOptions() {
  try {
    const films = await filmModelApi.films({ pageNum: 1, pageSize: 100 })
    memberOptions.value = (((films as any)?.data?.records) || []).filter((film: any) => film.kind === 'LEAF')
  } catch {
    memberOptions.value = []
  }
}

function openCreate() {
  Object.assign(createForm, { kind: 'LEAF', filmNo: '', name: '', styleIds: [], newStyles: [emptyStyleRow()], childFilmIds: [], designFile: null })
  void loadOptions()
  createVisible.value = true
}

function onCreateDesign(file: any) { createForm.designFile = (file?.raw as File) || null }
function onEditDesign(file: any) { editForm.designFile = (file?.raw as File) || null }

function emptyStyleRow() {
  return { name: '', colorNo: '', inkNo: '', inkMaterialId: undefined as number | undefined, printSide: '', finish: '', mesh: undefined, image: null as any }
}

function onRowInk(row: any, value: { inkNo: string; inkMaterialId: number | null }) {
  row.inkNo = value.inkNo || ''
  row.inkMaterialId = value.inkMaterialId ?? undefined
}

function onRowImage(row: any, file: any) {
  const raw = (file?.raw as File) || null
  if (!raw) return
  row.image = { file: raw, preview: URL.createObjectURL(raw) }
}

function openBatchImages() {
  batchItems.value = []
  batchVisible.value = true
}

function onBatchFiles(file: any) {
  const raw = (file?.raw as File) || null
  if (!raw) return
  if (batchItems.value.some((item) => item.file === raw)) return
  batchItems.value.push({ name: raw.name, preview: URL.createObjectURL(raw), file: raw, rows: [] })
}

function applyBatchImages() {
  const picked = batchItems.value.filter((item) => item.rows.length)
  if (!picked.length) return ElMessage.warning('请先给图片选择归属的样式行')
  for (const item of picked) {
    for (const index of item.rows) {
      const row = createForm.newStyles[index]
      if (row) row.image = { file: item.file, preview: item.preview }
    }
  }
  batchVisible.value = false
  ElMessage.success('已把图片应用到选中的样式行')
}

const styleEditVisible = ref(false)
const styleEditSaving = ref(false)
const styleEdit = reactive({
  styleId: 0,
  styleNo: '',
  name: '',
  colorNo: '',
  inkNo: '',
  inkMaterialId: undefined as number | undefined,
  printSide: '',
  finish: '',
  mesh: undefined as number | undefined,
  revision: 0,
})

/** 复制本行为一条新的现场新建行（引用行复制后变成新建，等于另存为）。 */
function copyStyleRow(row: any) {
  createForm.newStyles.push({
    styleId: undefined,
    styleNo: undefined,
    name: row.name ? `${row.name}（副本）`.slice(0, 200) : '',
    colorNo: row.colorNo || '',
    inkNo: row.inkNo || '',
    inkMaterialId: row.inkMaterialId ?? undefined,
    printSide: row.printSide || '',
    finish: row.finish || '',
    mesh: row.mesh ?? undefined,
    image: null,
  })
}

function onStyleEditInk(value: { inkNo: string; inkMaterialId: number | null }) {
  styleEdit.inkNo = value.inkNo || ''
  styleEdit.inkMaterialId = value.inkMaterialId ?? undefined
}

/** 引用行编辑：先问后端能不能改，不能改就提示原因并引导复制。 */
async function openStyleEdit(row: any) {
  try {
    const result: any = await filmModelApi.styleEditable(Number(row.styleId))
    const data = result?.data
    if (!data?.editable) {
      const reason = data?.reason || '该样式当前不可编辑'
      try {
        await ElMessageBox.confirm(reason, '不可编辑', { confirmButtonText: '复制为新样式', cancelButtonText: '取消', type: 'warning' })
        copyStyleRow(row)
      } catch {
        /* 取消 */
      }
      return
    }
  } catch (error: any) {
    ElMessage.error(error?.message || '校验编辑权限失败')
    return
  }
  const list: any = await filmModelApi.styles({ keyword: row.styleNo, pageNum: 1, pageSize: 50 })
  const target = (list?.data?.records || []).find((item: any) => Number(item.styleId) === Number(row.styleId))
  Object.assign(styleEdit, {
    styleId: Number(row.styleId),
    styleNo: row.styleNo || target?.styleNo || '',
    name: target?.name ?? row.name ?? '',
    colorNo: target?.colorNo ?? row.colorNo ?? '',
    inkNo: target?.inkNo ?? row.inkNo ?? '',
    inkMaterialId: target?.inkMaterialId ?? row.inkMaterialId ?? undefined,
    printSide: target?.printSide ?? row.printSide ?? '',
    finish: target?.finish ?? row.finish ?? '',
    mesh: target?.mesh ?? row.mesh ?? undefined,
    revision: Number(target?.revision ?? 0),
  })
  styleEditVisible.value = true
}

async function saveStyleEdit() {
  if (styleEditSaving.value) return
  if (!styleEdit.name.trim()) return ElMessage.warning('请填写样式名称')
  styleEditSaving.value = true
  try {
    await filmModelApi.updateStyle(styleEdit.styleId, {
      name: styleEdit.name.trim(),
      colorNo: styleEdit.colorNo.trim() || undefined,
      inkNo: styleEdit.inkNo.trim() || undefined,
      inkMaterialId: styleEdit.inkMaterialId,
      printSide: styleEdit.printSide || undefined,
      finish: styleEdit.finish.trim() || undefined,
      mesh: styleEdit.mesh || undefined,
      expectedRevision: styleEdit.revision,
    })
    ElMessage.success('样式已保存')
    styleEditVisible.value = false
    await load()
    if (detail.value?.filmId) await openDetail(detail.value.filmId)
  } catch (error: any) {
    ElMessage.error(error?.message || '样式保存失败')
  } finally {
    styleEditSaving.value = false
  }
}

function addStyleRow() {
  createForm.newStyles.push(emptyStyleRow())
}

function canPickStyle(row: any) {
  return row.status === 'ACTIVE' && !pickedStyleIds.value.has(Number(row.styleId))
}

function onPickSelection(rows: any[]) { pickSelection.value = rows }

function openStylePicker() {
  pickKeyword.value = ''
  pickSelection.value = []
  pickPageNum.value = 1
  void loadPickStyles(1)
  pickVisible.value = true
}

async function loadPickStyles(page: number) {
  pickLoading.value = true
  try {
    const result: any = await filmModelApi.styles({ keyword: pickKeyword.value.trim() || undefined, pageNum: page, pageSize: pickPageSize.value })
    pickRows.value = result?.data?.records || []
    pickTotal.value = Number(result?.data?.total || 0)
    pickPageNum.value = page
  } catch (error: any) {
    pickRows.value = []
    pickTotal.value = 0
    ElMessage.error(error?.message || '样式库加载失败')
  } finally {
    pickLoading.value = false
  }
}

function confirmPick() {
  if (!pickSelection.value.length) return
  let added = 0
  for (const style of pickSelection.value) {
    const styleId = Number(style.styleId)
    if (!styleId || pickedStyleIds.value.has(styleId)) continue
    createForm.newStyles.push({
      styleId,
      styleNo: style.styleNo,
      name: style.name,
      colorNo: style.colorNo || '',
      inkNo: style.inkNo || '',
      inkMaterialId: style.inkMaterialId ?? undefined,
      printSide: style.printSide || '',
      finish: style.finish || '',
      mesh: style.mesh ?? undefined,
      image: null,
    })
    added += 1
  }
  // 若表格里只有那条空的“新建行”，引用行加进来后仍保留它，方便继续录新样式。
  pickVisible.value = false
  pickSelection.value = []
  ElMessage.success(added ? `已加入 ${added} 个样式` : '选中的样式已在表格中')
}

async function uploadDesign(filmId: number, file: File) {
  const uploaded: any = await attachmentApi.upload(file, 'print_film', filmId)
  return Number(uploaded?.data)
}

async function saveCreate() {
  if (saving.value) return
  if (!createForm.designFile) return ElMessage.warning('请上传完整菲林设计图')
  const styleRows = createForm.kind === 'LEAF'
    ? createForm.newStyles.filter((row: any) => row.name && String(row.name).trim())
    : []
  if (createForm.kind === 'LEAF' && !styleRows.length)
    return ElMessage.warning('没有样式的图案不能加入档案')
  if (createForm.kind === 'COMPOSITE' && createForm.childFilmIds.length < 2) return ElMessage.warning('组合至少选择两个成员')
  saving.value = true
  try {
    const created: any = await filmModelApi.createFilm({
      filmNo: createForm.filmNo.trim() || undefined,
      name: createForm.name.trim() || undefined,
      styles: createForm.kind === 'LEAF'
        ? styleRows.map((row: any) => (row.styleId
            ? { styleId: Number(row.styleId) }
            : {
                name: String(row.name).trim(),
                colorNo: row.colorNo?.trim() || undefined,
                inkNo: row.inkNo?.trim() || undefined,
                printSide: row.printSide || undefined,
                finish: row.finish?.trim() || undefined,
                mesh: row.mesh || undefined,
                inkMaterialId: row.inkMaterialId || undefined,
              }))
        : undefined,
      childFilmIds: createForm.kind === 'COMPOSITE' ? [...createForm.childFilmIds] : undefined,
    })
    const filmId = Number(created?.data?.filmId)
    const createdStyleIds: number[] = (created?.data?.styleIds || []).map((id: any) => Number(id))
    if (createForm.kind === 'LEAF' && createdStyleIds.length) {
      // 图片只能在样式建好后上传：同一张图若归多行，只上传一次并复用同一个附件 ID。
      const uploaded = new Map<any, number>()
      for (let index = 0; index < styleRows.length; index += 1) {
        const row: any = styleRows[index]
        const styleId = createdStyleIds[index]
        if (!row?.image || !styleId || row.styleId) continue
        let fileId = uploaded.get(row.image)
        if (!fileId) {
          const result: any = await attachmentApi.upload(row.image.file, 'film-style', styleId)
          fileId = Number(result?.data || 0)
          if (fileId) uploaded.set(row.image, fileId)
        }
        if (fileId)
          await filmModelApi.updateStyle(styleId, {
            name: String(row.name).trim(),
            colorNo: row.colorNo?.trim() || undefined,
            inkNo: row.inkNo?.trim() || undefined,
            inkMaterialId: row.inkMaterialId || undefined,
            printSide: row.printSide || undefined,
            finish: row.finish?.trim() || undefined,
            mesh: row.mesh || undefined,
            imageFileId: fileId,
            clearImage: false,
            expectedRevision: 0,
          })
      }
    }
    if (filmId && createForm.designFile) {
      const designFileId = await uploadDesign(filmId, createForm.designFile)
      // 建档后补传设计图：update 用 name 覆盖写，必须把刚建的名称一并带回，否则会被置空。
      await filmModelApi.updateFilm(filmId, {
        name: createForm.name.trim() || undefined,
        designFileId,
        expectedRevision: 0,
      })
    }
    createVisible.value = false
    ElMessage.success('档案已创建')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '档案创建失败')
  } finally {
    saving.value = false
  }
}

async function openDetail(row: any) {
  current.value = row
  detail.value = null
  detailVisible.value = true
  try {
    const result: any = await filmModelApi.filmDetail(Number(row.filmId))
    detail.value = result?.data || null
  } catch (error: any) {
    ElMessage.error(error?.message || '档案详情加载失败')
  }
}

async function openEdit(row: any) {
  try {
    const [detailResult, stylesResult] = await Promise.all([
      filmModelApi.filmDetail(Number(row.filmId)),
      filmModelApi.styles({ pageNum: 1, pageSize: 100 }),
    ])
    const data = detailResult?.data || {}
    const allStyles = (stylesResult as any)?.data?.records || []
    const currentStyles = data.styles || []
    const currentIds = new Set(currentStyles.map((style: any) => Number(style.styleId)))
    // 只让新增 ACTIVE 样式；当前档案已关联的停用样式仍保留，便于保留或移除。
    const merged = allStyles.filter((style: any) => style.status === 'ACTIVE' || currentIds.has(Number(style.styleId)))
    for (const style of currentStyles)
      if (!merged.some((item: any) => Number(item.styleId) === Number(style.styleId))) merged.push(style)
    styleOptions.value = merged
    editForm.filmId = Number(row.filmId)
    editForm.name = data.name || ''
    editForm.styleIds = currentStyles.map((style: any) => Number(style.styleId))
    editForm.revision = Number(data.revision || 0)
    editForm.designLocked = (data.requests || []).some((request: any) => request.status !== 'CANCELLED')
    editForm.designFile = null
    editVisible.value = true
  } catch (error: any) {
    ElMessage.error(error?.message || '档案加载失败')
  }
}

async function saveEdit() {
  if (saving.value) return
  if (!editForm.styleIds.length) return ElMessage.warning('没有样式的图案不能保留在档案中')
  saving.value = true
  try {
    let designFileId: number | undefined
    if (editForm.designFile && !editForm.designLocked) designFileId = await uploadDesign(editForm.filmId, editForm.designFile)
    await filmModelApi.updateFilm(editForm.filmId, {
      name: editForm.name.trim() || undefined,
      designFileId,
      styles: editForm.styleIds.map((styleId) => ({ styleId })),
      expectedRevision: editForm.revision,
    })
    editVisible.value = false
    ElMessage.success('档案已保存')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '档案保存失败')
  } finally {
    saving.value = false
  }
}

function openIssue(row: any) {
  current.value = row
  Object.assign(issueForm, { quantity: 2, unit: '张', dueDate: '', remark: '' })
  issueVisible.value = true
}

async function saveIssue() {
  if (saving.value || !current.value) return
  saving.value = true
  try {
    await filmModelApi.issue(Number(current.value.filmId), {
      quantity: issueForm.quantity,
      unit: issueForm.unit.trim() || undefined,
      dueDate: issueForm.dueDate || undefined,
      remark: issueForm.remark.trim() || undefined,
    })
    issueVisible.value = false
    ElMessage.success('出片申请已提交')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '出片申请失败')
  } finally {
    saving.value = false
  }
}

// 拆片：每个子档案各自设计图 + 样式分配（在线裁剪待接入 vue-cropper，先走上传）
const splitVisible = ref(false)
const splitForm = reactive({
  copyId: undefined as number | undefined,
  children: [] as { name: string; file: File | null; styleIds: number[] }[],
})
const splittableCopies = computed(() => (detail.value?.copies || []).filter((copy: any) => copy.status !== 'DESTROYED'))
function assignableStyles(index: number) {
  const used = new Set<number>()
  splitForm.children.forEach((child, i) => {
    if (i !== index) child.styleIds.forEach((styleId) => used.add(styleId))
  })
  return (detail.value?.styles || []).filter((style: any) => !used.has(Number(style.styleId)))
}
function onSplitDesign(child: any, file: any) {
  child.file = (file?.raw as File) || null
}
async function openSplit(row: any) {
  current.value = row
  splitForm.copyId = undefined
  splitForm.children = [{ name: '', file: null, styleIds: [] }]
  splitVisible.value = true
  try {
    const result: any = await filmModelApi.filmDetail(Number(row.filmId))
    detail.value = result?.data || null
  } catch (error: any) {
    ElMessage.error(error?.message || '档案详情加载失败')
  }
}
async function saveSplit() {
  if (saving.value || !current.value) return
  if (!splitForm.copyId) return ElMessage.warning('请选择母片')
  const children = splitForm.children.filter((child) => child.styleIds.length || child.file)
  if (!children.length) return ElMessage.warning('请至少建一个子档案')
  if (children.some((child) => !child.file)) return ElMessage.warning('每个子档案都要有设计图')
  if (children.some((child) => !child.styleIds.length)) return ElMessage.warning('每个子档案至少分配一个样式')
  const seen = new Set<number>()
  for (const child of children)
    for (const styleId of child.styleIds) {
      if (seen.has(styleId)) return ElMessage.warning('一个样式只能分配给一个子档案')
      seen.add(styleId)
    }
  saving.value = true
  try {
    const payload: { name?: string; designFileId: number; styleIds: number[] }[] = []
    for (const child of children) {
      const designFileId = await uploadDesign(Number(current.value.filmId), child.file as File)
      payload.push({ name: child.name.trim() || undefined, designFileId, styleIds: [...child.styleIds] })
    }
    await filmModelApi.split(Number(current.value.filmId), Number(splitForm.copyId), { children: payload })
    splitVisible.value = false
    ElMessage.success('拆片完成')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '拆片失败')
  } finally {
    saving.value = false
  }
}

async function openReceive(row: any) {
  current.value = row
  receiveForm.requestId = undefined
  receiveForm.copies = [{ copyNo: '', location: '' }]
  receiveVisible.value = true
  try {
    const result: any = await filmModelApi.filmDetail(Number(row.filmId))
    detail.value = result?.data || null
  } catch (error: any) {
    ElMessage.error(error?.message || '档案详情加载失败')
  }
}

async function saveReceive() {
  if (saving.value || !current.value) return
  if (!receiveForm.requestId) return ElMessage.warning('请选择申请单')
  const copies = receiveForm.copies.filter((copy) => copy.copyNo.trim() || copy.location.trim())
  if (!copies.length) return ElMessage.warning('请至少填写一张回片')
  saving.value = true
  try {
    await filmModelApi.receive(Number(current.value.filmId), receiveForm.requestId, {
      copies: copies.map((copy) => ({ copyNo: copy.copyNo.trim() || undefined, location: copy.location.trim() || undefined })),
    })
    receiveVisible.value = false
    ElMessage.success('回片已登记')
    await load()
  } catch (error: any) {
    ElMessage.error(error?.message || '回片登记失败')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  await load()
  await loadOptions()
})
</script>

<style scoped>
.pager { display: flex; justify-content: flex-end; margin-top: 8px; }
.search-card { margin-bottom: 16px; }
.picked { margin-left: 10px; color: #67c23a; font-size: 12px; }
.tag { margin: 0 6px 6px 0; }
.muted { color: #909399; font-size: 12px; }
h4 { margin: 16px 0 8px; font-weight: 500; }

.row-image {
  display: flex;
  align-items: center;
  gap: 4px;
}
.style-actions {
  display: flex;
  gap: 8px;
  margin-top: 6px;
}
</style>
