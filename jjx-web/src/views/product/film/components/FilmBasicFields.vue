<template>
  <div class="film-basic-fields">
    <el-form-item label="菲林编号"><el-input v-model="draft.no" aria-label="菲林编号" maxlength="64" placeholder="留空自动生成（产品系列-AW-001）" /></el-form-item>
    <el-form-item label="菲林名称" required><el-input v-model="draft.name" aria-label="菲林名称" maxlength="100" /></el-form-item>
    <el-form-item label="类别" required><el-select v-model="draft.family" aria-label="菲林类别"><el-option v-for="item in families" :key="item" :value="item" :label="item" /></el-select></el-form-item>
    <el-form-item label="关联产品">
      <el-select v-model="draft.productIds" multiple filterable remote :remote-method="keyword => emit('search-products', keyword)" :loading="productsLoading" style="width:100%" placeholder="搜索并选择产品，可关联多个">
        <el-option v-for="product in products" :key="product.productId" :value="product.productId" :label="`${product.productCode || ''} ${product.productName || ''}`" />
      </el-select>
    </el-form-item>
    <el-form-item label="来源打样单">
      <el-select v-model="draft.sampleOrderId" clearable filterable remote @visible-change="visible => visible && emit('search-samples', '')" :remote-method="keyword => emit('search-samples', keyword)" :loading="samplesLoading" style="width:100%" placeholder="无关联产品时，选择来源打样单">
        <el-option v-for="sample in samples" :key="sample.orderId" :value="sample.orderId" :label="`${sample.orderNo} ${sample.sampleProductName || ''}`" />
      </el-select>
    </el-form-item>
    <el-form-item label="整套分组"><el-input v-model="draft.setCode" maxlength="64" placeholder="可选，同套菲林共用的分组编码" /></el-form-item>
    <el-form-item label="用途"><el-input v-model="draft.purpose" aria-label="用途" type="textarea" :rows="3" /></el-form-item>
  </div>
</template>

<script setup lang="ts">
import type { ProductItem } from '@/types/product'
import type { SampleOrder } from '@/types/sales/sampleOrder'
defineProps<{
  draft: { no: string; name: string; family: string; purpose: string; setCode: string; productIds: number[]; sampleOrderId?: number }
  families: string[]; products: ProductItem[]; samples: SampleOrder[]; productsLoading: boolean; samplesLoading: boolean
}>()
const emit = defineEmits<{ 'search-products': [keyword: string]; 'search-samples': [keyword: string] }>()
</script>
