// Isolated world. No forms, chat lists, conversations or message drafts.
(async () => {
  const u=new URL(location.href);
  const tg=/^(?:www\.)?(t\.me|telegram\.me|telegram\.dog)$/.test(u.hostname);
  if(tg && ([...u.searchParams].some(([k,v])=>!/^(single|embed|mode|t)$/.test(k)||!/^\d{0,8}$/.test(v))||u.hash||!/^\/(?:s\/)?[a-z][a-z0-9_]{3,31}(?:\/\d+)?\/?$/i.test(u.pathname)))return;
  if(!tg && !/^(?:\/|\/(?:search|websearch|images|videos?|find|results|html|lite)(?:\/.*)?)$/.test(u.pathname))return;
  if(!tg && !u.search && !u.hash)return;
  if(tg){
    const {categories}=await chrome.storage.local.get('categories');
    if(!categories?.some(c=>c.id==='porn'&&c.enabled))return;
  }
  let waiting=false, stamp=0;
  const style=document.createElement('style');
  style.textContent='html{visibility:hidden!important}';
  function hold() {
    waiting=true;
    if(document.documentElement&&!style.isConnected)document.documentElement.append(style);
  }
  function release() {waiting=false;style.remove();}
  function guard(e) {if(waiting){e.preventDefault();e.stopImmediatePropagation();}}
  for(const kind of ['click','auxclick','submit','keydown','pointerdown'])addEventListener(kind,guard,true);
  function subscribers() {
    const info=document.querySelector('.tgme_channel_info_counter');
    const count=info?.querySelector('.counter_value')?.textContent?.trim();
    const label=(count?count+' '+(info.querySelector('.counter_type')?.textContent||''):document.querySelector('.tgme_page_extra')?.textContent||'').trim();
    return /^\d[\d,. \u00a0\u202f]*(?:[kmbкм]|тыс\.?|млн)?\s+(?:subscribers?|подписчик(?:а|ов)?)$/iu.test(label)?label:'';
  }
  async function check() {
    const seq=++stamp;
    const message={type:'intent-guard'};
    if(tg) {
      // Only fixed subscriber counters. Never read profile text until a broadcast is established.
      message.label=subscribers();
      if(!message.label){release();return;}
      const post=/^\/(?:s\/)?([a-z0-9_]+\/\d+)\/?$/i.exec(u.pathname)?.[1];
      const selected=post?[...document.querySelectorAll('.tgme_widget_message[data-post="'+post+'" i] .tgme_widget_message_text')]:[];
      message.lines=[...new Set([...selected,...document.querySelectorAll('.tgme_page_title,.tgme_page_description,.tgme_channel_info_header_title,.tgme_channel_info_description,.tgme_widget_message_text')])]
        .filter(e=>!e.closest('.tgme_widget_message_reply,.tgme_widget_message_forwarded_from')).slice(0,5)
        .map(e=>e.textContent.trim().slice(0,1000)).filter(Boolean);
    }
    hold();
    const timer=setTimeout(()=>{if(seq===stamp)release();},6500);
    try{
      const answer=await chrome.runtime.sendMessage(message);
      if(seq===stamp && !answer?.block)release();
    }catch{if(seq===stamp)release();}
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
  addEventListener('pageshow',e=>{if(e.persisted)check();});
})();
