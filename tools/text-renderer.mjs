import MarkdownIt from 'markdown-it'
import hljs from 'highlight.js/lib/common'
import katex from 'katex'
const md = new MarkdownIt({
  html: false,
  maxNesting: 32,
  highlight(code, lang) {
    if (lang && code.length < 30000 && hljs.getLanguage(lang))
      return hljs.highlight(code, {language:lang, ignoreIllegals:true}).value
    return ''
  }
})
md.renderer.rules.image = (tokens,i) => md.utils.escapeHtml(tokens[i].content)
// 문서 내부 위치만 연결하고 임의 HTML·외부 주소는 실행하지 않음
md.inline.ruler.before('escape','anchor',(state,silent)=>{
  if (state.src[state.pos] !== '<') return false
  const match = /^<a id="([\w-]+)"><\/a>/.exec(state.src.slice(state.pos,state.pos+200))
  if (!match) return false
  if (!silent) state.push('anchor','',0).content = match[1]
  state.pos += match[0].length
  return true
})
md.renderer.rules.anchor = (tokens,i) => '<span id="section-'+tokens[i].content+'"></span>'
md.renderer.rules.link_open = (tokens,i) => {
  const href = tokens[i].attrGet('href')
  return /^#[\w-]+$/.test(href) ? '<span class="link" role="link" tabindex="0" data-target="section-'+href.slice(1)+'">' : '<span class="link">'
}
md.renderer.rules.link_close = () => '</span>'

// 여러 줄 수식의 단독 등호가 Markdown 제목 밑줄로 해석되는 문제 방지
md.block.ruler.before('lheading','formula',(state,line,end,silent)=>{
  const value = n => state.src.slice(state.bMarks[n]+state.tShift[n],state.eMarks[n]).trimEnd()
  const start = value(line)
  if (start !== '$$' && start !== '\\[') return false
  const close = start === '$$' ? '$$' : '\\]'
  let last = line+1
  while (last < end && state.bMarks[last]-state.bMarks[line] <= 4096) {
    if (value(last) === close) {
      if (!silent) {
        const token = state.push('formula','',0)
        token.content = state.getLines(line+1,last,state.blkIndent,false)
        token.map = [line,last+1]
        state.line = last+1
      }
      return true
    }
    last++
  }
  return false
})
md.inline.ruler.before('escape','formula',(state,silent)=>{
  const {src,pos} = state
  if (src[pos] !== '$' && src[pos] !== '\\') return false
  const start = src.slice(pos,pos+2)
  const close = start === '\\(' ? '\\)' : start === '\\[' ? '\\]' : start === '$$' ? '$$' : src[pos] === '$' ? '$' : null
  if (!close) return false
  const from = pos+close.length
  const end = src.slice(from,from+4096).indexOf(close)
  if (end <= 0) return false
  const body = src.slice(from,from+end)
  if (close === '$' && (/^\s|\s$|\n/.test(body) || /\d/.test(src[from+end+1] || ''))) return false
  if (!silent) {
    const token = state.push('formula','',0)
    token.content = body
    token.block = close === '$$' || close === '\\]'
  }
  state.pos = from+end+close.length
  return true
})
md.renderer.rules.formula = (tokens,i) => {
  const token = tokens[i]
  try {
    return katex.renderToString(token.content,{output:'mathml',displayMode:token.block,trust:false,maxExpand:300,maxSize:10})
  } catch (error) {
    if (!(error instanceof katex.ParseError)) throw error
    return md.utils.escapeHtml(token.content)
  }
}
// 닫는 문장부호 바로 뒤에 한글 조사가 붙어 남은 강조 기호 처리
md.renderer.rules.text = (tokens,i) => md.utils.escapeHtml(tokens[i].content)
  .replace(/\*\*([^*\n]+[)”’?!])\*\*(?=[가-힣])/g,'<strong>$1</strong>')
window.markdown = text => md.render(text)
