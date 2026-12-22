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
