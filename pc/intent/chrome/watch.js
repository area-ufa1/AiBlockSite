// Isolated world. No forms, chat lists, conversations or message drafts.
(async () => {
  const u=new URL(location.href);
  const tg=/^(?:www\.)?(t\.me|telegram\.me|telegram\.dog)$/.test(u.hostname);
  if(tg && !channelPath(location.href))return;
  if(!tg && !/^(?:\/|\/(?:search|websearch|images|videos?|find|results|html|lite)(?:\/.*)?)$/.test(u.pathname))return;
  const google=/(^|\.)google\./.test(u.hostname);
  if(!tg && !google && !u.search && !u.hash)return;
  let enabled=false;
  let waiting=false, stamp=0;
  const style=document.createElement('style');
  style.textContent='html{visibility:hidden!important}';
  function hold() {
    waiting=true;
    if(document.documentElement&&!style.isConnected)document.documentElement.append(style);
  }
  function release() {waiting=false;style.remove();}
  function stopPage(){
    ++stamp;
    hold();
    location.replace('about:blank');
  }
  function unsafeSearch(){
    if(tg || !enabled)return false;
    const term=query(location.href);
    return isNudSearch(term) || quick(term)===true;
  }
  function telegramResult(link){
    try{
      let dest=new URL(link.href);
      if(dest.origin===u.origin && dest.pathname==='/url'){
        dest=new URL(dest.searchParams.get('url')||dest.searchParams.get('q'));
      }
      return dest.protocol==='tg:' || (/^https?:$/.test(dest.protocol) &&
        /^(?:www\.)?(?:t\.me|telegram\.me|telegram\.dog)$/i.test(dest.hostname));
    }catch{return false;}
  }
  function guard(e) {
    // A same-document search can change between the worker check and the click.
    if(google && enabled && ['click','auxclick','contextmenu'].includes(e.type)){
      const link=e.target?.closest?.('a[href]');
      if(link && searchPage(location.href)){
        const telegram=telegramResult(link);
        // Only the public result heading, never the destination payload or editor.
        const heading=telegram && !link.isContentEditable?(link.querySelector('h3')?.textContent || link.innerText):'';
        if(unsafeSearch() || (heading && quick(heading.slice(0,512))===true)){
          e.preventDefault();e.stopImmediatePropagation();stopPage();return;
        }
      }
    }
    if(waiting){e.preventDefault();e.stopImmediatePropagation();}
  }
  for(const kind of ['click','auxclick','contextmenu','submit','keydown','pointerdown'])addEventListener(kind,guard,true);
  if(!tg && u.search)hold();
  const update=cats=>{enabled=!!cats?.some(c=>c.id==='porn'&&c.enabled);};
  try{update((await chrome.storage.local.get('categories')).categories);}
  catch{release();return;}
  if(!enabled){release();return;}
  chrome.storage.onChanged?.addListener((changes,area)=>{
    if(area==='local' && changes.categories)update(changes.categories.newValue);
  });
  function subscribers() {
    const info=document.querySelector('.tgme_channel_info_counter');
    const count=info?.querySelector('.counter_value')?.textContent?.trim();
    const label=(count?count+' '+(info.querySelector('.counter_type')?.textContent||''):document.querySelector('.tgme_page_extra')?.textContent||'').trim();
    return /^\d[\d,. \u00a0\u202f]*(?:[kmbкм]|тыс\.?|млн)?\s+(?:subscribers?|подписчик(?:а|ов)?)$/iu.test(label)?label:'';
  }
  async function check() {
    if(!enabled){release();return;}
    if(!tg && !searchPage(location.href)){release();return;}
    if(chrome.extension?.inIncognitoContext && unsafeSearch()){stopPage();return;}
    const seq=++stamp;
    const current=location.href;
    const message={type:'intent-guard'};
    if(tg) {
      // Only fixed subscriber counters. Never read profile text until a broadcast is established.
      message.label=subscribers();
      if(!message.label){release();return;}
      const heading=document.querySelector('.tgme_page_title,.tgme_channel_info_header_title');
      message.telegramTitle=previewText((heading?.textContent||'').slice(0,512)).slice(0,512);
      const post=/^\/(?:s\/)?([a-z0-9_]+\/\d+)\/?$/i.exec(u.pathname)?.[1];
      const selected=post?[...document.querySelectorAll('.tgme_widget_message[data-post="'+post+'" i] .tgme_widget_message_text')]:[];
      message.lines=[...new Set([...selected,...document.querySelectorAll('.tgme_page_description,.tgme_channel_info_description,.tgme_widget_message_text')])]
        .filter(e=>!e.closest('.tgme_widget_message_reply,.tgme_widget_message_forwarded_from')).slice(0,5)
        .map(e=>previewText(e.textContent.slice(0,1000)).slice(0,1000)).filter(Boolean);
      if(chrome.extension?.inIncognitoContext && (markedTitle(message.telegramTitle) ||
          [message.telegramTitle,...message.lines].some(line=>quick(line)===true))){stopPage();return;}
    }
    hold();
    function unavailable(){
      if(seq!==stamp)return;
      if(!tg && enabled && current===location.href && isNudSearch(query(current)))stopPage();
      else release();
    }
    const timer=setTimeout(unavailable,6500);
    try{
      const answer=await chrome.runtime.sendMessage(message);
      if(seq!==stamp)return;
      if(!answer)unavailable();
      else if(!answer.block || location.href!==current)release();
      else if(chrome.extension?.inIncognitoContext)stopPage();
    }catch{unavailable();}
    finally{if(!waiting)clearTimeout(timer);}
  }
  if(tg && document.readyState==='loading'){
    // Only a confirmed broadcast gets a hold. Block subsequent auto-open scripts on
    // landing pages. The normal tg:// anchor remains usable after a safe verdict.
    const observer=new MutationObserver(()=>{
      if(!subscribers())return;
      observer.disconnect();
      hold();
      if(document.head && !u.pathname.startsWith('/s/')){
        const policy=document.createElement('meta');
        policy.httpEquiv='Content-Security-Policy';
        policy.content="script-src 'none'; frame-src 'none'";
        document.head.append(policy);
      }
    });
    observer.observe(document,{childList:true,subtree:true});
    document.addEventListener('DOMContentLoaded',()=>{observer.disconnect();check();},{once:true});
    setTimeout(()=>{observer.disconnect();if(!stamp)release();},4500);
  } else check();
  if(google){
    const recheck=()=>{
      if(!enabled)return;
      if(chrome.extension?.inIncognitoContext){if(unsafeSearch())stopPage();}
      else if(isNudSearch(query(location.href)))check();
    };
    addEventListener('hashchange',recheck);
    globalThis.navigation?.addEventListener('currententrychange',recheck);
  }
  addEventListener('pageshow',e=>{if(e.persisted)check();});
})();
