<template>
  <div class="product-film-panel">
    <!-- 菲林配置标题 -->
    <el-divider content-position="left">
      菲林配置
      <el-tag v-if="filmList.length > 0" size="small" type="primary" class="film-count">
        {{ filmList.length }} 个菲林
      </el-tag>
    </el-divider>

    <el-alert
      v-if="!filmList.length"
      type="info"
      :closable="false"
      show-icon
      title="旧印刷模型已退役：产品菲林改在「工程管理 → 菲林档案 / 样式 / 实体底片」查看维护。"
    />

    <!-- 菲林列表 -->
    <el-table
      v-if="filmList.length > 0"
      :data="filmList"
      border
      size="small"
      max-height="400"
      row-key="filmCode"
      class="film-table"
    >
      <el-table-column label="菲林编码" prop="filmCode" width="130" show-overflow-tooltip />

      <el-table-column label="菲林名称" prop="filmName" min-width="150" show-overflow-tooltip />

      <el-table-column label="菲林类型" prop="filmTypeName" width="100" />

      <el-table-column label="版本" prop="version" width="80" align="center" />

      <el-table-column label="当前版本" width="130" align="center">
        <template #default="{ row }">
          <el-tag v-if="publishedVersion(row.productId)" size="small" type="success">
            已发布 V{{ publishedVersion(row.productId) }}
          </el-tag>
          <span v-else class="muted">未发布</span>
        </template>
      </el-table-column>

      <el-table-column label="尺寸" prop="filmSize" width="120" />

      <el-table-column label="厚度(mm)" prop="filmThickness" width="110" align="right" />

      <el-table-column label="材料" prop="filmMaterial" width="120" show-overflow-tooltip />

      <el-table-column label="颜色" prop="color" width="90" />

      <el-table-column label="审核状态" prop="approveStatusName" width="100" align="center" />

      <el-table-column label="设计人员" prop="designerName" width="110" />

      <!-- 下发状态 -->
      <el-table-column label="是否下发" prop="isReleased" width="100" align="center">
        <template #default="{ row }">
          <el-tag :type="row.isReleased === 1 ? 'success' : 'info'" size="small">
            {{ row.isReleased === 1 ? '已下发' : '未下发' }}
          </el-tag>
        </template>
      </el-table-column>

      <!-- 创建时间 -->
      <el-table-column label="创建时间" prop="createTime" width="165">
        <template #default="{ row }">
          {{ row.createTime ? parseTime(row.createTime) : '-' }}
        </template>
      </el-table-column>

      <el-table-column label="备注" prop="remark" min-width="150" show-overflow-tooltip>
        <template #default="{ row }">
          {{ row.remark || '-' }}
        </template>
      </el-table-column>
    </el-table>

    <!-- 空状态 -->
    <div v-else class="empty-section">
      <el-empty description="未配置菲林" :image-size="60" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { parseTime } from '@/utils/format'
import { filmVersionApi } from '@/api/product/film'
import { FilmVersionStatusEnum } from '@/enums/product/film'
import type { ProductFullVO } from '@/types/product'

/**
 * 菲林类型
 * 直接复用产品详情中的菲林类型，避免重复定义。
 */
type ProductFilm = NonNullable<ProductFullVO['films']>[number]

/**
 * 组件 Props
 */
interface Props {
  /** 菲林数据列表 */
  films?: ProductFilm[]
}

const props = withDefaults(defineProps<Props>(), {
  films: () => [],
})

/**
 * 菲林列表
 */
const filmList = computed<ProductFilm[]>(() => props.films ?? [])

/** 每个产品的已发布菲林版本号：productId → versionNo。 */
const publishedByProduct = ref<Record<number, number>>({})
const productIds = computed(() =>
  [...new Set(filmList.value.map((film) => Number(film.productId)).filter((id) => id > 0))],
)

function publishedVersion(productId?: number) {
  return productId ? publishedByProduct.value[Number(productId)] : undefined
}

/** 「当前版本」对齐产品菲林主档：显示已发布版本号；无主档或未发布时明确显示未发布。 */
async function loadPublishedVersions() {
  const result: Record<number, number> = {}
  await Promise.all(
    productIds.value.map(async (id) => {
      try {
        const response: any = await filmVersionApi.versions(id, { pageNum: 1, pageSize: 50 })
        const published = ((response?.data?.records || []) as any[]).find(
          (row) => row.status === FilmVersionStatusEnum.PUBLISHED.value,
        )
        if (published) result[id] = Number(published.versionNo)
      } catch {
        // 未建主档或读取失败：该产品保持「未发布」，不阻断产品详情页。
      }
    }),
  )
  publishedByProduct.value = result
}

watch(productIds, () => { void loadPublishedVersions() }, { immediate: true })
</script>

<style scoped lang="scss">
.product-film-panel {
  width: 100%;
  min-width: 0;
}

.film-count {
  margin-left: 8px;
}

.film-table {
  width: 100%;
}

.empty-section {
  padding: 20px;
  text-align: center;
  color: #909399;
}

.muted {
  color: #909399;
  font-size: 12px;
}
</style>
