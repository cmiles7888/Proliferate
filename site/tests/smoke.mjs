import {chromium} from '@playwright/test'
import AxeBuilder from '@axe-core/playwright'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import {serve} from './serve.mjs'
fs.mkdirSync('.scratch',{recursive:true})
const {server,url}=await serve()
const browser=await chromium.launch({executablePath:process.env.BROWSER||undefined,args:['--mute-audio']})
const errors=[]
try{
const ctx=await browser.newContext({reducedMotion:'reduce',permissions:['clipboard-read','clipboard-write']})
await ctx.route('**/*',r=>r.request().url().startsWith(url)?r.continue():new URL(r.request().url()).hostname==='us.i.posthog.com'?r.fulfill({status:200,body:'{}',headers:{'Access-Control-Allow-Origin':url,'Content-Type':'application/json'}}):r.abort())   // 2026-12-18: analytics answered locally, never sent
const page=await ctx.newPage()
page.setDefaultTimeout(4500)
page.on('pageerror',e=>errors.push(e.message))
page.on('console',m=>{if(m.type()==='error')errors.push(m.text().slice(0,140))})
page.on('response',r=>{if(r.status()>=400)errors.push(r.url())})
const shot=name=>page.screenshot({path:'.scratch/'+name+'.png'})
async function go(route,width,height=900){
 await page.setViewportSize({width,height})
 await page.goto(url+route)
 await page.evaluate(()=>Promise.all([...document.images].filter(i=>!i.closest('[hidden]')).map(i=>{i.loading='eager';return i.decode().catch(()=>{})})))
 assert.equal(await page.locator('h1').count(),1)
 const overflow=await page.evaluate(()=>document.documentElement.scrollWidth-innerWidth)
 if(overflow>0)errors.push(route+' overflow '+width+': '+overflow)
}
for(const width of [1366,320,360,412,768,1024,1920]){
 await go('/',width,width===360?800:width===1920?1080:900)
 await shot('hero'+width)
 if([1366,360].includes(width)){
 for(const [key,sel] of Object.entries({demo:'.taste',lab:'.chapter:nth-child(3)',audio:'.player-panel',faq:'.faq',feedback:'.feedback-form, .feedback-ways',comparison:'table'})){
 await page.locator(sel).first().screenshot({path:'.scratch/'+key+width+'.png'})
 }
 await page.click('#demo-next')
 await page.locator('.sticky-cta').waitFor({state:'hidden'})
 await page.click('[data-target]')
 await page.locator('.taste').screenshot({path:'.scratch/target'+width+'.png'})
 await page.locator('#demo-next').press('Enter')
 await page.waitForFunction(()=>document.querySelector('#life').textContent==='47',null,{timeout:6000})
 await page.locator('.taste').screenshot({path:'.scratch/resolved'+width+'.png'})
 await page.click('#demo-reset')
 assert.equal(await page.textContent('#life'),'40')
 }
}
await page.click('.showcase [data-next]')
await page.click('.sequence button')
await page.waitForFunction(()=>document.querySelector('.sequence video').currentTime>0)
await page.click('.sequence button')
await page.click('.showcase [data-next]')
await page.click('.showcase .shot:visible')
assert(await page.locator('dialog').isVisible())
await page.keyboard.press('Escape')
await page.click('#sound');await page.click('.pop [data-theme]')
await page.waitForTimeout(600)
assert(await page.locator('body.playing').count())
await page.click('#sound')
await page.click('[data-video]')
await page.waitForFunction(()=>document.querySelector('dialog video')?.currentTime>0)
await page.keyboard.press('Escape')
await page.click('details[data-faq] summary')
for(const route of ['/','/features/','/guide/','/faq/','/mac/','/commander-brackets/','/press/','/download/','/feedback/','/changelog/','/privacy/','/404.html']){
 for(const width of [360,1366]){
 await go(route,width)
 if(route!=='/')await shot(route.split('/')[1]+width)
 if(width===1366){
 const results=await new AxeBuilder({page}).withTags(['wcag2a','wcag2aa','wcag21aa']).analyze()
 if(results.violations.length)errors.push([route,results.violations.map(v=>[v.id,v.nodes.length,v.nodes[0].target])])
 }
 }
 if(route==='/features/'){await page.fill('input','mulligan');assert.equal(await page.locator('.feature:visible').count(),1)}
 // 0.3.3: with no feedback inbox the page links the Discord's #bug-reports and GitHub issues (no form)
 if(route==='/feedback/'&&!await page.locator('meta[name=feedback-url]').getAttribute('content')){
 assert.equal(await page.locator('form.feedback-form').count(),0)
 assert(await page.locator('.feedback-ways a[href*="discord.gg"]').count()===1&&await page.locator('.feedback-ways a[href*="/issues/new"]').count()===1)
 // the report is written into the GitHub link and, for Discord, onto the clipboard
 await page.fill('#report-text','Sol Ring & <b>test</b>');await page.fill('#report-version','9.9.9')
 const issue=new URL(await page.locator('[data-report=github]').getAttribute('href'))
 assert(issue.searchParams.get('title')==='Bug: Sol Ring & <b>test</b>'&&/9\.9\.9[\s\S]*Computer: /.test(issue.searchParams.get('body')))
 await page.evaluate(()=>{const a=document.querySelector('[data-report=discord]');a.addEventListener('click',e=>e.preventDefault());a.click()})
 await page.waitForFunction(()=>document.querySelector('[data-report-status]').textContent.startsWith('Copied'))
 assert((await page.evaluate(()=>navigator.clipboard.readText())).startsWith('Bug: Sol Ring & <b>test</b>'))
 }
 if(route==='/404.html')await page.click('.draw')
 console.log('Checked',route)
}
await go('/',360)
await page.click('.hamburger');await page.click('#nav a');assert(page.url().endsWith('/features/'))
await go('/',412,915)
await page.evaluate(()=>window.scrollTo(0,document.querySelector('#demo').offsetTop-65))
await page.click('.spell');await page.click('[data-target]')
await shot('guided412')
await page.click('#demo-next')
await go('/',1440,950)
await page.evaluate(()=>window.scrollTo(0,document.querySelector('#demo').offsetTop-78))
await page.click('.spell');await page.click('[data-target]')
await shot('guided1440')
// 2026-12-20 Watch it in action: no player with the page; a click loads the youtube-nocookie embed (answered locally here)
await ctx.route('https://www.youtube-nocookie.com/**',r=>r.fulfill({status:200,contentType:'text/html',body:'<title>player</title>'}))
await go('/',1440,950)
assert.equal(await page.locator('iframe').count(),0)
await page.click('[data-yt]')
assert((await page.locator('iframe.yt-player').getAttribute('src')).startsWith('https://www.youtube-nocookie.com/embed/mx7Fyy-DBVQ'))
assert.equal(await page.locator('a.howto[target=_blank][rel=noopener]').count(),1)
// 2026-12-21 the right buttons for each device
const agents={phone:'Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36',mac:'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15',other:'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36',windows:'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36'}
for(const [kind,userAgent] of Object.entries(agents)){
 const c=await browser.newContext({userAgent,reducedMotion:'reduce',viewport:kind==='phone'?{width:390,height:844}:{width:1366,height:900}})
 await c.route('**/*',r=>r.request().url().startsWith(url)?r.continue():r.abort())
 const p=await c.newPage();p.setDefaultTimeout(4500)
 for(const route of ['/','/download/','/faq/','/feedback/','/mac/','/commander-brackets/']){
  await p.goto(url+route);assert.equal(await p.getAttribute('html','data-device'),kind)
  const wide=await p.evaluate(()=>document.documentElement.scrollWidth-innerWidth);if(wide>0)errors.push(kind+route+' overflow '+wide)
  if(kind==='phone'){await p.setViewportSize({width:320,height:640});const slim=await p.evaluate(()=>document.documentElement.scrollWidth-document.documentElement.clientWidth);if(slim>0)errors.push(kind+route+' overflow at 320 px: '+slim);await p.setViewportSize({width:390,height:844})}
  await p.screenshot({path:'.scratch/'+kind+(route.split('/')[1]||'home')+'.png'})
 }
 await p.goto(url+'/')
 const win=await p.getAttribute('.hero [data-os=windows]','href'),mac=await p.getAttribute('.hero [data-os=mac]','href').catch(()=>null)
 assert.equal(win.startsWith('https://apps.microsoft.com/'),kind==='windows',kind+' '+win)
 if(mac)assert.equal(mac.endsWith('.dmg'),kind==='mac',kind+' '+mac)
 assert.equal(await p.locator('.hero [data-send-link]').isVisible(),kind==='phone')
 // a Mac download on the home page opens its install steps
 if(kind==='mac'&&mac){await p.evaluate(()=>{const a=document.querySelector('.hero [data-os=mac]');a.addEventListener('click',e=>e.preventDefault());a.click()});assert(await p.locator('#mac details').evaluate(d=>d.open)&&await p.locator('#mac .dl-next').isVisible())}
 await p.goto(url+'/download/')
 assert.equal(await p.locator('.pc-only-note.for-phone').isVisible(),kind==='phone')
 assert.equal(await p.locator('.pc-only-note.for-other').isVisible(),kind==='other')
 if(await p.locator('#mac').count())assert.equal(await p.locator('#mac details').evaluate(d=>d.open),kind==='mac')
 await c.close();console.log('Device',kind)
}
console.log('Browser findings',JSON.stringify([...new Set(errors)]))
if(errors.length)process.exitCode=1
}finally{await browser.close();server.close()}
