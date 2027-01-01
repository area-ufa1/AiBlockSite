// Preserve the active extension's version, permissions, category settings and Roblox integration.
import {readFileSync,writeFileSync,copyFileSync,mkdirSync,existsSync} from 'node:fs';
import {quick,query,searchPage,telegram,channelPath,isNudSearch,previewText,markedTitle} from './chrome/policy.mjs';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';
const [ext,dest]=process.argv.slice(2);
const source=fileURLToPath(new URL('./chrome/',import.meta.url));
const read=rel=>readFileSync(join(ext,rel),'utf8');
const worker=read('src/background.js');
const manifest=JSON.parse(read('manifest.json'));
if(!worker.includes('const store = createStore(chrome.storage.local);') ||
   !worker.includes('    if (!verdict) {') || !worker.includes('    const { categories } = await store.getState();') ||
   worker.includes('installIntent') || existsSync(join(ext,'intent'))) throw Error('Unknown or already modified extension');
const hosts=['google.com','google.ru','google.de','google.kz','google.by','google.co.uk','google.com.tr','yandex.ru','yandex.com','yandex.by','yandex.kz','yandex.uz','ya.ru','bing.com','duckduckgo.com','search.brave.com','search.yahoo.com','ecosia.org','t.me','telegram.me','telegram.dog'];
const prefixes=['','www.','m.','search.','images.','video.','html.','lite.'];
const matches=hosts.flatMap(h=>(h.startsWith('search.')?['']:h==='t.me'||h.startsWith('telegram.')?['','www.']:prefixes)
  .map(p=>'https://'+p+h+'/*'));
manifest.content_scripts.push({matches,js:['intent/watch.js'],run_at:'document_start'});
if(!manifest.permissions.includes('nativeMessaging'))manifest.permissions.push('nativeMessaging');
const result=worker.replace('const store = createStore(chrome.storage.local);',
  "import { searchPage } from '../intent/policy.mjs';\nimport { installIntent, telegram, query as intentSearch, localBlock } from '../intent/worker.mjs';\n$&\ninstallIntent(store);")
  .replace('    const { categories } = await store.getState();',"    const originalUrl = url;\n    const search = searchPage(url);\n    if (telegram(url)) { url = new URL(url).origin + '/'; title = null; }\n$&")
  .replace('let verdict = decide({ url, title, genre },', "const input = search ? { url: new URL(url).origin + '/?q=' + encodeURIComponent(intentSearch(url)), title: null, genre } : { url, title, genre };\n    let verdict = decide(input,")
  .replace('    if (!verdict) {',"    if (verdict && (telegram(originalUrl) || search || verdict.categoryId === 'porn')) { await localBlock(tabId, originalUrl); return; }\n$&");
mkdirSync(join(dest,'intent'),{recursive:true});
mkdirSync(join(dest,'src'),{recursive:true});
for(const file of ['policy.mjs','worker.mjs','blocked.html'])copyFileSync(join(source,file),join(dest,'intent',file));
// Content scripts are classic scripts. Bundle the same pure rules, without eval or an extra permission.
const rules=[searchPage,query,quick,telegram,channelPath,isNudSearch,previewText,markedTitle].map(fn=>fn.toString()).join('\n');
const watch=readFileSync(join(source,'watch.js'),'utf8');
writeFileSync(join(dest,'intent/watch.js'),'(() => {\n'+rules+'\n'+watch+'\n})();\n');
writeFileSync(join(dest,'src/background.js'),result);
writeFileSync(join(dest,'manifest.json'),JSON.stringify(manifest,null,2)+'\n');
