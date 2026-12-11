# QA Manager — 에이전트 작업 규칙

## 프론트엔드: 디자인 토큰만 사용

`frontend/` 의 화면 코드는 하드코딩된 픽셀·색상 대신 디자인 토큰을 쓴다. 토큰은 Tailwind 테마(`frontend/tailwind.config.ts`)와 다크모드 오버라이드(`frontend/app/assets/css/tailwind.css`) 두 곳에만 정의한다.

### 규칙

- **임의 값 클래스 금지:** `text-[11px]`, `w-[240px]`, `h-[36px]`, `bg-[#1e293b]` 처럼 대괄호 안에 px·hex 를 넣지 않는다. Tailwind 스케일 클래스(`text-xs`, `w-60`, `h-9`, `bg-slate-800`)를 쓴다.
- **맞는 토큰이 없으면 토큰을 추가한다:** 컴포넌트에 값을 박지 말고 `tailwind.config.ts` 의 `theme.extend` 에 이름 있는 토큰을 만들고 그 클래스를 쓴다. 같은 값이 이미 다른 이름으로 있으면 그것을 재사용한다.
- **`<style>` 블록:** px·hex 대신 `theme('fontSize.3xs')`, `theme('colors.slate.500')` 처럼 테마 값을 참조한다.
- **인라인 `style` 바인딩:** 드래그 위치·캔버스 좌표처럼 런타임에 계산되는 값만 허용한다.
- **기존 하드코딩:** 작업하면서 손대는 파일에 남아 있는 하드코딩 px·hex 는 같은 PR 에서 토큰으로 바꾼다. 다른 파일까지 일괄 변경은 따로 요청받았을 때만 한다.

### 현재 토큰

| 구분 | 토큰 | 값 |
|---|---|---|
| 글자 크기 | `text-4xs` / `text-3xs` / `text-2xs` | 10 / 11 / 12px (줄 높이 미지정 — 감싼 요소를 따름) |
| 글자 크기 | `text-xs` / `sm` / `base` / `lg` / `xl` / `2xl` | 13 / 15 / 17 / 19 / 21 / 25px (Tailwind 기본 +1px) · 줄 높이 배수 1.5 / 1.6 / 1.6 / 1.5 / 1.4 / 1.3 |
| 글자 크기 | `text-bump` | 감싼 영역 안의 글자 크기 토큰 전부 +1px (`--font-bump`). 화면 단위로만 사용 — 현재 QA 상세 |
| 글자 크기 | `text-unbump` | `text-bump` 영역 안에서 그 요소만 원래 크기로 되돌림 — 현재 QA 상세의 왼쪽 QA 목록 카드 · 설명 본문 · 코멘트 이름 · 본문 |
| 다크모드 글자색 | `dark:text-slate-100` ~ `dark:text-slate-500` | `tailwind.css` 에서 중앙 오버라이드 (제목 → 희미 순) |
| 다크모드 배경 | `dark:bg-slate-950` | `#0b1120` |
| 높이 | `h-header` (`theme(spacing.header)`) | 53px — 상단 헤더 공통 |
| 간격·크기 | `*-3.75` / `*-4.5` / `*-5.75` | 15 / 18 / 23px — 사이드바 하위 메뉴 아이콘 / 메뉴 아이콘·카운트 배지 / 하위 메뉴 들여쓰기 |
| 최대폭 | `max-w-content` | 1400px — `definePageMeta({ wide: true })` 페이지는 최대폭 없이 `xl`(1280px) 이상에서 좌우 여백 `px-20`(5rem) |

- 다크모드 글자 톤을 바꿀 때는 컴포넌트를 고치지 말고 `tailwind.css` 의 오버라이드 값만 바꾼다. 카드 배경 `#0f172a` 대비율을 주석에 함께 갱신한다.
- 새 다크모드 글자색은 이 사다리(`slate-100`~`500`) 안에서 고른다.

### 확인

- `tailwind.config.ts` 를 바꾸면 Nuxt 개발 서버를 재시작해야 반영된다.
- 남은 하드코딩 찾기: `grep -rnE '\[-?[0-9.]+px\]|\[#[0-9a-fA-F]{3,8}\]' frontend/app`
