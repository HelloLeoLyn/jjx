<template>
  <div class="common-impl">
    <el-alert
      type="info"
      :closable="false"
      show-icon
      class="impl-alert"
      title="本页按仓库现状列出前端、后端的公共实现（静态清单，不扫描代码）；生成器的页面和接口模板只引用这些公共层，不重新生成基础能力。"
    />

    <el-card shadow="never" class="impl-card">
      <template #header>
        <span class="card-title">前端技术栈</span>
      </template>
      <div class="tech-list">
        <el-tooltip
          v-for="item in frontendTech"
          :key="item.name"
          :content="item.purpose"
          placement="top"
        >
          <el-tag type="info" effect="plain">{{ item.name }} {{ item.version }}</el-tag>
        </el-tooltip>
      </div>
    </el-card>

    <el-card shadow="never" class="impl-card">
      <template #header>
        <div class="card-header-row">
          <span class="card-title">前端公共实现</span>
          <span class="card-hint">点击卡片查看路径、职责和生成器引用方式</span>
        </div>
      </template>
      <div class="layer-grid">
        <button
          v-for="layer in frontendLayers"
          :key="layer.key"
          type="button"
          class="layer-card"
          @click="openLayer(layer)"
        >
          <div class="layer-card__head">
            <span class="layer-card__name">{{ layer.name }}</span>
            <code>{{ layer.path }}</code>
          </div>
          <div class="layer-card__summary">{{ layer.summary }}</div>
          <div class="layer-card__chips">
            <el-tag
              v-for="item in layer.representatives.slice(0, 4)"
              :key="item"
              size="small"
              type="info"
              effect="plain"
            >
              {{ item }}
            </el-tag>
          </div>
        </button>
      </div>
    </el-card>

    <el-card shadow="never" class="impl-card">
      <template #header>
        <span class="card-title">后端技术栈</span>
      </template>
      <div class="tech-list">
        <el-tooltip
          v-for="item in backendTech"
          :key="item.name"
          :content="item.purpose"
          placement="top"
        >
          <el-tag type="info" effect="plain">{{ item.name }} {{ item.version }}</el-tag>
        </el-tooltip>
      </div>
    </el-card>

    <el-card shadow="never" class="impl-card">
      <template #header>
        <div class="card-header-row">
          <span class="card-title">后端公共实现</span>
          <span class="card-hint">点击卡片查看路径、职责和生成器引用方式</span>
        </div>
      </template>
      <div class="layer-grid">
        <button
          v-for="layer in backendLayers"
          :key="layer.key"
          type="button"
          class="layer-card"
          @click="openLayer(layer)"
        >
          <div class="layer-card__head">
            <span class="layer-card__name">{{ layer.name }}</span>
            <code>{{ layer.path }}</code>
          </div>
          <div class="layer-card__summary">{{ layer.summary }}</div>
          <div class="layer-card__chips">
            <el-tag
              v-for="item in layer.representatives.slice(0, 4)"
              :key="item"
              size="small"
              type="info"
              effect="plain"
            >
              {{ item }}
            </el-tag>
          </div>
        </button>
      </div>
    </el-card>

    <el-card shadow="never" class="impl-card">
      <template #header>
        <span class="card-title">生成内容 → 引用的公共实现</span>
      </template>
      <el-table :data="mappingRows" border size="small">
        <el-table-column label="生成内容" prop="target" width="200" />
        <el-table-column label="引用的公共实现" prop="publicParts" min-width="420" />
      </el-table>
    </el-card>

    <AppDialog
      v-model="detailVisible"
      :title="selectedLayer ? `${selectedLayer.name}（${selectedLayer.path}）` : '公共实现'"
      width="min(760px, 92vw)"
    >
      <template v-if="selectedLayer">
        <div class="detail-row">
          <span class="detail-label">职责</span>
          <span>{{ selectedLayer.summary }}</span>
        </div>
        <div class="detail-row">
          <span class="detail-label">代表实现</span>
          <div class="tag-list">
            <el-tag
              v-for="item in selectedLayer.representatives"
              :key="item"
              size="small"
              type="info"
              effect="plain"
            >
              {{ item }}
            </el-tag>
          </div>
        </div>
        <div class="detail-row">
          <span class="detail-label">生成器引用</span>
          <span>{{ selectedLayer.generatorUsage }}</span>
        </div>
      </template>
    </AppDialog>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import AppDialog from '@/components/common-ui/AppDialog.vue'

interface TechItem {
  name: string
  version: string
  purpose: string
}

interface LayerItem {
  key: string
  name: string
  path: string
  summary: string
  representatives: string[]
  generatorUsage: string
}

interface MappingRow {
  target: string
  publicParts: string
}

const detailVisible = ref(false)
const selectedLayer = ref<LayerItem | null>(null)

function openLayer(layer: LayerItem) {
  selectedLayer.value = layer
  detailVisible.value = true
}

const frontendTech: TechItem[] = [
  { name: 'Vue', version: '3.4', purpose: '页面与组件框架' },
  { name: 'TypeScript', version: '5.3', purpose: '类型系统' },
  { name: 'Vite', version: '8', purpose: '开发服务器与构建' },
  { name: 'Element Plus', version: '2.13', purpose: 'UI 组件库' },
  { name: 'Pinia', version: '2.3', purpose: '状态管理' },
  { name: 'Vue Router', version: '4.6', purpose: '动态路由' },
  { name: 'Axios', version: '1.13', purpose: 'HTTP 请求' },
  { name: 'Vue I18n', version: '9.14', purpose: '国际化' },
  { name: 'Vitest', version: '5', purpose: '单元测试' },
  { name: 'Sass', version: '1.98', purpose: '样式预处理' },
  { name: 'dayjs', version: '1.11', purpose: '日期处理' },
  { name: 'lodash-es', version: '4.17', purpose: '通用工具' },
  { name: 'XLSX', version: '0.18', purpose: 'Excel 读写' },
  { name: 'pdfjs-dist', version: '6.2', purpose: 'PDF 预览' },
  { name: 'unplugin-auto-import / vue-components', version: '0.17 / 0.26', purpose: '自动导入' },
]

const backendTech: TechItem[] = [
  { name: 'Spring Boot', version: '3.4.12', purpose: '后端基础框架' },
  { name: 'Java', version: '21', purpose: '运行环境' },
  { name: 'MyBatis-Plus', version: '3.5.11', purpose: 'ORM、分页、乐观锁' },
  { name: 'Sa-Token', version: '1.38', purpose: '登录与权限校验' },
  { name: 'MySQL', version: '9.3 驱动', purpose: '业务数据库' },
  { name: 'Spring Data Redis', version: '-', purpose: '缓存与序列' },
  { name: 'Hutool', version: '5.8.40', purpose: '通用工具' },
  { name: 'Lombok', version: '1.18.38', purpose: '样板代码简化' },
  { name: 'Apache POI', version: '5.4.0', purpose: 'Excel/Word 处理' },
  { name: 'springdoc', version: '-', purpose: 'OpenAPI 文档' },
  { name: 'MapStruct', version: '-', purpose: '对象映射' },
  { name: 'Fastjson2', version: '-', purpose: 'JSON 处理' },
  { name: 'Maven', version: '-', purpose: '构建与依赖管理' },
]

const frontendLayers: LayerItem[] = [
  {
    key: 'fe-components',
    name: 'components',
    path: 'src/components',
    summary: '公共页面骨架、选择器、展示组件；列表页的查询条件、工具栏、主列表都在 common-ui 下。',
    representatives: [
      'common-ui/SearchForm',
      'common-ui/Toolbar',
      'common-ui/DataTable',
      'common-ui/TableActionColumn',
      'common-ui/AppDialog',
      'common-ui/DialogForm',
      'Selector/UserSelect',
      'Selector/ProductSelector',
      'Selector/CustomerSelector',
      'AttachmentUploader',
      'StatusTag',
    ],
    generatorUsage:
      'index 页组合 SearchForm、Toolbar、DataTable、TableActionColumn；表单页使用公共选择器；弹窗使用 AppDialog；主子表明细用 el-table 行内编辑 + 公共选择器（BOM 的 BomItemEditor 是业务组件，可参考不复用）。',
  },
  {
    key: 'fe-composables',
    name: 'composables',
    path: 'src/composables',
    summary: '列表状态、字典、权限等组合式逻辑。',
    representatives: ['useTable', 'useDict', 'usePermission', 'useStatus', 'useQueryParams'],
    generatorUsage: '列表页使用 useTable；按钮权限使用 usePermission；字典使用 useDict；状态展示使用 useStatus。',
  },
  {
    key: 'fe-api',
    name: 'api',
    path: 'src/api',
    summary: '按模块组织的接口封装，统一走 request。',
    representatives: ['api/system/dict.ts', 'api/system/menu.ts', 'api/product/...'],
    generatorUsage: '生成的页面和操作只调 api/ 下的方法，不在页面里直接拼请求。',
  },
  {
    key: 'fe-types',
    name: 'types',
    path: 'src/types',
    summary: '页面与接口使用的 TypeScript 类型。',
    representatives: ['types/system/dict.ts', 'types/product/index.ts'],
    generatorUsage: '生成 types 文件，与 api 方法和页面字段对齐。',
  },
  {
    key: 'fe-enums',
    name: 'enums',
    path: 'src/enums',
    summary: '状态和业务枚举，支持命名成员、标签和标签色。',
    representatives: ['base.ts（createNamedEnum）', 'common/StatusEnum.ts', 'system/LogEnum.ts'],
    generatorUsage: '状态列和表单枚举引用命名枚举，不写状态字面量。',
  },
  {
    key: 'fe-directives',
    name: 'directives',
    path: 'src/directives',
    summary: '权限指令，配合 usePermission / hasPermi 使用。',
    representatives: ['v-hasPermi', 'v-hasRole'],
    generatorUsage: '生成的页面按钮按权限码输出 v-hasPermi。',
  },
  {
    key: 'fe-store',
    name: 'store',
    path: 'src/store',
    summary: 'Pinia store，保存用户、菜单、字典、标签等全局状态。',
    representatives: ['modules/user', 'modules/permission', 'modules/dict', 'modules/tagsView'],
    generatorUsage: '权限和字典状态自动读取 store，生成页面不重复请求全局数据。',
  },
  {
    key: 'fe-utils',
    name: 'utils',
    path: 'src/utils',
    summary: '请求、路由、格式化等工具函数。',
    representatives: ['request.ts', 'routeHelper.ts', 'format.ts', 'bizJump.ts'],
    generatorUsage: '接口统一走 request；页面路由由 routeHelper 动态挂载。',
  },
  {
    key: 'fe-config',
    name: 'config',
    path: 'src/config',
    summary: '当前主要是状态配置（config/status 下），不是全局配置中心。',
    representatives: ['config/status/audit.config.ts', 'config/status/order.config.ts', 'config/status/task.config.ts'],
    generatorUsage: '状态配置由业务模块维护，生成页面直接引用对应配置，不在页面另建映射。',
  },
  {
    key: 'fe-extra',
    name: '其他公共层',
    path: 'src/layout、layouts、plugins、styles、data、services',
    summary: '页面外壳、移动端布局、插件、全局样式、基础数据和业务服务。',
    representatives: ['layout/index.vue', 'plugins/skeleton.ts', 'styles/index.scss', 'data/color-reference', 'services/sales/order-validation.service.ts'],
    generatorUsage: '生成的页面挂在 layout 下；样式和骨架屏走全局公共层；业务校验调 services。',
  },
]

const backendLayers: LayerItem[] = [
  {
    key: 'be-core',
    name: 'common/core',
    path: 'com.jjx.common.core',
    summary: '实体基类、VO 基类、统一响应和分页封装。',
    representatives: ['BaseEntity', 'BaseVO', 'Result', 'PageQuery', 'PageResult'],
    generatorUsage: '生成实体继承 BaseEntity，Controller 返回 Result，分页使用 PageQuery/PageResult。',
  },
  {
    key: 'be-config',
    name: 'framework/config',
    path: 'com.jjx.framework.config',
    summary: 'MyBatis-Plus、Sa-Token、Redis、Web 等框架配置。',
    representatives: ['MyBatisPlusConfig', 'SaTokenConfig', 'WebConfig', 'RedisConfig'],
    generatorUsage: '分页、乐观锁、审计字段自动填充和鉴权直接使用现有配置。',
  },
  {
    key: 'be-framework-common',
    name: 'framework/common',
    path: 'com.jjx.framework.common',
    summary: '控制器基类和业务序列号服务。',
    representatives: ['BaseController', 'RedisSequenceService', 'EventPublishSupport'],
    generatorUsage: 'Controller 继承 BaseController；业务单号使用现有序列号服务。',
  },
  {
    key: 'be-annotation',
    name: 'common/annotation',
    path: 'com.jjx.common.annotation',
    summary: '操作日志、事件、导出、校验分组等注解。',
    representatives: ['@Log', '@Event', 'ExcelColumn', 'ValidationGroups'],
    generatorUsage: '生成的接口按选项加 @Log、@Event；导出类加 ExcelColumn。',
  },
  {
    key: 'be-exception',
    name: 'common/exception',
    path: 'com.jjx.common.exception',
    summary: '业务异常与统一异常处理。',
    representatives: ['BusinessException', 'BusinessExceptionEnum', 'GlobalExceptionHandler（system/config）'],
    generatorUsage: '业务校验抛 BusinessException，由全局异常处理统一返回 Result。',
  },
  {
    key: 'be-enums',
    name: 'common/enums',
    path: 'com.jjx.common.enums',
    summary: '通用状态、业务状态、是否、单位等枚举。',
    representatives: ['StatusEnum', 'BizStatusEnum', 'YesNoEnum', 'UnitEnum'],
    generatorUsage: '后端状态枚举与前端 enums 对齐，生成实体/查询条件时引用命名枚举。',
  },
  {
    key: 'be-utils',
    name: 'common/utils、validation、tree',
    path: 'com.jjx.common.utils / validation / tree',
    summary: 'Excel、日期等工具，手机号等校验，树结构工具。',
    representatives: ['ExcelUtils', 'DateUtils', 'ContactPhoneValidator', 'TreeNode', 'TreeUtils'],
    generatorUsage: '导入导出用 ExcelUtils；字段校验用现有校验器；树形数据用 TreeNode/TreeUtils。',
  },
  {
    key: 'be-system',
    name: 'system / event / notification',
    path: 'com.jjx.system / event / notification',
    summary: '系统权限、操作日志、事件发布、通知和看板任务。',
    representatives: ['SecurityUtils', '菜单/权限/字典', 'EventPublisher', 'EventTemplateRenderer', '通知/看板任务'],
    generatorUsage: '生成接口对接菜单权限、操作日志；事件触发对接 @Event 和事件配置页。',
  },
  {
    key: 'be-query',
    name: '模块 QueryMapper',
    path: '各模块 query/ 或独立读模型',
    summary: '列表、汇总等读模型查询，独立于写模型 Mapper。',
    representatives: ['XxxQueryMapper', 'DTO / VO'],
    generatorUsage: '列表和汇总查询生成 QueryMapper + DTO/VO，Service/Controller 不写多表 SQL。',
  },
]

const mappingRows: MappingRow[] = [
  {
    target: 'index 列表页',
    publicParts:
      'SearchForm、Toolbar、DataTable、TableActionColumn、useTable、usePermission、api/types、StatusTag/枚举',
  },
  {
    target: 'add / edit 表单页',
    publicParts: 'el-form + 公共选择器（UserSelect、ProductSelector、CustomerSelector 等）、AppDialog（弹窗）、api/types',
  },
  {
    target: 'Controller',
    publicParts: 'Result、BaseController、SaCheckPermission、@Log、@Event',
  },
  {
    target: 'Service',
    publicParts: '@Transactional、@Event、BaseEntity、Mapper；读模型查询走 QueryMapper',
  },
  {
    target: '列表 / 汇总查询',
    publicParts: '独立 QueryMapper + DTO/VO；跨聚合字段用批量 IN 组装',
  },
  {
    target: '主子表 add / edit（BOM 示例）',
    publicParts:
      '主表表单 + 明细表格（el-table 行内编辑 + MaterialSelector 等公共选择器）；明细随主表 DTO items 提交，Service @Transactional 同一事务保存',
  },
  {
    target: '多版本 / 汇总',
    publicParts:
      '主表版本字段 + 读模型 QueryMapper（版本列/筛选、最新或历史版本查询、明细行数/用量合计）；默认不建版本表/汇总表',
  },
  {
    target: '菜单 / 按钮权限',
    publicParts: 'sys_menu 菜单与按钮权限码；前端 v-hasPermi / usePermission；后端 SaCheckPermission',
  },
  {
    target: '事件',
    publicParts: '@Event + EventPublisher / 事件配置页；通知、看板任务由事件配置维护',
  },
  {
    target: '字段 / 字典 / 状态',
    publicParts: 'enums 命名枚举 + useDict、StatusTag、EnumSelect；后端状态枚举与前端对齐',
  },
]
</script>

<style scoped lang="scss">
.common-impl {
  .impl-alert {
    margin-bottom: 16px;
  }

  .impl-card {
    margin-bottom: 16px;
  }

  .card-header-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
  }

  .card-title {
    font-weight: 600;
  }

  .card-hint {
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  .tech-list {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
  }

  .layer-grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(330px, 1fr));
    gap: 12px;
  }

  .layer-card {
    padding: 12px;
    text-align: left;
    cursor: pointer;
    background: var(--el-fill-color-lighter);
    border: 1px solid var(--el-border-color-lighter);
    border-radius: 8px;
    transition: border-color 0.2s;

    &:hover {
      border-color: var(--el-color-primary-light-5);
    }

    &__head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 8px;

      code {
        font-size: 12px;
        color: var(--el-text-color-secondary);
      }
    }

    &__name {
      font-size: 14px;
      font-weight: 600;
      color: var(--el-text-color-primary);
    }

    &__summary {
      margin: 6px 0 8px;
      font-size: 12px;
      line-height: 1.6;
      color: var(--el-text-color-secondary);
    }

    &__chips,
    .tag-list {
      display: flex;
      flex-wrap: wrap;
      gap: 4px;
    }
  }

  .detail-row {
    display: flex;
    gap: 12px;
    margin-bottom: 12px;
    font-size: 13px;
    line-height: 1.6;
  }

  .detail-label {
    flex: none;
    width: 84px;
    color: var(--el-text-color-secondary);
  }
}

/* 弹窗内容 teleport 到 body 后不在 .common-impl 之下，这几个选择器必须放在顶层 */
.tag-list {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.detail-row {
  display: flex;
  gap: 12px;
  margin-bottom: 12px;
  font-size: 13px;
  line-height: 1.6;
}

.detail-label {
  flex: none;
  width: 84px;
  color: var(--el-text-color-secondary);
}
</style>
