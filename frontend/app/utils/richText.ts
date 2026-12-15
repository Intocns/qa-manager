import type { Extensions } from '@tiptap/vue-3'
import Image from '@tiptap/extension-image'
import { TaskItem, TaskList } from '@tiptap/extension-list'
import { TableKit } from '@tiptap/extension-table'
import { Markdown } from '@tiptap/markdown'
import StarterKit from '@tiptap/starter-kit'
import { Marked } from 'marked'

/**
 * 리치 텍스트(업데이트 내용)의 편집기·표시 공용 설정. 저장 형식은 Markdown.
 * HTML 은 저장하지도, 그대로 화면에 넣지도 않는다 — 스키마에 있는 요소만 그려진다.
 */

/** 강조 안쪽: 이스케이프된 문자이거나 강조 기호가 아닌 문자 */
const INNER = String.raw`((?:\\[\s\S]|[^*\\])+?)`
const EMPHASIS = [
  { type: 'both', re: new RegExp(String.raw`^\*\*\*(?=\S)${INNER}(?<=\S)\*\*\*(?!\*)`) },
  { type: 'strong', re: new RegExp(String.raw`^\*\*(?=[^\s*])${INNER}(?<=\S)\*\*(?!\*)`) },
  { type: 'em', re: new RegExp(String.raw`^\*(?=[^\s*])${INNER}(?<=\S)\*(?!\*)`) },
] as const
const STRIKE = /^~~(?=[^\s~])((?:\\[\s\S]|[^~\\])+?)(?<=\S)~~(?!~)/
const HANGUL = /[ㄱ-ㆎ가-힣]/

/**
 * Markdown 표준은 `**결제(PG)**를` 처럼 문장부호로 끝난 강조 뒤에 글자가 바로 붙으면 강조로 보지 않는다.
 * 조사가 붙는 한국어에서는 저장한 굵게가 다시 열 때 별표로 풀리므로, 한글이 맞닿은 강조는 직접 처리한다.
 */
function createMarked() {
  const marked = new Marked()
  marked.use({
    tokenizer: {
      emStrong(src, _masked, prevChar = '') {
        for (const { type, re } of EMPHASIS) {
          const m = re.exec(src)
          if (!m) continue
          const [raw, text] = m as unknown as [string, string]
          if (!HANGUL.test(src.charAt(raw.length)) && !HANGUL.test(prevChar)) return false
          const tokens = this.lexer.inlineTokens(text)
          if (type !== 'both') return { type, raw, text, tokens }
          return { type: 'strong', raw, text, tokens: [{ type: 'em', raw: `*${text}*`, text, tokens }] }
        }
        return false
      },
      del(src, _masked, prevChar = '') {
        const m = STRIKE.exec(src)
        if (!m) return false
        const [raw, text] = m as unknown as [string, string]
        if (!HANGUL.test(src.charAt(raw.length)) && !HANGUL.test(prevChar)) return false
        return { type: 'del', raw, text, tokens: this.lexer.inlineTokens(text) }
      },
    },
  })
  return marked
}

export function richTextExtensions(opts: { editable: boolean }): Extensions {
  return [
    StarterKit.configure({
      link: {
        openOnClick: !opts.editable,
        defaultProtocol: 'https',
        HTMLAttributes: { target: '_blank', rel: 'noopener noreferrer nofollow' },
      },
    }),
    TaskList,
    TaskItem.configure({ nested: true }),
    // 편집기에 버튼은 없지만, MCP 등 다른 경로로 들어온 표·이미지가 저장할 때 사라지지 않게 한다
    TableKit.configure({ table: { resizable: false } }),
    Image,
    Markdown.configure({
      marked: createMarked() as never,
      // breaks: 일반 텍스트로 저장된 기존 설명의 줄바꿈을 그대로 보여 준다
      markedOptions: { gfm: true, breaks: true },
    }),
  ]
}
