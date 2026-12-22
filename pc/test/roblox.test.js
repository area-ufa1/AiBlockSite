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
