/**
 * Markdown 본문에서 서식 기호를 걷어내 목록 미리보기·검색용 일반 텍스트로 바꾼다.
 * 백엔드 검색 색인의 MarkdownText.toPlain 과 같은 규칙 — 한쪽을 바꾸면 같이 바꾼다.
 */
export function markdownToPlain(markdown: string | null | undefined): string {
  if (!markdown) return ''
  return markdown
    .replace(/^ {0,3}```.*$\n?/gm, '')
    .replace(/^\|?[ \t]*:?-{3,}:?[ \t]*(?:\|[ \t]*:?-{3,}:?[ \t]*)*\|?[ \t]*$\n?/gm, '')
    .replace(/^[ \t]*(?:>[ \t]?)*(?:#{1,6}[ \t]+|[-*+][ \t]+(?:\[[ xX]\][ \t]+)?)?/gm, '')
    .replace(/!?(?<!\\)\[((?:\\.|[^\]\\])*)\]\([^()\s]*(?:\([^()\s]*\)[^()\s]*)*(?:\s+"[^"]*")?\)/g, '$1')
    .replace(/(?<!\\)(?:\*\*\*|\*\*|~~|`)/g, '')
    .replace(/(?<![\\*])\*(?=[^\s*])((?:\\.|[^*\\\n])+?)(?<=\S)\*(?!\*)/g, '$1')
    .replace(/\\([\\`*_{}[\]()#+\-.!~|<>])/g, '$1')
    .replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&nbsp;/g, ' ').replace(/&amp;/g, '&')
    .trim()
}

/** 일반 텍스트를 Markdown 에 넣어도 글자 그대로 보이게 한다 */
export function escapeMarkdown(text: string): string {
  return text
    .replace(/[\\`*_~[\]<>]/g, '\\$&')
    .replace(/^([ \t]*\d*)([#+\-.)])(?=#*\s)/gm, '$1\\$2') // 줄 첫머리의 제목·목록 기호
}
