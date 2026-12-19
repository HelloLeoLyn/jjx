<template>
  <div class="resource-page">
    <el-card shadow="never">
      <template #header>
        <div class="header">
          <span>{{ tab === 'SCREEN' ? '历史网版台账' : '刀模管理' }}</span>
          <template v-if="tab !== 'SCREEN'">
            <el-input
              v-model="keyword"
              clearable
              placeholder="编号/机种号/详情/库位/备注"
              style="width: 240px"
              @keyup.enter="search"
              @clear="search"
            />
            <el-select
              v-model="dieStatus"
              clearable
              placeholder="全部状态"
              style="width: 130px"
              @change="search"
            >
              <el-option
                v-for="o in DieStatusEnum.items"
                :key="o.value"
                :label="o.label"
                :value="o.value"
              />
            </el-select>
            <el-checkbox v-model="onlyBorrowed" @change="search">只看在借</el-checkbox>
            <el-select
              v-model="setCondition"
              clearable
              placeholder="套内情况"
              style="width: 130px"
              @change="search"
              ><el-option :value="DieMemberStatusEnum.MISSING.value" label="有缺件" /><el-option
                :value="DieMemberStatusEnum.MAINTENANCE.value"
                label="维修中"
            /></el-select>
            <el-select
              v-model="dieEffective"
              clearable
              placeholder="有效/待关联"
              style="width: 130px"
              @change="search"
            >
              <el-option label="有效刀模" value="1" />
              <el-option label="待关联" value="0" />
            </el-select>
            <el-button type="primary" @click="search">查询</el-button>
          </template>
        </div>
      </template>
      <template v-if="tab === 'SCREEN'">
        <el-form :inline="true" class="frame-search" @submit.prevent>
          <el-form-item label="网框编号"
            ><el-input
              v-model="frameQuery.frameNo"
              clearable
              style="width: 130px"
              @keyup.enter="searchFrames"
          /></el-form-item>
          <el-form-item label="型号"
            ><el-input
              v-model="frameQuery.frameType"
              clearable
              style="width: 110px"
              @keyup.enter="searchFrames"
          /></el-form-item>
          <el-form-item label="目数"
            ><el-input
              v-model="frameQuery.mesh"
              clearable
              style="width: 90px"
              @keyup.enter="searchFrames"
          /></el-form-item>
          <el-form-item label="状态"
            ><el-select
              v-model="frameQuery.status"
              clearable
              placeholder="全部"
              style="width: 120px"
              ><el-option
                v-for="o in ScreenFrameStatusEnum.items"
                :key="o.value"
                :label="o.label"
                :value="o.value" /></el-select
          ></el-form-item>
          <el-form-item label="位置"
            ><el-input
              v-model="frameQuery.location"
              clearable
              style="width: 120px"
              @keyup.enter="searchFrames"
          /></el-form-item>
          <el-form-item label="当前版面"
            ><el-input
              v-model="frameQuery.plateNo"
              clearable
              style="width: 130px"
              @keyup.enter="searchFrames"
          /></el-form-item>
          <el-form-item label="版面内容"
            ><el-input
              v-model="frameQuery.content"
              clearable
              style="width: 140px"
              @keyup.enter="searchFrames"
          /></el-form-item>
          <el-form-item label="关联产品"
            ><el-input
              v-model="frameQuery.productKeyword"
              clearable
              placeholder="编码/名称"
              style="width: 150px"
              @keyup.enter="searchFrames"
          /></el-form-item>
          <el-form-item>
            <el-button type="primary" @click="searchFrames">查询</el-button>
            <el-button @click="resetFrameQuery">重置</el-button>
          </el-form-item>
        </el-form>
        <el-table :data="frames" v-loading="loading" border>
          <el-table-column prop="frame_no" label="网框编号" width="130" />
          <el-table-column prop="frame_type" label="型号" width="100" />
          <el-table-column prop="mesh" label="目数" width="80" />
          <el-table-column label="状态" width="100"
            ><template #default="{ row }"
              ><el-tag :type="ScreenFrameStatusEnum.getTagProps(row.status).type">{{
                ScreenFrameStatusEnum.getLabel(row.status)
              }}</el-tag></template
            ></el-table-column
          >
          <el-table-column prop="current_plate_no" label="当前版面" width="150" />
          <el-table-column
            prop="plate_content"
            label="版面内容"
            min-width="180"
            show-overflow-tooltip
          />
          <el-table-column label="机种号" min-width="220"
            ><template #default="{ row }">{{
              row.machine_models?.join('；') || '-'
            }}</template></el-table-column
          >
          <el-table-column prop="location" label="位置" width="120" />
          <TableActionColumn
            :actions="frameActions"
            width="80"
            display="text"
            @action="handleFrameAction"
          />
        </el-table>
        <pagination
          v-show="framePage.total > 0"
          v-model:page="framePage.pageNum"
          v-model:limit="framePage.pageSize"
          :total="framePage.total"
          @pagination="load"
        />
      </template>

      <template v-else>
        <div class="toolbar">
          <el-button type="primary" v-hasPermi="['engineering:resource:edit']" @click="openDie()"
            >新增刀模</el-button
          >
          <el-button v-hasPermi="['engineering:die:import']" @click="downloadDieTemplate"
            >下载导入模板</el-button
          >
          <el-upload
            v-hasPermi="['engineering:die:import']"
            :show-file-list="false"
            accept=".xlsx,.xls"
            :before-upload="onDieFile"
            style="display: inline-block; margin-left: 12px"
          >
            <el-button type="warning" :loading="dieImporting">导入刀模</el-button>
          </el-upload>
          <el-upload
            v-hasPermi="['engineering:die:import']"
            :show-file-list="false"
            accept=".xlsx,.xls"
            :before-upload="previewRegister"
          >
            <el-button type="warning" :loading="dieImporting">存放登记表导入</el-button>
          </el-upload>
          <el-button
            v-hasPermi="['engineering:die-resource:view']"
            :loading="dieExporting"
            @click="exportDies"
            >导出台账</el-button
          >
          <span class="muted">支持 Excel 批量导入，按刀模编号自动新增/更新</span>
        </div>
        <el-table :data="dies" v-loading="loading" border>
          <el-table-column prop="die_no" label="刀模编号" width="130" />
          <el-table-column prop="die_name" label="名称" min-width="150" />
          <el-table-column type="expand"
            ><template #default="{ row }">
              <div class="die-set-detail">
                <p>
                  用途：{{ row.purpose || '—' }}　规格：{{ row.specification || '—' }}　版本：{{
                    row.version || '—'
                  }}
                </p>
                <p>详情：{{ row.detail || '—' }}　备注：{{ row.remark || '—' }}</p>
                <p v-if="!row.members?.length" class="muted">
                  套内清单待完善；数量核对不代表所有项目已齐套。
                </p>
                <div class="die-project-summary">
                  <span v-for="project in projectMemberSummary(row.members)" :key="project.name"
                    >{{ project.name }}：清单可用 {{ project.available }}/{{
                      project.total
                    }}
                    把</span
                  >
                </div>
                <el-table v-if="row.members?.length" :data="row.members" size="small" border>
                  <el-table-column prop="name" label="套内名称" /><el-table-column
                    prop="quantity"
                    label="把数"
                    width="80"
                  /><el-table-column prop="processName" label="对应项目" /><el-table-column
                    prop="drawingNo"
                    label="图纸编号"
                  />
                  <el-table-column label="状态"
                    ><template #default="{ row: member }"
                      ><el-tag :type="DieMemberStatusEnum.getTagProps(member.status).type">{{
                        DieMemberStatusEnum.getLabel(member.status)
                      }}</el-tag></template
                    ></el-table-column
                  ><el-table-column prop="remark" label="说明" />
                </el-table>
              </div> </template
          ></el-table-column>
          <el-table-column label="机种号" min-width="220"
            ><template #default="{ row }">{{
              row.machine_models?.join('；') || '-'
            }}</template></el-table-column
          >
          <el-table-column label="有效" width="96"
            ><template #default="{ row }"
              ><el-tooltip
                v-if="!row.is_effective"
                content="机种未关联已建档产品，不是有效刀模，不能领用"
                placement="top"
                ><el-tag type="warning">待关联</el-tag></el-tooltip
              ><el-tag v-else type="success">有效</el-tag></template
            ></el-table-column
          >
          <el-table-column label="套装 / 数量" min-width="170"
            ><template #default="{ row }"
              ><strong>{{ row.set_label || '—' }}</strong>
              <div>{{ dieSetText(row) }}</div></template
            ></el-table-column
          >
          <el-table-column label="套内情况" min-width="180"
            ><template #default="{ row }">
              <el-tag v-if="memberCounts(row.members).missing" type="danger"
                >缺件 {{ memberCounts(row.members).missing }} 把</el-tag
              >
              <el-tag v-if="memberCounts(row.members).maintenance" type="warning"
                >维修 {{ memberCounts(row.members).maintenance }} 把</el-tag
              >
              <span v-if="!row.members?.length" class="muted">清单待完善</span>
              <span v-else class="muted"
                >清单 {{ memberCounts(row.members).recorded }}/{{ row.quantity ?? '待填' }} 把</span
              >
              <div v-if="row.quantity != null">
                在库
                {{
                  Math.max(
                    0,
                    row.quantity -
                      Number(row.borrowed_piece_count || 0) -
                      memberCounts(row.members).missing
                  )
                }}
                / 在借 {{ row.borrowed_piece_count || 0 }} 把
              </div>
            </template></el-table-column
          >
          <el-table-column label="位置" min-width="180" show-overflow-tooltip
            ><template #default="{ row }">{{ dieLocationText(row) }}</template></el-table-column
          >
          <el-table-column label="状态" width="100"
            ><template #default="{ row }"
              ><el-tag :type="DieStatusEnum.getTagProps(row.status).type">{{
                DieStatusEnum.getLabel(row.status)
              }}</el-tag></template
            ></el-table-column
          >
          <el-table-column label="借用状态" width="90"
            ><template #default="{ row }"
              ><el-tag
                v-if="row.is_borrowed"
                :type="DieUsageStatusEnum.getTagProps(DieUsageStatusEnum.BORROWED.value).type"
                >{{ DieUsageStatusEnum.getLabel(DieUsageStatusEnum.BORROWED.value) }}</el-tag
              ><span v-else>-</span></template
            ></el-table-column
          >
          <el-table-column label="借用人" min-width="110"
            ><template #default="{ row }">{{
              row.is_borrowed ? row.current_borrower || '-' : '-'
            }}</template></el-table-column
          >
          <el-table-column label="预计归还" width="120"
            ><template #default="{ row }">{{
              row.is_borrowed ? row.current_due_date || '-' : '-'
            }}</template></el-table-column
          >

          <el-table-column prop="stock_in_date" label="入库日期" width="120" />

          <TableActionColumn
            :actions="dieActions"
            width="380"
            display="text"
            @action="handleDieAction"
          />
        </el-table>
        <pagination
          v-show="diePage.total > 0"
          v-model:page="diePage.pageNum"
          v-model:limit="diePage.pageSize"
          :total="diePage.total"
          @pagination="load"
        />
      </template>
    </el-card>

    <el-drawer v-model="drawingVisible" title="刀模图纸" direction="btt" size="60%">
      <div class="usage-head">
        <span class="muted">{{ drawingDie?.die_no }} {{ drawingDie?.die_name }}</span>
        <el-upload
          v-hasPermi="['engineering:die-resource:edit']"
          :show-file-list="false"
          :http-request="uploadDrawing"
        >
          <el-button type="primary" size="small" :loading="drawingUploading">上传图纸</el-button>
        </el-upload>
      </div>
      <el-table :data="drawingRows" border v-loading="drawingLoading">
        <el-table-column prop="fileName" label="文件" min-width="320" show-overflow-tooltip />
        <el-table-column label="大小" width="110"
          ><template #default="{ row }">{{ fileSizeText(row.fileSize) }}</template></el-table-column
        >
        <el-table-column prop="createBy" label="上传人" width="110" />
        <el-table-column prop="createTime" label="上传时间" width="170" />
        <el-table-column label="操作" width="220"
          ><template #default="{ row }">
            <el-button v-if="row.preview" link type="primary" @click="previewDrawing(row)"
              >预览</el-button
            >
            <el-button link type="primary" @click="downloadDrawing(row)">{{
              row.pair ? '下载原图' : '下载'
            }}</el-button>
            <el-button
              v-hasPermi="['engineering:die-resource:edit']"
              link
              type="danger"
              @click="removeDrawing(row)"
              >删除</el-button
            >
          </template></el-table-column
        >
      </el-table>
      <p v-if="!drawingLoading && !drawingRows.length" class="muted">
        还没有图纸；支持图片、PDF、DWG 等，单个文件不超过 10MB。
      </p>
    </el-drawer>

    <el-drawer v-model="usageVisible" title="刀模使用记录" size="720px">
      <div class="usage-head">
        <span class="muted">{{ usageDie?.die_no }} {{ usageDie?.die_name }}</span>
        <el-button
          v-if="usageDie?.status === DieStatusEnum.AVAILABLE.value"
          type="primary"
          size="small"
          v-hasPermi="['engineering:resource:maintain']"
          @click="openBorrow(usageDie)"
          >领用</el-button
        >
      </div>
      <el-checkbox v-model="onlyOverdue">仅看逾期</el-checkbox>
      <el-table :data="filteredUsages" border v-loading="usageLoading">
        <el-table-column label="状态" width="90"
          ><template #default="{ row }"
            ><el-tag :type="DieUsageStatusEnum.getTagProps(row.status).type">{{
              DieUsageStatusEnum.getLabel(row.status)
            }}</el-tag
            ><el-tag v-if="isOverdue(row)" type="danger">逾期</el-tag></template
          ></el-table-column
        >
        <el-table-column prop="borrower" label="领用人" width="100" />
        <el-table-column prop="borrow_time" label="领用时间" width="160" />
        <el-table-column prop="due_date" label="预计归还" width="110" />
        <el-table-column prop="return_time" label="归还时间" width="160" />
        <el-table-column label="领用数量" width="140"
          ><template #default="{ row }"
            >{{ row.management_mode === DieManagementModeEnum.SET.value ? '1套 · ' : ''
            }}{{ row.quantity }}把</template
          ></el-table-column
        >
        <el-table-column prop="returned_quantity" label="已还(把)" width="90" />
        <el-table-column prop="outstanding_quantity" label="待还(把)" width="90" />
        <el-table-column type="expand"
          ><template #default="{ row }"
            ><el-table :data="row.returns || []" size="small"
              ><el-table-column prop="quantity" label="本次实还" /><el-table-column
                prop="operator"
                label="登记人" /><el-table-column prop="return_time" label="时间" /><el-table-column
                prop="remark"
                label="说明" /></el-table></template
        ></el-table-column>
        <el-table-column prop="order_no" label="工单/机台" min-width="120" />
        <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip />
        <el-table-column label="操作" width="90"
          ><template #default="{ row }"
            ><el-button
              v-if="row.status === DieUsageStatusEnum.BORROWED.value"
              link
              type="primary"
              v-hasPermi="['engineering:resource:maintain']"
              @click="doReturn(row)"
              >归还</el-button
            ></template
          ></el-table-column
        >
      </el-table>
    </el-drawer>

    <el-dialog v-model="returnVisible" title="归还核数" width="560px" append-to-body>
      <p>
        本笔领用 {{ returnRow?.quantity }} 把，已还 {{ returnRow?.returned_quantity || 0 }} 把，待还
        {{ returnMaximum }} 把。
      </p>
      <el-form label-width="110px"
        ><el-form-item label="本次实还把数" required
          ><el-input-number
            v-model="returnForm.quantity"
            :min="1"
            :max="returnMaximum"
            :precision="0" /></el-form-item
        ><el-form-item label="说明"
          ><el-input
            v-model="returnForm.remark"
            type="textarea"
            maxlength="500"
            placeholder="缺件原因或归还说明；未还完仍保留在借" /></el-form-item
      ></el-form>
      <template #footer
        ><el-button @click="returnVisible = false">取消</el-button
        ><el-button type="primary" :loading="returnSaving" @click="saveReturn"
          >登记归还</el-button
        ></template
      >
    </el-dialog>
    <el-dialog
      v-model="dieVisible"
      :title="dieForm.dieId ? '编辑刀模' : '新增刀模'"
      width="min(1120px, 94vw)"
    >
      <el-form :model="dieForm" label-width="90px"
        ><el-form-item label="关联产品" required
          ><el-select
            v-model="dieForm.machineModels"
            multiple
            filterable
            remote
            :remote-method="searchProducts"
            :loading="productsLoading"
            placeholder="搜索并选择已建档产品（机种号）"
            style="width: 100%"
            ><el-option
              v-for="p in products.filter((p) => p.machineModel)"
              :key="p.machineModel"
              :value="p.machineModel"
              :label="`${p.machineModel}  ${p.productCode || ''}`"
          /></el-select>
          <div class="muted">
            机种与产品一对一：未建档的机种不出现在这里，请先到产品档案建产品，再回来关联。
          </div></el-form-item
        ><el-form-item label="刀模编号" required
          ><el-input
            v-model="dieForm.dieNo"
            readonly
            placeholder="自动生成 DM-000001" /></el-form-item
        ><el-form-item label="名称" required><el-input v-model="dieForm.dieName" /></el-form-item
        ><el-form-item label="用途"><el-input v-model="dieForm.purpose" /></el-form-item
        ><el-form-item label="规格"
          ><el-input v-model="dieForm.specification" type="textarea" /></el-form-item
        ><el-form-item label="版本"><el-input v-model="dieForm.version" /></el-form-item
        ><el-form-item label="位置" :required="dieLocationRequired"
          ><DieLocationSelect v-model="dieForm.locationId" v-model:slotNo="dieForm.slotNo" />
          <div class="muted">
            仅可选刀模仓 WH-DIE 的启用末级格；小格号 1-99
            可留空（空=整个大格）。已报废/已重做刀模可不填。
          </div></el-form-item
        ><el-form-item label="刀模详情"
          ><el-input v-model="dieForm.detail" type="textarea" maxlength="500" /></el-form-item
        ><el-form-item label="备注"
          ><el-input v-model="dieForm.remark" type="textarea" maxlength="500" /></el-form-item
        ><el-form-item label="刀模图纸">
          <div v-if="!canUploadDieFile" class="muted">
            上传图纸需要「工程资源编辑」和「刀模图纸编辑」两项权限。
          </div>
          <div v-else class="die-file-area">
            <el-upload
              :show-file-list="false"
              :http-request="uploadDieFile"
              :before-upload="beforeDieFileUpload"
              multiple
              accept=".emf,.pdf,.dwg,.png,.jpg,.jpeg"
            >
              <el-button size="small" type="primary" :loading="dieFileUploading"
                >选择文件</el-button
              >
            </el-upload>
            <ul v-if="diePendingFiles.length" class="die-file-list">
              <li v-for="file in diePendingFiles" :key="file.uid">
                <div class="die-file-row">
                  <span class="die-file-name">{{ file.name }}</span>
                  <span class="muted">{{ dieFileStatusText(file) }}</span>
                  <el-button
                    v-if="file.status === 'error'"
                    link
                    type="primary"
                    @click="retryDieFile(file)"
                    >重试</el-button
                  >
                  <el-button link type="danger" @click="removeDieFile(file)">移除</el-button>
                </div>
                <img
                  v-if="file.previewUrl"
                  :src="file.previewUrl"
                  class="die-preview-img"
                  alt=""
                  title="点击看大图"
                  @click="openDieThumb(file.previewUrl)"
                />
                <div v-else class="die-preview-empty">{{ dieFileExtLabel(file.name) }} 文件</div>
              </li>
            </ul>
            <div class="muted">
              支持 EMF、PDF、DWG、PNG、JPG，单个不超过 10MB；选完立即上传，保存时关联到刀模。
            </div>
            <div v-if="dieExistingRows.length" class="die-thumb-group">
              <div class="muted">已有图纸（点图看大图，在列表「图纸」中管理）：</div>
              <div v-for="row in dieExistingRows" :key="row.key" class="die-existing-item">
                <div class="die-existing-name" :title="row.name">{{ row.name }}</div>
                <img
                  v-if="dieThumbUrls[row.id]"
                  :src="dieThumbUrls[row.id]"
                  class="die-preview-img"
                  alt=""
                  title="点击看大图"
                  @click="openDieThumb(dieThumbUrls[row.id])"
                />
                <div v-else class="die-preview-empty">{{ dieFileExtLabel(row.name) }} 文件</div>
              </div>
            </div>
          </div></el-form-item
        ></el-form
      >
      <template #footer
        ><el-button @click="dieVisible = false">取消</el-button
        ><el-button type="primary" @click="saveDie">保存</el-button></template
      >
    </el-dialog>

    <el-dialog v-model="linkVisible" title="关联产品（机种号）" width="640px">
      <el-alert
        type="info"
        :closable="false"
        title="只有关联已建档产品的刀模才是有效刀模；待关联刀模不能领用。关联与解除都会写入维护履历。"
      />
      <div class="toolbar" style="margin: 12px 0">
        <el-select
          v-model="linkSelected"
          multiple
          filterable
          remote
          :remote-method="searchProducts"
          :loading="productsLoading"
          placeholder="搜索已建档产品（机种号，至少 2 个字）"
          style="width: 380px"
          ><el-option
            v-for="p in products.filter((p) => p.machineModel)"
            :key="p.productId"
            :value="p.productId"
            :label="`${p.machineModel}  ${p.productCode || ''}`"
        /></el-select>
        <el-button type="primary" :loading="linkSaving" @click="saveLink">关联</el-button>
      </div>
      <el-table :data="linkRows" border max-height="320">
        <el-table-column label="机种号" width="140"
          ><template #default="{ row }">{{ row.machine_model || '-' }}</template></el-table-column
        >
        <el-table-column label="产品" min-width="240"
          ><template #default="{ row }">{{
            row.product_code ? `${row.product_code} ${row.product_name || ''}` : '未建档（待关联）'
          }}</template></el-table-column
        >
        <el-table-column label="状态" width="96"
          ><template #default="{ row }"
            ><el-tag v-if="row.product_id" type="success">已关联</el-tag
            ><el-tag v-else type="warning">待关联</el-tag></template
          ></el-table-column
        >
        <el-table-column label="操作" width="90"
          ><template #default="{ row }"
            ><el-button v-if="row.product_id" link type="danger" @click="unlinkProduct(row)"
              >解除</el-button
            ><span v-else>-</span></template
          ></el-table-column
        >
      </el-table>
      <template #footer><el-button @click="linkVisible = false">关闭</el-button></template>
    </el-dialog>

    <el-dialog v-model="actionVisible" title="刀模维护" width="520px"
      ><el-form label-width="90px"
        ><el-form-item label="动作"
          ><el-select v-model="actionForm.actionType"
            ><el-option
              v-for="a in DieActionEnum.items"
              :key="a.value"
              :value="a.value"
              :label="a.label" /></el-select></el-form-item
        ><el-form-item
          v-if="actionForm.actionType === DieActionEnum.REMAKE.value"
          label="新刀模编号"
          required
          ><el-input model-value="自动生成下一个DM编号" readonly /></el-form-item
        ><el-form-item label="说明"
          ><el-input v-model="actionForm.description" type="textarea" /></el-form-item></el-form
      ><template #footer
        ><el-button @click="actionVisible = false">取消</el-button
        ><el-button type="primary" :loading="actionSaving" @click="saveAction"
          >确认</el-button
        ></template
      ></el-dialog
    >
    <el-dialog v-model="importVisible" :title="importTitle" width="560px">
      <template v-if="importResult?.groups != null">
        <el-alert
          :title="`${registerPreview ? '预演' : '导入完成'}：${importResult.total}行，${importResult.groups}组刀模，${importResult.relations}条关联，错误${importResult.errors?.length || 0}条，跳过${importResult.skipped?.length || 0}行`"
          :type="importResult.failed ? 'warning' : 'success'"
          :closable="false"
        />
        <el-table
          :data="registerIssues.slice((issuePage - 1) * 50, issuePage * 50)"
          height="320"
          border
          style="margin-top: 12px"
        >
          <el-table-column prop="kind" label="类型" width="70" /><el-table-column
            prop="line"
            label="Excel行"
            width="85"
          /><el-table-column prop="machineModel" label="机种号" width="130" /><el-table-column
            prop="reason"
            label="说明"
            min-width="240"
          />
        </el-table>
        <pagination
          v-if="registerIssues.length"
          v-model:page="issuePage"
          :limit="50"
          :total="registerIssues.length"
        />
      </template>
      <el-alert
        v-if="importResult && importResult.groups == null"
        :type="importResult.failed > 0 ? 'warning' : 'success'"
        :closable="false"
        show-icon
        :title="`共 ${importResult.total} 行：新增 ${importResult.inserted} / 更新 ${importResult.updated}${importResult.plates != null ? ` / 版面 ${importResult.plates}` : ''} / 失败 ${importResult.failed}`"
        style="margin-bottom: 12px"
      />
      <div v-if="importResult?.groups == null && importResult?.errors?.length">
        <p class="muted">失败明细（最多 20 条）：</p>
        <ul class="err-list">
          <li v-for="(e, i) in importResult.errors" :key="i">{{ e }}</li>
        </ul>
      </div>
      <template #footer
        ><el-button
          v-if="registerPreview && importResult?.groups > 0"
          type="warning"
          :loading="dieImporting"
          @click="confirmRegisterImport"
          >确认导入明确组</el-button
        ><el-button type="primary" @click="importVisible = false">关闭</el-button></template
      >
    </el-dialog>

    <el-dialog v-model="historyVisible" title="维护履历" width="760px"
      ><el-table :data="history" border
        ><el-table-column prop="operate_time" label="时间" width="170" /><el-table-column
          label="动作"
          width="100"
          ><template #default="{ row }">{{
            maintenanceActionLabel(row.action_type)
          }}</template></el-table-column
        ><el-table-column label="原状态" width="100"
          ><template #default="{ row }">{{
            resourceStatusLabel(row.before_status)
          }}</template></el-table-column
        ><el-table-column label="新状态" width="100"
          ><template #default="{ row }">{{
            resourceStatusLabel(row.after_status)
          }}</template></el-table-column
        ><el-table-column prop="operator" label="操作人" width="100" /><el-table-column
          prop="description"
          label="说明"
          min-width="180" /></el-table
    ></el-dialog>
    <el-dialog v-model="borrowVisible" title="刀模领用" width="520px">
      <el-alert
        v-if="borrowDieRow && borrowDieRow.quantity == null"
        title="数量未登记：沿用现有领用规则，请核实实际数量。"
        type="warning"
        :closable="false"
      />
      <el-form label-width="90px">
        <el-form-item label="刀模"
          ><span>{{ borrowDieRow?.die_no }} {{ borrowDieRow?.die_name }}</span></el-form-item
        >
        <el-form-item label="领用人" required
          ><el-input v-model="borrowForm.borrower" placeholder="请输入领用人"
        /></el-form-item>
        <el-form-item label="领用把数"
          ><el-input-number
            v-model="borrowForm.quantity"
            :disabled="!!borrowDieRow?.management_mode"
            :min="1"
            :max="borrowMaximum"
            :precision="0"
          /><span class="muted"
            >{{
              borrowDieRow?.management_mode === DieManagementModeEnum.SET.value
                ? '整套领用，共'
                : '刀模数量：'
            }}{{ borrowDieRow?.quantity ?? '未登记' }}把</span
          ></el-form-item
        >
        <el-form-item label="预计归还"
          ><el-date-picker
            v-model="borrowForm.dueDate"
            type="date"
            value-format="YYYY-MM-DD"
            style="width: 100%"
        /></el-form-item>
        <el-form-item label="工单/机台"
          ><el-input v-model="borrowForm.orderNo" placeholder="可选，如 MO-... / 3#冲床"
        /></el-form-item>
        <el-form-item label="备注"
          ><el-input v-model="borrowForm.remark" type="textarea"
        /></el-form-item>
      </el-form>
      <template #footer
        ><el-button @click="borrowVisible = false">取消</el-button
        ><el-button type="primary" :loading="borrowSaving" @click="saveBorrow"
          >确认领用</el-button
        ></template
      >
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import dayjs from 'dayjs'
import { ElMessage, ElMessageBox } from 'element-plus'
import { download } from '@/utils/format'
import { engineeringResourceApi as api } from '@/api/engineering/resource'
import DieLocationSelect from '@/components/DieLocationSelect.vue'
import { slotLabel } from '@/utils/inventorySlot'
import { searchProduct } from '@/api/product'
import { attachmentApi } from '@/api/system/attachment'
import { attachmentRefApi } from '@/api/system/attachmentRef'
import request from '@/utils/request'
import { hasPermi } from '@/directives'
import {
  DieActionEnum,
  DieManagementModeEnum,
  DieMemberStatusEnum,
  DieStatusEnum,
  DieUsageStatusEnum,
  DieUsageActionEnum,
  ScreenFrameStatusEnum,
} from '@/enums/engineering/resource'
import type { TableAction } from '@/components/common-ui/TableActionColumn/types'
import { buildDieDrawingRows, type DieDrawingRow } from './drawingRows'
import DieSetEditor from './components/DieSetEditor.vue'
import { dieSetText, memberCounts, projectMemberSummary } from './dieSet'

defineOptions({ name: 'EngineeringResource' })
const route = useRoute()
const tab = computed(() =>
  route.name === 'DieLedger' || route.name === 'EngineeringDieResource' ? 'DIE' : 'SCREEN'
)
const keyword = ref(''),
  loading = ref(false),
  frames = ref<any[]>([]),
  dies = ref<any[]>([]),
  products = ref<any[]>([])
const productsLoading = ref(false)
const productSearchCache = new Map<string, any[]>()
let productSearchSeq = 0
const dieVisible = ref(false),
  actionVisible = ref(false),
  historyVisible = ref(false)
const setCondition = ref('')
const dieStatus = ref(''),
  onlyBorrowed = ref(false),
  dieExporting = ref(false)
const usageVisible = ref(false),
  usages = ref<any[]>([]),
  usageDie = ref<any>(null),
  usageLoading = ref(false)
const onlyOverdue = ref(false),
  today = ref(dayjs().format('YYYY-MM-DD')),
  actionSaving = ref(false)
let dateClock: ReturnType<typeof setInterval> | undefined
function isUnreturned(row: any) {
  return row.status === DieUsageStatusEnum.BORROWED.value && !row.return_time
}
function isOverdue(row: any) {
  return isUnreturned(row) && !!row.due_date && String(row.due_date).slice(0, 10) < today.value
}
const filteredUsages = computed(() =>
  onlyOverdue.value ? usages.value.filter(isOverdue) : usages.value
)
function maintenanceActionLabel(value: string) {
  return DieUsageActionEnum.getItem(value)?.label || DieActionEnum.getItem(value)?.label || value
}
function resourceStatusLabel(value: string) {
  return DieStatusEnum.getItem(value)?.label || ScreenFrameStatusEnum.getItem(value)?.label || value
}

const borrowVisible = ref(false),
  borrowSaving = ref(false),
  borrowDieRow = ref<any>(null),
  borrowForm = reactive<any>({ borrower: '', quantity: 1, dueDate: '', orderNo: '', remark: '' })
const borrowMaximum = computed(() =>
  borrowDieRow.value?.quantity == null ? 99 : Math.max(1, Number(borrowDieRow.value.quantity))
)
const drawingVisible = ref(false),
  drawings = ref<any[]>([]),
  drawingDie = ref<any>(null),
  drawingLoading = ref(false),
  drawingUploading = ref(false)
const drawingRows = computed(() => buildDieDrawingRows(drawings.value))
const dieForm = reactive<any>({ machineModels: [] }),
  dieEffective = ref(''),
  linkVisible = ref(false),
  linkDie = ref<any>(null),
  linkRows = ref<any[]>([]),
  linkSelected = ref<number[]>([]),
  linkSaving = ref(false)
const dieLocationRequired = computed(() => !isRetiredDieStatus(dieForm.status))
function isRetiredDieStatus(status?: string) {
  return status === DieStatusEnum.SCRAPPED.value || status === DieStatusEnum.REPLACED.value
}
function dieLocationText(row: any) {
  const name = row?.location_name
  if (name) return slotLabel(name, row?.slot_no)
  return row?.location || '-'
}
/** 刀模图纸（dev-20261211-024）：选完即预上传（临时附件），保存建单后按 die_id 关联。 */
interface DiePendingFile {
  uid: number
  name: string
  raw: File
  requestKey: string
  attachmentId: number | null
  progress: number
  status: 'uploading' | 'done' | 'error'
  error?: string
  /** 缩略图地址：位图用本地 objectURL，EMF 用服务端转出的 PNG。 */
  previewUrl?: string
}
const DIE_DRAWING_EXTENSIONS = ['emf', 'pdf', 'dwg', 'png', 'jpg', 'jpeg']
const diePendingFiles = ref<DiePendingFile[]>([])
const dieExistingFiles = ref<any[]>([])
const dieFileUploading = ref(false)
/** 已有图纸缩略图（attachmentId → objectURL）。 */
const dieThumbUrls = reactive<Record<number, string>>({})
const dieThumbLoading = new Set<number>()
const DIE_PREVIEW_IMAGE_EXTENSIONS = ['png', 'jpg', 'jpeg', 'webp', 'gif', 'bmp']
/** 已有图纸按 drawing_no 合成一行：优先取 PRINT 预览，没有则用原图（服务端会转 EMF）。 */
const dieExistingRows = computed(() => {
  const groups = new Map<string, any[]>()
  const order: string[] = []
  for (const file of dieExistingFiles.value) {
    const key = String(file.drawingNo || `att:${file.id}`)
    if (!groups.has(key)) {
      groups.set(key, [])
      order.push(key)
    }
    groups.get(key)?.push(file)
  }
  return order.map((key) => {
    const group = groups.get(key) as any[]
    const primary = group.find((file) => file.fileRole === 'PRINT') || group[0]
    return { key, id: primary.id as number, name: primary.fileName || `附件${primary.id}` }
  })
})
/** 取附件缩略图：EMF 由后端现场转 PNG；PDF/DWG 返回空体，前端显示占位。 */
async function fetchDieThumb(attachmentId: number): Promise<Blob | null> {
  try {
    const blob = (await request.get(`/system/attachment/preview-image/${attachmentId}`, {
      responseType: 'blob',
    })) as unknown as Blob
    if (!(blob instanceof Blob) || !blob.size || !blob.type.startsWith('image/')) return null
    return blob
  } catch {
    return null
  }
}
async function loadDieExistingThumb(attachmentId: number) {
  if (!attachmentId || dieThumbUrls[attachmentId] || dieThumbLoading.has(attachmentId)) return
  dieThumbLoading.add(attachmentId)
  try {
    const blob = await fetchDieThumb(attachmentId)
    if (blob) dieThumbUrls[attachmentId] = URL.createObjectURL(blob)
  } finally {
    dieThumbLoading.delete(attachmentId)
  }
}
function releaseDieThumb(url?: string) {
  if (url && url.startsWith('blob:')) URL.revokeObjectURL(url)
}
function dieFileExtLabel(name: string) {
  const ext = dieFileExtension(name)
  return ext ? ext.toUpperCase().slice(0, 4) : '文件'
}
/** 点图在新标签页看原尺寸（blob 地址当前页有效期内可打开）。 */
function openDieThumb(url?: string) {
  if (url) window.open(url, '_blank')
}
const canUploadDieFile = computed(
  () => hasPermi('engineering:resource:edit') && hasPermi('engineering:die-resource:edit')
)
function dieFileExtension(name: string) {
  const dot = name.lastIndexOf('.')
  return dot < 0 ? '' : name.slice(dot + 1).toLowerCase()
}
function dieFileRequestKey() {
  return `die-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}`
}
function dieFileStatusText(file: DiePendingFile) {
  if (file.status === 'done') return '已上传'
  if (file.status === 'error') return file.error || '上传失败'
  return `上传中 ${file.progress}%`
}
function syncDieFileUploading() {
  dieFileUploading.value = diePendingFiles.value.some((f) => f.status === 'uploading')
}
function beforeDieFileUpload(file: File) {
  if (!canUploadDieFile.value) return false
  if (file.size > 10 * 1024 * 1024) {
    ElMessage.warning('单个文件不能超过 10MB')
    return false
  }
  if (!DIE_DRAWING_EXTENSIONS.includes(dieFileExtension(file.name))) {
    ElMessage.warning('刀模图纸仅支持 EMF、PDF、DWG、PNG、JPG 格式')
    return false
  }
  const previewUrl = DIE_PREVIEW_IMAGE_EXTENSIONS.includes(dieFileExtension(file.name))
    ? URL.createObjectURL(file)
    : undefined
  diePendingFiles.value.push({
    uid: (file as any).uid ?? Date.now(),
    name: file.name,
    raw: file,
    requestKey: dieFileRequestKey(),
    attachmentId: null,
    progress: 0,
    status: 'uploading',
    previewUrl,
  })
  syncDieFileUploading()
  return true
}
async function startDieFileUpload(item: DiePendingFile) {
  item.status = 'uploading'
  item.error = undefined
  item.progress = 0
  syncDieFileUploading()
  try {
    // 同一 requestKey 重传幂等：重试不会在服务端留下第二份临时文件。
    const res: any = await attachmentRefApi.tempUpload(
      item.raw,
      item.requestKey,
      (percent) => {
        item.progress = percent
      },
      { category: 'DIE_DRAWING' }
    )
    const attachmentId = Number(res?.data)
    if (!attachmentId) throw new Error(res?.msg || '上传失败')
    item.attachmentId = attachmentId
    item.status = 'done'
    item.progress = 100
    if (!item.previewUrl) {
      const blob = await fetchDieThumb(attachmentId)
      if (blob) item.previewUrl = URL.createObjectURL(blob)
    }
  } catch (e: any) {
    item.status = 'error'
    item.error = e?.message || '上传失败'
  } finally {
    syncDieFileUploading()
  }
}
async function uploadDieFile(options: any) {
  const raw = options.file as File
  const item =
    diePendingFiles.value.find((f) => f.uid === (raw as any).uid) ||
    diePendingFiles.value[diePendingFiles.value.length - 1]
  if (item) await startDieFileUpload(item)
}
function retryDieFile(item: DiePendingFile) {
  void startDieFileUpload(item)
}
function removeDieFile(item: DiePendingFile) {
  releaseDieThumb(item.previewUrl)
  diePendingFiles.value = diePendingFiles.value.filter((f) => f !== item)
  syncDieFileUploading()
}
const actionForm = reactive<any>({
  actionType: DieActionEnum.REPAIR.value,
  description: '',
  newDieNo: '',
})
const history = ref<any[]>([]),
  actionDieId = ref(0)
const frameActions: TableAction<any>[] = [
  { key: 'history', label: '履历', permission: 'engineering:screen-resource:view' },
]
const dieActions: TableAction<any>[] = [
  { key: 'edit', label: '编辑', permission: 'engineering:resource:edit' },
  {
    key: 'maintain',
    label: '维护',
    type: 'warning',
    permission: 'engineering:resource:maintain',
    visible: ({ row }) =>
      row.status !== DieStatusEnum.SCRAPPED.value && row.status !== DieStatusEnum.REPLACED.value,
  },
  { key: 'link', label: '关联产品', permission: 'engineering:resource:edit' },
  { key: 'usage', label: '使用记录' },
  { key: 'drawing', label: '图纸' },
  {
    key: 'borrow',
    label: '领用',
    permission: 'engineering:resource:maintain',
    // 待关联刀模不是有效刀模，后端也会拒绝领用（dev-20261205-022）
    visible: ({ row }) => row.status === DieStatusEnum.AVAILABLE.value && Boolean(row.is_effective),
  },
  { key: 'history', label: '履历' },
]
/** 刀模导入（2026-09-21）：模板下载 + Excel 上传 + 结果回执 */
const importVisible = ref(false),
  dieImporting = ref(false),
  importResult = ref<any>(null),
  importTitle = ref('导入结果')
async function downloadDieTemplate() {
  try {
    const res: any = await api.dieImportTemplate()
    download(res.data, '刀模导入模板.xlsx')
  } catch (e: any) {
    ElMessage.error(e?.message || '模板下载失败')
  }
}
async function exportDies() {
  dieExporting.value = true
  try {
    const res: any = await api.exportDies({
      keyword: keyword.value || undefined,
      status: dieStatus.value || undefined,
      onlyBorrowed: onlyBorrowed.value,
      setCondition: setCondition.value || undefined,
      effective: effectiveParam(),
    })
    download(res.data, `刀模台账_${new Date().toISOString().slice(0, 10)}.xlsx`)
  } catch (e: any) {
    ElMessage.error(e?.message || '导出失败')
  } finally {
    dieExporting.value = false
  }
}
async function onDieFile(file: File) {
  dieImporting.value = true
  try {
    const res: any = await api.importDies(file)
    registerPreview.value = false
    importResult.value = res?.data || null
    importTitle.value = '刀模导入结果'
    importVisible.value = true
    if (importResult.value?.failed > 0)
      ElMessage.warning(
        `导入完成：新增 ${importResult.value.inserted}，更新 ${importResult.value.updated}，失败 ${importResult.value.failed}`
      )
    else
      ElMessage.success(
        `导入完成：新增 ${importResult.value?.inserted || 0}，更新 ${importResult.value?.updated || 0}`
      )
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '导入失败')
  } finally {
    dieImporting.value = false
  }
  return false
}
const registerPreview = ref(false),
  registerFile = ref<File | null>(null),
  issuePage = ref(1)
const registerIssues = computed(() => [
  ...(importResult.value?.errors || []).map((x: any) => ({ ...x, kind: '错误' })),
  ...(importResult.value?.warnings || []).map((x: any) => ({ ...x, kind: '告警' })),
  ...(importResult.value?.skipped || []).map((x: any) => ({ ...x, kind: '跳过' })),
])
async function previewRegister(file: File) {
  dieImporting.value = true
  try {
    const res: any = await api.importDieRegister(file, true)
    registerFile.value = file
    registerPreview.value = true
    issuePage.value = 1
    importResult.value = res?.data
    importTitle.value = '存放登记表预演'
    importVisible.value = true
  } catch (e: any) {
    ElMessage.error(e?.message || '预演失败')
  } finally {
    dieImporting.value = false
  }
  return false
}
async function confirmRegisterImport() {
  if (!registerFile.value) return
  dieImporting.value = true
  try {
    const res: any = await api.importDieRegister(registerFile.value, false)
    importResult.value = res?.data
    registerPreview.value = false
    importTitle.value = '存放登记表导入结果'
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '导入失败')
  } finally {
    dieImporting.value = false
  }
}
function dataOf(r: any) {
  return r?.data ?? r ?? []
}
function refs(s?: string) {
  return (s || '')
    .split('||')
    .filter(Boolean)
    .map((x) => {
      const [id, ...rest] = x.split(':')
      return { product_id: Number(id), product_code_name: rest.join(':') }
    })
}
function refText(s?: string) {
  return (
    refs(s)
      .map((x) => x.product_code_name)
      .join('；') || '-'
  )
}
/** 分页（2026-09-21 性能改造）：老台账导入后网框 7,291 / 刀模 12,134，全表返 2.8~4.8MB 太慢 */
const framePage = reactive({ pageNum: 1, pageSize: 20, total: 0 })
const diePage = reactive({ pageNum: 1, pageSize: 20, total: 0 })
/** 网版管理搜索表单（2026-10-09：编号/型号/目数/状态/位置/当前版面/版面内容/关联产品） */
const frameQuery = reactive({
  frameNo: '',
  frameType: '',
  mesh: '',
  location: '',
  plateNo: '',
  content: '',
  productKeyword: '',
  status: '',
})
async function load() {
  loading.value = true
  try {
    if (tab.value === 'SCREEN') {
      const r: any = await api.frames({
        frameNo: frameQuery.frameNo || undefined,
        frameType: frameQuery.frameType || undefined,
        mesh: frameQuery.mesh || undefined,
        location: frameQuery.location || undefined,
        plateNo: frameQuery.plateNo || undefined,
        content: frameQuery.content || undefined,
        productKeyword: frameQuery.productKeyword || undefined,
        status: frameQuery.status || undefined,
        pageNum: framePage.pageNum,
        pageSize: framePage.pageSize,
      })
      frames.value = r?.data?.records || []
      framePage.total = r?.data?.total || 0
    } else {
      const r: any = await api.dies({
        keyword: keyword.value || undefined,
        status: dieStatus.value || undefined,
        onlyBorrowed: onlyBorrowed.value,
        setCondition: setCondition.value || undefined,
        effective: effectiveParam(),
        pageNum: diePage.pageNum,
        pageSize: diePage.pageSize,
      })
      dies.value = r?.data?.records || []
      diePage.total = r?.data?.total || 0
    }
  } finally {
    loading.value = false
  }
}
/** 搜索/切 tab 回到第一页 */
function search() {
  if (tab.value === 'SCREEN') framePage.pageNum = 1
  else diePage.pageNum = 1
  load()
}
/** 网版管理搜索/重置 */
function searchFrames() {
  framePage.pageNum = 1
  load()
}
function resetFrameQuery() {
  Object.assign(frameQuery, {
    frameNo: '',
    frameType: '',
    mesh: '',
    location: '',
    plateNo: '',
    content: '',
    productKeyword: '',
    status: '',
  })
  framePage.pageNum = 1
  load()
}
function productLabel(p: any) {
  return p.productCodeName || `${p.productCode || ''} ${p.productName || ''}`.trim()
}
function normalizeProduct(p: any) {
  return {
    productId: Number(p.productId ?? p.product_id),
    productCode: p.productCode ?? p.product_code,
    productName: p.productName ?? p.product_name,
    productCodeName: p.productCodeName ?? p.product_code_name,
    machineModel: p.machineModel ?? p.machine_model,
  }
}
function mergeProducts(items: any[]) {
  const merged = new Map(products.value.map((p) => [Number(p.productId), p]))
  items
    .map(normalizeProduct)
    .filter((p) => Number.isFinite(p.productId))
    .forEach((p) => merged.set(p.productId, p))
  products.value = [...merged.values()]
}
async function searchProducts(query: string) {
  const q = query.trim()
  const seq = ++productSearchSeq
  if (q.length < 2) {
    productsLoading.value = false
    return
  }
  const cached = productSearchCache.get(q)
  if (cached) {
    productsLoading.value = false
    mergeProducts(cached)
    return
  }
  productsLoading.value = true
  try {
    const items = dataOf(await searchProduct(q, undefined, 'active'))
    productSearchCache.set(q, items)
    if (seq === productSearchSeq) mergeProducts(items)
  } finally {
    if (seq === productSearchSeq) productsLoading.value = false
  }
}
async function openDie(row?: any) {
  const linked: any[] = row ? dataOf(await api.products('DIE', row.die_id)) : []
  Object.assign(
    dieForm,
    row
      ? {
          managementMode: row.management_mode || undefined,
          quantity: row.quantity ?? undefined,
          setLabel: row.set_label || '',
          members: (row.members || []).map((member: any) => ({ ...member })),
          dieId: row.die_id,
          dieNo: row.die_no,
          dieName: row.die_name,
          purpose: row.purpose,
          specification: row.specification,
          version: row.version,
          status: row.status,
          locationId: row.location_id ?? '',
          slotNo: row.slot_no ?? null,
          detail: row.detail,
          remark: row.remark,
          machineModels: linked.map((x) => x.machine_model).filter(Boolean),
        }
      : {
          managementMode: DieManagementModeEnum.SET.value,
          quantity: undefined,
          setLabel: '',
          members: [],
          dieId: null,
          dieNo: '',
          dieName: '',
          purpose: '',
          specification: '',
          version: '',
          status: DieStatusEnum.AVAILABLE.value,
          locationId: '',
          slotNo: null,
          detail: '',
          remark: '',
          machineModels: [],
        }
  )
  for (const file of diePendingFiles.value) releaseDieThumb(file.previewUrl)
  for (const key of Object.keys(dieThumbUrls)) {
    releaseDieThumb(dieThumbUrls[Number(key)])
    delete dieThumbUrls[Number(key)]
  }
  diePendingFiles.value = []
  dieExistingFiles.value = []
  if (row) {
    try {
      dieExistingFiles.value = dataOf(await attachmentApi.list('engineering_die', row.die_id))
    } catch {
      dieExistingFiles.value = []
    }
    for (const item of dieExistingRows.value) void loadDieExistingThumb(item.id)
  }
  dieVisible.value = true
}
/** 有效筛选：''=全部，'1'=有效，'0'=待关联。 */
function effectiveParam() {
  return dieEffective.value === '' ? undefined : dieEffective.value === '1'
}
async function saveDie() {
  if (!dieForm.machineModels?.length) {
    ElMessage.warning('请先选择已建档产品（机种号）；未建档机种请先在产品档案建产品')
    return
  }
  if (diePendingFiles.value.some((f) => f.status === 'uploading')) {
    ElMessage.warning('文件正在上传，请稍候再保存')
    return
  }
  if (isRetiredDieStatus(dieForm.status) && !dieForm.locationId && dieForm.slotNo != null) {
    ElMessage.warning('请选择库位后再填写小格号')
    return
  }
  if (!isRetiredDieStatus(dieForm.status) && !dieForm.locationId) {
    ElMessage.warning('请选择存放库位（已报废或已重做刀模可不填）')
    return
  }
  if (
    dieForm.slotNo != null &&
    (!Number.isInteger(Number(dieForm.slotNo)) ||
      Number(dieForm.slotNo) < 1 ||
      Number(dieForm.slotNo) > 99)
  ) {
    ElMessage.warning('小格号须为 1-99 的整数，或留空')
    return
  }
  if (!dieForm.managementMode || !Number.isInteger(dieForm.quantity) || dieForm.quantity <= 0) {
    ElMessage.warning('请选择管理方式并填写套内总把数（正整数）')
    return
  }
  if (dieForm.managementMode === DieManagementModeEnum.SINGLE.value && dieForm.quantity !== 1) {
    ElMessage.warning('单把管理的总把数必须为1')
    return
  }
  const res: any = await api.saveDie(dieForm)
  const dieId = Number(dieForm.dieId || dataOf(res))
  const ready = diePendingFiles.value.filter((f) => f.status === 'done' && f.attachmentId)
  let failed = diePendingFiles.value.length - ready.length
  for (const file of ready) {
    try {
      await attachmentRefApi.createRef({
        attachmentId: file.attachmentId as number,
        sourceType: 'engineering_die',
        sourceId: dieId,
      })
    } catch {
      failed += 1
    }
  }
  dieForm.dieId = dieId
  if (failed > 0) {
    // 刀模已保存不回退：文件可在「图纸」抽屉重传（4A）。
    ElMessage.warning(`刀模已保存；${failed} 个文件未关联，可在「图纸」中重传`)
  } else {
    ElMessage.success(diePendingFiles.value.length ? '已保存并关联图纸' : '已保存')
  }
  if (ready.length) await warnDuplicateDieDrawings(dieId)
  dieVisible.value = false
  load()
}
/** 重复图纸只提示不阻断（3B）：按 SHA-256 判断本刀模是否已存在同内容图纸。 */
async function warnDuplicateDieDrawings(dieId: number) {
  try {
    const rows = dataOf(await attachmentRefApi.listRefs('engineering_die', dieId)) as any[]
    const counts = new Map<string, number>()
    for (const row of rows) {
      if (row?.sha256) counts.set(row.sha256, (counts.get(row.sha256) || 0) + 1)
    }
    const groups = [...counts.values()].filter((count) => count > 1).length
    if (groups) {
      ElMessage.warning(`本刀模有 ${groups} 组内容相同的图纸（按 SHA-256），请确认是否重复上传`)
    }
  } catch {
    // 重复提示是附加信息；查询失败不影响已经完成的关联。
  }
}
let actionRequest = 0
async function openAction(row: any) {
  const request = ++actionRequest
  actionVisible.value = false
  try {
    const records = dataOf(await api.dieUsages(row.die_id))
    if (request !== actionRequest) return
    const active = records.filter(isUnreturned)
    if (active.length) {
      ElMessage.warning(
        '刀模仍在借，不可维护；' +
          active
            .map(
              (usage: any) => `借用人：${usage.borrower}，预计归还：${usage.due_date || '未填写'}`
            )
            .join('；')
      )
      return
    }
    actionDieId.value = row.die_id
    Object.assign(actionForm, {
      actionType: DieActionEnum.REPAIR.value,
      description: '',
      newDieNo: '',
    })
    actionVisible.value = true
  } catch (e: any) {
    if (request === actionRequest) ElMessage.error(e?.message || '无法核实刀模借用情况，请重试')
  }
}
async function saveAction() {
  if (actionSaving.value) return
  actionSaving.value = true
  try {
    await api.dieAction(actionDieId.value, actionForm)
    ElMessage.success('维护动作已记录')
    actionVisible.value = false
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '维护失败')
  } finally {
    actionSaving.value = false
  }
}
/** 存量刀模手动关联已建档产品（dev-20261205-022）：不做自动回填，由操作员逐个关联。 */
async function openLink(row: any) {
  linkDie.value = row
  linkSelected.value = []
  linkVisible.value = true
  await refreshLinks()
}
async function refreshLinks() {
  if (!linkDie.value) return
  linkRows.value = dataOf(await api.products('DIE', linkDie.value.die_id)) as any[]
}
async function saveLink() {
  if (!linkSelected.value.length) {
    ElMessage.warning('请先选择要关联的产品')
    return
  }
  linkSaving.value = true
  try {
    await api.associateDieProducts(linkDie.value.die_id, linkSelected.value)
    ElMessage.success('已关联')
    linkSelected.value = []
    await refreshLinks()
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '关联失败')
  } finally {
    linkSaving.value = false
  }
}
async function unlinkProduct(row: any) {
  try {
    await api.unlinkDieProduct(linkDie.value.die_id, row.product_id)
    ElMessage.success('已解除关联，机种号保留为待关联')
    await refreshLinks()
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message || '解除失败')
  }
}
async function showHistory(type: string, id: number) {
  history.value = dataOf(await api.maintenance(type, id))
  historyVisible.value = true
}
function handleFrameAction(key: string, row: any) {
  if (key === 'history') void showHistory('SCREEN_FRAME', row.frame_id)
}
function handleDieAction(key: string, row: any) {
  if (key === 'edit') void openDie(row)
  if (key === 'link') void openLink(row)
  if (key === 'maintain') void openAction(row)
  if (key === 'history') void showHistory('DIE', row.die_id)
  if (key === 'usage') void showUsages(row)
  if (key === 'drawing') void showDrawings(row)
  if (key === 'borrow') openBorrow(row)
}
/** 刀模使用记录（dev-20261202-008） */
/** 刀模图纸（dev-20261202-012）：附件挂在 engineering_die 来源上，分类 DIE_DRAWING */
async function showDrawings(row: any) {
  drawingDie.value = row
  drawingVisible.value = true
  drawingLoading.value = true
  try {
    drawings.value = dataOf(await attachmentApi.list('engineering_die', row.die_id))
  } finally {
    drawingLoading.value = false
  }
}
async function uploadDrawing(options: any) {
  const file = options?.file as File
  if (!file) return
  if (file.size > 10 * 1024 * 1024) {
    ElMessage.warning('单个文件不能超过 10MB')
    return
  }
  drawingUploading.value = true
  try {
    await attachmentApi.upload(
      file,
      'engineering_die',
      drawingDie.value.die_id,
      undefined,
      undefined,
      'DIE_DRAWING'
    )
    ElMessage.success('图纸已上传')
    await showDrawings(drawingDie.value)
  } catch (e: any) {
    ElMessage.error(e?.message || '上传失败')
  } finally {
    drawingUploading.value = false
  }
}
function previewDrawing(row: DieDrawingRow) {
  if (row.preview) window.open(attachmentApi.downloadUrl(row.preview.id), '_blank')
}
function downloadDrawing(row: DieDrawingRow) {
  const file = row.original || row.preview
  if (file) window.open(attachmentApi.downloadUrl(file.id), '_blank')
}
async function removeDrawing(row: DieDrawingRow) {
  if (row.files.length > 1) {
    try {
      await ElMessageBox.confirm(
        `删除「${row.fileName}」时原图与预览会一起删除，确定删除？`,
        '删除图纸',
        { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
      )
    } catch {
      return
    }
  }
  try {
    for (const file of row.files) await attachmentApi.remove(file.id)
    ElMessage.success('已删除')
  } catch (e: any) {
    ElMessage.error(e?.message || '删除失败')
  } finally {
    await showDrawings(drawingDie.value)
  }
}
function fileSizeText(size: any) {
  const n = Number(size || 0)
  if (!n) return '-'
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  return `${(n / 1024 / 1024).toFixed(1)} MB`
}
async function showUsages(row: any) {
  today.value = dayjs().format('YYYY-MM-DD')
  if (usageDie.value?.die_id !== row.die_id) onlyOverdue.value = false
  usageDie.value = row
  usageVisible.value = true
  usageLoading.value = true
  try {
    usages.value = dataOf(await api.dieUsages(row.die_id))
  } finally {
    usageLoading.value = false
  }
}
function openBorrow(row: any) {
  borrowDieRow.value = row
  Object.assign(borrowForm, {
    borrower: '',
    quantity: row.management_mode ? row.quantity : 1,
    dueDate: '',
    orderNo: '',
    remark: '',
  })
  borrowVisible.value = true
}
async function saveBorrow() {
  if (borrowSaving.value) return
  if (!borrowForm.borrower.trim()) {
    ElMessage.warning('请输入领用人')
    return
  }
  if (!Number.isInteger(borrowForm.quantity) || borrowForm.quantity < 1) {
    ElMessage.warning('领用把数必须为正整数')
    return
  }
  if (
    borrowDieRow.value?.quantity != null &&
    borrowForm.quantity > Number(borrowDieRow.value.quantity)
  ) {
    ElMessage.warning(`领用把数不得超过刀模数量（${borrowDieRow.value.quantity}）`)
    return
  }
  borrowSaving.value = true
  try {
    await api.borrowDie(borrowDieRow.value.die_id, {
      ...borrowForm,
      borrower: borrowForm.borrower.trim(),
      dueDate: borrowForm.dueDate || undefined,
    })
    ElMessage.success('已登记领用')
    borrowVisible.value = false
    load()
    if (usageVisible.value) await showUsages(borrowDieRow.value)
  } catch (e: any) {
    ElMessage.error(e?.message || '领用失败')
  } finally {
    borrowSaving.value = false
  }
}
const returnVisible = ref(false),
  returnSaving = ref(false),
  returnRow = ref<any>(null)
const returnForm = reactive({ quantity: 1, remark: '', requestId: '' })
const returnMaximum = computed(() =>
  Number(returnRow.value?.outstanding_quantity ?? returnRow.value?.quantity ?? 0)
)
function doReturn(row: any) {
  returnRow.value = row
  Object.assign(returnForm, {
    quantity: Number(row.outstanding_quantity ?? row.quantity),
    remark: '',
    requestId: `return_${Date.now()}_${Math.random().toString(36).slice(2)}`,
  })
  returnVisible.value = true
}
async function saveReturn() {
  if (returnSaving.value) return
  if (
    !Number.isInteger(returnForm.quantity) ||
    returnForm.quantity <= 0 ||
    returnForm.quantity > returnMaximum.value
  ) {
    ElMessage.warning('本次实还把数必须为正整数，且不能超过待还把数')
    return
  }
  returnSaving.value = true
  try {
    await api.returnDie(returnRow.value.usage_id, { ...returnForm })
    ElMessage.success(
      returnForm.quantity < returnMaximum.value ? '已登记部分归还，剩余仍在借' : '已登记全部归还'
    )
    returnVisible.value = false
    await showUsages(usageDie.value)
    load()
  } catch (e: any) {
    ElMessage.error(e?.message || '归还失败')
  } finally {
    returnSaving.value = false
  }
}
watch(
  () => route.name,
  () => {
    keyword.value = ''
    framePage.pageNum = 1
    diePage.pageNum = 1
    load()
  }
)
onMounted(() => {
  void load()
  dateClock = setInterval(() => {
    today.value = dayjs().format('YYYY-MM-DD')
  }, 60_000)
})
onBeforeUnmount(() => {
  actionRequest++
  if (dateClock) clearInterval(dateClock)
})
</script>

<style scoped>
.resource-page {
  padding: 16px;
}
.header,
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
}
.toolbar {
  margin-bottom: 12px;
}
.muted {
  color: #909399;
  font-size: 12px;
  margin-left: 8px;
}
.err-list {
  max-height: 240px;
  overflow: auto;
  color: #e6a23c;
  font-size: 12px;
  line-height: 20px;
}
.die-file-area {
  width: 100%;
}
.die-file-list {
  list-style: none;
  padding: 0;
  margin: 8px 0 0;
}
.die-file-list li {
  margin-top: 10px;
}
.die-file-row {
  display: flex;
  align-items: center;
  gap: 8px;
  line-height: 26px;
}
.die-file-name {
  max-width: 320px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
/* 刀模图是 10:1 左右的长条，按整行宽度展示，避免缩进 96x72 小方块后看不清 */
.die-preview-img {
  display: block;
  width: 100%;
  max-height: 240px;
  margin-top: 4px;
  object-fit: contain;
  background: #fff;
  border: 1px solid #dcdfe6;
  border-radius: 4px;
  cursor: zoom-in;
}
.die-preview-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 56px;
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
  background: #f5f7fa;
  border: 1px dashed #dcdfe6;
  border-radius: 4px;
}
.die-thumb-group {
  margin-top: 8px;
}
.die-existing-item {
  margin-top: 10px;
}
.die-existing-name {
  margin-bottom: 4px;
  font-size: 12px;
  color: #606266;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.usage-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
</style>

<style scoped>
.die-set-detail {
  padding: 12px 24px;
  background: var(--el-fill-color-lighter);
}
.die-project-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  margin: 12px 0;
}
</style>
