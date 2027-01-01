import MarkdownIt from 'markdown-it'
import hljs from 'highlight.js/lib/common'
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
md.renderer.rules.link_open = () => '<span class="link">'
md.renderer.rules.link_close = () => '</span>'
window.markdown = text => md.render(text)
