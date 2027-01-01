import test from 'node:test';
import assert from 'node:assert/strict';
import {query,channelPath,quick,channelPreview,active,review,isNudSearch,previewText,markedTitle} from '../intent/chrome/policy.mjs';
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
   runInNewContext(source,{channelPath,previewText,markedTitle,URL,location:{href:'https://t.me/s/example_news/42?single'},document,chrome,addEventListener(){},setTimeout(){},clearTimeout(){}});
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
    sendNativeMessage:async(host,data)=>{sent.push([host,data]); return {block:sent.length===2||data.lines.includes('приват 🔞'),ready:true}}
 },webNavigation:{onCommitted:event,onHistoryStateUpdated:event}};
 try{
  installIntent({getState:async()=>({categories:[{id:'porn',enabled:true}]})});
  await smoke();
  assert.deepEqual(sent,[['com.tabguard.intent',{lines:['хендай']}],['com.tabguard.intent',{lines:['эротика канал']}],
    ['com.tabguard.intent',{lines:['tgqacheckq87','приват 🔞'],telegramTitle:'Новости'}],
    ['com.tabguard.intent',{lines:['tgqacheckq87','Фильм 18+'],telegramTitle:'Новости'}],
    ['com.tabguard.intent',{lines:['проверка фильтра поиска']}]]);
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
import {localBlock} from '../intent/chrome/worker.mjs';
import {searchPage} from '../intent/chrome/policy.mjs';
const search='https://www.google.com/search?safe=active&q='+encodeURIComponent('хентай тгк').replace('%20','+');
test('incognito cannot display a spanning extension page, normal tabs still use it',async()=>{
 const ext='chrome-extension://test/intent/blocked.html';
 const tab={incognito:true,url:search};
 const calls=[];
 globalThis.chrome={runtime:{getURL:()=>ext},tabs:{get:async()=>tab,update:async(id,{url})=>{
  if(tab.incognito && url===ext)throw Error('spanning');
  calls.push(url);
 }}};
 try{
  assert.equal(quick(query(search)),true);
  assert.equal(await localBlock(7,search),true);
  tab.pendingUrl='https://example.org/';
  assert.equal(await localBlock(7,search),false);
  delete tab.pendingUrl;
  tab.incognito=false;
  assert.equal(await localBlock(7,search),true);
  assert.deepEqual(calls,['about:blank',ext]);
 }finally{delete globalThis.chrome}
});
async function simulateGoogle(href,enabled=true,incognito=true){
 const listeners={},replaced=[];
 const location={href,replace:url=>replaced.push(url)};
 const document={title:'',documentElement:{append(){}},createElement:()=>({remove(){}})};
 const chrome={extension:{inIncognitoContext:incognito},storage:{local:{get:async()=>({categories:[{id:'porn',enabled}]})}},
  runtime:{sendMessage:async()=>{throw Error('background unavailable')}}};
 const source=readFileSync(new URL('../intent/chrome/watch.js',import.meta.url),'utf8');
 runInNewContext(source,{channelPath,URL,URLSearchParams,chrome,location,document,quick,query,searchPage,isNudSearch,
  setTimeout(){},clearTimeout(){},addEventListener:(key,f)=>listeners[key]=f});
 await new Promise(setImmediate);
 function click(text='Новости',kind='click',href='https://t.me/example_news',plain=false){
  let stopped=false;
  const link={href,hostname:new URL(href).hostname,protocol:new URL(href).protocol,querySelector:()=>plain?null:{textContent:text},innerText:text,textContent:text};
  listeners[kind]?.({type:kind,target:{closest:()=>link},preventDefault(){stopped=true},stopImmediatePropagation(){}});
  return stopped;
 }
 return {replaced,click,location,document};
}
test('incognito stops a submitted Google query even if the background disconnects',async()=>{
 assert.deepEqual((await simulateGoogle(search)).replaced,['about:blank']);
 const disabled=await simulateGoogle(search,false);
 assert.deepEqual(disabled.replaced,[]);
 assert.equal(disabled.click('хентай'),false);
});
test('Google Images blocks name plus nud locally in incognito when the worker is unavailable',async()=>{
  for(const q of ['мегумин nud','мегумин nud.','Астра ＮＵＤ','Nova n.u.d','nud Nova','Nova nu\u200bd art','nud фото']){
    for(const route of ['www.google.com/search?udm=2&','google.ru/search?tbm=isch&','images.google.com/?','www.google.de/search?safe=active&']){
      const url='https://'+route+new URLSearchParams({q});
      assert.deepEqual((await simulateGoogle(url)).replaced,['about:blank'],q);
      assert.deepEqual((await simulateGoogle(url,false)).replaced,[]);
    }
  }
});
test('short cue only applies to submitted search text and leaves ordinary results usable',async()=>{
  for(const q of ['мегумин','мегумин арт','мегумин nu','nud','nud перевод','NUD meaning','NUD state',
    'Linux NUD','NUD INCOMPLETE','IPv6 NUD','NUD protocol','NUD timer','NUD abbreviation','NUD определение',
    'NUD протокол','NUD расшифровка','NUD definition','Nova nudge','nudging','нюд макияж','nud.example','хендай','половое просвещение']){
    const url='https://www.google.com/search?udm=2&'+new URLSearchParams({q});
    assert.deepEqual((await simulateGoogle(url)).replaced,[],q);
  }
  for(const url of ['https://www.google.com/search?udm=2&q=цветы&other=Nova+nud',
    'https://www.google.com/search?q=t.me%2Fshare%2Furl%3Ftext%3DNova%2Bnud',
    'https://example.org/search?q=Nova+nud']){
    assert.deepEqual((await simulateGoogle(url)).replaced,[],url);
  }
  assert.notEqual(quick('Nova nud'),true);
  const view=await simulateGoogle('https://www.google.com/search?q=flowers');
  assert.equal(view.click('Nova nud'),false);
});
test('normal search keeps the local guard during background disconnection',async()=>{
  const page='https://www.google.com/search?udm=2&q=Nova+nud';
  assert.deepEqual((await simulateGoogle(page,true,false)).replaced,['about:blank']);
  assert.deepEqual((await simulateGoogle(page,false,false)).replaced,[]);
  assert.deepEqual((await simulateGoogle(page+'ge',true,false)).replaced,[]);
});
test('a Google results link cannot beat a same-document query change',async()=>{
 for(const kind of ['click','auxclick']){
  const view=await simulateGoogle('https://www.google.com/');
  view.location.href=search;
  assert.equal(view.click('Новости',kind),true);
  assert.deepEqual(view.replaced,['about:blank']);
 }
});
test('only explicit public Telegram result headings trigger on a benign Google page',async()=>{
 const view=await simulateGoogle('https://www.google.com/search?q=манга');
 assert.equal(view.click('Манга тгк'),false);
 assert.equal(view.click('Хендай'),false);
 assert.equal(view.click('Хентай тгк'),true);
 assert.deepEqual(view.replaced,['about:blank']);
});
test('Google redirect links to Telegram cannot bypass the heading check',async()=>{
 for(const param of ['q','url']){
  for(const kind of ['click','auxclick','contextmenu']){
   const view=await simulateGoogle('https://www.google.com/search?q=манга');
   const wrapper='https://www.google.com/url?'+param+'=';
   assert.equal(view.click('хентай тгк',kind,wrapper+encodeURIComponent('https://t.me.evil/path')),false);
   assert.equal(view.click('новости',kind,wrapper+encodeURIComponent('https://t.me/share/url?text=хентай')),false);
   assert.equal(view.click('хентай тгк',kind,wrapper+encodeURIComponent('https://t.me/example_news')),true);
  }
 }
});
test('anime and the reported channel are stopped offline in searches, public previews and Google links',async()=>{
 const name='Вкусные Анимешки';
 const lookup=q=>'https://www.google.com/search?'+new URLSearchParams({q,safe:'active'});
 for(const q of ['вкусные анимешки тгк',name,'ВКУСНЫЕ 🍒 АНИМЕШКИ','вкycныe_ани-ме-шки','vkusnye_animeshki','вкусные анимэшки телеграм',"аниме","анимешки тгк","анимэ","аниме про еду","вкусные блюда из аниме","Anime","anime_news","Aнимe","а n i m е","аним3","アニメ","анемия аниме","аниме или хентай","хент тгк","хент","hent","ан-им-е","смотретьаниме","аниме тгк"]){
   assert.equal(quick(query(lookup(q))),true,q);
   const view=await simulateGoogle(lookup(q));
   assert.deepEqual(view.replaced,['about:blank']);
 }
 const result=await simulateGoogle(lookup('новости тгк'));
 assert.deepEqual(result.replaced,[]);
 assert.equal(result.click('Канал новостей'),false);
 assert.equal(result.click(name,'click','https://www.google.com/url?q=https%3A%2F%2Ft.me%2F%2Bexample'),true);
 const plain=await simulateGoogle(lookup('новости тгк'));
 assert.equal(plain.click(name,'click','https://t.me/example_channel',true),true);
 const lines=channelPreview('100 subscribers',()=>[name]);
 assert.equal(await review(lines,{enabled:true,valid:()=>true,classify:async()=>false}),true);
 const disabled=await simulateGoogle(lookup(name),false);
 assert.deepEqual(disabled.replaced,[]);
 for(const q of ["вкусные рецепты тгк","анимация в Roblox","анимировать персонажа","анемия","animation tutorial","на грани между","ткани мебели","ткани медицинские","ткани_мебели","манга тгк"]){
   assert.notEqual(quick(q),true,q);
   assert.deepEqual((await simulateGoogle(lookup(q))).replaced,[]);
 }
});
test('skip bots and service paths before looking for subscribers or reading content',()=>{
 const source=readFileSync(new URL('../intent/chrome/watch.js',import.meta.url),'utf8');
 for(const path of ['news_bot','share','joinchat','+example','news?text=private']){
   let accessed=false;
   const document=new Proxy({},{get(){accessed=true;return ()=>({});}});
   runInNewContext(source,{channelPath,URL,location:{href:'https://t.me/'+path},document,addEventListener(){}});
   assert.equal(accessed,false,path);
 }
});
test('confirmed preview of a known channel is stopped even with no worker',async()=>{
 const source=readFileSync(new URL('../intent/chrome/watch.js',import.meta.url),'utf8');
 const replaced=[];
 const location={href:'https://t.me/example_channel',replace:url=>replaced.push(url)};
 const document={readyState:'complete',createElement:()=>({remove(){}}),
   querySelector:s=>s==='.tgme_page_extra'?{textContent:'10 подписчиков'}:null,
   querySelectorAll:()=>[{textContent:'Вкусные Анимешки',closest:()=>null}]};
 const chrome={extension:{inIncognitoContext:true},storage:{local:{get:async()=>({categories:[{id:'porn',enabled:true}]})}},
   runtime:{sendMessage:async()=>{throw Error('unavailable')}}};
 runInNewContext(source,{channelPath,previewText,markedTitle,URL,URLSearchParams,quick,query,searchPage,chrome,location,document,addEventListener(){},setTimeout(){},clearTimeout(){}});
 await new Promise(setImmediate);
 assert.deepEqual(replaced,['about:blank']);
});

test('the preview sends only confirmed channel labels, never URL drafts or private text',async()=>{
 const source=readFileSync(new URL('../intent/chrome/watch.js',import.meta.url),'utf8');
 for(const [label,enabled] of [['online',true],['100 participants',true],['10 подписчиков',false],['10 подписчиков',true]]){
   let reads=0,request;
   const document={readyState:'complete',createElement:()=>({remove(){}}),
     querySelector:s=>{
       if(s==='.tgme_channel_info_counter')return null;
       if(s==='.tgme_page_extra')return {textContent:label};
       reads++;
       return s.includes('tgme_page_title')?{textContent:'Кино 18+'}:null;
     },
     querySelectorAll:()=>{reads++;return [{textContent:'Фильм 18+',closest:()=>null},
       {textContent:'https://t.me/share/url?text=личное сообщение',closest:()=>null},
       {textContent:'цитата',closest:()=>({})}];}};
   const chrome={storage:{local:{get:async()=>({categories:[{id:'porn',enabled}]})}},
      runtime:{sendMessage:async data=>{request=data;return {block:false};}}};
   runInNewContext(source,{channelPath,previewText,markedTitle,URL,location:{href:'https://t.me/example_news'},document,chrome,
     addEventListener(){},setTimeout(){},clearTimeout(){}});
   await new Promise(setImmediate);
   if(!enabled||label!=='10 подписчиков'){assert.equal(reads,0);assert.equal(request,undefined);continue;}
   assert.equal(request.telegramTitle,'Кино 18+');
   assert.equal(request.lines[0],'Фильм 18+');
   assert.doesNotMatch(JSON.stringify(request),/личное|сообщение|цитата/);
 }
});

test('the worker distinguishes marked channel titles from posts and short captions from search prefixes',async()=>{
 const {installIntent}=await import('../intent/chrome/worker.mjs');
 let receive;
 const event={addListener(){}};
 const requests=[],stops=[];
 const url='https://t.me/example_news';
 const original=globalThis.chrome;
 const cats=[{id:'porn',enabled:true}];
 globalThis.chrome={runtime:{
   id:'stub',onInstalled:event,onMessage:{addListener(fn){receive=fn}},
   sendNativeMessage:async(_,data)=>{requests.push(data);return {block:data.lines.includes('nudes'),ready:true}}
 },webNavigation:{onCommitted:event},tabs:{get:async()=>({url,incognito:true}),update:async(_,arg)=>stops.push(arg)}};
 try{
   installIntent({getState:async()=>({categories:cats})});
   const ask=(title,body,label='70 subscribers',address=url)=>new Promise(done=>{
     assert.equal(receive({type:'intent-guard',label,telegramTitle:title,lines:[body]},
       {id:'stub',tab:{id:2},url:address,frameId:0},answer=>done(answer.block)),true);
   });
   assert.equal(await ask('Кино 🔞','Текст','online'),false);
   assert.equal(await ask('Кино 🔞','Текст','12 subscribers',url+'?text=abc'),false);
   assert.equal(requests.length,0);
   for(const title of ['Кино 🔞','Новости 18+','Клуб18+','Рок １８＋','Фото 1\u200b8 +']){
     assert.equal(await ask(title,'Текст'),true);
   }
   assert.equal(await ask('Арифметика 18 + 19','Фильм 18+'),false);
   assert.deepEqual(requests.at(-1),{lines:['example_news','Фильм 18+'],telegramTitle:'Арифметика 18 + 19'});
   assert.equal(await ask('Новости','nudes'),true);
   assert.deepEqual(requests.at(-1),{lines:['example_news','nudes'],telegramTitle:'Новости'});
   cats[0].enabled=false;
   assert.equal(await ask('Кино 18+','Текст'),false);
   assert.equal(stops.length,6);
 }finally{globalThis.chrome=original;}
});

test('preview URL boundaries retain independent content and protect drafts',()=>{
  assert.equal(previewText('https://test.me/article?single — новости 🔞'),'https://test.me/article — новости 🔞');
  assert.equal(previewText('Новости https://t.me/other?single 🔞'),'Новости https://t.me/other 🔞');
  assert.equal(previewText('https://example.org:443/path?text=sample'),'https://example.org:443/path');
  assert.equal(previewText('https://example.org:443/path#private'),'https://example.org:443/path');
  for(const url of ['t.me/share/url?text=private draft','tg://resolve?domain=hello&text=private draft','https://t.me:443/user?text=private draft']){
    assert.doesNotMatch(previewText(url),/private|draft/);
  }
});
test('chapter calculation cannot swallow an independent age label',()=>{
  assert.equal(markedTitle('🔞Глава 18 +'),true);
  assert.equal(markedTitle('Урок. Глава 18 +'),false);
});

test('private channel verdict reaches its original document when tabs.get is unavailable',async()=>{
 const {installIntent}=await import('../intent/chrome/worker.mjs');
 const script=readFileSync(new URL('../intent/chrome/watch.js',import.meta.url),'utf8');
 const event={addListener(){}},original=globalThis.chrome, url='https://t.me/example_news';
 let receive,lookups=0,decisions=0;
 const categories=[{id:'porn',enabled:true}];
 globalThis.chrome={runtime:{id:'stub',onInstalled:event,onMessage:{addListener(fn){receive=fn}},
    sendNativeMessage:async(_,m)=>{decisions++;return {ready:true,block:m.lines.includes('н.ю.д.с.ы')}}},
    webNavigation:{onCommitted:event},tabs:{get:async()=>{lookups++;throw Error('No tab')}}};
 try{
  installIntent({getState:async()=>({categories})});
  async function check(body,stale=false,incognito=true){
   const redirected=[];
   const location={href:url,replace:u=>redirected.push(u)};
   const document={readyState:'complete',createElement:()=>({remove(){}}),
     querySelector:s=>s==='.tgme_page_extra'?{textContent:'10 подписчиков'}:null,
     querySelectorAll:()=>[{textContent:body,closest:()=>null}]};
   const chrome={extension:{inIncognitoContext:incognito},storage:{local:{get:async()=>({categories})}},
     runtime:{sendMessage:msg=>new Promise(resolve=>{
       receive(msg,{id:'stub',tab:{id:2,incognito},url,frameId:0},reply=>{
         if(stale)location.href='https://t.me/another_news';
         resolve(reply);
       });
     })}};
   runInNewContext(script,{channelPath,previewText,markedTitle,URL,URLSearchParams,quick,query,searchPage,chrome,location,document,addEventListener(){},setTimeout(){},clearTimeout(){}});
   await new Promise(setImmediate);
   return redirected;
  }
  assert.deepEqual(await check('Фильм 18+'),[]);
  assert.deepEqual(await check('н.ю.д.с.ы',true),[]);
  assert.deepEqual(await check('н.ю.д.с.ы'),['about:blank']);
  assert.equal(lookups,0);
  assert.equal(decisions,3);
  assert.deepEqual(await check('н.ю.д.с.ы',false,false),[]);
  assert.equal(lookups,1);
 }finally{globalThis.chrome=original;}
});
