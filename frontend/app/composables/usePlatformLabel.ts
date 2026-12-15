import { PLATFORM_LABELS } from '~/utils/testRunMetrics'
import type { PlatformKey } from '~/utils/testRunMetrics'

/** OS 이름. OS 구분이 없는 항목은 "공통" */
export function usePlatformLabel() {
  const { t } = useI18n()
  return (key: PlatformKey) => (key === 'COMMON' ? t('testrun.platform.common') : PLATFORM_LABELS[key])
}
