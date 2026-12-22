import test from 'node:test';
import assert from 'node:assert/strict';
import {query,channelPath,quick,channelPreview,active,review} from '../intent/chrome/policy.mjs';
const target='мокрая киска тгк';
test('decode search terms on known providers only',()=>{
 for (const prefix of ['https://www.google.com/search?q=','https://yandex.ru/search/?text=','https://ya.ru/search?text=','https://bing.com/search?q=','https://duckduckgo.com/?q=']) {
    assert.equal(query(prefix+encodeURIComponent(target)),target);
    assert.equal(query(prefix+encodeURIComponent(encodeURIComponent(target))),target);
 }
 for(const url of ['https://www.google.com.evil/search?q=abc','https://web.telegram.org/k/#abc','https://t.me/share/url?text=abc','https://mail.google.com/search?q=abc','https://google.com/forms?q=abc']) assert.equal(query(url),'');
});
test('personal Telegram routes are not channel sources',()=>{
 for(const p of ['+12345','joinchat/token','share/url?text=abc','name?start=x','abcde?text=secret','c/42/12','socks','proxy','contact/xyz']) assert.equal(channelPath('https://t.me/'+p),'');
 assert.equal(channelPath('https://t.me/s/example_news/15'),'example_news');
 assert.equal(channelPath('https://t.me/example_news'),'example_news');
 assert.equal(channelPath('https://t.me.evil/example_news'),'');
 let reads=0;
 for(const label of ['last seen','123 members','3 участника','@user','15 members, 5 subscribers','']) assert.deepEqual(channelPreview(label,()=>++reads),[]);
 assert.equal(reads,0);
 for(const label of ['3 282 subscribers','12 подписчиков','1.2K subscribers']) assert.deepEqual(channelPreview(label,()=>['Новости']),['Новости']);
});
test('offline regression and benign controls',()=>{
 for(const s of [target,'мокрая киcка т г к','тян эро','влажная писечка','хент манга тгк','hent_manga','порно канал']) assert.equal(quick(s),true,s);
 for(const s of ['хен','пор','хендай','манга тгк','половое просвещение','мокрая киска после купания','киска','мокрая куртка']) assert.notEqual(quick(s),true,s);
 assert.equal(active([{id:'porn',enabled:false}]),false);
});
test('shared model fallback and no late redirects',async()=>{
 const ctx={enabled:true,valid:()=>true,classify:async()=>true};
 assert.equal(await review([target],ctx),true);
 assert.equal(await review(['новый эвфемизм'],ctx),true);
 assert.equal(await review([target],{...ctx,enabled:false}),false);
 assert.equal(await review(['новый эвфемизм'],{...ctx,valid:()=>false}),false);
 assert.equal(await review(['новый эвфемизм'],{...ctx,classify:async()=>{throw Error()}}),false);
});
test('pagination cannot mask queries and channel post links allow safe flags',()=>{
 for(const url of ['https://google.com/search?p=1&q=target','https://yandex.ru/search/?p=1&text=target','https://search.yahoo.com/search?p=target']) assert.equal(query(url),'target');
 assert.equal(query('https://google.com/search?p=1'),'');
 for(const part of ['?single','?embed=1'])assert.equal(channelPath('https://t.me/example_news/7'+part),'example_news');
 for(const s of ['секс','xxx','porn'])assert.equal(quick(s),true);
 assert.equal(quick('как высушить мокрую киску после купания'),false);
});
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
test('Telegram preview limits reads to enabled channels, prioritizes requested post',async()=>{
 const source=readFileSync(new URL('../intent/chrome/watch.js',import.meta.url),'utf8');
 for(const [enabled,label] of [[false,'45 subscribers'],[true,'@user'],[true,'45 subscribers']]){
   let reads=0, request;
   const target={textContent:'целевой пост',closest:()=>null};
   const document={
     readyState:'complete',createElement:()=>({remove(){}}),
     querySelector:s=>s==='.tgme_page_extra'?{textContent:label}:null,
     querySelectorAll:s=>{
       reads++;
       return s.includes('data-post="example_news/42"')?[target]:Array(8).fill({textContent:'другой пост',closest:()=>null});
     }
   };
   const chrome={storage:{local:{get:async()=>({categories:[{id:'porn',enabled}]})}},
     runtime:{sendMessage:async m=>{request=m;return {block:false};}}};
   runInNewContext(source,{URL,location:{href:'https://t.me/s/example_news/42?single'},document,chrome,addEventListener(){},setTimeout(){},clearTimeout(){}});
   await new Promise(setImmediate);
   if(!enabled || label==='@user') {assert.equal(reads,0);assert.equal(request,undefined);}
   else assert.equal(request.lines[0],target.textContent);
 }
});
test('Chrome receives a native message object, never a bare array',async()=>{
 const {installIntent}=await import('../intent/chrome/worker.mjs');
 let smoke;
 const event={addListener(){}};
 const sent=[];
 globalThis.chrome={runtime:{
    onInstalled:{addListener(cb){smoke=cb}},onMessage:event,
    sendNativeMessage:async(host,data)=>{sent.push([host,data]); return {block:sent.length===2,ready:true}}
 },webNavigation:{onCommitted:event,onHistoryStateUpdated:event}};
 try{
  installIntent({getState:async()=>({categories:[{id:'porn',enabled:true}]})});
  await smoke();
  assert.deepEqual(sent,[['com.tabguard.intent',{lines:['хендай']}],['com.tabguard.intent',{lines:['эротика канал']}],['com.tabguard.intent',{lines:['проверка фильтра поиска']}]]);
 }finally{delete globalThis.chrome}
});
test('Telegram drafts in an otherwise valid search never go to legacy handoff',async()=>{
 const {searchPage}=await import('../intent/chrome/policy.mjs');
 for(const draft of ['t.me/share/url?text=example','tg://resolve?domain=example&text=example']) {
  const page='https://www.google.com/search?q='+encodeURIComponent(draft);
  assert.equal(query(page),'');
  assert.equal(searchPage(page),true);
 }
 assert.equal(searchPage('https://mail.google.com/search?q=example'),false);
});
