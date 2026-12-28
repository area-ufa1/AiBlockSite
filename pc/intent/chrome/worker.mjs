import {active,channelPath,channelPreview,query,review,telegram} from './policy.mjs';

const pending=new Map();
const blocked = () => chrome.runtime.getURL('intent/blocked.html');
const classify = async lines => {
  const result=await chrome.runtime.sendNativeMessage('com.tabguard.intent',{lines});
  return result?.block===true;
};
export async function localBlock(tabId,url) {
  try {
    const tab=await chrome.tabs.get(tabId);
    if((tab.pendingUrl||tab.url)!==url) return false;
    // A spanning extension cannot show its own HTML in an incognito tab.
    await chrome.tabs.update(tabId,{url:tab.incognito?'about:blank':blocked()});
    return true;
  } catch { return false; }
}
const serviceDomains=['storyengine.live','x.com','twitter.com'];
const servicePatterns=serviceDomains.flatMap(domain=>['*://*.'+domain+'/*','*://*.'+domain+'./*']);
function blockedService(url) {
  try {
    const {protocol,hostname}=new URL(url);
    const host=hostname.replace(/\.$/,'');
    return /^https?:$/.test(protocol) && serviceDomains.some(domain=>host===domain || host.endsWith('.'+domain));
  } catch {return false;}
}
export function installIntent(store) {
  async function decide(url,lines) {
    const {categories}=await store.getState();
    if(!active(categories))return false;
    const key=JSON.stringify(lines);
    let promise=pending.get(key);
    if(!promise) {
      promise=review(lines,{enabled:true,valid:()=>true,classify});
      pending.set(key,promise);
      promise.finally(()=>pending.delete(key));
    }
    return await promise && active((await store.getState()).categories);
  }
  async function blockService(id,url) {
    if(active((await store.getState()).categories))await localBlock(id,url);
  }
  // A bookmark or direct link has no search term. Retry on commit if the pending URL isn't visible yet.
  chrome.webNavigation.onBeforeNavigate?.addListener(d=>{
    if(d.frameId===0 && blockedService(d.url))blockService(d.tabId,d.url).catch(()=>{});
  });
  chrome.runtime.onInstalled.addListener(async()=>{
    try {
      const tabs=await chrome.tabs.query({url:servicePatterns});
      for(const tab of tabs)if(blockedService(tab.url))await blockService(tab.id,tab.url);
    } catch { /* The tab may have closed during reload. */ }
  });
  // Offline smoke check on reload. Synthetic fixtures only, no actual navigation.
  chrome.runtime.onInstalled.addListener(async()=>{
    try {
      const local='https://www.google.com/search?q=';
      if(blockedService('https://storyengine.live/chat') && blockedService('https://x.com/home') &&
         await decide(local,[query(local+encodeURIComponent('мокрая киска тгк'))]) &&
         await decide(local,[query(local+encodeURIComponent('вкусные анимешки тгк'))]) &&
         await decide(local,['anime']) &&
         !(await decide(local,['хендай'])) &&
         await decide(local,channelPreview('123 subscribers',()=>['хент манга тгк'])) &&
         await classify(['эротика канал'])) await classify(['проверка фильтра поиска']);
    } catch { /* No host on a non-configured PC. */ }
  });
  async function inspect(id,url) {
    if(blockedService(url))return blockService(id,url);
    const term=query(url);
    if(term && await decide(url,[term]))await localBlock(id,url);
  }
  for(const event of [chrome.webNavigation.onCommitted,chrome.webNavigation.onHistoryStateUpdated,chrome.webNavigation.onReferenceFragmentUpdated].filter(Boolean)){
    event.addListener(d=>{if(!d.frameId && d.url)inspect(d.tabId,d.url).catch(()=>{});});
  }
  chrome.runtime.onMessage.addListener((m,sender,reply)=>{
    if(m?.type!=='intent-guard'||sender.frameId!==0||!sender.tab||sender.id!==chrome.runtime.id)return false;
    const url=sender.url;
    (async()=>{
      const term=query(url);
      const name=channelPath(url);
      let lines=term?[term]:[];
      if(name && typeof m.label==='string' && Array.isArray(m.lines)) {
        lines=channelPreview(m.label,()=>[name,...m.lines].filter(x=>typeof x==='string'&&x.trim()).slice(0,6).map(x=>x.slice(0,1000)));
      }
      if(!lines.length || !(await decide(url,lines)))return false;
      return await localBlock(sender.tab.id,url);
    })().then(block=>reply({block}),()=>reply({block:false}));
    return true;
  });
}
export {telegram,query};
