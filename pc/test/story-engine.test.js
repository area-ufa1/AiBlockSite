import {test} from 'node:test';
import assert from 'node:assert/strict';
import {installIntent} from '../intent/chrome/worker.mjs';

async function navigate(url,{incognito=true,enabled=true,frameId=0,pendingUrl,event='onCommitted'}={}) {
  const hooks={},redirects=[],native=[],installed=[];
  const webNavigation={};
  for(const name of ['onBeforeNavigate','onCommitted','onHistoryStateUpdated','onReferenceFragmentUpdated']){
    webNavigation[name]={addListener(cb){hooks[name]=cb}};
  }
  const unused={addListener(){}};
  globalThis.chrome={
    webNavigation,
    tabs:{
      query:async({url:patterns})=>{
        const host=new URL(url).hostname;
        return patterns.some(pattern=>{
          const domain=pattern.slice('*://*.'.length,-2);
          return host===domain || host.endsWith('.'+domain);
        })?[{id:21,url}]:[];
      },
      get:async()=>({url,incognito,pendingUrl}),
      update:async(id,change)=>redirects.push([id,change.url])
    },
    runtime:{
      getURL:path=>'chrome-extension://test/'+path,
      sendNativeMessage:async(...args)=>native.push(args),
      onInstalled:{addListener(cb){installed.push(cb)}},onMessage:unused
    }
  };
  try {
    installIntent({getState:async()=>({categories:[{id:'porn',enabled}]})});
    if(event==='reload') await Promise.all(installed.map(cb=>cb()));
    else hooks[event]?.({frameId,tabId:21,url});
    await new Promise(setImmediate);
    if(event!=='reload') assert.deepEqual(native,[],'domain checks must stay local and skip classification');
    return redirects;
  } finally { delete globalThis.chrome; }
}

test('direct Story Engine navigation is blocked without a search or title',async()=>{
  for(const url of ['https://storyengine.live/chat','http://STORYENGINE.live:8080/','https://www.storyengine.live./','https://m.chat.storyengine.live/?q=hello']){
    assert.deepEqual(await navigate(url),[[21,'about:blank']],url);
    assert.deepEqual(await navigate(url,{incognito:false}),[[21,'chrome-extension://test/intent/blocked.html']],url);
  }
});
test('Story Engine protection covers pending and same-document navigation',async()=>{
  for(const event of ['onBeforeNavigate','onHistoryStateUpdated','onReferenceFragmentUpdated']){
    assert.deepEqual(await navigate('https://storyengine.live/chat#test',{event}),[[21,'about:blank']],event);
  }
});
test('Story Engine protection only applies to a current top-level target with protection enabled',async()=>{
  const target='https://storyengine.live/';
  for(const url of ['https://notstoryengine.live','https://storyengine.live.example.org','https://storyengine.live@safe.test/','https://safe.test/storyengine.live','https://safe.test/?q=storyengine.live','ftp://storyengine.live','https://web.telegram.org/k/']){
    assert.deepEqual(await navigate(url),[],url);
  }
  for(const options of [{enabled:false},{frameId:12},{pendingUrl:'https://example.org/'}]){
    assert.deepEqual(await navigate(target,options),[]);
  }
  assert.deepEqual(await navigate('https://www.google.com/search?q=Story+Engine'),[[21,'about:blank']]);
});
test('extension reload also protects an existing Story Engine tab',async()=>{
  assert.deepEqual(await navigate('https://storyengine.live/chat',{event:'reload'}),[[21,'about:blank']]);
  assert.deepEqual(await navigate('https://storyengine.live/chat',{event:'reload',enabled:false}),[]);
});
test('X and Twitter are blocked by hostname alone in ordinary and private tabs',async()=>{
  for(const url of ['https://x.com/','https://x.com/home','http://mobile.X.com:8080/i/status/1',
    'https://twitter.com/','https://www.twitter.com./name/status/42','https://x.com./explore']){
    assert.deepEqual(await navigate(url),[[21,'about:blank']],url);
    assert.deepEqual(await navigate(url,{incognito:false}),[[21,'chrome-extension://test/intent/blocked.html']],url);
  }
});
test('X and Twitter are also stopped on reload, direct links and internal navigation',async()=>{
  for(const url of ['https://x.com/home','https://mobile.twitter.com/','https://www.x.com./']){
    for(const event of ['reload','onBeforeNavigate','onHistoryStateUpdated','onReferenceFragmentUpdated']){
      assert.deepEqual(await navigate(url,{event}),[[21,'about:blank']],url+' '+event);
    }
  }
});
test('X rule spares lookalikes, disabled protection, other tabs and subframes',async()=>{
  for(const url of ['https://roblox.com/','https://www.roblox.com/games/1','https://example.org/x.com',
    'https://x.com.example.org/','https://x.com@safe.test/','https://nottwitter.com/','https://example.org/?next=twitter.com']){
    assert.deepEqual(await navigate(url),[],url);
  }
  for(const opts of [{enabled:false},{event:'reload',enabled:false},{frameId:1},{pendingUrl:'https://example.org/'}]){
    assert.deepEqual(await navigate('https://x.com/home',opts),[]);
  }
});
