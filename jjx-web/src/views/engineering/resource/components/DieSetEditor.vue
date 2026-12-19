<template>
  <div class="die-set-editor">
    <el-row :gutter="16">
      <el-col :span="8"
        ><el-form-item label="管理方式" required
          ><el-select
            v-model="form.managementMode"
            @change="changeMode"
            placeholder="历史方式待确认"
            ><el-option
              v-for="mode in DieManagementModeEnum.items"
              :key="mode.value"
              :label="mode.label"
              :value="mode.value" /></el-select></el-form-item
      ></el-col>
      <el-col :span="8"
        ><el-form-item
          :label="form.managementMode === DieManagementModeEnum.SET.value ? '套内总把数' : '总把数'"
          required
          ><el-input-number
            v-model="form.quantity"
            :min="1"
            :precision="0"
            :disabled="form.managementMode === DieManagementModeEnum.SINGLE.value" /></el-form-item
      ></el-col>
      <el-col :span="8"
        ><el-form-item label="管理单位"
          ><span>{{
            form.managementMode === DieManagementModeEnum.SET.value
              ? '套（每档案1套）'
              : form.managementMode === DieManagementModeEnum.SINGLE.value
                ? '把'
                : '待确认'
          }}</span></el-form-item
        ></el-col
      >
    </el-row>
    <el-form-item label="套装标识"
      ><el-input
        v-model="form.setLabel"
        maxlength="50"
        placeholder="如A套、B套；同机种另一实体另建刀模编号"
    /></el-form-item>
    <div class="member-heading">
      <strong>套内清单</strong
      ><span
        >已登记 {{ counts.recorded }} /
        {{ form.quantity ?? '待填' }} 把；可逐步补齐，无需逐把编号</span
      ><el-button link type="primary" @click="form.members.push(draftMember())">添加清单</el-button>
    </div>
    <el-table :data="form.members" border size="small">
      <el-table-column label="名称" min-width="150"
        ><template #default="{ row }"
          ><el-input v-model="row.name" maxlength="100" placeholder="面板外形刀/背胶刀" /></template
      ></el-table-column>
      <el-table-column label="把数" width="115"
        ><template #default="{ row }"
          ><el-input-number
            v-model="row.quantity"
            :min="1"
            :precision="0"
            controls-position="right"
            style="width: 95px" /></template
      ></el-table-column>
      <el-table-column label="对应项目" min-width="160"
        ><template #default="{ row }"
          ><StandardProcessSelector
            :model-value="row.processId"
            :process-name="row.processName"
            @change="(value) => selectProject(row, value)" /></template
      ></el-table-column>
      <el-table-column label="图纸编号" min-width="130"
        ><template #default="{ row }"
          ><el-input
            v-model="row.drawingNo"
            maxlength="100"
            placeholder="对应已上传图纸编号" /></template
      ></el-table-column>
      <el-table-column label="状态" width="120"
        ><template #default="{ row }"
          ><el-select v-model="row.status"
            ><el-option
              v-for="status in DieMemberStatusEnum.items"
              :key="status.value"
              :value="status.value"
              :label="status.label" /></el-select></template
      ></el-table-column>
      <el-table-column label="说明" min-width="120"
        ><template #default="{ row }"
          ><el-input v-model="row.remark" maxlength="500" placeholder="缺件/维修说明" /></template
      ></el-table-column>
      <el-table-column width="60"
        ><template #default="{ $index }"
          ><el-button link type="danger" @click="form.members.splice($index, 1)"
            >删除</el-button
          ></template
        ></el-table-column
      >
    </el-table>
    <p class="muted">
      未登记部分表示清单待完善，不等于缺件。项目分别显示可用情况，不把某把维修扩大为所有工序不可做。
    </p>
  </div>
</template>
<script setup lang="ts">
import { computed } from 'vue'
import StandardProcessSelector from '@/components/Selector/StandardProcessSelector.vue'
import { useEnabledProcesses } from '@/composables/useEnabledProcesses'
import { DieManagementModeEnum, DieMemberStatusEnum } from '@/enums/engineering/resource'
import { draftMember, memberCounts, type DieMember } from '../dieSet'
const props = defineProps<{
  form: { managementMode?: string; quantity?: number; setLabel?: string; members: DieMember[] }
}>()
const counts = computed(() => memberCounts(props.form.members))
const { processes } = useEnabledProcesses()
function changeMode(value: string) {
  if (value === DieManagementModeEnum.SINGLE.value) props.form.quantity = 1
}
function selectProject(row: DieMember, value: number | string | undefined) {
  const project = processes.value.find((item) => item.processId === value)
  row.processId = project?.processId
  row.processName = project?.processName || (typeof value === 'string' ? value : '')
}
</script>
<style scoped>
.member-heading {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 12px 0;
}
.member-heading span,
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.member-heading .el-button {
  margin-left: auto;
}
</style>
