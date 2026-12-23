export const active = cats => cats.some(c => c.id==='porn' && c.enabled);
export function searchPage(href) {
  try {
    const u=new URL(href);
    if (!/^https?:$/.test(u.protocol) || !/^(?:(?:www|m|search|html|lite|images|video)\.)?(?:google\.(?:com|ru|de|kz|by|co\.uk|com\.tr)|yandex\.(?:ru|com|by|kz|uz)|ya\.ru|bing\.com|duckduckgo\.com|brave\.com|yahoo\.com|ecosia\.org)$/i.test(u.hostname)) return false;
    if (!/^\/(?:(?:search|websearch|images|videos?|find|results|html|lite)(?:\/.*)?)?$/.test(u.pathname)) return false;
    return !!(u.search || u.hash);
  }catch{return false;}
}
export function query(href) {
  if(!searchPage(href))return '';
  try {
    const u=new URL(href);
    for (const params of [u.searchParams,new URLSearchParams(u.hash.slice(1))]) {
      const keys=u.hostname.endsWith('yahoo.com')?['p','q']:
        /(?:^|\.)(?:yandex\.|ya\.ru)/.test(u.hostname)?['text','q','query']:['q','query','search','search_query','term','words','keyword'];
      for(const wanted of keys) for(const [key,q] of params) if(key.toLowerCase()===wanted&&q.trim()) {
        let s=q.slice(0,2048);
        try {if(/%[0-9a-f]{2}/i.test(s)) s=decodeURIComponent(s);}catch{}
        return s.split(/(?:tg:\/\/|(?:t\.me|telegram\.me)\/)[^\s]*[?#]/i)[0].trim();
      }
    }
  } catch {}
  return '';
}
export function telegram(href) {
  try {return /^(?:www\.)?(?:t\.me|telegram\.me|telegram\.dog|web[a-z]?\.telegram\.org)$/.test(new URL(href).hostname);} catch {return false;}
}
export function channelPath(href) {
  try {
    const u=new URL(href);
    if(!telegram(href)||!/^https?:$/.test(u.protocol)||u.hostname.endsWith('.org')||u.hash||[...u.searchParams].some(([k,v])=>!/^(single|embed|mode|t)$/.test(k)||!/^\d{0,8}$/.test(v)))return '';
    const name=/^\/(?:s\/)?([a-z][a-z0-9_]{3,31})(?:\/\d+)?\/?$/i.exec(u.pathname)?.[1];
    return !name||/^(?:share|joinchat|proxy|socks|contact|login|boost|invoice|addstickers|addemoji|confirmphone|addlist|setlanguage|iv|giftcode|settings|.*bot)$/i.test(name)?'':name;
  } catch {return '';}
}
export function channelPreview(label,read) {
  return /^\d[\d,. \u00a0\u202f]*(?:[kmbкм]|тыс\.?|млн)?\s+(?:subscribers?|подписчик(?:а|ов)?)$/iu.test(label.trim())?read():[];
}
export function quick(text) {
  const s=text.normalize('NFKC').toLowerCase().replace(/[\p{Cf}\p{Mn}]/gu,'').replaceAll('ё','е');
  if(/^(?:как (?:высушить|помыть|искупать) )?(?:мокрая |мокрую )?(?:кошка|кошку|котенка|котенок|киска|киску)(?: после (?:дождя|купания|ванны))?[.!?]?$/u.test(s))return false;
  if(/^(?:секс|xxx|porn)$/u.test(s.trim()))return true;
  // Only allow spaced spellings from a word boundary. "ткани мебели" spans two unrelated words.
  const words=s.replace(/[^\p{L}\p{N}]+/gu,' ');
  if(/[аa][нn][иi][мm][еэe3]|アニメ|(?:^| )(?:[аa] ?[нn] ?[иi] ?[мm] ?[еэe3]|(?:хент|hent)(?: |$))/u.test(words))return true;
  const t=s.replace(/[^\p{L}\p{N}]/gu,'');
  const bad=/(?:мокрая|мокрую|влажная|влажную|тян(?:ка|ки|очка)?)(?:киск[аиу]|кисочк|пис(?:ечк|ьк|к)|эро)|(?:хент(?:ай)?|эро|hent|ero)(?:манг|тгк|mang|tgk)|порно|pornhub|хентай|hentai|nsfw|storyengine|сториэнджин/u;
  if(bad.test(t)||bad.test(t.replace(/[abcehkmoptxy03]/g,c=>'авсенкмортхуоз'['abcehkmoptxy03'.indexOf(c)])))return true;
  if(!s || /^[\p{L}\p{N}]{1,5}$/u.test(s))return false;
  return null;
}
export async function review(lines,{enabled,valid,classify}) {
  if(!enabled || !valid()) return false;
  const verdicts=lines.map(quick);
  if(verdicts.includes(true)) return valid();
  const pending=lines.filter((_,i)=>verdicts[i]===null);
  if(!pending.length)return false;
  try {return !!(await classify(pending)) && valid();}catch{return false;}
}
