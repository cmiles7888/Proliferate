// Every question and answer, in one place (2026-12-21): the /faq/ page shows all of them, the home page and the guide
// show the ones marked "top". Written from what players really asked on YouTube, Facebook, Discord and GitHub.
// Rules for edits: no dates for features ("on the list"), always Windows AND Mac, always credit Forge.
import data from './generated.json'
import release from './release.json'
import {DISCORD} from './youtube'
import {official} from './legal'
const repo='https://github.com/'+release.repo
export type QA={q:string;a:string;top?:boolean}
export const faq:Array<{title:string;id:string;items:QA[]}>=[
{title:'Where it runs',id:'platforms',items:[
{top:true,q:'Is there an Android, iPhone or iPad version?',a:'Not yet. It’s one of the most requested features and it’s on the list, but there’s no date. Today Proliferate runs on Windows and Mac computers.'},
{q:'Can I play it in a browser, or on Linux?',a:'Not yet. A web version and a Linux version are both on the list, with no date. If you want to look around, the <a href="'+repo+'" data-outbound>source code</a> is public.'},
{top:true,q:'What do I need to run it?',a:'A 64-bit PC with Windows 10 or 11, or a Mac with macOS 11 or later (Apple silicon or Intel). We recommend 8 GB of RAM. Java comes with the download.'},
{q:'Does it work offline?',a:'Yes, for games against the AI. New card images, prices and updates need a connection.'}
]},
{title:'Playing',id:'playing',items:[
{top:true,q:'Can I play with friends online?',a:'Not in the public version yet. Right now it’s you against AI opponents. Playing with friends is on the list as a free update, with no date.'},
{top:true,q:'Can I play my own decks?',a:'Yes. Open the Deck Library, choose <strong>Import a list</strong> and paste your deck as text. Lists exported from Moxfield, Archidekt, MTGO and Arena work.'},
{q:'Can the AI play decks I choose?',a:'Yes. When you set up a game, each rival can use a random precon, a precon you pick or a list you paste. In Deck Lab, <strong>Test vs AI</strong> can also put your own saved decks in every seat and let them play each other.'},
{q:'Which formats can I play?',a:data.formats.join(', ')+', plus '+data.variants.join(', ')+' as variants. '+data.precons+' Commander precons are included.'},
{q:'Which cards are supported?',a:'Proliferate uses Forge’s card scripts. Coverage varies by set and some interactions may be incomplete. Check your imported list before playing.'},
{q:'Does it know the new Commander brackets?',a:'Yes. Deck Lab estimates your bracket under the rules of December 14, 2026 and shows which cards put a deck over each limit. It is an estimate, not an official rating. <a href="/commander-brackets/">Brackets explained</a>.'}
]},
{title:'Forge and the project',id:'forge',items:[
{top:true,q:'Is this built on Forge?',a:'Yes. The rules and the AI run on <a href="https://github.com/Card-Forge/forge" data-outbound>Forge</a>, the open-source engine its volunteers have built over many years. They’ve done amazing work. Proliferate adds its own table, Deck Lab and deck testing on top. It grew from a bridge between Forge and a web table by Tyler Domingue, used with permission.'},
{q:'How is it different from Forge and other apps that use Forge?',a:'The engine is the same, so rules and AI decisions come from the same place. What’s different is what surrounds it: a table built for four-player Commander, a Deck Lab that checks your curve, colours and bracket, and tests that play your deck through hundreds of AI games. Forge’s own apps offer things Proliferate doesn’t, such as adventure mode and an Android version. If those matter to you, <a href="https://github.com/Card-Forge/forge" data-outbound>try Forge</a>.'},
{top:true,q:'Is it really free?',a:'Yes. You get the full app without ads, a subscription or an account. Tips are optional and unlock nothing.'},
{q:'Is it official? Is it allowed?',a:official},
{q:'How can I support it?',a:'Play it, share it and report bugs. If you want to chip in, <a href="/#support">optional tips on Ko-fi</a> help cover the website and the time behind each update.'}
]},
{title:'Installing and safety',id:'safety',items:[
{top:true,q:'My browser or security tool warned me about this site. Is it safe?',a:'Some security tools warn about any website that is only days or weeks old, and proliferatemtg.com was registered on December 19, 2026. That kind of warning is about the site’s age. You don’t have to take our word for it: the Windows app comes from the Microsoft Store, the Mac app from <a href="'+repo+'/releases" data-outbound>GitHub</a>, and all of the <a href="'+repo+'" data-outbound>source code</a> is public. If a tool names a specific threat, don’t install. <a href="'+DISCORD+'" data-outbound>Tell us on Discord</a> what it said.'},
{q:'Why does my Mac say it can’t check the app?',a:'Because the Mac app isn’t notarized by Apple yet, so macOS asks you to confirm it once: open <strong>System Settings</strong> → <strong>Privacy &amp; Security</strong> and press <strong>Open Anyway</strong>. The <a href="/download/#mac-install">download page</a> shows every step.'},
{q:'Windows says “Windows protected your PC”. What now?',a:'You’ll only see that with the portable ZIP, which isn’t signed. Choose <strong>More info</strong>, check that the file is Proliferate.exe, then <strong>Run anyway</strong>. The Microsoft Store version doesn’t need this step.'},
{q:'The Microsoft Store version won’t install or start. What can I do?',a:'Use the portable ZIP under <strong>Installing on Windows</strong> on the <a href="/download/#windows">download page</a>. Extract the whole folder first, then open Proliferate.exe. Please also <a href="'+DISCORD+'" data-outbound>tell us on Discord</a> which error you saw.'},
{q:'How do updates work?',a:'The Microsoft Store version updates by itself. The portable ZIP offers each update inside the app. On a Mac, Settings tells you when there’s a new version to download. Your decks, results and settings are kept.'},
// Only for updates to 0.3.3 and 0.3.4 (Windows ZIP). Shows by itself while one of them is the released version. Tested text: docs/checklist-0.3.3/UPDATE-ADVICE.md
...(['0.3.3','0.3.4'].includes(release.version)?[{q:'My update says “Update to '+release.version+' undone”. What now?',a:'Nothing is lost. This can happen with the portable ZIP when more than one Proliferate window is open. Close every Proliferate window, wait half a minute, open Proliferate once, then press <strong>Restart to update</strong>.'}]:[]),
{q:'Is my data collected?',a:'The app has no account, analytics or tracking, and your decks stay on your computer. This website can count visits and clicks without cookies. The <a href="/privacy/">privacy page</a> explains it and has the off switch.'},
{top:true,q:'How do I report a bug?',a:'Post it in #bug-reports <a href="'+DISCORD+'" data-outbound>on Discord</a>, or use the <a href="/feedback/">feedback page</a>, which writes the report for you. Include your version, the card names, what happened and what you expected.'}
]}
]
export const topFaq=faq.flatMap(g=>g.items).filter(i=>i.top)
export const plain=(html:string)=>html.replace(/<[^>]+>/g,'')
