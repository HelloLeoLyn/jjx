<template>
  <el-select v-model="selected" aria-label="可用实体底片" remote filterable multiple :collapse-tags="collapseTags" :collapse-tags-tooltip="collapseTags" :remote-method="search" :disabled="disabled" :loading="loading" placeholder="搜索底片号 / 档案 / 色版号" style="width:100%" @focus="search(keyword)" @change="load">
    <el-option v-for="row in options" :key="row.copyId" :value="row.copyId" :label="copyLabel(row)" :disabled="!usable(row)" />
    <template #footer><el-pagination size="small" :current-page="page" :page-size="20" :total="total" layout="total, prev, next" @current-change="changePage" /></template>
  </el-select>
  <small v-if="error" class="error">{{ error }} <el-button link @click="changePage(page)">重试</el-button></small>
</template>
<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { filmModelApi } from '@/api/product/film'
import { FilmCopyStatusEnum } from '@/enums/product/film'
const props=defineProps<{
  modelValue: any[]; disabled?: boolean; filmNo?: string; collapseTags?: boolean
  /** copies保留实体片字段供制版逐片勾选；默认sources保持既有工艺路线来源格式。 */
  mode?: 'sources' | 'copies'
  searchMethod?: (params: { keyword?: string; pageNum: number; pageSize: number }) => Promise<any>
}>()
const emit=defineEmits<{ 'update:modelValue': [value: any[]]; loading: [value: boolean] }>()
const records=ref<any[]>([]), selected=ref<number[]>([]), loading=ref(false), error=ref('')
const page=ref(1), total=ref(0), keyword=ref('')
const options=computed(()=>{
  const rows=new Map<number,any>()
  for(const row of [...props.modelValue,...records.value]) rows.set(Number(row.copyId),row)
  return [...rows.values()]
})
let generation=0, searchGeneration=0
function usable(row:any) {return !row.status || [FilmCopyStatusEnum.AVAILABLE.value,FilmCopyStatusEnum.REMAINING.value].includes(row.status)}
function copyLabel(row:any) {
  const products=[...new Set((row.covers||row.styles||[]).map((style:any)=>style.productCode||style.productName).filter(Boolean))].join(' / ')
  return [row.copyNo,row.filmNo||row.impositionNo,row.size,products,row.filmVersionNo ? `V${row.filmVersionNo}` : ''].filter(Boolean).join(' · ')
}
watch(()=>props.modelValue,value=>{selected.value=value.map(row=>Number(row.copyId))},{immediate:true})
async function search(value='') {keyword.value=value.trim();await changePage(1)}
async function changePage(value:number) {
  const current=++searchGeneration;page.value=value;loading.value=true;error.value=''
  try {
    const response:any=await (props.searchMethod||filmModelApi.copies)({keyword:keyword.value||(props.mode==='copies'?undefined:props.filmNo)||undefined,pageNum:value,pageSize:20})
    if(current===searchGeneration){records.value=response?.data?.records||[];total.value=Number(response?.data?.total||0)}
  } catch(reason:any) {if(current===searchGeneration){records.value=[];total.value=0;error.value=reason?.message||'实体底片查询失败'}}
  finally {if(current===searchGeneration)loading.value=false}
}
async function load(ids:number[]) {
  const current=++generation;emit('loading',true);error.value=''
  try {
    const rows=await Promise.all(ids.map(async id=>{
      const old=props.modelValue.find(row=>Number(row.copyId)===id);if(old)return old
      if(props.mode==='copies') {
        const row=records.value.find(row=>Number(row.copyId)===id)
        if(!row||!usable(row))throw new Error('该底片当前不可用，请重新搜索')
        return row
      }
      const response:any=await filmModelApi.copyEngineering(id);const copy=response?.data
      if(!copy || !copy.styles?.length)throw new Error('实体底片未记录覆盖样式')
      return {model:'FILM',sourceModel:copy.versionSource,copyId:id,copyNo:copy.copyNo,filmId:copy.filmId,filmNo:copy.film?.filmNo,
        filmVersionId:copy.filmVersionId,filmVersionNo:copy.filmVersionNo,
        versionNo:copy.filmVersionNo?`V${copy.filmVersionNo}`:undefined,
        styles:copy.styles,styleNos:copy.styles.map((style:any)=>style.styleNo)}
    }))
    if(current===generation)emit('update:modelValue',rows)
  } catch(reason:any) {if(current===generation){selected.value=props.modelValue.map(row=>Number(row.copyId));error.value=reason?.message||'底片覆盖样式读取失败'}}
  finally {if(current===generation)emit('loading',false)}
}
watch(()=>props.filmNo,()=>{void search(props.mode==='copies'?props.filmNo:undefined)},{immediate:true})
onBeforeUnmount(()=>{generation++;searchGeneration++})
</script>
<style scoped>.error{color:var(--el-color-danger)}</style>
