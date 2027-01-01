'use strict'
const main = document.querySelector('main')
function followLink(event) {
  const link = event.target.closest('[data-target]')
  if (link) document.getElementById(link.dataset.target)?.scrollIntoView()
}
main.addEventListener('click', followLink)
main.addEventListener('keydown', event => {
  if (event.key === 'Enter') followLink(event)
})
let source, headings = []
function show(text, formatted, dark) {
  readingPoint = null
  source = text
  document.body.classList.toggle('dark', dark)
  main.classList.toggle('plain', !formatted)
  if (!formatted) main.textContent = source
  else {
    main.innerHTML = markdown(source)
    for (const table of main.querySelectorAll('table')) {
      const wrapper = document.createElement('div')
      wrapper.className = 'table-scroll'
      table.before(wrapper)
      wrapper.append(table)
    }
    for (const li of main.querySelectorAll('li')) {
      const node = li.querySelector(':scope > p')?.firstChild || li.firstChild
      if (node?.nodeType !== 3 || !/^\[[ xX]\]\s/.test(node.data)) continue
      const box = document.createElement('input')
      box.type = 'checkbox'
      box.disabled = true
      box.checked = node.data[1] !== ' '
      node.deleteData(0, 3)
      node.before(box)
      li.classList.add('task')
    }
    for (const code of main.querySelectorAll('pre > code')) {
      const copy = document.createElement('button')
      copy.textContent = '복사'
      copy.onclick = () => Reader.copy(code.textContent)
      code.before(copy)
    }
  }
  headings = [...main.querySelectorAll('h1,h2,h3,h4,h5,h6')]
  return headings.map(h => '  '.repeat(Number(h.tagName[1])-1) + h.textContent)
}
function jump(index) {
  headings[index]?.scrollIntoView()
}
function visibleText() {
  const walker = document.createTreeWalker(main, NodeFilter.SHOW_TEXT)
  const range = document.createRange()
  const parts = []
  for (let node; (node = walker.nextNode());) {
    if (node.parentElement.tagName === 'BUTTON') continue
    range.selectNodeContents(node)
    const rect = range.getBoundingClientRect()
    if (rect.bottom <= 0 || !rect.height) continue
    if (rect.top >= innerHeight) break
    // 긴 단일 문단에서도 화면에 걸친 줄만 추출
    function boundary(y) {
      let lo = 0, hi = node.length
      while (lo < hi) {
        const mid = (lo + hi) >>> 1
        range.setStart(node, mid)
        range.setEnd(node, mid + 1)
        if (range.getBoundingClientRect().bottom <= y) lo = mid + 1
        else hi = mid
      }
      return lo
    }
    parts.push(node.data.slice(rect.top < 0 ? boundary(0) : 0,
      rect.bottom > innerHeight ? boundary(innerHeight) : node.length))
  }
  return parts.join(' ').trim()
}

document.addEventListener('selectionchange', () => {
  const selection = getSelection()
  window.Reader?.selection?.(!selection.isCollapsed && main.contains(selection.anchorNode))
})

// 줄바꿈이 달라져도 첫 줄의 글자와 화면 상단 사이의 간격을 유지
let readingPoint = null
let layoutWidth = innerWidth
function rememberPosition() {
  if (innerWidth !== layoutWidth) return
  readingPoint = null
  if (scrollY <= 0) return
  const range = document.caretRangeFromPoint(main.getBoundingClientRect().left + 21, 2)
  if (!range || !main.contains(range.startContainer)) return
  const rect = range.getBoundingClientRect()
  if (rect.height) readingPoint = {range, top: rect.top}
}
addEventListener('scroll', rememberPosition, {passive: true})
addEventListener('resize', () => {
  if (!innerWidth || layoutWidth === innerWidth) return
  layoutWidth = innerWidth
  if (readingPoint) {
    const {range, top} = readingPoint
    scrollBy(0, range.getBoundingClientRect().top - top)
  }
  rememberPosition()
})
