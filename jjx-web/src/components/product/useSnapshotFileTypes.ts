import { ref } from 'vue'
import { attachmentRefApi, type AttachmentDocumentTypeItem } from '@/api/system/attachmentRef'
import { useAttachmentDocTypes } from '@/components/attachment/useAttachmentDocTypes'
import { snapshotFileTypeLabel, type SnapshotFileTypeFields } from './snapshotFileType'

/**
 * 快照文件「图种 / 类别」中文名（dev-20261218-023）。
 *
 * 加载附件资料类型字典（/system/attachment/refs/document-types），复用现有类型名；
 * 不在前端硬编码图种表。字典未就绪或接口失败时显示原编码。
 */
export function useSnapshotFileTypes() {
  const documentTypes = ref<AttachmentDocumentTypeItem[]>([])
  const { secondLabelOf } = useAttachmentDocTypes(documentTypes, () => 'work_spec')
  let loading: Promise<void> | null = null

  async function loadDocumentTypes(): Promise<void> {
    if (documentTypes.value.length > 0 || loading) {
      await loading
      return
    }
    loading = (async () => {
      try {
        const res: any = await attachmentRefApi.documentTypes()
        const rows = res?.data
        documentTypes.value = Array.isArray(rows) ? (rows as AttachmentDocumentTypeItem[]) : []
      } catch {
        documentTypes.value = []
      } finally {
        loading = null
      }
    })()
    await loading
  }

  function snapshotFileTypeLabelOf(file: SnapshotFileTypeFields | null | undefined): string {
    return snapshotFileTypeLabel(file, secondLabelOf)
  }

  return { documentTypes, loadDocumentTypes, snapshotFileTypeLabelOf }
}
