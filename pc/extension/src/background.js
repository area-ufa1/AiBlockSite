// Service worker: watches navigations and titles, sends matching tabs to ChatGPT.
import { decide } from './core/decide.js';
import { isAllowlisted } from './core/matcher.js';
import { safeSearchUrl } from './core/safesearch.js';
import { BlockCooldown } from './core/cooldown.js';
import { createStore } from './store.js';
import { createBundledLoader } from './bundled.js';
import { chatgptHandoffUrl } from './core/prompt.js';
import { createKanbanStorage } from './kanban/storage.js';
import { fetchKanbanContext, createKanbanFocusSession } from './kanban/client.js';
import { kanbanContextForPrompt } from './kanban/context.js';
import { createHandoffStore } from './handoff.js';

import './roblox.js'; // RobloxGuard
const {site, route, bridge} = globalThis.TabGuardRoblox; // RobloxGuard
const robloxRules = bridge(chrome); // RobloxGuard
const store = createStore(chrome.storage.local);
const bundled = createBundledLoader((name) =>
  fetch(chrome.runtime.getURL(`blocklists/${name}.txt`)).then((r) => {
    if (r.status === 404) return ''; // category without such a list: cache the empty result
    if (!r.ok) throw new Error(`blocklist ${name}: ${r.status}`);
    return r.text();
  }));
const cooldown = new BlockCooldown();
const kanbanStorage = createKanbanStorage(chrome.storage.local);
const handoffs = createHandoffStore(chrome.storage.session);
const checksInFlight = new Set();

function isChatGptSender(sender) {
  return /^https:\/\/(?:chatgpt\.com|chat\.openai\.com)\//i.test(sender.url || sender.tab?.url || '');
}

function bundledNames(categories) {
  return [...new Set(categories.filter((c) => c.enabled && c.bundledList).map((c) => c.bundledList))];
}

/** Built-in domain sets per bundled list (`blocklists/<name>.txt`). */
async function bundledFor(categories) {
  const names = bundledNames(categories);
  return new Map(await Promise.all(names.map(async (n) => [n, await bundled.get(n)])));
}

/** Built-in keywords per bundled list (`blocklists/<name>-keywords.txt`). */
async function bundledKeywordsFor(categories) {
  const names = bundledNames(categories);
  return new Map(await Promise.all(names.map(async (n) => [n, [...(await bundled.get(`${n}-keywords`))]])));
}

/** `genre`: the YouTube video category reported by the content script, when there is one. */
async function check(tabId, url, title, genre = null) {
  if (checksInFlight.has(tabId)) return;
  checksInFlight.add(tabId);
  try {
    if (!url || !/^https?:/i.test(url)) return;
    if (site(url) && route(url,await robloxRules()) === 'block') return; // RobloxGuard
    const { categories } = await store.getState();
    const bundledDomains = await bundledFor(categories);
    const bundledKeywords = await bundledKeywordsFor(categories);
    let verdict = decide({ url, title, genre }, categories, bundledDomains, bundledKeywords);
    if (!verdict) {
      const safe = safeSearchUrl(url);
      if (safe) await chrome.tabs.update(tabId, { url: safe });
      return;
    }
    if (!cooldown.shouldBlock(tabId, url)) {
      // Blocked a moment ago. If the tab is already heading to ChatGPT this is the second trigger
      // of one visit; otherwise the user came straight back (Back, same link) — send it again, uncounted.
      const tab = await chrome.tabs.get(tabId);
      if (!isAllowlisted(tab.pendingUrl || tab.url)) {
        const handoff = await prepareHandoff(verdict.prompt, { tabId, sourceUrl: url, title });
        await chrome.tabs.update(tabId, { url: handoff.url });
      }
      return;
    }
    const focusContext = await loadKanbanContext();
    verdict = decide({ url, title, genre }, categories, bundledDomains, bundledKeywords, {
      kanbanContext: kanbanContextForPrompt(focusContext),
    });
    const handoff = await prepareHandoff(verdict.prompt, { tabId, sourceUrl: url, title, context: focusContext });
    verdict = { ...verdict, redirectUrl: handoff.url };
    try {
      await chrome.tabs.update(tabId, { url: verdict.redirectUrl });
      ensureRedirected(tabId, verdict.redirectUrl);
    } catch (e) {
      cooldown.forget(tabId, url); // let the title check retry
      throw e;
    }
    await Promise.allSettled([copyToClipboard(verdict.prompt), store.incrementStat(verdict.categoryId)]);
  } catch (e) {
    console.error('Страж вкладок:', e);
  } finally {
    checksInFlight.delete(tabId);
  }
}

async function prepareHandoff(prompt, metadata) {
  try {
    const record = await handoffs.create(prompt, metadata);
    return { url: chatgptHandoffUrl(record.nonce), nonce: record.nonce };
  } catch {
    // Clipboard remains the fallback when session storage is unavailable.
    return { url: 'https://chatgpt.com/', nonce: null };
  }
}

async function loadKanbanContext() {
  try {
    const settings = await kanbanStorage.get();
    if (!settings.enabled) return null;
    return await fetchKanbanContext(settings);
  } catch {
    // A blocked page must still be redirected if Kanban is offline or misconfigured.
    return null;
  }
}

/**
 * Chrome occasionally drops a redirect issued while the original navigation is still starting
 * (the tab ends up blank). Check once shortly after and redirect again if the tab is not on ChatGPT.
 */
function ensureRedirected(tabId, redirectUrl) {
  setTimeout(async () => {
    try {
      const tab = await chrome.tabs.get(tabId);
      if (!isAllowlisted(tab.pendingUrl || tab.url)) await chrome.tabs.update(tabId, { url: redirectUrl });
    } catch {
      // Tab closed meanwhile.
    }
  }, 1500);
}

async function copyToClipboard(text) {
  if (!(await chrome.offscreen.hasDocument())) {
    await chrome.offscreen.createDocument({
      url: 'src/offscreen.html',
      reasons: ['CLIPBOARD'],
      justification: 'Copy the supportive prompt so it can be pasted into ChatGPT',
    });
  }
  await chrome.runtime.sendMessage({ target: 'offscreen', type: 'copy', text });
}

chrome.webNavigation.onBeforeNavigate.addListener((d) => {
  if (d.frameId === 0) check(d.tabId, d.url, null);
});

// Title changes, but also URL changes and finished loads: going Back restores the old title
// without a title event, and single-page sites change the URL without a new navigation.
chrome.tabs.onUpdated.addListener((tabId, changeInfo, tab) => {
  if (changeInfo.title || changeInfo.url || changeInfo.status === 'complete') check(tabId, tab.url, tab.title ?? null);
});

// The YouTube content script reports the category of the video the tab is showing.
chrome.runtime.onMessage.addListener((message, sender, sendResponse) => {
  if (message?.type === 'roblox-policy' && site(sender.url)) { // RobloxGuard
    robloxRules().then(sendResponse,()=>sendResponse(null)); // RobloxGuard
    return true; // RobloxGuard
  } // RobloxGuard
  if (message?.type === 'youtube-genre' && sender.tab?.id !== undefined) {
    check(sender.tab.id, sender.tab.url, sender.tab.title ?? null, String(message.genre));
    return false;
  }
  if (message?.type === 'tabguard-get-handoff' && sender.tab?.id !== undefined && isChatGptSender(sender)) {
    (async () => {
      const record = await handoffs.claim(message.nonce, sender.tab.id);
      if (!record) {
        sendResponse({ ok: false });
        return;
      }
      await handoffs.update(message.nonce, { status: 'opened' });
      sendResponse({ ok: true, prompt: record.prompt, sourceUrl: record.sourceUrl, title: record.title, context: record.context });
    })().catch(() => sendResponse({ ok: false }));
    return true;
  }
  if (message?.type === 'tabguard-handoff-status' && sender.tab?.id !== undefined && isChatGptSender(sender)) {
    const allowed = new Set(['opened', 'filled', 'sent', 'fallback', 'failed']);
    if (allowed.has(message.status)) {
      const cleanup = ['sent', 'fallback', 'failed'].includes(message.status)
        ? handoffs.remove(message.nonce)
        : handoffs.update(message.nonce, { status: message.status });
      cleanup.catch(() => {});
    }
    return false;
  }
  if (message?.type === 'tabguard-create-card' && sender.tab?.id !== undefined && isChatGptSender(sender)) {
    (async () => {
      const settings = await kanbanStorage.get();
      if (!settings.enabled) throw new Error('Kanban integration is disabled');
      const result = await createKanbanFocusSession(settings, {
        title: message.action?.title,
        description: message.action?.description,
        clientRequestId: message.action?.clientRequestId,
        sourceUrl: message.sourceUrl,
      });
      sendResponse({ ok: true, cardId: result.card_id ?? result.cardId ?? null });
    })().catch((error) => sendResponse({ ok: false, error: error.message }));
    return true;
  }
  return false;
});

chrome.action.onClicked.addListener(() => chrome.runtime.openOptionsPage());

// New install, or an update from a version without protection: show the setup wizard.
chrome.runtime.onInstalled.addListener(async () => {
  await store.getState();
  if ((await store.getLock()).mode === null) chrome.tabs.create({ url: chrome.runtime.getURL('options/setup.html') });
});
