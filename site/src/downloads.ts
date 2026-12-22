// Where the download buttons go, in one place (2026-12-21).
import release from './release.json'
import store from './store.json'
export type Asset={platform:string;size:number;version:string;url:string;sha256:string}
const assets=release.assets as Asset[]
export const zip=assets.find(a=>a.platform==='windows')
export const mac=assets.find(a=>a.platform==='mac')   // only once a release carries the .dmg (scripts/sync-release.mjs)
// Owner Dec 19: one press, no installer file. The Store badge link in "mini" launch mode opens a small Microsoft Store
// window on Windows with one Install button (elsewhere it shows the Store web page). The Web Installer
// (learn.microsoft.com/windows/apps/distribute-through-store/how-to-use-store-web-installer-for-distribution) stays as
// the fallback for PCs whose Store app won't open.
export const storeMini=`https://apps.microsoft.com/detail/${store.id}?referrer=appbadge&mode=mini&cid=proliferate_site`
export const storeInstaller=`https://get.microsoft.com/installer/download/${store.id}?referrer=appbadge&source=proliferate-site`
// What a phone visitor sends to themselves (the tag shows up in the site's own statistics as its own source)
export const sendUrl='https://proliferatemtg.com/download/?utm_source=phone'
// Cloudflare rewrites addresses into links that need its script, so with scripts off they were a 404. The email_off comments
// around each use of `mailto` tell it to leave them alone (2026-12-21).
export const mailto='mailto:?subject='+encodeURIComponent('Proliferate: free Commander against AI')+'&body='+encodeURIComponent('Open this on my Windows PC or Mac to install it:\n\n'+sendUrl)
