// Isolated world. No forms, chat lists, conversations or message drafts.
(() => {
  const u=new URL(location.href);
  const tg=/^(?:www\.)?(t\.me|telegram\.me|telegram\.dog)$/.test(u.hostname);
  if(tg && (u.search||u.hash||!/^\/(?:s\/)?[a-z][a-z0-9_]{3,31}(?:\/\d+)?\/?$/i.test(u.pathname)))return;
  if(!tg && !/^(?:\/|\/(?:search|websearch|images|videos?|find|results|html|lite)(?:\/.*)?)$/.test(u.pathname))return;
  if(!tg && !u.search && !u.hash)return;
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
  async function check() {
    const seq=++stamp;
    const message={type:'intent-guard'};
    if(tg) {
      // Only fixed subscriber counters. Never read profile text until a broadcast is established.
      const label=document.querySelector('.tgme_page_extra,.tgme_channel_info_counter .counter_type')?.textContent?.trim()||'';
      const count=document.querySelector('.tgme_channel_info_counter .counter_value')?.textContent?.trim()||'';
      const full=count?count+' '+label:label;
      if(!/^\d[\d,. \u00a0\u202f]*(?:[kmbкм]|тыс\.?|млн)?\s+(?:subscribers?|подписчик(?:а|ов)?)$/iu.test(full)) {release();return;}
      message.label=full;
      message.lines=[...document.querySelectorAll('.tgme_page_title,.tgme_page_description,.tgme_channel_info_header_title,.tgme_channel_info_description,.tgme_widget_message_text')]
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
    hold();document.addEventListener('DOMContentLoaded',check,{once:true});
    setTimeout(()=>{if(!stamp)release();},4500);
  } else check();
  addEventListener('pageshow',e=>{if(e.persisted)check();});
})();
