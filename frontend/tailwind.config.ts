import type { Config } from 'tailwindcss'

// 글자 크기 토큰 + 화면별 추가 크기(--font-bump, 기본 0). 특정 화면만 키울 때는 감싼 요소에 text-bump 클래스.
const fs = (rem: string) => `calc(${rem} + var(--font-bump, 0rem))`

export default {
  darkMode: 'class',
  content: [
    './app/**/*.{vue,js,ts}',
    './components/**/*.{vue,js,ts}',
    './layouts/**/*.vue',
    './pages/**/*.vue',
    './plugins/**/*.{js,ts}',
    './app.vue',
  ],
  theme: {
    extend: {
      spacing: {
        header: '3.3125rem', // 53px — 상단 헤더 높이 (사이드바·설정·알림 헤더 공통)
      },
      maxWidth: {
        content: '87.5rem', // 1400px — default 레이아웃 본문 최대폭
        thumb: '12.5rem', // 200px — 테스트 스텝 참고 이미지 썸네일
      },
      minWidth: {
        search: '11.25rem', // 180px — 필터 바 검색 입력 최소폭
      },
      // 가독성 피드백으로 Tailwind 기본 크기에서 전부 +1px (줄 높이는 기본값 유지)
      fontSize: {
        '4xs': fs('0.625rem'), // 10px — 미니 배지·카운트
        '3xs': fs('0.6875rem'), // 11px — 보조 메타 정보
        '2xs': fs('0.75rem'), // 12px — 촘촘한 표·라벨
        // 2xs~4xs 는 줄 높이를 지정하지 않는다 (감싼 요소의 줄 높이를 따름)
        xs: [fs('0.8125rem'), { lineHeight: '1rem' }], // 13px (기본 12)
        sm: [fs('0.9375rem'), { lineHeight: '1.25rem' }], // 15px (기본 14)
        base: [fs('1.0625rem'), { lineHeight: '1.5rem' }], // 17px (기본 16)
        lg: [fs('1.1875rem'), { lineHeight: '1.75rem' }], // 19px (기본 18)
        xl: [fs('1.3125rem'), { lineHeight: '1.75rem' }], // 21px (기본 20)
        '2xl': [fs('1.5625rem'), { lineHeight: '2rem' }], // 25px (기본 24)
      },
    },
  },
  plugins: [],
} satisfies Config
