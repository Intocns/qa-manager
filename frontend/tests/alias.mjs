import { registerHooks } from 'node:module'

/** 테스트에서도 앱 코드의 `~/…` 가져오기를 푼다 */
const app = new URL('../app/', import.meta.url)
registerHooks({
  resolve: (specifier, context, next) =>
    next(specifier.startsWith('~/') ? new URL(`${specifier.slice(2)}.ts`, app).href : specifier, context),
})
