<template>
  <div class="app-container film-center-page">
    <FilmPageHeader
      title="产品菲林台账"
      desc="一个产品一份印刷规范：左侧选产品，右侧看规范头卡与色版行。一色一行、一色一版；点单元格直接改，失焦保存到演示 mock。文档层（规范/色版行）与实物层（拼版/底片/晒版/网版）分离。"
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
            <div class="product-meta">
              菲林 {{ item.filmNo }} · {{ styleCount(item.id) }} 个样式行 ·
              {{ specRowCount(item.id) }} 个色版行
            </div>
          </div>
        </div>
        <p class="card-hint">演示数据：产品、规范、色版行均为本地 mock，不查询后端。</p>
      </el-card>

      <div v-if="product" class="ledger-main">
        <el-tabs v-model="activeTab" class="ledger-tabs">
          <el-tab-pane label="印刷规范 · 色版行" name="spec">
            <template v-if="spec">
              <el-card shadow="never" class="spec-head-card">
                <div class="head-top">
                  <div class="head-main">
                    <div class="head-title">{{ spec.name }}</div>
                    <div class="head-sub">
                      编号 {{ spec.no }} · 发行日期 {{ spec.issuedAt }} · 修订
                      <b>{{ spec.revision }}</b> · 第 {{ spec.pageNo }} 页 共 {{ spec.pageTotal }} 页
                    </div>
                  </div>
                  <div class="head-actions">
                    <el-tag v-if="spec.pendingRevision" type="warning" effect="plain">
                      修订中 {{ spec.pendingRevision }}
                    </el-tag>
                    <el-button size="small" @click="openSpecForm('edit')">编辑规范</el-button>
                    <el-button size="small" @click="printSpec">打印规范</el-button>
                    <el-button size="small" @click="startRevision">发起变更</el-button>
                    <el-button size="small" type="primary" @click="addSpecRow">新建色版</el-button>
                    <el-button size="small" type="success" @click="openPrintSpec">查看印刷规范</el-button>
                  </div>
                </div>
                <el-descriptions :column="5" border size="small" class="head-desc">
                  <el-descriptions-item label="名称">{{ spec.name }}</el-descriptions-item>
                  <el-descriptions-item label="编号">{{ spec.no }}</el-descriptions-item>
                  <el-descriptions-item label="发行日期">{{ spec.issuedAt }}</el-descriptions-item>
                  <el-descriptions-item label="修订">{{ spec.revision }}</el-descriptions-item>
                  <el-descriptions-item label="页次">
                    {{ spec.pageNo }}/{{ spec.pageTotal }} 页
                  </el-descriptions-item>
                </el-descriptions>
                <p class="head-note">
                  一色一行、一色一版；点色版行单元格直接改，失焦保存到演示 mock。
                  <el-tooltip
                    content="修订号只服务文档修订与变更；拼版/底片/晒版/网版属于实物层，各自维护，不随文档修订自动升版。"
                  >
                    <span class="dashed">为什么文档层和实物层分开？</span>
                  </el-tooltip>
                </p>
                <ul v-if="spec.notes.length" class="spec-notes">
                  <li v-for="(note, index) in spec.notes" :key="index">{{ index + 1 }}. {{ note }}</li>
                </ul>
              </el-card>

              <el-card shadow="never" class="plate-card">
                <template #header>
                  <div class="card-title">
                    色版行
                    <span class="muted">
                      共 {{ specRows.length }} 行（反印 {{ reverseRows.length }} · 导光
                      {{ lightGuideRows.length }}）
                    </span>
                    <span class="card-title-actions">
                      <el-button link type="primary" size="small" @click="addSpecRow">+ 新建色版</el-button>
                    </span>
                  </div>
                </template>
                <el-table
                  :data="specRows"
                  border
                  size="small"
                  row-key="id"
                  class="spec-plate-table"
                  :row-class-name="specRowClass"
                >
                  <el-table-column label="编号" width="92" align="center">
                    <template #default="{ row }">
                      <SpecCellEditor
                        :model-value="row.plateNo"
                        @save="(value) => saveSpecCell(row, 'plateNo', value)"
                      />
                      <div class="group-label">{{ groupLabel(row.group) }}</div>
                    </template>
                  </el-table-column>
                  <el-table-column label="印序" width="70" align="center">
                    <template #default="{ row }">
                      <SpecCellEditor
                        :model-value="row.printOrder"
                        numeric
                        @save="(value) => saveSpecCell(row, 'printOrder', value)"
                      />
                    </template>
                  </el-table-column>
                  <el-table-column label="色号" width="156">
                    <template #default="{ row }">
                      <SpecCellEditor
                        :model-value="row.colorNo"
                        @save="(value) => saveSpecCell(row, 'colorNo', value)"
                      />
                    </template>
                  </el-table-column>
                  <el-table-column label="油墨" min-width="118">
                    <template #default="{ row }">
                      <SpecCellEditor
                        :model-value="row.inkName"
                        @save="(value) => saveSpecCell(row, 'inkName', value)"
                      />
                    </template>
                  </el-table-column>
                  <el-table-column label="油墨放置区" width="112" align="center">
                    <template #default="{ row }">
                      <SpecCellEditor
                        :model-value="row.inkArea"
                        @save="(value) => saveSpecCell(row, 'inkArea', value)"
                      />
                    </template>
                  </el-table-column>
                  <el-table-column label="印刷位置/网版放置区" min-width="152">
                    <template #default="{ row }">
                      <SpecCellEditor
                        :model-value="row.screenArea"
                        @save="(value) => saveSpecCell(row, 'screenArea', value)"
                      />
                    </template>
                  </el-table-column>
                  <el-table-column label="工艺标记" width="212">
                    <template #default="{ row }">
                      <el-select
                        :model-value="row.marks"
                        multiple
                        collapse-tags
                        collapse-tags-tooltip
                        size="small"
                        placeholder="选择标记"
                        class="mark-select"
                        @update:model-value="(value) => saveSpecCell(row, 'marks', value as string[])"
                      >
                        <el-option
                          v-for="item in plateMarkOptions"
                          :key="item.value"
                          :label="item.label"
                          :value="item.value"
                        />
                      </el-select>
                    </template>
                  </el-table-column>
                  <el-table-column label="生效版本" width="92" align="center">
                    <template #default="{ row }">
                      <SpecCellEditor
                        :model-value="row.versionNo"
                        @save="(value) => saveSpecCell(row, 'versionNo', value)"
                      />
                    </template>
                  </el-table-column>
                  <el-table-column label="实物（底片/网版数）" width="150" align="center">
                    <template #default="{ row }">
                      <span class="physical-cell">
                        <SpecCellEditor
                          :model-value="row.copies"
                          numeric
                          @save="(value) => saveSpecCell(row, 'copies', value)"
                        />
                        底片 /
                        <SpecCellEditor
                          :model-value="row.plates"
                          numeric
                          @save="(value) => saveSpecCell(row, 'plates', value)"
                        />
                        网版
                      </span>
                    </template>
                  </el-table-column>
                  <el-table-column label="备注" min-width="140">
                    <template #default="{ row }">
                      <SpecCellEditor
                        :model-value="row.remark"
                        @save="(value) => saveSpecCell(row, 'remark', value)"
                      />
                    </template>
                  </el-table-column>
                  <el-table-column label="操作" width="248" fixed="right">
                    <template #default="{ row }">
                      <el-button link type="primary" @click="insertRow(row)">插入行</el-button>
                      <el-button link type="danger" @click="removeRow(row)">删除行</el-button>
                      <el-button link type="warning" @click="startRevision">发起变更</el-button>
                      <el-button link @click="openRowDetail(row)">详情</el-button>
                    </template>
                  </el-table-column>
                </el-table>
                <p class="table-note">
                  演示口径：点单元格直接编辑，失焦写回 mock；「生效版本」是文档修订号（如 A/1），与实物层版本无关。
                  插入/删除行只动当前色版行，不产生新修订。
                </p>
              </el-card>
            </template>

            <el-card v-else shadow="never">
              <el-empty description="该产品还没有印刷规范">
                <el-button type="primary" @click="openSpecForm('create')">新建规范</el-button>
              </el-empty>
              <p class="table-note empty-note">
                新建规范后按「新建色版」逐行录一色一行；实物层（拼版/底片/晒版/网版）不在本页维护。
              </p>
            </el-card>
          </el-tab-pane>

          <el-tab-pane label="样式明细（015 演示）" name="styles">
            <el-card shadow="never">
              <template #header>
                <div class="card-title">样式明细 <span class="muted">共 {{ summary.styleCount }} 行</span></div>
              </template>
              <el-table :data="styles" border stripe size="small" row-key="id" @row-click="openDetail">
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
                <el-table-column prop="styleNo" label="样式号" width="132" />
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
                <el-table-column label="可用实体片" width="94" align="center">
                  <template #default="{ row }">
                    <DemoValue
                      :text="availableCopiesForStyle(row).length"
                      tip="演示值：mock 中状态=可用、且覆盖该行当前版本的实体片数量"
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
                <el-table-column label="操作" width="268" fixed="right">
                  <template #default="{ row }">
                    <el-button link type="primary" @click.stop="openStyleEdit(row)">编辑</el-button>
                    <el-button link type="primary" @click.stop="copyStyleRow(row)">复制</el-button>
                    <el-button link type="primary" @click.stop="openChange(row)">改色</el-button>
                    <el-button link type="success" @click.stop="openIssue(row)">出片</el-button>
                    <el-button link @click.stop="openDetail(row)">详情</el-button>
                  </template>
                </el-table-column>
              </el-table>
              <p class="table-note">
                015 原型保留页签：样式行是旧的「一行一图」口径，仅供联调变更/出片/齐套；
                文档层以「印刷规范 · 色版行」为准。点「改色」会带着该样式行跳到变更单新建。
              </p>
            </el-card>
          </el-tab-pane>
        </el-tabs>
      </div>
    </div>

    <el-drawer v-model="drawerVisible" title="色版行详情" size="560px" class="spec-row-drawer">
      <template v-if="drawerRow">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="编号">{{ drawerRow.plateNo }}</el-descriptions-item>
          <el-descriptions-item label="分组">{{ groupLabel(drawerRow.group) }}</el-descriptions-item>
          <el-descriptions-item label="印序">{{ drawerRow.printOrder }}</el-descriptions-item>
          <el-descriptions-item label="生效版本">{{ drawerRow.versionNo }}</el-descriptions-item>
          <el-descriptions-item label="色号">{{ drawerRow.colorNo || '—' }}</el-descriptions-item>
          <el-descriptions-item label="油墨">{{ drawerRow.inkName || '—' }}</el-descriptions-item>
          <el-descriptions-item label="油墨放置区">{{ drawerRow.inkArea || '—' }}</el-descriptions-item>
          <el-descriptions-item label="网版放置区">{{ drawerRow.screenArea || '—' }}</el-descriptions-item>
          <el-descriptions-item label="工艺标记" :span="2">
            <el-tag
              v-for="mark in drawerRow.marks"
              :key="mark"
              size="small"
              class="mark-tag"
              :type="plateMarkEnum.getTagProps(mark).type"
            >
              {{ plateMarkEnum.getLabel(mark) }}
            </el-tag>
            <span v-if="!drawerRow.marks.length" class="muted">无</span>
          </el-descriptions-item>
          <el-descriptions-item label="实物" :span="2">
            {{ drawerRow.copies }} 张底片 / {{ drawerRow.plates }} 张网版
          </el-descriptions-item>
          <el-descriptions-item label="备注" :span="2">{{ drawerRow.remark || '—' }}</el-descriptions-item>
        </el-descriptions>

        <div class="drawer-section">
          <div class="drawer-title">版本历史（文档修订）</div>
          <el-timeline>
            <el-timeline-item
              v-for="item in drawerHistory"
              :key="item.revision"
              :timestamp="item.at"
              placement="top"
              :type="item.current ? 'primary' : 'info'"
            >
              <div class="timeline-row">
                <strong>{{ item.revision }}</strong>
                <el-tag v-if="item.current" size="small" type="success">当前</el-tag>
                <el-tag v-else size="small" type="info">历史</el-tag>
              </div>
              <div class="muted">{{ item.changeNo }} · {{ item.note }}</div>
            </el-timeline-item>
          </el-timeline>
          <p v-if="!drawerHistory.length" class="muted">暂无修订记录</p>
        </div>

        <div class="drawer-section">
          <div class="drawer-title">
            关联底片 <span class="muted">{{ drawerPhysical.copies.length }} 张</span>
          </div>
          <el-table :data="drawerPhysical.copies" size="small" border>
            <el-table-column prop="no" label="片号" width="126" />
            <el-table-column label="状态" width="82" align="center">
              <template #default="{ row }">{{ copyStateEnum.getLabel(row.status) }}</template>
            </el-table-column>
            <el-table-column label="覆盖版本">
              <template #default="{ row }">{{ copyVersionLabel(row) }}</template>
            </el-table-column>
          </el-table>
          <p v-if="!drawerPhysical.copies.length" class="muted">暂无关联底片</p>
        </div>

        <div class="drawer-section">
          <div class="drawer-title">
            关联网版 <span class="muted">{{ drawerPhysical.plates.length }} 张</span>
          </div>
          <el-table :data="drawerPhysical.plates" size="small" border>
            <el-table-column prop="no" label="网版号" width="126" />
            <el-table-column label="状态" width="92" align="center">
              <template #default="{ row }">{{ plateStateEnum.getLabel(row.status) }}</template>
            </el-table-column>
            <el-table-column prop="createdAt" label="晒版时间" />
          </el-table>
          <p v-if="!drawerPhysical.plates.length" class="muted">暂无关联网版</p>
        </div>

        <p class="table-note">
          演示摘要：关联底片/网版按同产品实物层记录轮取；真实「色版行 ↔ 底片/网版」关系需后端按行建关系。
        </p>
      </template>
    </el-drawer>

    <AppDialog
      v-model="specFormVisible"
      :title="specFormMode === 'create' ? '新建印刷规范' : '编辑印刷规范'"
      width="min(720px, 96vw)"
      append-to-body
      :close-on-click-modal="false"
    >
      <el-form label-width="110px">
        <el-form-item label="名称" required>
          <el-input v-model="specForm.name" maxlength="100" placeholder="如 81-0787" />
        </el-form-item>
        <el-form-item label="编号" required>
          <el-input v-model="specForm.no" maxlength="100" placeholder="如 JTT-1003MEML" />
        </el-form-item>
        <el-form-item label="发行日期">
          <el-input v-model="specForm.issuedAt" maxlength="10" placeholder="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item label="修订">
          <el-input v-model="specForm.revision" maxlength="20" placeholder="如 A/1" />
        </el-form-item>
        <el-form-item label="页次">
          <div class="page-range">
            第
            <el-input-number v-model="specForm.pageNo" :min="1" :max="999" controls-position="right" />
            页 共
            <el-input-number v-model="specForm.pageTotal" :min="1" :max="999" controls-position="right" />
            页
          </div>
        </el-form-item>
      </el-form>
      <p class="table-note">
        演示：规范头只存 mock；新建后色版行从空开始，用「新建色版」逐行录。修订号只服务文档修订与变更。
      </p>
      <template #footer>
        <el-button @click="specFormVisible = false">取消</el-button>
        <el-button type="primary" @click="submitSpecForm">
          {{ specFormMode === 'create' ? '新建规范' : '保存' }}
        </el-button>
      </template>
    </AppDialog>

    <AppDialog
      v-model="createVisible"
      title="新建菲林"
      width="min(1180px, 96vw)"
      append-to-body
      :close-on-click-modal="false"
    >
      <el-form label-width="110px">
        <el-form-item label="产品" required>
          <el-select
            v-model="form.productCode"
            filterable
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
          <div class="design-image">
            <el-image v-if="form.designImage" :src="form.designImage" fit="contain" class="design-thumb" />
            <label class="upload-btn">
              {{ form.designImage ? '重新上传' : '选择设计图' }}
              <input type="file" accept="image/*" class="hidden-file" @change="onDesignImage($event)" />
            </label>
            <el-button v-if="form.designImage" link type="danger" size="small" @click="form.designImage = ''">
              移除
            </el-button>
            <span class="muted">母图必填；色版图案可从母图裁剪（下一版做）</span>
          </div>
        </el-form-item>
        <el-form-item label="色版行" required>
          <el-table :data="form.rows" size="small" border row-key="key" class="create-style-table">
            <el-table-column label="样式名称" min-width="130">
              <template #default="{ row }">
                <el-input v-model="row.name" size="small" placeholder="必填，例如：覆黑" />
              </template>
            </el-table-column>
            <el-table-column label="色号" width="110">
              <template #default="{ row }">
                <el-input v-model="row.colorNo" size="small" placeholder="如 9001" />
              </template>
            </el-table-column>
            <el-table-column label="印法" width="110">
              <template #default="{ row }">
                <el-select v-model="row.printMethod" size="small">
                  <el-option label="丝印" value="丝印" />
                  <el-option label="柯印" value="柯印" />
                  <el-option label="烫金" value="烫金" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="目数" width="100">
              <template #default="{ row }">
                <el-input-number v-model="row.mesh" size="small" :min="0" :max="10000" controls-position="right" />
              </template>
            </el-table-column>
            <el-table-column label="表面效果" width="120">
              <template #default="{ row }">
                <el-input v-model="row.surface" size="small" placeholder="哑光/亮光" />
              </template>
            </el-table-column>
            <el-table-column label="色版图案" width="128" align="center">
              <template #default="{ row }">
                <div class="plate-image">
                  <el-image v-if="row.image" :src="row.image" fit="contain" class="plate-thumb" />
                  <label class="upload-btn">
                    {{ row.image ? '换图' : '上传' }}
                    <input type="file" accept="image/*" class="hidden-file" @change="onRowImage(row, $event)" />
                  </label>
                  <el-button v-if="row.image" link type="danger" size="small" @click="row.image = ''">移除</el-button>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="110" align="center">
              <template #default="{ row, $index }">
                <el-button link type="primary" size="small" @click="copyRow(row)">复制</el-button>
                <el-button link type="danger" size="small" @click="removeStyleRow($index)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-button link type="primary" class="create-add-row" @click="addStyleRow">+ 加一行</el-button>
        </el-form-item>
      </el-form>
      <p class="table-note">
        原型：建档后生成菲林主档与首版 V1，所有样式行的生效版本都指向 V1；不写库、不调后端。
        新建的产品默认没有印刷规范，右侧走「新建规范」空态。
      </p>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCreate">建档并发布 V1</el-button>
      </template>
    </AppDialog>

    <AppDialog
      v-model="styleEditVisible"
      title="编辑色版"
      append-to-body
      :close-on-click-modal="false"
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
          <div class="plate-image">
            <el-image v-if="styleEditForm.image" :src="styleEditForm.image" fit="contain" class="plate-thumb" />
            <label class="upload-btn">
              {{ styleEditForm.image ? '换图' : '上传' }}
              <input type="file" accept="image/*" class="hidden-file" @change="onStyleEditImage($event)" />
            </label>
          </div>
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
    >
      <el-form label-width="110px">
        <el-form-item label="菲林名称">
          <el-input v-model="filmEditForm.name" maxlength="100" />
        </el-form-item>
        <el-form-item label="类别">
          <el-input v-model="filmEditForm.category" maxlength="50" />
        </el-form-item>
        <el-form-item label="完整设计图">
          <div class="design-image">
            <el-image v-if="filmEditForm.designImage" :src="filmEditForm.designImage" fit="contain" class="design-thumb" />
            <label class="upload-btn">
              {{ filmEditForm.designImage ? '重新上传' : '选择设计图' }}
              <input type="file" accept="image/*" class="hidden-file" @change="onEditDesignImage($event)" />
            </label>
          </div>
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
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import DemoValue from '../components/DemoValue.vue'
import FilmPageHeader from '../components/FilmPageHeader.vue'
import SpecCellEditor from '../components/SpecCellEditor.vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'
import {
  FILM_CANDIDATE_PRODUCTS,
  availableCopiesForStyle,
  availablePlatesForStyle,
  copyDemoStyle,
  copyVersionLabel,
  createDemoFilm,
  createDemoSpec,
  createSpecRow,
  filmCenterStore,
  insertSpecRowAfter,
  openChangeForStyle,
  productById,
  productSpec,
  productSpecRows,
  productStyles,
  productSummary,
  removeSpecRow,
  specRowPhysicalSummary,
  specRowVersionHistory,
  startSpecRevision,
  updateDemoFilm,
  updateDemoSpec,
  updateDemoStyle,
  updateSpecRow,
} from '../mock'
import type { EditableSpecRowField, FilmSpecRow, FilmStyle } from '../mock'
import {
  FilmCenterCopyStateEnum as copyStateEnum,
  FilmCenterPlateMarkEnum as plateMarkEnum,
  FilmCenterPlateStateEnum as plateStateEnum,
  FilmCenterSpecGroupEnum as specGroupEnum,
  FilmCenterStyleStateEnum as styleStateEnum,
} from '../enums'
import { useFilmCenterNav } from '../nav'

const { go } = useFilmCenterNav()
const products = computed(() => filmCenterStore.products)
const selectedProductId = ref(filmCenterStore.ui.focusProductId || filmCenterStore.products[0]?.id || '')
const activeTab = ref('spec')

const product = computed(() => productById(selectedProductId.value))
const spec = computed(() => productSpec(selectedProductId.value))
const specRows = computed(() => productSpecRows(selectedProductId.value))
const reverseRows = computed(() =>
  specRows.value.filter((row) => row.group === specGroupEnum.REVERSE.value)
)
const lightGuideRows = computed(() =>
  specRows.value.filter((row) => row.group === specGroupEnum.LIGHT_GUIDE.value)
)
const styles = computed(() => productStyles(selectedProductId.value))
const summary = computed(() => productSummary(selectedProductId.value))

const plateMarkOptions = plateMarkEnum.items

function styleCount(productId: string): number {
  return productStyles(productId).length
}

function specRowCount(productId: string): number {
  return productSpecRows(productId).length
}

function selectProduct(productId: string) {
  selectedProductId.value = productId
  filmCenterStore.ui.focusProductId = productId
}

function groupLabel(group: string): string {
  return specGroupEnum.getLabel(group)
}

function specRowClass({ row }: { row: FilmSpecRow }): string {
  return `spec-row-${row.group.toLowerCase()}`
}

/** 内联编辑统一保存入口：数值字段在单元格组件里已转成 number。 */
function saveSpecCell(
  row: FilmSpecRow,
  field: EditableSpecRowField,
  value: string | number | string[]
) {
  try {
    updateSpecRow(row.id, { [field]: value } as Partial<Omit<FilmSpecRow, 'id' | 'specId'>>)
  } catch (error: any) {
    ElMessage.warning(error?.message || '保存失败')
  }
}

function addSpecRow() {
  if (!spec.value) {
    openSpecForm('create')
    return
  }
  try {
    const row = createSpecRow(spec.value.id)
    ElMessage.success(`已新增色版行 ${row.plateNo}`)
  } catch (error: any) {
    ElMessage.warning(error?.message || '新建色版失败')
  }
}

function insertRow(row: FilmSpecRow) {
  try {
    const created = insertSpecRowAfter(row.id)
    ElMessage.success(`已插入色版行 ${created.plateNo}`)
  } catch (error: any) {
    ElMessage.warning(error?.message || '插入失败')
  }
}

function removeRow(row: FilmSpecRow) {
  ElMessageBox.confirm(
    `删除色版行「${row.plateNo} ${row.inkName || row.colorNo}」？删除后同组印序自动重排。`,
    '删除色版行',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
  )
    .then(() => {
      removeSpecRow(row.id)
      ElMessage.success('已删除色版行')
    })
    .catch(() => {
      /* 取消删除 */
    })
}

function startRevision() {
  if (!spec.value) {
    ElMessage.warning('请先新建规范')
    return
  }
  try {
    const updated = startSpecRevision(spec.value.id)
    ElMessage.success(`已发起变更：待定版修订 ${updated.pendingRevision}（演示，不写库）`)
  } catch (error: any) {
    ElMessage.warning(error?.message || '发起变更失败')
  }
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

function printSpec() {
  if (!erpProductNo.value) {
    ElMessage.warning('演示：该产品没有 ERP 产品主键，无法打印规范')
    return
  }
  go(`/print/product-spec/${erpProductNo.value}`)
}

/* 规范头：新建 / 编辑（演示只存 mock） */
const specFormVisible = ref(false)
const specFormMode = ref<'create' | 'edit'>('edit')
const specForm = reactive({
  name: '',
  no: '',
  issuedAt: '',
  revision: '',
  pageNo: 1,
  pageTotal: 1,
})

function openSpecForm(mode: 'create' | 'edit') {
  specFormMode.value = mode
  const current = spec.value
  specForm.name = current?.name || product.value?.name || ''
  specForm.no = current?.no || ''
  specForm.issuedAt = current?.issuedAt || new Date().toISOString().slice(0, 10)
  specForm.revision = current?.revision || 'A/1'
  specForm.pageNo = current?.pageNo || 1
  specForm.pageTotal = current?.pageTotal || 1
  specFormVisible.value = true
}

function submitSpecForm() {
  try {
    if (specFormMode.value === 'create') {
      const created = createDemoSpec(selectedProductId.value, { ...specForm })
      ElMessage.success(`已新建规范 ${created.no}`)
    } else if (spec.value) {
      updateDemoSpec(spec.value.id, { ...specForm })
      ElMessage.success('规范已更新')
    }
    specFormVisible.value = false
  } catch (error: any) {
    ElMessage.warning(error?.message || '保存失败')
  }
}

/* 色版行详情抽屉：版本历史 + 关联底片/网版（mock 摘要） */
const drawerVisible = ref(false)
const drawerRow = ref<FilmSpecRow | null>(null)
const drawerHistory = computed(() =>
  drawerRow.value ? specRowVersionHistory(drawerRow.value) : []
)
const drawerPhysical = computed(() =>
  drawerRow.value ? specRowPhysicalSummary(drawerRow.value) : { copies: [], plates: [] }
)

function openRowDetail(row: FilmSpecRow) {
  drawerRow.value = row
  drawerVisible.value = true
}

/** 台账改色入口：只记录预选行，改色由变更单页完成。 */
function openChange(style: FilmStyle) {
  openChangeForStyle(style.id)
  go('/film-center/changes')
}

function openIssue(style: FilmStyle) {
  filmCenterStore.ui.focusProductId = style.productId
  filmCenterStore.ui.focusStyleId = style.id
  go('/film-center/issue')
}

function openDetail(style: FilmStyle) {
  filmCenterStore.ui.focusProductId = style.productId
  filmCenterStore.ui.focusStyleId = style.id
  go('/film-center/styles')
}

/* 新建菲林（原型 dev-20261208-001）：一张表单建主档 + 首版 V1，不写库 */
const candidates = FILM_CANDIDATE_PRODUCTS
const createVisible = ref(false)
const form = reactive({
  productCode: '',
  filmName: '',
  designImage: '',
  rows: [] as {
    key: number
    name: string
    colorNo: string
    printMethod: string
    surface: string
    mesh: number
    image: string
  }[],
})
let rowSeq = 0

function hasFilm(productCode: string): boolean {
  return filmCenterStore.products.some((product) => product.id === productCode)
}

function addStyleRow() {
  rowSeq += 1
  form.rows.push({ key: rowSeq, name: '', colorNo: '', printMethod: '丝印', surface: '', mesh: 300, image: '' })
}

function copyRow(row: { key: number; name: string; colorNo: string; printMethod: string; surface: string; mesh: number; image: string }) {
  rowSeq += 1
  form.rows.push({ ...row, key: rowSeq, name: `${row.name || '色版'}副本` })
}

/** 本地选图 → dataURL（原型不真上传）。 */
function readImage(file: File | undefined, apply: (value: string) => void) {
  if (!file) return
  const reader = new FileReader()
  reader.onload = () => apply(String(reader.result || ''))
  reader.readAsDataURL(file)
}

function onDesignImage(event: Event) {
  readImage((event.target as HTMLInputElement).files?.[0], (value) => {
    form.designImage = value
  })
}

function onRowImage(row: { image: string }, event: Event) {
  readImage((event.target as HTMLInputElement).files?.[0], (value) => {
    row.image = value
  })
}

function onStyleEditImage(event: Event) {
  readImage((event.target as HTMLInputElement).files?.[0], (value) => {
    styleEditForm.image = value
  })
}

function onEditDesignImage(event: Event) {
  readImage((event.target as HTMLInputElement).files?.[0], (value) => {
    filmEditForm.designImage = value
  })
}

function removeStyleRow(index: number) {
  form.rows.splice(index, 1)
}

function openCreate() {
  form.productCode = ''
  form.filmName = ''
  form.designImage = ''
  form.rows = []
  addStyleRow()
  createVisible.value = true
}

function onProductChange(productCode: string) {
  const candidate = candidates.find((item) => item.code === productCode)
  form.filmName = candidate ? candidate.name : ''
}

function submitCreate() {
  if (!form.productCode) {
    ElMessage.warning('请选择产品')
    return
  }
  const candidate = candidates.find((item) => item.code === form.productCode)
  if (!candidate) {
    ElMessage.warning('请选择产品')
    return
  }
  try {
    const product = createDemoFilm({
      productCode: candidate.code,
      productName: candidate.name,
      category: candidate.category,
      filmName: form.filmName || candidate.name,
      designImage: form.designImage,
      styleRows: form.rows.map((row) => ({
        name: row.name,
        colorNo: row.colorNo,
        printMethod: row.printMethod,
        surface: row.surface,
        mesh: row.mesh,
        image: row.image,
      })),
    })
    ElMessage.success(`已建档：${product.filmNo}，首版 V1 已发布`)
    selectedProductId.value = product.id
    filmCenterStore.ui.focusProductId = product.id
    createVisible.value = false
  } catch (error: any) {
    ElMessage.warning(error?.message || '建档失败')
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
  openCreate,
  submitCreate,
  openStyleEdit,
  submitStyleEdit,
  copyStyleRow,
  openEditFilm,
  submitFilmEdit,
  copyRow,
  saveSpecCell,
  addSpecRow,
  insertRow,
  removeRow,
  startRevision,
  openPrintSpec,
  printSpec,
  openSpecForm,
  submitSpecForm,
  openRowDetail,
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
  font-weight: 400;
}
.design-image,
.plate-image {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.design-thumb {
  width: 96px;
  height: 64px;
  border: 1px solid #ebeef5;
  border-radius: 4px;
}
.plate-thumb {
  width: 40px;
  height: 40px;
  border: 1px solid #ebeef5;
  border-radius: 4px;
}
.upload-btn {
  color: var(--el-color-primary);
  font-size: 12px;
  cursor: pointer;
}
.hidden-file {
  display: none;
}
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
.empty-note {
  text-align: center;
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
.ledger-tabs {
  margin-top: -6px;
}
.spec-head-card {
  margin-bottom: 14px;
}
.head-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.head-main {
  min-width: 0;
}
.head-title {
  font-size: 20px;
  font-weight: 600;
  color: #303133;
  letter-spacing: 1px;
}
.head-sub {
  margin-top: 4px;
  color: #606266;
  font-size: 13px;
}
.head-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 8px;
}
.head-actions .el-button + .el-button {
  margin-left: 0;
}
.head-note {
  margin: 10px 0 0;
  color: #606266;
  font-size: 12px;
  line-height: 18px;
}
.spec-notes {
  margin: 8px 0 0;
  padding-left: 18px;
  color: #909399;
  font-size: 12px;
  line-height: 20px;
}
.plate-card {
  margin-bottom: 4px;
}
.spec-plate-table :deep(.group-label) {
  margin-top: 2px;
  color: #a8abb2;
  font-size: 11px;
  line-height: 14px;
}
.spec-plate-table :deep(.spec-row-light_guide) {
  background: #fdfaf3;
}
.spec-plate-table :deep(.cell) {
  padding-top: 4px;
  padding-bottom: 4px;
}
.mark-select {
  width: 100%;
}
.mark-select :deep(.el-select__wrapper) {
  min-height: 26px;
  font-size: 12px;
}
.physical-cell {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: #606266;
  white-space: nowrap;
}
.physical-cell :deep(.spec-cell) {
  min-width: 22px;
  text-align: center;
}
.page-range {
  display: flex;
  align-items: center;
  gap: 8px;
}
.page-range :deep(.el-input-number) {
  width: 110px;
}
.drawer-section {
  margin-top: 16px;
}
.drawer-title {
  margin-bottom: 8px;
  font-weight: 600;
  color: #303133;
}
.mark-tag {
  margin: 0 6px 4px 0;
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
.dashed {
  border-bottom: 1px dashed #c0c4cc;
  cursor: help;
}
</style>
