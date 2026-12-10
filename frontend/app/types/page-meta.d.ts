/**
 * definePageMeta 확장 필드.
 * - fullBleed: default 레이아웃의 본문 여백/최대폭 없이 화면을 꽉 채운다 (알림 분할 화면 등).
 * - wide: 본문 최대폭(max-w-content) 없이 화면 폭을 쓰고, xl(1280px) 이상에서 좌우 여백 5rem (QA 상세 등).
 */
declare module '#app' {
  interface PageMeta {
    fullBleed?: boolean
    wide?: boolean
  }
}

declare module 'vue-router' {
  interface RouteMeta {
    fullBleed?: boolean
    wide?: boolean
  }
}

export {}
