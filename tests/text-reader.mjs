import assert from 'node:assert/strict'
import {chromium} from '../.research/text/node_modules/playwright-core/index.mjs'
const browser = await chromium.launch({channel:'chrome'})
try {
  const page = await browser.newPage()
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await page.route('**/*', route => {
    const file = new URL(route.request().url()).pathname.slice(1)
    if (!['index.html','reader.js','vendor.js'].includes(file)) {
      errors.push(file)
      return route.abort()
    }
    return route.fulfill({path:'app/src/aiTrial/assets/text/'+file})
  })
  await page.goto('https://reader.invalid/index.html')
  const sample = ['# 일정','- [x] 예약','- [ ] 확인','','> 인용','','|일정|장소|','|--|--|','|토|부산|','','~~~python','print("test")','~~~','','<script>alert(1)</script>','![image](https://example.org/x)','[링크](javascript:alert(1))','본문 '.repeat(800),'## 마지막'].join('\n')
  for (const width of [360, 840]) {
    await page.setViewportSize({width,height:650})
    assert.deepEqual(await page.evaluate(s => show(s,true,true),sample),['일정','  마지막'])
    assert.equal(await page.locator('input:disabled').count(),2)
    assert.equal(await page.locator('input:checked').count(),1)
    for (const selector of ['table','blockquote','.hljs-string','body.dark']) assert.equal(await page.locator(selector).count(),1)
    assert.equal(await page.locator('main script, img, a').count(),0)
    await page.evaluate(()=>{window.Reader={copy:s=>window.copied=s}})
    await page.locator('button').click()
    assert.equal(await page.evaluate(()=>window.copied),'print("test")\n')
    assert.match(await page.evaluate(()=>visibleText()),/일정/)
    await page.evaluate(()=>jump(1))
    assert.match(await page.evaluate(()=>visibleText()),/마지막/)
    assert.doesNotMatch(await page.evaluate(()=>visibleText()),/예약/)
    await page.evaluate(s=>{show(s,false,false);scrollTo(0,0)},sample)
    assert.equal(await page.locator('main').textContent(),sample)
    assert.equal(await page.locator('body.dark').count(),0)
    assert.equal(await page.evaluate(()=>{show('',false,false);return visibleText()}),'')
  }
  const long = Array.from({length:70}, (_, i) =>
    '## SECTION' + (100+i) + '\n\n' + '줄바꿈 시험 문장입니다. '.repeat(14) + '\n\n').join('')
  for (const formatted of [true,false]) {
    await page.setViewportSize({width:360,height:720})
    await page.evaluate(([s,md]) => {
      show(s,md,false)
      if (md) jump(32)
      else {
        const r = document.createRange()
        r.setStart(main.firstChild,s.indexOf('## SECTION132'))
        r.collapse(true)
        scrollBy(0,r.getBoundingClientRect().top)
      }
    },[long,formatted])
    for (const [width,height] of [[360,720],[800,360],[320,430],[360,720]]) {
      await page.waitForTimeout(100)
      await page.setViewportSize({width,height})
      await page.waitForTimeout(120)
      assert.match(await page.evaluate(()=>visibleText().slice(0,50)),/SECTION132/)
    }
  }
  const guide = ['[본문](#part-1)', '', '|항목|설명|','|---|---|',
    '|형식|'+'긴 문장 '.repeat(60)+'|', '', '<a id="part-1"></a>', '',
    '**분석(model)**은 $x_i$로 시작합니다.', '', '$$', 'r', '=', 'x^2', '$$',
    '', '~~~', '$x$', '~~~', '본문 '.repeat(500)].join('\n')
  await page.evaluate(s => {show(s,true,false);scrollTo(0,0)},guide)
  assert.equal(await page.locator('math').count(),2)
  assert.equal(await page.locator('strong').textContent(),'분석(model)')
  assert.equal(await page.locator('pre code').textContent(),'$x$\n')
  assert.ok(await page.locator('.table-scroll').evaluate(e=>e.scrollWidth<=e.clientWidth))
  await page.locator('[role=link]').click()
  assert.ok(await page.evaluate(()=>scrollY>0))
  assert.deepEqual(errors,[])
  console.log('MD/TXT 렌더링, 보안, 목차, 복사, 화면 추출 통과')
} finally { await browser.close() }
