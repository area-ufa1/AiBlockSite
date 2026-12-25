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
      query:async({url:patterns})=>patterns.includes('*://*.storyengine.live/*')?[{id:21,url}]:[],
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
