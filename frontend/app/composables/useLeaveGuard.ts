/**
 * 작성 페이지에서 나가기 전 확인과 '뒤로'.
 * 손댄 내용이 있으면(dirty) 화면 이동은 앱 다이얼로그로, 새로고침·탭 닫기는 브라우저 확인 창으로 묻는다.
 */
export function useLeaveGuard(opts: {
  dirty: () => boolean
  message: () => string
  /** 주소로 바로 들어와 돌아갈 화면이 없을 때 갈 곳 */
  fallback: () => string
}) {
  const router = useRouter()
  const { t } = useI18n()
  const { confirmDialog } = useAppDialog()

  let released = false
  const left = ref(false)

  onBeforeRouteLeave(() => released || !opts.dirty() || confirmDialog({
    message: opts.message(), confirmLabel: t('common.form.leave'), danger: true,
  }))
  useEventListener('beforeunload', (e: BeforeUnloadEvent) => { if (opts.dirty() && !released) e.preventDefault() })
  onBeforeUnmount(() => { left.value = true })

  /** 저장을 마쳤다 — 이후 이동은 묻지 않는다 */
  function release() {
    released = true
  }
  /** 열기 전 화면으로 */
  function goBack(fallback = opts.fallback()) {
    if (window.history.state?.back) router.back()
    else void router.replace(fallback)
  }
  return { release, goBack, left }
}
