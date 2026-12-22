import {gzipSync} from 'node:zlib'
import fs from 'node:fs'
import assert from 'node:assert/strict'
import {HtmlValidate} from 'html-validate'
const validator=new HtmlValidate({rules:{'no-dup-id':'error','no-dup-attr':'error','close-order':'error','element-permitted-content':'error','void-content':'error','no-implicit-close':'error'}})
const gz=p=>gzipSync(fs.readFileSync(p)).length
const bytes=fs.readdirSync('dist/_astro').filter(f=>f.endsWith('.css')).reduce((n,f)=>n+gz('dist/_astro/'+f),0)
const js=['site','measure','demo'].reduce((n,f)=>n+gz('dist/'+f+'.js'),0)
const files=fs.readdirSync('dist',{recursive:true}).filter(f=>f.endsWith('.html'))
assert.equal(files.length,13)
assert.equal(fs.readFileSync('dist/favicon.ico').readUInt16LE(2),1)
assert(!fs.readdirSync('dist/media').some(f=>/^(phone|landscape)-/.test(f)))
let peak=0
for(const file of files){
 const html=fs.readFileSync('dist/'+file,'utf8')
 // 2026-12-21 (owner rules, Dec 21): phone, web and Linux versions may be mentioned only as "on the list", never offered.
 // The FAQ is the only page that names them; no page links an app package or a phone app store, or gives a date.
 const words=html.replace(/<script\b[\s\S]*?<\/script>/g,'')
 assert(!/\.apk\b|play\.google\.com|apps\.apple\.com|(?:download|available|now) (?:for|on) (?:android|ios|iphone|ipad|linux)/i.test(words),file+' offers an unapproved platform')
 // 2026-12-21 owner's promise: no ads on this site, ever
 assert(!/adsbygoogle|googlesyndication|doubleclick|amazon-adsystem|adservice|carbonads|ezoic|mediavine|taboola|outbrain|nitropay|<ins\b/i.test(html),file+' carries an ad')
 // the app is never called permitted under Wizards' Fan Content Policy; its notice belongs to our videos (Terms page)
 if(!file.startsWith('terms'))assert(!/fan ?content ?policy|permitted under/i.test(html),file+' claims the Fan Content Policy')
 assert(/not approved or endorsed by Wizards of the Coast\. Portions[^<]*©Wizards of the Coast LLC/.test(html),file+' misses the ownership notice')
 for(const [,q,a] of words.matchAll(/<summary>([^<]*(?:Android|iPhone|Linux|friends online)[^<]*)<\/summary><p>([\s\S]*?)<\/p>/g))assert(/on the list/.test(a)&&/no date/.test(a),file+': '+q)
 assert(!/<iframe|(?:src|srcset|poster)="[^"]*(?:youtube|ytimg)/i.test(html),file+' loads a YouTube player or image with the page (it must wait for a click)')
 // 2026-12-21: without email_off Cloudflare turns the mailto link into a 404 for anyone with scripts off
 for(const [,before,after] of html.matchAll(/([\s\S]{0,20})<a href="mailto:[^>]*>[^<]*<\/a>([\s\S]{0,20})/g))assert(before.endsWith('<!--email_off-->')&&after.startsWith('<!--/email_off-->'),file+': an email link Cloudflare would rewrite')
 const report=await validator.validateString(html)
 if(!report.valid){console.error(file,report.results[0].messages.slice(0,4).map(m=>m.message));process.exitCode=1}
 peak=Math.max(peak,gz('dist/'+file)+bytes)
 for(const [,link] of html.matchAll(/(?:href|src)="(\/[^"]+|#[^"]+)"/g)){
 const [url,id]=link.split('#')
 const target=url?'dist'+url+(url.endsWith('/')?'index.html':''):'dist/'+file
 assert(fs.existsSync(target),file+' → '+target)
 if(id)assert(fs.readFileSync(target,'utf8').includes('id="'+id+'"'),file+' → '+link)
 }
}
console.log({pages:files.length,peakHtmlWithAllCssGzip:peak,jsGzip:js})
assert(peak<60000&&js<90000)
