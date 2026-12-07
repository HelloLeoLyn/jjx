<template>
  <el-select v-model="selected" remote filterable multiple :remote-method="search" :disabled="disabled" :loading="loading" placeholder="选择可用实体底片" style="width:100%" @change="load">
    <el-option v-for="row in options" :key="row.copyId" :value="row.copyId" :label="`${row.copyNo} / ${row.filmNo}`" :disabled="![FilmCopyStatusEnum.AVAILABLE.value, FilmCopyStatusEnum.REMAINING.value].includes(row.status)" />
  </el-select>
  <small v-if="error" class="error">{{ error }}</small>
</template>
<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { filmModelApi } from '@/api/product/film'
import { FilmCopyStatusEnum } from '@/enums/product/film'
const props=defineProps<{ modelValue: any[]; disabled?: boolean; filmNo?: string }>()
const emit=defineEmits<{ 'update:modelValue': [value: any[]]; loading: [value: boolean] }>()
const options=ref<any[]>([]), selected=ref<number[]>([]), loading=ref(false), error=ref('')
let generation=0, searchGeneration=0
watch(()=>props.modelValue, value=>{selected.value=value.map(row=>Number(row.copyId))},{immediate:true})
async function search(keyword='') {
  const current=++searchGeneration;loading.value=true
  try{const response:any=await filmModelApi.copies({keyword:keyword.trim()||props.filmNo||undefined,pageNum:1,pageSize:50});if(current===searchGeneration)options.value=response?.data?.records||[]}
  catch(reason:any){if(current===searchGeneration)error.value=reason?.message||'实体底片查询失败'}
  finally{if(current===searchGeneration)loading.value=false}
}
async function load(ids:number[]) {
  const current=++generation;emit('loading',true);error.value=''
  try {
    const rows=await Promise.all(ids.map(async id=>{
      const old=props.modelValue.find(row=>Number(row.copyId)===id);if(old)return old
      const response:any=await filmModelApi.copyEngineering(id);const copy=response?.data
      if(!copy || !copy.styles?.length)throw new Error('实体底片未记录覆盖样式')
      return {model:'FILM',sourceModel:copy.versionSource,copyId:id,copyNo:copy.copyNo,filmId:copy.filmId,filmNo:copy.film?.filmNo,
        filmVersionId:copy.filmVersionId,filmVersionNo:copy.filmVersionNo,
        versionNo:copy.filmVersionNo?`V${copy.filmVersionNo}`:undefined,
        styles:copy.styles,styleNos:copy.styles.map((style:any)=>style.styleNo)}
    }))
    if(current===generation)emit('update:modelValue',rows)
  } catch(reason:any){if(current===generation){selected.value=props.modelValue.map(row=>Number(row.copyId));error.value=reason?.message||'底片覆盖样式读取失败'}}
  finally{if(current===generation)emit('loading',false)}
}
watch(()=>props.filmNo,()=>{void search()},{immediate:true})
onBeforeUnmount(()=>{generation++;searchGeneration++})
</script>
<style scoped>.error{color:var(--el-color-danger)}</style>
