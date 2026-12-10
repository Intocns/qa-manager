/**
 * 목록 행에 마우스를 잠깐 올려 두면 미리보기를 띄우기 위한 상태.
 * 스쳐 지나가는 동안에는 뜨지 않도록 지연을 두고, 스크롤·클릭·행을 벗어나면 닫는다.
 */
export function useHoverPreview<T>(delayMs = 350) {
  const item = shallowRef<T | null>(null)
  /** 미리보기를 붙일 행의 화면 좌표 */
  const anchor = shallowRef<DOMRect | null>(null)
  let timer: ReturnType<typeof setTimeout> | null = null

  function hide() {
    if (timer) clearTimeout(timer)
    timer = null
    item.value = null
  }

  function show(target: T, e: MouseEvent) {
    hide()
    const el = e.currentTarget as HTMLElement | null
    if (!el) return
    timer = setTimeout(() => {
      anchor.value = el.getBoundingClientRect()
      item.value = target
    }, delayMs)
  }

  onMounted(() => {
    window.addEventListener('scroll', hide, true)
    document.addEventListener('mousedown', hide)
  })
  onBeforeUnmount(() => {
    hide()
    window.removeEventListener('scroll', hide, true)
    document.removeEventListener('mousedown', hide)
  })

  return { item, anchor, show, hide }
}
