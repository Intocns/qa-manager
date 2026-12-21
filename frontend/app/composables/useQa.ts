import type {
  QaItem,
  QaPage,
  QaDashboardStats,
  QaCreateRequest,
  QaPatchRequest,
  QaHistoryEntry,
  QaComment,
  CommentCreateRequest,
  CommentUpdateRequest,
} from '~/types/api'

export function useQa() {
  const api = useApi()
  return {
    list: (params?: {
      projectId?: number
      updateId?: number
      status?: string
      priority?: string
      assigneeId?: number
      testerId?: number
      /** 같은 TC 에서 나온 QA 만 */
      testCaseId?: number
    }) =>
      api<QaItem[]>('/api/qa', { query: params }),
    /** 서버 페이징 목록. size 는 10/50/100 만 허용. */
    page: (params?: {
      page?: number
      size?: number
      projectId?: number
      updateId?: number
      status?: string
      priority?: string
      assigneeId?: number
      testerId?: number
      /** 제목·설명·테스터·담당자 이름 검색 */
      q?: string
      /** 내가 테스터·담당자인 QA 만 */
      mine?: boolean
      /** 배포완료 업데이트 제외 */
      hideReleased?: boolean
    }) =>
      api<QaPage>('/api/qa/page', { query: params }),
    /** 대시보드 수치 집계. mine=true 면 내가 테스터/담당자인 QA 만. */
    dashboardStats: (mine = false) =>
      api<QaDashboardStats>('/api/qa/dashboard-stats', { query: { mine } }),
    get: (id: number) =>
      api<QaItem>(`/api/qa/${id}`),
    create: (body: QaCreateRequest) =>
      api<QaItem>('/api/qa', { method: 'POST', body }),
    update: (id: number, body: QaPatchRequest) =>
      api<QaItem>(`/api/qa/${id}`, { method: 'PATCH', body }),
    remove: (id: number) =>
      api(`/api/qa/${id}`, { method: 'DELETE' }),
    history: (id: number) =>
      api<QaHistoryEntry[]>(`/api/qa/${id}/history`),
    /** 본인 변경 이력 한 건 되돌리기. 원래 이력은 남고 revertedAt 이 찍힌다. */
    revertHistory: (id: number, historyId: number) =>
      api<QaItem>(`/api/qa/${id}/history/${historyId}/revert`, { method: 'POST' }),
    listComments: (qaId: number) =>
      api<QaComment[]>(`/api/qa/${qaId}/comments`),
    createComment: (qaId: number, body: CommentCreateRequest) =>
      api<QaComment>(`/api/qa/${qaId}/comments`, { method: 'POST', body }),
    updateComment: (id: number, body: CommentUpdateRequest) =>
      api<QaComment>(`/api/comments/${id}`, { method: 'PATCH', body }),
    removeComment: (id: number) =>
      api(`/api/comments/${id}`, { method: 'DELETE' }),
    toggleReaction: (commentId: number, emoji: string) =>
      api<QaComment>(`/api/comments/${commentId}/reactions`, {
        method: 'POST',
        body: { emoji },
      }),
  }
}
