import type { McpConnection, McpInfo, OAuthDecisionResponse, OAuthPendingView } from '~/types/api'

export function useMcp() {
  const api = useApi()
  return {
    info: () =>
      api<McpInfo>('/api/mcp/info'),
    connections: () =>
      api<McpConnection[]>('/api/mcp/connections'),
    revoke: async (id: number): Promise<void> => {
      await api(`/api/mcp/connections/${id}`, { method: 'DELETE' })
    },
    /** 동의 화면용 — 보관 중인 인가 요청 정보. 없거나 만료되면 404. */
    pending: (requestId: string) =>
      api<OAuthPendingView>(`/api/oauth/authorize/pending/${encodeURIComponent(requestId)}`),
    /** 허용/거부 결정 — 응답의 redirectUrl 로 이동한다. */
    decide: (requestId: string, approve: boolean) =>
      api<OAuthDecisionResponse>('/api/oauth/authorize/decision', { method: 'POST', body: { requestId, approve } }),
  }
}
