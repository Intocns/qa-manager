/** QA 첨부 업로드 — 파일 선택과 클립보드 이미지 붙여넣기. 올린 주소는 onUploaded 로 넘긴다. */
export function useAttachmentUpload(onUploaded: (url: string) => void, onError: (message: string | null) => void) {
  const upload = useUpload()
  const { t } = useI18n()
  const uploading = ref(false)

  function ensureNamed(f: File): File {
    if (f.name) return f
    const ext = (f.type.split('/')[1] ?? 'png').replace(/[^a-z0-9]/gi, '')
    return new File([f], `clipboard-${Date.now()}.${ext}`, { type: f.type })
  }

  async function uploadFiles(files: File[]) {
    uploading.value = true
    onError(null)
    try {
      for (const file of files) onUploaded(await upload.uploadFile(ensureNamed(file), 'qa_image'))
    } catch (e: any) {
      console.error('attachment upload failed', e)
      onError(e?.data?.message ?? e?.message ?? t('qa.upload.failed'))
    } finally {
      uploading.value = false
    }
  }

  async function onPickFile(e: Event) {
    const input = e.target as HTMLInputElement
    if (!input.files?.length) return
    await uploadFiles(Array.from(input.files))
    input.value = ''
  }

  /**
   * 붙여넣은 이미지를 첨부로 올린다. 편집기가 먼저 처리하지 않게 capture 로 듣는다.
   * 엑셀·워드처럼 글자와 이미지가 같이 오면 글자를 붙여넣는 것으로 보고 편집기에 맡긴다.
   */
  async function onPaste(e: ClipboardEvent) {
    const cd = e.clipboardData
    if (!cd || cd.getData('text/plain').trim()) return
    let files = Array.from(cd.files).filter((f) => f.type.startsWith('image/'))
    // 일부 브라우저는 files 대신 items 로만 준다
    if (files.length === 0) {
      files = Array.from(cd.items)
        .filter((it) => it.kind === 'file' && it.type.startsWith('image/'))
        .map((it) => it.getAsFile())
        .filter((f): f is File => f != null)
    }
    if (files.length === 0) return
    e.preventDefault()
    e.stopPropagation()
    await uploadFiles(files)
  }

  return { uploading, onPickFile, onPaste }
}
