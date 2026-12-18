import type {
  BackendLayer,
  GeneratedFile,
  MasterDetailConfig,
  OperationRow,
  PageConfig,
  TableField,
} from './types'
import {
  BUSINESS_TYPE_NAMES,
  EVENT_TYPE_OPTIONS,
  MAPPING_ANNOTATION,
  PAGE_DISPLAY_OPTIONS,
  PAGE_TEMPLATE_OPTIONS,
  eventCodeFor,
  hasPageBlock,
  optionLabel,
} from './types'

/** 生成预览所需的当前配置（由主页面组装，纯前端演示） */
export interface PreviewBuildContext {
  module: string
  object: string
  entity: string
  variable: string
  tableName: string
  tableComment: string
  permBase: string
  apiBase: string
  fields: TableField[]
  operations: OperationRow[]
  pages: PageConfig[]
  masterDetail: MasterDetailConfig | null
  frontendEnabled: boolean
  permissionConfig: boolean
  backendEnabled: boolean
  backendLayers: BackendLayer[]
}

function camelCase(name: string): string {
  return name.replace(/_([a-z0-9])/g, (_, char: string) => char.toUpperCase())
}

function pascalCase(name: string): string {
  const camel = camelCase(name)
  return camel.charAt(0).toUpperCase() + camel.slice(1)
}

function javaType(sqlType: string): string {
  const type = sqlType.toLowerCase()
  if (type.startsWith('bigint')) return 'Long'
  if (type.startsWith('tinyint') || type.startsWith('smallint') || type.startsWith('int')) return 'Integer'
  if (type.startsWith('decimal') || type.startsWith('numeric')) return 'BigDecimal'
  if (type.startsWith('datetime') || type.startsWith('timestamp')) return 'LocalDateTime'
  if (type.startsWith('date')) return 'LocalDate'
  return 'String'
}

function tsType(sqlType: string): string {
  const type = sqlType.toLowerCase()
  if (/(bigint|tinyint|smallint|int|decimal|numeric)/.test(type)) return 'number'
  return 'string'
}

function detailEntityName(ctx: PreviewBuildContext): string {
  return ctx.masterDetail ? pascalCase(ctx.masterDetail.detail.tableName) : ''
}

function detailVariableName(ctx: PreviewBuildContext): string {
  const name = detailEntityName(ctx)
  return name ? name.charAt(0).toLowerCase() + name.slice(1) : ''
}

function listVoName(ctx: PreviewBuildContext): string {
  return ctx.masterDetail ? `${ctx.entity}ListVO` : `${ctx.entity}VO`
}

function versionFieldOf(ctx: PreviewBuildContext): TableField | undefined {
  const md = ctx.masterDetail
  if (!md?.versioned) return undefined
  return ctx.fields.find((field) => field.name === md.versionField)
}

function permAttr(ctx: PreviewBuildContext, action: string): string {
  return ctx.permissionConfig ? ` v-hasPermi="['${ctx.permBase}:${action}']"` : ''
}

function pageFilePath(ctx: PreviewBuildContext, page: PageConfig): string {
  const base = `jjx-web/src/views/${ctx.module}/${ctx.object}`
  if (page.display === 'route') return `${base}/${page.key}.vue`
  if (page.display === 'dialog') return `${base}/components/${pascalCase(page.key)}Dialog.vue`
  return `${base}/components/${pascalCase(page.key)}.vue`
}

function pageTag(page: PageConfig): string {
  const template = optionLabel(PAGE_TEMPLATE_OPTIONS, page.template)
  const display = optionLabel(PAGE_DISPLAY_OPTIONS, page.display)
  return page.display === 'route' ? template : `${template}·${display}`
}

export function buildPreviewFiles(ctx: PreviewBuildContext): GeneratedFile[] {
  const files: GeneratedFile[] = []
  const add = (path: string, tag: string, code: string) => {
    files.push({ path, name: path.split('/').pop() ?? path, tag, code })
  }
  const ops = ctx.operations.filter((op) => op.enabled)

  if (ctx.backendEnabled) {
    const layers = ctx.backendLayers
    const base = `jjx-server/src/main/java/com/jjx/${ctx.module}`
    if (layers.length) {
      add(`${base}/domain/entity/${ctx.entity}.java`, '实体', entityCode(ctx))
      if (ctx.masterDetail) {
        add(`${base}/domain/entity/${detailEntityName(ctx)}.java`, '明细实体', detailEntityCode(ctx))
      }
    }
    if (ctx.masterDetail && layers.some((layer) => layer === 'controller' || layer === 'service')) {
      const detail = detailEntityName(ctx)
      add(`${base}/domain/dto/${ctx.entity}DTO.java`, 'DTO', masterDtoCode(ctx, true))
      add(`${base}/domain/dto/${detail}DTO.java`, '明细DTO', detailDtoCode(ctx))
      add(`${base}/domain/vo/${ctx.entity}VO.java`, 'VO', masterVoCode(ctx))
      add(`${base}/domain/vo/${detail}VO.java`, '明细VO', detailVoCode(ctx))
      add(`${base}/domain/vo/${listVoName(ctx)}.java`, 'ListVO', listVoCode(ctx))
    }
    if (layers.includes('controller') && ops.length) {
      add(
        `${base}/controller/${ctx.entity}Controller.java`,
        'Controller',
        controllerCode(ctx, ops),
      )
    }
    if (layers.includes('service')) {
      add(`${base}/service/${ctx.entity}Service.java`, 'Service', serviceCode(ctx, ops))
      add(
        `${base}/service/impl/${ctx.entity}ServiceImpl.java`,
        'ServiceImpl',
        serviceImplCode(ctx, ops),
      )
    }
    if (layers.includes('mapper')) {
      add(`${base}/mapper/${ctx.entity}Mapper.java`, 'Mapper', mapperCodeFor(ctx.entity))
      if (ctx.masterDetail) {
        add(
          `${base}/mapper/${detailEntityName(ctx)}Mapper.java`,
          '明细Mapper',
          mapperCodeFor(detailEntityName(ctx)),
        )
      }
    }
    if (layers.includes('query')) {
      add(
        `${base}/query/${ctx.entity}QueryMapper.java`,
        'QueryMapper',
        queryMapperCode(ctx),
      )
    }
  }

  if (ctx.frontendEnabled) {
    for (const page of ctx.pages) {
      add(pageFilePath(ctx, page), pageTag(page), pageCode(ctx, page, ops))
    }
    const sharedFormPage = ctx.pages.find((page) => page.template === 'form' && page.componentized)
    if (sharedFormPage) {
      add(
        `jjx-web/src/views/${ctx.module}/${ctx.object}/components/${ctx.entity}Form.vue`,
        '组件',
        sharedFormCode(ctx, sharedFormPage),
      )
    }
    if (ops.some((op) => op.frontendApi)) {
      add(`jjx-web/src/api/${ctx.module}/${ctx.object}.ts`, 'API', apiCode(ctx, ops))
    }
    add(`jjx-web/src/types/${ctx.module}/${ctx.object}.ts`, '类型', typesCode(ctx))
    if (ctx.permissionConfig) {
      add(
        `jjx-docs/sql/migrations/NN_codegen_${ctx.tableName}_menu.sql`,
        '菜单权限',
        menuSqlCode(ctx, ops),
      )
    }
  }

  return files
}

function entityCodeFor(tableName: string, entity: string, fields: TableField[]): string {
  const inherited = new Set(['create_by', 'create_time', 'update_by', 'update_time', 'remark'])
  const fieldCode = fields
    .filter((item) => !inherited.has(item.name))
    .map((item) => `    /** ${item.comment} */\n    private ${javaType(item.type)} ${camelCase(item.name)};`)
    .join('\n\n')
  return `import com.baomidou.mybatisplus.annotation.TableName;
import com.jjx.common.core.domain.BaseEntity;
import lombok.Data;

@Data
@TableName("${tableName}")
public class ${entity} extends BaseEntity {
${fieldCode}
}`
}

function entityCode(ctx: PreviewBuildContext): string {
  return entityCodeFor(ctx.tableName, ctx.entity, ctx.fields)
}

function detailEntityCode(ctx: PreviewBuildContext): string {
  const md = ctx.masterDetail
  if (!md) return ''
  return entityCodeFor(md.detail.tableName, detailEntityName(ctx), md.detail.fields)
}

function javaFieldLines(fields: TableField[], indent = '    '): string {
  return fields
    .map((item) => `${indent}private ${javaType(item.type)} ${camelCase(item.name)};`)
    .join('\n')
}

function masterDtoCode(ctx: PreviewBuildContext, withItems: boolean): string {
  const items = withItems
    ? `\n\n    @Valid\n    private List<${detailEntityName(ctx)}DTO> items;`
    : ''
  return `import jakarta.validation.Valid;
import lombok.Data;

import java.util.List;

@Data
public class ${ctx.entity}DTO {
${javaFieldLines(ctx.fields)}${items}
}`
}

function detailDtoCode(ctx: PreviewBuildContext): string {
  const md = ctx.masterDetail
  if (!md) return ''
  return `import lombok.Data;

@Data
public class ${detailEntityName(ctx)}DTO {
${javaFieldLines(md.detail.fields)}
}`
}

function masterVoCode(ctx: PreviewBuildContext): string {
  const items = ctx.masterDetail
    ? `\n\n    private List<${detailEntityName(ctx)}VO> items;`
    : ''
  return `import lombok.Data;

import java.util.List;

@Data
public class ${ctx.entity}VO {
${javaFieldLines(ctx.fields)}${items}
}`
}

function detailVoCode(ctx: PreviewBuildContext): string {
  const md = ctx.masterDetail
  if (!md) return ''
  return `import lombok.Data;

@Data
public class ${detailEntityName(ctx)}VO {
${javaFieldLines(md.detail.fields)}
}`
}

function listVoCode(ctx: PreviewBuildContext): string {
  const md = ctx.masterDetail
  const fields = listFields(ctx)
  const summary: string[] = []
  if (md?.summaryCount) summary.push('    private Long itemCount;')
  if (md?.summaryQuantity) summary.push('    private BigDecimal totalQuantity;')
  return `import lombok.Data;

import java.math.BigDecimal;

@Data
public class ${listVoName(ctx)} {
${javaFieldLines(fields)}
${summary.join('\n')}
}`
}

function listFields(ctx: PreviewBuildContext): TableField[] {
  const md = ctx.masterDetail
  const versionField = versionFieldOf(ctx)
  return ctx.fields.filter(
    (field) =>
      field.inList ||
      (md?.versioned && versionField !== undefined && field.name === versionField.name),
  )
}

function serviceSignature(ctx: PreviewBuildContext, op: OperationRow): string {
  switch (op.key) {
    case 'list':
      return `PageResult<${listVoName(ctx)}> page(${ctx.entity}QueryDTO query)`
    case 'detail':
      return `${ctx.entity}VO detail(Long id)`
    case 'create':
      return `Long create(${ctx.entity}DTO dto)`
    case 'update':
      return `void update(Long id, ${ctx.entity}DTO dto)`
    case 'delete':
      return `void delete(Long id)`
    case 'export':
      return `void export(${ctx.entity}QueryDTO query, HttpServletResponse response)`
    case 'import':
      return `String importData(MultipartFile file)`
    default:
      return `Object ${op.key}(Map<String, Object> body)`
  }
}

function serviceBody(ctx: PreviewBuildContext, op: OperationRow): string {
  switch (op.key) {
    case 'list':
      return `        // QueryMapper 负责读模型分页查询\n        return null;`
    case 'detail':
      return `        return null; // 按 id 查读模型 / 聚合根`
    case 'create':
      if (ctx.masterDetail) {
        return `        ${ctx.entity} entity = new ${ctx.entity}();
        // 主表字段映射
        ${ctx.variable}Mapper.insert(entity);
        // 明细随主表保存（同一事务）
        for (${detailEntityName(ctx)}DTO item : dto.getItems()) {
            ${detailEntityName(ctx)} detail = new ${detailEntityName(ctx)}();
            // 明细字段映射
            ${detailVariableName(ctx)}Mapper.insert(detail);
        }
        return entity.getId();`
      }
      return `        ${ctx.entity} entity = new ${ctx.entity}();\n        // 按字段映射 DTO -> entity\n        ${ctx.variable}Mapper.insert(entity);\n        return entity.getId();`
    case 'update':
      if (ctx.masterDetail) {
        return `        // 更新主表后保存明细（同一事务）
        ${ctx.variable}Mapper.updateById(entity);
        // 明细保存：按主表 id 覆盖或 diff（${detailVariableName(ctx)}Mapper）`
      }
      return `        // 校验存在性与唯一性后更新\n        ${ctx.variable}Mapper.updateById(entity);`
    case 'delete':
      if (ctx.masterDetail) {
        return `        // 删除主表 + 明细（同一事务，按业务决定级联或保留历史）
        ${ctx.variable}Mapper.deleteById(id);`
      }
      return `        ${ctx.variable}Mapper.deleteById(id);`
    case 'export':
      return `        // 复用读模型导出口径`
    case 'import':
      return `        // 解析、预检、整表事务写入\n        return "导入完成";`
    default:
      return `        // TODO 自定义接口业务实现`
  }
}

function eventBizId(op: OperationRow): string {
  if (op.key === 'create') return '#result'
  if (op.key === 'update' || op.key === 'delete' || op.key === 'approve') return '#id'
  if (op.pathSuffix.includes('{id}')) return '#id'
  return ''
}

function eventAnnotation(ctx: PreviewBuildContext, op: OperationRow): string {
  const code = eventCodeFor(op, ctx.module, ctx.object)
  const bizId = eventBizId(op)
  const params = op.eventParams
    .split(',')
    .map((item) => item.trim())
    .filter(Boolean)
    .map((item) => `"${item.replace(/"/g, '\\"')}"`)
    .join(', ')
  const bizIdPart = bizId ? `, bizId = "${bizId}"` : ''
  const paramsPart = params ? `, params = {${params}}` : ''
  return `@Event(value = "${code}"${bizIdPart}, bizType = "'${ctx.module}'"${paramsPart})`
}

function controllerSignature(ctx: PreviewBuildContext, op: OperationRow): string {
  switch (op.key) {
    case 'list':
      return `public Result<PageResult<${listVoName(ctx)}>> list(${ctx.entity}QueryDTO query)`
    case 'detail':
      return `public Result<${ctx.entity}VO> detail(@PathVariable Long id)`
    case 'create':
      return `public Result<Long> create(@RequestBody @Valid ${ctx.entity}DTO dto)`
    case 'update':
      return `public Result<Void> update(@PathVariable Long id, @RequestBody @Valid ${ctx.entity}DTO dto)`
    case 'delete':
      return `public Result<Void> delete(@PathVariable Long id)`
    case 'export':
      return `public void export(${ctx.entity}QueryDTO query, HttpServletResponse response)`
    case 'import':
      return `public Result<String> importData(@RequestParam("file") MultipartFile file)`
    default:
      return `public Result<Object> ${op.key}(@RequestBody Map<String, Object> body)`
  }
}

function controllerBody(ctx: PreviewBuildContext, op: OperationRow): string {
  switch (op.key) {
    case 'list':
      return `return Result.success(${ctx.variable}Service.page(query));`
    case 'detail':
      return `return Result.success(${ctx.variable}Service.detail(id));`
    case 'create':
      return `return Result.success(${ctx.variable}Service.create(dto));`
    case 'update':
      return `${ctx.variable}Service.update(id, dto);\n        return Result.success();`
    case 'delete':
      return `${ctx.variable}Service.delete(id);\n        return Result.success();`
    case 'export':
      return `${ctx.variable}Service.export(query, response);`
    case 'import':
      return `return Result.success(${ctx.variable}Service.importData(file));`
    default:
      return `return Result.success(${ctx.variable}Service.${op.key}(body));`
  }
}

function controllerCode(ctx: PreviewBuildContext, ops: OperationRow[]): string {
  const methods = ops
    .map((op) => {
      const annotations = [`    @${MAPPING_ANNOTATION[op.method]}("${op.pathSuffix}")`]
      if (op.permissionEnabled) {
        annotations.push(`    @SaCheckPermission("${ctx.permBase}:${op.permissionAction}")`)
      }
      if (op.logType !== 0) {
        annotations.push(
          `    @Log(module = "${ctx.tableComment}", businessType = BusinessType.${
            BUSINESS_TYPE_NAMES[op.logType] ?? 'OTHER'
          }, action = "${op.label}")`,
        )
      }
      return `${annotations.join('\n')}\n    ${controllerSignature(ctx, op)} {\n        ${controllerBody(ctx, op)}\n    }`
    })
    .join('\n\n')
  return `import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.page.PageResult;
import com.jjx.common.core.result.Result;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("${ctx.apiBase}")
@RequiredArgsConstructor
public class ${ctx.entity}Controller {
    private final ${ctx.entity}Service ${ctx.variable}Service;

${methods}
}`
}

function serviceCode(ctx: PreviewBuildContext, ops: OperationRow[]): string {
  const methods = ops.map((op) => `    ${serviceSignature(ctx, op)};`).join('\n')
  return `import com.jjx.common.core.page.PageResult;

import java.util.Map;

public interface ${ctx.entity}Service {
${methods}
}`
}

function serviceImplCode(ctx: PreviewBuildContext, ops: OperationRow[]): string {
  const methods = ops
    .map((op) => {
      const lines = ['    @Override']
      if (op.transaction && op.method !== 'GET') {
        lines.push('    @Transactional(rollbackFor = Exception.class)')
      }
      if (op.eventType !== 'none') {
        lines.push(`    // 事件：${optionLabel(EVENT_TYPE_OPTIONS, op.eventType)}（模板、接收人、看板由事件配置页维护）`)
        lines.push(`    ${eventAnnotation(ctx, op)}`)
      }
      lines.push(`    public ${serviceSignature(ctx, op)} {`)
      lines.push(serviceBody(ctx, op))
      lines.push('    }')
      return lines.join('\n')
    })
    .join('\n\n')
  return `import com.jjx.common.core.page.PageResult;
import com.jjx.system.annotation.Event;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class ${ctx.entity}ServiceImpl implements ${ctx.entity}Service {
    private final ${ctx.entity}Mapper ${ctx.variable}Mapper;${
      ctx.masterDetail
        ? `\n    private final ${detailEntityName(ctx)}Mapper ${detailVariableName(ctx)}Mapper;`
        : ''
    }
${methods}
}`
}

function mapperCodeFor(entity: string): string {
  return `import com.baomidou.mybatisplus.core.mapper.BaseMapper;

public interface ${entity}Mapper extends BaseMapper<${entity}> {
}`
}

function queryMapperCode(ctx: PreviewBuildContext): string {
  if (!ctx.masterDetail) {
    return `@Mapper
public interface ${ctx.entity}QueryMapper {
    IPage<${ctx.entity}VO> page(Page<${ctx.entity}VO> page, @Param("query") ${ctx.entity}QueryDTO query);

    // SQL 放 QueryMapper XML：只做单表/读模型查询；跨聚合数据用批量 IN 组装
}`
  }
  const md = ctx.masterDetail
  const detail = detailEntityName(ctx)
  const listVo = listVoName(ctx)
  const lines: string[] = []
  const selects: string[] = []
  const joins: string[] = []
  if (md.summaryCount) selects.push('COUNT(i.item_id) AS item_count')
  if (md.summaryQuantity) selects.push(`COALESCE(SUM(i.${md.quantityField}), 0) AS total_quantity`)
  if (selects.length) {
    joins.push(`LEFT JOIN ${md.detail.tableName} i ON i.${md.detail.foreignKey} = b.${primaryKey(ctx)}`)
  }
  lines.push('    // 列表读模型：主表 + 明细汇总（读模型查询，不建汇总表）')
  lines.push('    // SELECT b.*' + (selects.length ? `, ${selects.join(', ')}` : ''))
  lines.push(`    // FROM ${ctx.tableName} b` + (joins.length ? `\n    // ${joins.join('\n    // ')}` : ''))
  if (selects.length) lines.push('    // GROUP BY b.' + primaryKey(ctx))
  if (md.versioned) {
    lines.push(`    // 多版本：version 是主表字段，按 ${camelCase(md.versionField)} 过滤；最新版本/历史版本走读模型查询，不另建版本表`)
  }
  return `@Mapper
public interface ${ctx.entity}QueryMapper {
    IPage<${listVo}> page(Page<${listVo}> page, @Param("query") ${ctx.entity}QueryDTO query);

${lines.join('\n')}
}`
}

function primaryKey(ctx: PreviewBuildContext): string {
  const pk = ctx.fields.find((field) => field.name === 'id' || /(^|_)id$/.test(field.name))
  return pk ? pk.name : ctx.fields[0]?.name ?? 'id'
}

function htmlAttr(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/"/g, '&quot;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
}

function controlCode(field: TableField, model: string): string {
  const disabled = field.readonly ? ' disabled' : ''
  const placeholder = htmlAttr(field.placeholder || `请输入${field.comment}`)
  const maxlength = field.maxlength > 0 ? ` :maxlength="${field.maxlength}"` : ''
  switch (field.control) {
    case 'textarea':
      return `<el-input v-model="${model}" type="textarea" :rows="3" placeholder="${placeholder}"${maxlength}${disabled} />`
    case 'number':
      return `<el-input-number v-model="${model}"${disabled} />`
    case 'select':
      return `<el-select v-model="${model}" placeholder="${htmlAttr(field.placeholder || field.dict || '请选择')}"${disabled} style="width: 100%" />`
    case 'switch':
      return `<el-switch v-model="${model}"${disabled} />`
    case 'date':
      return `<el-date-picker v-model="${model}" type="date" placeholder="${htmlAttr(field.placeholder || '请选择日期')}" value-format="YYYY-MM-DD"${disabled} />`
    case 'datetime':
      return `<el-date-picker v-model="${model}" type="datetime" placeholder="${htmlAttr(field.placeholder || '请选择时间')}" value-format="YYYY-MM-DD HH:mm:ss"${disabled} />`
    case 'user':
      return `<UserSelect v-model="${model}"${disabled} />`
    case 'product':
      return `<ProductSelector v-model="${model}"${disabled} />`
    case 'customer':
      return `<CustomerSelector v-model="${model}"${disabled} />`
    case 'supplier':
      return `<SupplierSelector v-model="${model}"${disabled} />`
    case 'material':
      return `<MaterialSelector v-model="${model}"${disabled} />`
    case 'attachment':
      return `<AttachmentUploader v-model="${model}"${disabled} />`
    default:
      return `<el-input v-model="${model}" placeholder="${placeholder}"${maxlength}${disabled} />`
  }
}

function formFieldsCode(ctx: PreviewBuildContext, page?: PageConfig): string {
  const columns = page?.formColumns && page.formColumns > 0 ? page.formColumns : 1
  const autoSpan = Math.max(1, Math.floor(24 / columns))
  const items = ctx.fields
    .filter((field) => field.inForm)
    .map((field) => {
      const model = `form.${camelCase(field.name)}`
      const span = field.formSpan > 0 ? Math.min(24, field.formSpan) : autoSpan
      return `        <el-col :span="${span}">
          <el-form-item label="${field.comment}" prop="${camelCase(field.name)}">
            ${controlCode(field, model)}
          </el-form-item>
        </el-col>`
    })
    .join('\n')
  return `      <el-row :gutter="20">
${items}
      </el-row>`
}

function searchFieldsCode(ctx: PreviewBuildContext): string {
  const lines = ctx.fields
    .filter((field) => field.inQuery)
    .map((field) => `  { prop: '${camelCase(field.name)}', label: '${field.comment}', type: 'input' },`)
  const version = versionFieldOf(ctx)
  if (version && !version.inQuery) {
    lines.push(`  { prop: '${camelCase(version.name)}', label: '${version.comment}', type: 'input' },`)
  }
  return lines.join('\n')
}

function listColumnsCode(ctx: PreviewBuildContext): string {
  const lines = ctx.fields
    .filter((field) => field.inList)
    .map((field) => `  { label: '${field.comment}', prop: '${camelCase(field.name)}' },`)
  const version = versionFieldOf(ctx)
  if (version && !version.inList) {
    lines.push(`  { label: '${version.comment}', prop: '${camelCase(version.name)}' },`)
  }
  const md = ctx.masterDetail
  if (md?.summaryCount) lines.push(`  { label: '明细行数', prop: 'itemCount' },`)
  if (md?.summaryQuantity) lines.push(`  { label: '用量合计', prop: 'totalQuantity' },`)
  return lines.join('\n')
}

function listPageCode(ctx: PreviewBuildContext, page: PageConfig, ops: OperationRow[]): string {
  const blocks = page.blocks.filter((block) => block.enabled).map((block) => block.type)
  const bound = ops.filter((op) => page.boundOps.includes(op.key))
  const findOp = (key: string) => bound.find((op) => op.key === key)
  const listOp = findOp('list') ?? ops.find((op) => op.key === 'list')
  const toolbarOps = bound.filter((op) => op.pageButton && !['update', 'delete'].includes(op.key))
  const updateOp = findOp('update')
  const deleteOp = findOp('delete')
  const toolbarButtons = toolbarOps
    .map(
      (op) =>
        `  { key: '${op.key}', label: '${op.label}'${op.key === 'create' ? ", type: 'primary'" : ''}${
          ctx.permissionConfig ? `, permission: '${ctx.permBase}:${op.permissionAction}'` : ''
        } },`,
    )
    .join('\n')
  const rowActions = [
    updateOp
      ? `        <el-button link type="primary" @click="handleEdit(row)"${permAttr(ctx, updateOp.permissionAction)}>编辑</el-button>`
      : '',
    deleteOp
      ? `        <el-button link type="danger" @click="handleDelete(row)"${permAttr(ctx, deleteOp.permissionAction)}>删除</el-button>`
      : '',
  ]
    .filter(Boolean)
    .join('\n')
  const hasTable = blocks.includes('table')
  const rowActionsMarkup =
    hasTable && blocks.includes('rowActions')
      ? `      <template #action="{ row }">\n${rowActions || '        <span>-</span>'}\n      </template>`
      : ''
  const dataTableLines = [
    '      :data="data"',
    '      :loading="loading"',
    '      :total="total"',
    '      :columns="columns"',
    blocks.includes('pagination') ? '' : '      :pageable="false"',
    '      @page-change="handlePageChange"',
    '      @size-change="handleSizeChange"',
  ].filter(Boolean)
  const tableMarkup = hasTable
    ? `    <DataTable\n${dataTableLines.join('\n')}\n    >\n${rowActionsMarkup ? `${rowActionsMarkup}\n` : ''}    </DataTable>`
    : ''
  const searchMarkup = blocks.includes('search')
    ? '    <SearchForm v-model="queryParams" :fields="searchFields" @search="handleSearch" @reset="handleReset" />'
    : ''
  const toolbarMarkup = blocks.includes('toolbar')
    ? '    <Toolbar :buttons="toolbarButtons" @click="handleToolbarClick" @refresh="getList" />'
    : ''
  const markupByType: Record<string, string> = {
    search: searchMarkup,
    toolbar: toolbarMarkup,
    table: tableMarkup,
  }
  const body = blocks
    .map((type) => markupByType[type] ?? '')
    .filter(Boolean)
    .join('\n')
  return `<template>
  <div class="${ctx.object}-page">
${body}
  </div>
</template>

<script setup lang="ts">
import { SearchForm, Toolbar, DataTable } from '@/components/common-ui'
import { useTable } from '@/composables/useTable'
import { ${ctx.variable}Api } from '@/api/${ctx.module}/${ctx.object}'

const { data, loading, total, queryParams, getList, handleSearch, handleReset, handlePageChange, handleSizeChange } =
  useTable({ api: ${ctx.variable}Api.${listOp?.key ?? 'list'} })

const toolbarButtons = [
${toolbarButtons}
]
const searchFields = [
${searchFieldsCode(ctx)}
]
const columns = [
${listColumnsCode(ctx)}
]

function handleToolbarClick(key: string) {
  // 按 key 调对应接口
}
function handleEdit(row: any) {
  // 打开编辑页 / 编辑弹窗
}
function handleDelete(row: any) {
  // 调删除接口
}
</script>`
}

function formPageCode(ctx: PreviewBuildContext, page: PageConfig, ops: OperationRow[]): string {
  const bound = ops.filter((op) => page.boundOps.includes(op.key))
  const findOp = (key: string) => bound.find((op) => op.key === key)
  const isEdit = page.key === 'edit' || page.boundOps.includes('update')
  const createOp = findOp('create')
  const updateOp = findOp('update')
  const formMarkup = !hasPageBlock(page.blocks, 'form')
    ? '      <!-- 未选择表单布局块 -->'
    : page.componentized
      ? `      <${ctx.entity}Form v-model="form" />`
      : `      <el-form ref="formRef" :model="form" :rules="rules" label-width="${page.labelWidth}px">
${formFieldsCode(ctx, page)}
      </el-form>`
  const isDialog = page.display === 'dialog'
  const componentImport = page.componentized
    ? `import ${ctx.entity}Form from '${isDialog ? './' : './components/'}${ctx.entity}Form.vue'\n`
    : ''
  const dialogImport = isDialog ? `import AppDialog from '@/components/common-ui/AppDialog.vue'\n` : ''
  const routerImport = isDialog
    ? ''
    : `import { ${isEdit ? 'useRoute, ' : ''}useRouter } from 'vue-router'\n`
  const propsLine = isDialog && isEdit ? `const props = defineProps<{ id?: number }>()\n` : ''
  const routerLine = isDialog ? '' : 'const router = useRouter()\n'
  const idLine = !isDialog && isEdit ? `const route = useRoute()\nconst id = Number(route.params.id)\n` : ''
  const idArg = isDialog ? (isEdit ? 'props.id ?? 0, ' : '') : isEdit ? 'id, ' : ''
  const saveCall = isEdit
    ? `await ${ctx.variable}Api.${updateOp?.key ?? 'update'}(${idArg}form)`
    : `await ${ctx.variable}Api.${createOp?.key ?? 'create'}(form)`
  const footer = isDialog
    ? `    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
    </template>`
    : `      <div class="form-actions">
        <el-button @click="goBack">返回</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </div>`
  const template = isDialog
    ? `<template>
  <AppDialog v-model="visible" :title="'${page.title}'" width="min(900px, 92vw)">
${formMarkup}
${footer}
  </AppDialog>
</template>`
    : `<template>
  <div class="${ctx.object}-${page.key}-page">
    <el-card shadow="never">
${formMarkup}
${footer}
    </el-card>
  </div>
</template>`
  const backFn = isDialog ? '' : `\nfunction goBack() {\n  router.back()\n}`
  return `${template}

<script setup lang="ts">
import { reactive, ref } from 'vue'
${dialogImport}${routerImport}${componentImport}import { ${ctx.variable}Api } from '@/api/${ctx.module}/${ctx.object}'

${propsLine}${routerLine}${idLine}${isDialog ? 'const visible = ref(false)\n' : ''}const form = reactive<Record<string, any>>({})
const saving = ref(false)

async function handleSave() {
  saving.value = true
  // ${saveCall}
  saving.value = false
}${backFn}
</script>`
}

function detailPageCode(ctx: PreviewBuildContext, page: PageConfig): string {
  const items = ctx.fields
    .filter((field) => field.inList || field.inForm)
    .slice(0, 8)
    .map((field) => `      <el-descriptions-item label="${field.comment}">{{ detail.${camelCase(field.name)} }}</el-descriptions-item>`)
    .join('\n')
  return `<template>
  <el-card shadow="never">
    <div class="page-title">${page.title}</div>
    <el-descriptions :column="2" border>
${items}
    </el-descriptions>
  </el-card>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ${ctx.variable}Api } from '@/api/${ctx.module}/${ctx.object}'

const detail = ref<Record<string, any>>({})
// 初始化：${ctx.variable}Api.detail(id)
</script>`
}

function importPageCode(ctx: PreviewBuildContext, page: PageConfig, ops: OperationRow[]): string {
  const importOp = ops.find((op) => op.key === 'import')
  return `<template>
  <el-card shadow="never">
    <div class="page-title">${page.title}</div>
    <el-upload :auto-upload="false" :limit="1" accept=".xlsx,.xls" :on-change="handleFileChange">
      <el-button type="primary">选择导入文件</el-button>
    </el-upload>
    <el-button type="primary" :loading="importing" @click="handleImport">开始导入</el-button>
  </el-card>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ${ctx.variable}Api } from '@/api/${ctx.module}/${ctx.object}'

const importing = ref(false)
const file = ref<File | null>(null)

function handleFileChange(uploadFile: any) {
  file.value = uploadFile.raw
}

async function handleImport() {
  importing.value = true
  // await ${ctx.variable}Api.${importOp?.key ?? 'import'}(file)
  importing.value = false
}
</script>`
}

function statsPageCode(ctx: PreviewBuildContext, page: PageConfig): string {
  return `<template>
  <div class="${ctx.object}-${page.key}-page">
    <div class="page-title">${page.title}</div>
    <el-row :gutter="16">
      <el-col v-for="item in cards" :key="item.label" :span="6">
        <el-card shadow="never">
          <div class="stat-label">{{ item.label }}</div>
          <div class="stat-value">{{ item.value }}</div>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
const cards = [
  { label: '总数', value: 0 },
  { label: '本月新增', value: 0 },
  { label: '待处理', value: 0 },
]
</script>`
}

function componentPageCode(ctx: PreviewBuildContext, page: PageConfig): string {
  return `<template>
  <div class="${ctx.object}-${page.key}">
    <el-form label-width="${page.labelWidth}px">
${formFieldsCode(ctx, page)}
    </el-form>
  </div>
</template>

<script setup lang="ts">
import { reactive } from 'vue'

const props = defineProps<{ value?: Record<string, any> }>()
const emit = defineEmits<{ (e: 'change', value: Record<string, any>): void }>()
const form = reactive<Record<string, any>>({ ...(props.value ?? {}) })
</script>`
}

function masterDetailPageCode(
  ctx: PreviewBuildContext,
  page: PageConfig,
  ops: OperationRow[],
): string {
  const md = ctx.masterDetail
  if (!md) return ''
  const blocks = page.blocks.filter((block) => block.enabled).map((block) => block.type)
  const bound = ops.filter((op) => page.boundOps.includes(op.key))
  const findOp = (key: string) => bound.find((op) => op.key === key)
  const isEdit = page.key === 'edit' || page.boundOps.includes('update')
  const createOp = findOp('create')
  const updateOp = findOp('update')
  const isDialog = page.display === 'dialog'

  const masterCard = blocks.includes('masterForm')
    ? `    <el-card shadow="never" class="master-card">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="${page.labelWidth}px">
${formFieldsCode(ctx, page)}
      </el-form>
    </el-card>`
    : ''

  const detailFields = md.detail.fields.filter((field) => field.inForm)
  const detailColumns = detailFields
    .map(
      (field) => `        <el-table-column label="${field.comment}" min-width="140">
          <template #default="{ row }">
            ${controlCode(field, `row.${camelCase(field.name)}`)}
          </template>
        </el-table-column>`,
    )
    .join('\n')
  const hasTable = blocks.includes('detailTable')
  const hasActions = blocks.includes('detailActions')
  const deleteColumn = hasActions
    ? `        <el-table-column label="操作" width="80" align="center">
          <template #default="{ $index }">
            <el-button link type="danger" @click="removeItem($index)">删除</el-button>
          </template>
        </el-table-column>`
    : ''
  const detailCard = hasTable
    ? `    <el-card shadow="never" class="detail-card">
      <template #header>
        <div class="detail-header">
          <span>${md.detail.comment}</span>${hasActions ? `\n          <el-button type="primary" size="small" @click="addItem">新增行</el-button>` : ''}
        </div>
      </template>${md.detail.tree ? `\n      <!-- 树形明细：${md.detail.treeField}，生成时按 TreeNode/TreeUtils 组树 -->` : ''}
      <el-table :data="form.items" border>
        <el-table-column type="index" label="序号" width="56" />
${detailColumns}${deleteColumn ? `\n${deleteColumn}` : ''}
      </el-table>
    </el-card>`
    : ''

  const markupByType: Record<string, string> = {
    masterForm: masterCard,
    detailTable: detailCard,
  }
  const content = blocks
    .map((type) => markupByType[type] ?? '')
    .filter(Boolean)
    .join('\n')
  const propsLine = isDialog && isEdit ? `const props = defineProps<{ id?: number }>()\n` : ''
  const routerImport = isDialog
    ? ''
    : `import { ${isEdit ? 'useRoute, ' : ''}useRouter } from 'vue-router'\n`
  const dialogImport = isDialog ? `import AppDialog from '@/components/common-ui/AppDialog.vue'\n` : ''
  const routerLine = isDialog ? '' : 'const router = useRouter()\n'
  const idLine =
    !isDialog && isEdit ? `const route = useRoute()\nconst id = Number(route.params.id)\n` : ''
  const idArg = isDialog ? (isEdit ? 'props.id ?? 0, ' : '') : isEdit ? 'id, ' : ''
  const saveCall = isEdit
    ? `await ${ctx.variable}Api.${updateOp?.key ?? 'update'}(${idArg}form)`
    : `await ${ctx.variable}Api.${createOp?.key ?? 'create'}(form)`
  const footer = isDialog
    ? `    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
    </template>`
    : `      <div class="form-actions">
        <el-button @click="goBack">返回</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </div>`
  const template = isDialog
    ? `<template>
  <AppDialog v-model="visible" :title="'${page.title}'" width="min(1000px, 94vw)">
${content}
${footer}
  </AppDialog>
</template>`
    : `<template>
  <div class="${ctx.object}-${page.key}-page">
${content}
${footer}
  </div>
</template>`
  const backFn = isDialog ? '' : `\nfunction goBack() {\n  router.back()\n}`
  return `${template}

<script setup lang="ts">
import { reactive, ref } from 'vue'
${dialogImport}${routerImport}import { ${ctx.variable}Api } from '@/api/${ctx.module}/${ctx.object}'

${propsLine}${isDialog ? 'const visible = ref(false)\n' : ''}${routerLine}${idLine}const form = reactive<Record<string, any>>({ items: [] })
const saving = ref(false)

function addItem() {
  form.items.push({})
}
function removeItem(index: number) {
  form.items.splice(index, 1)
}

async function handleSave() {
  saving.value = true
  // 主子表：主表 + items 同一事务保存
  // ${saveCall}
  saving.value = false
}${backFn}
</script>`
}

function pageCode(ctx: PreviewBuildContext, page: PageConfig, ops: OperationRow[]): string {
  switch (page.template) {
    case 'list':
      return listPageCode(ctx, page, ops)
    case 'form':
      return formPageCode(ctx, page, ops)
    case 'masterDetail':
      return ctx.masterDetail ? masterDetailPageCode(ctx, page, ops) : formPageCode(ctx, page, ops)
    case 'detail':
      return detailPageCode(ctx, page)
    case 'import':
      return importPageCode(ctx, page, ops)
    case 'stats':
      return statsPageCode(ctx, page)
    case 'component':
      return componentPageCode(ctx, page)
    default:
      return ''
  }
}

function sharedFormCode(ctx: PreviewBuildContext, page: PageConfig): string {
  return `<template>
  <el-form ref="formRef" :model="form" :rules="rules" label-width="${page.labelWidth}px">
${formFieldsCode(ctx, page)}
  </el-form>
</template>

<script setup lang="ts">
import { reactive, ref, watch } from 'vue'

const props = defineProps<{ modelValue: Record<string, any> }>()
const emit = defineEmits<{ (e: 'update:modelValue', value: Record<string, any>): void }>()
const formRef = ref()
const form = reactive<Record<string, any>>({ ...props.modelValue })
const rules = {}

watch(() => props.modelValue, (value) => Object.assign(form, value), { deep: true })
watch(form, (value) => emit('update:modelValue', { ...value }), { deep: true })
</script>`
}

function jsPath(raw: string): string {
  const pieces = raw.split('{id}')
  if (pieces.length === 1) return `'${raw}'`
  return pieces.reduce((acc, piece, index) => {
    const quoted = `'${piece}'`
    if (index === 0) return quoted
    return `${acc} + id${piece ? ` + ${quoted}` : ''}`
  }, '')
}

function apiMethod(ctx: PreviewBuildContext, op: OperationRow): string {
  const url = ctx.apiBase + op.pathSuffix
  const method = op.method.toLowerCase()
  switch (op.key) {
    case 'list':
      return `  list(params: ${ctx.entity}QueryDTO) {\n    return request.get(${jsPath(url)}, { params })\n  },`
    case 'detail':
      return `  detail(id: number) {\n    return request.get(${jsPath(url)})\n  },`
    case 'create':
      return `  create(data: ${ctx.entity}DTO) {\n    return request.post(${jsPath(url)}, data)\n  },`
    case 'update':
      return `  update(id: number, data: ${ctx.entity}DTO) {\n    return request.${method}(${jsPath(url)}, data)\n  },`
    case 'delete':
      return `  remove(id: number) {\n    return request.${method}(${jsPath(url)})\n  },`
    default:
      return `  ${op.key}(data?: any, id?: number) {\n    return request.${method}(${jsPath(url)}, data)\n  },`
  }
}

function apiCode(ctx: PreviewBuildContext, ops: OperationRow[]): string {
  const methods = ops
    .filter((op) => op.frontendApi)
    .map((op) => apiMethod(ctx, op))
    .join('\n')
  const typeImports = [`${ctx.entity}DTO`, `${ctx.entity}QueryDTO`, `${ctx.entity}VO`]
  if (ctx.masterDetail) typeImports.push(listVoName(ctx))
  const hint = ctx.masterDetail
    ? `// 主子表：create/update 的数据包含 items，由后端同一事务保存；列表返回 ListVO（含版本/汇总字段）\n`
    : ''
  return `import request from '@/utils/request'
import type { ${typeImports.join(', ')} } from '@/types/${ctx.module}/${ctx.object}'

${hint}export const ${ctx.variable}Api = {
${methods}
}`
}

function tsInterfaceFields(fields: TableField[]): string {
  return fields
    .map((item) => `  ${camelCase(item.name)}${item.required ? '' : '?'}: ${tsType(item.type)}`)
    .join('\n')
}

function typesCode(ctx: PreviewBuildContext): string {
  const masterFields = tsInterfaceFields(ctx.fields)
  const queryFields = ctx.fields
    .filter((item) => item.inQuery)
    .map((item) => `  ${camelCase(item.name)}?: ${tsType(item.type)}`)
    .join('\n')
  const queryCode = `export interface ${ctx.entity}QueryDTO {
  pageNum: number
  pageSize: number
${queryFields}
}`
  const md = ctx.masterDetail
  if (!md) {
    return `export interface ${ctx.entity}VO {
${masterFields}
}

export interface ${ctx.entity}DTO {
${masterFields}
}

${queryCode}`
  }
  const detail = detailEntityName(ctx)
  const detailFields = tsInterfaceFields(md.detail.fields)
  const listFieldCode = tsInterfaceFields(listFields(ctx))
  const summary: string[] = []
  if (md.summaryCount) summary.push('  itemCount: number')
  if (md.summaryQuantity) summary.push('  totalQuantity: number')
  return `export interface ${ctx.entity}VO {
${masterFields}

  items: ${detail}VO[]
}

export interface ${ctx.entity}DTO {
${masterFields}

  items: ${detail}DTO[]
}

export interface ${listVoName(ctx)} {
${listFieldCode}
${summary.join('\n')}
}

${queryCode}

export interface ${detail}VO {
${detailFields}
}

export interface ${detail}DTO {
${detailFields}
}`
}

function menuSqlCode(ctx: PreviewBuildContext, ops: OperationRow[]): string {
  const lines: string[] = ['-- 原型示意：菜单与按钮权限（实际由生成器按库中父菜单/ID 生成）']
  const menuPages = ctx.pages.filter((page) => page.menu && page.display === 'route')
  const pagePerms = new Set(menuPages.map((page) => `${ctx.permBase}:${page.permissionAction}`))
  if (menuPages.length) {
    for (const page of menuPages) {
      lines.push(`-- 页面：${page.key}（${page.title}）`)
      lines.push('INSERT INTO sys_menu (menu_name, parent_id, path, component, menu_type, perms)')
      lines.push(
        `VALUES ('${page.title}', @parentId, '${page.routePath}', '${ctx.module}/${ctx.object}/${page.key}', 'C', '${ctx.permBase}:${page.permissionAction}');`,
      )
      lines.push('SET @menuId = LAST_INSERT_ID();', '')
    }
  } else {
    lines.push('-- 没有加入菜单的路由页面', '')
  }
  for (const op of ops.filter((item) => item.permissionEnabled)) {
    const perm = `${ctx.permBase}:${op.permissionAction}`
    if (pagePerms.has(perm)) continue
    lines.push('INSERT INTO sys_menu (menu_name, parent_id, path, component, menu_type, perms)')
    lines.push(`VALUES ('${ctx.tableComment}${op.label}', @menuId, '#', '', 'F', '${perm}');`, '')
  }
  return lines.join('\n')
}
