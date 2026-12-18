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
        3.75: '0.9375rem', // 15px — 사이드바 하위 메뉴 아이콘
        4.5: '1.125rem', // 18px — 사이드바 메뉴 아이콘 · 카운트 배지
        5.75: '1.4375rem', // 23px — 사이드바 하위 메뉴 들여쓰기 (프로젝트 아이콘 중앙)
        13: '3.25rem', // 52px — SettingRow 아이콘(40px)+간격(12px) 만큼 들여쓰기
        29: '7.25rem', // 116px — QA 통계 카드 높이 (로딩 자리 표시)
      },
      maxWidth: {
        content: '87.5rem', // 1400px — default 레이아웃 본문 최대폭
        thumb: '12.5rem', // 200px — 테스트 스텝 참고 이미지 썸네일
        panel: '42rem', // 672px — 오른쪽 상세 패널(테스트 케이스) 최대폭
      },
      height: {
        canvas: '35rem', // 560px — 시나리오 흐름 캔버스 (데스크톱)
      },
      width: {
        feed: '25rem', // 400px — 알림 목록 (데스크톱)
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
        // 줄 높이는 배수로 둔다 — 글자 크기(text-bump 포함)를 따라 같이 커진다
        xs: [fs('0.8125rem'), { lineHeight: '1.5' }], // 13px · 줄 ≈ 19.5px (기본 12/16)
        sm: [fs('0.9375rem'), { lineHeight: '1.6' }], // 15px · 줄 24px — 본문 (기본 14/20)
        base: [fs('1.0625rem'), { lineHeight: '1.6' }], // 17px · 줄 ≈ 27px (기본 16/24)
        lg: [fs('1.1875rem'), { lineHeight: '1.5' }], // 19px · 줄 ≈ 28.5px (기본 18/28)
        xl: [fs('1.3125rem'), { lineHeight: '1.4' }], // 21px · 줄 ≈ 29.4px (기본 20/28)
        '2xl': [fs('1.5625rem'), { lineHeight: '1.3' }], // 25px · 줄 ≈ 32.5px (기본 24/32)
      },
    },
  },
  plugins: [],
} satisfies Config
