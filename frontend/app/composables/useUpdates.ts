import type {
  ProjectUpdate,
  UpdateCreateRequest,
  UpdateDuplicateRequest,
  UpdatePatchRequest,
} from '~/types/api'

export function useUpdates() {
  const api = useApi()
  return {
    listAll: () => api<ProjectUpdate[]>('/api/updates'),
    listByProject: (projectId: number) =>
      api<ProjectUpdate[]>(`/api/projects/${projectId}/updates`),
    get: (id: number) =>
      api<ProjectUpdate>(`/api/updates/${id}`),
    create: (projectId: number, body: UpdateCreateRequest) =>
      api<ProjectUpdate>(`/api/projects/${projectId}/updates`, { method: 'POST', body }),
    update: (id: number, body: UpdatePatchRequest) =>
      api<ProjectUpdate>(`/api/updates/${id}`, { method: 'PATCH', body }),
    duplicate: (id: number, body: UpdateDuplicateRequest) =>
      api<ProjectUpdate>(`/api/updates/${id}/duplicate`, { method: 'POST', body }),
    reorder: (projectId: number, updateIds: number[]) =>
      api<ProjectUpdate[]>(`/api/projects/${projectId}/updates/order`, { method: 'PUT', body: { updateIds } }),
    /** 내가 상단에 고정한 업데이트 id (사람마다 따로) */
    pins: (projectId: number) => api<number[]>(`/api/projects/${projectId}/updates/pins`),
    togglePin: (id: number) =>
      api<{ pinned: boolean }>(`/api/updates/${id}/pin`, { method: 'POST' }),
    remove: (id: number) =>
      api(`/api/updates/${id}`, { method: 'DELETE' }),
  }
}
