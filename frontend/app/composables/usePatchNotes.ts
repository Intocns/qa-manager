import type { BuildInfo, PatchNote, PatchNoteRequest } from '~/types/api'

/**
 * 빌드 버전 · 패치노트.
 * 새 패치노트 표시: 목록에서 가장 큰 id 와 이 브라우저가 마지막으로 본 id 를 비교한다 (사이드바 메뉴의 점).
 */
export function usePatchNotes() {
  const api = useApi()
  const latestId = useState('patchNotes.latestId', () => 0)
  const seenId = useLocalStorage('qam-patch-notes-seen', 0)

  async function list() {
    const notes = await api<PatchNote[]>('/api/patch-notes')
    latestId.value = notes.reduce((max, n) => Math.max(max, n.id), 0)
    return notes
  }

  return {
    hasNew: computed(() => latestId.value > seenId.value),
    markSeen: () => { seenId.value = latestId.value },
    list,
    build: () => api<BuildInfo | undefined>('/api/build'),
    create: (body: PatchNoteRequest) => api<PatchNote>('/api/patch-notes', { method: 'POST', body }),
    update: (id: number, body: PatchNoteRequest) => api<PatchNote>(`/api/patch-notes/${id}`, { method: 'PUT', body }),
    remove: (id: number) => api(`/api/patch-notes/${id}`, { method: 'DELETE' }),
  }
}
