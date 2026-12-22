import { readFileSync } from 'node:fs';
import { runInNewContext } from 'node:vm';
import test from 'node:test';
import assert from 'node:assert/strict';
import '../extension/src/roblox.js';

const { route, accept, bridge } = globalThis.TabGuardRoblox;
const enabled = { version: 1, enabled: true, places: ['123'], bindings: {123:'45'} };
const url = 'https://www.roblox.com';

test('only exact game IDs, localized routes and catalogs', () => {
  for (const path of ['/charts', '/games', '/ru/discover', '/fr-fr/games/1234/title',
    '/games/%39%39', '/games/start?placeId=12', '/games/start?placeId=123&placeId=1',
    '/search/experiences?keyword=test', '/games/123x', '/games/12']) {
    assert.equal(route(url + path, enabled), 'block', path);
    assert.equal(route(url + path), 'pass');
  }
  for (const path of ['/home','/games/123','/de/games/123/Title','/games/start?placeId=123','/login','/catalog','/users/123/profile'])
    assert.equal(route(url + path, enabled), 'filter', path);
  for (const host of ['create.roblox.com','www.roblox.com.example','assetdelivery.roblox.com'])
    assert.equal(route('https://' + host + '/games/124', enabled), 'pass');
  assert.equal(route('https://m.roblox.com/games/1234', enabled),'block');
});

test('only valid snapshots replace offline cache, explicit disable restores browsing', () => {
  for (const bad of [null, {}, {...enabled, version: 0}, {...enabled, places: ['*']}, {...enabled, enabled: 'no'}])
    assert.equal(accept(enabled,bad),enabled);
  assert.equal(accept(null,{...enabled,places:[],bindings:{}}),null);
  const disabled={...enabled,enabled:false};
  assert.equal(accept(enabled,disabled),disabled);
  assert.equal(accept(disabled,{...enabled,places:[],bindings:{}})?.enabled,true);
  assert.equal(route(url+'/charts',disabled),'pass');
});

test('reconnect keeps cached rules until native host sends fresh state', async () => {
  let receive, disconnect, stored;
  const api={runtime:{connectNative:()=>({onMessage:{addListener:f=>receive=f},onDisconnect:{addListener:f=>disconnect=f}})},
    storage:{local:{get:async()=>({robloxPolicy:enabled}),set:value=>{stored=value;}}}};
  const read=bridge(api);
  assert.deepEqual(await read(),enabled);
  disconnect();
  assert.deepEqual(await read(),enabled);
  receive({...enabled,enabled:false});
  assert.equal(stored.robloxPolicy.enabled,false);
  assert.equal((await read()).enabled,false);
});
test('a restored Roblox tab refreshes rules and rejects a late stale reply', async () => {
  const location = { href: url + '/games/999' };
  const events = {};
  const requests = [];
  let changed, blocked;
  const mockNode = () => ({
    append(node) { node.isConnected = true; },
    remove() { this.isConnected = false; },
    attachShadow() { return {querySelector: () => ({replaceChildren(){}, append(){}})}; },
    toggleAttribute(key, value) { if (key === 'data-tg-stop') blocked = value; },
  });
  const sandbox = {
    TabGuardRoblox: globalThis.TabGuardRoblox,
    location,
    document: {documentElement: mockNode(), createElement: mockNode, querySelectorAll: () => []},
    chrome: {
      storage: {onChanged: {addListener: fn => { changed = fn; }}},
      runtime: {sendMessage: () => new Promise(resolve => requests.push(resolve))},
    },
    MutationObserver: class {observe(){}},
    addEventListener(name,fn) { events[name]=fn; },
    setInterval() {},
  };
  runInNewContext(readFileSync(new URL('../extension/content/roblox.js',import.meta.url),'utf8'),sandbox);
  const disabled = {...enabled, enabled: false};
  const reply = async value => {
    requests.shift()(value);
    await new Promise(resolve => setImmediate(resolve));
  };
  await reply(disabled);
  assert.equal(blocked,false);
  events.pageshow();
  await reply(enabled);
  assert.equal(blocked,true);
  events.pageshow();
  changed({robloxPolicy:{newValue:enabled}},'local');
  await reply(disabled);
  assert.equal(blocked,true);
  location.href = url + '/games/123';
  events.popstate();
  assert.equal(blocked,false);
  location.href = url + '/charts';
  events.popstate();
  assert.equal(blocked,true);
  changed({robloxPolicy:{newValue:disabled}},'local');
  assert.equal(blocked,false);
});
