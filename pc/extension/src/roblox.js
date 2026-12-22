// Shared by the worker and the isolated content script.
(() => {
  const id = value => typeof value === 'string' && /^[1-9][0-9]{0,18}$/.test(value);
  const site = href => {
    try {
      const url = new URL(href);
      return /^https?:$/.test(url.protocol) && /^(?:www\.|m\.)?roblox\.com\.?$/i.test(url.hostname);
    } catch { return false; }
  };
  function route(href, rules) {
    if (!rules?.enabled || !site(href)) return 'pass';
    const url = new URL(href);
    let path = url.pathname;
    try { path = decodeURIComponent(path); } catch { /* malformed IDs remain denied */ }
    const parts = path.toLowerCase().split('/').filter(Boolean);
    if (/^[a-z]{2}(?:-[a-z]{2,4})?$/.test(parts[0])) parts.shift();
    const [section, key] = parts;
    if (['discover','charts','games-list','experiences'].includes(section) ||
        (section === 'search' && ['games','experiences'].includes(key))) return 'block';
    if (section === 'games' || section === 'games.aspx' || section === 'game') {
      const candidates = [...url.searchParams].filter(([k]) => k.toLowerCase() === 'placeid');
      const place = key === 'start' && candidates.length === 1 ? candidates[0][1] : key;
      return rules.places.includes(place) ? 'filter' : 'block';
    }
    return 'filter';
  }

  function accept(old, next) {
    if (next?.version !== 1 || typeof next.enabled !== 'boolean' ||
        !Array.isArray(next.places) || !next.bindings || typeof next.bindings !== 'object' ||
        next.places.length !== Object.keys(next.bindings).length ||
        !next.places.every(place => id(place) && id(next.bindings[place])) ||
        (!old && next.enabled && !next.places.length && next.emptyConfirmed !== true)) return old;
    return next;
  }

  function bridge(api) {
    let port, loading, policy, retry = 0;
    return async () => {
      loading ??= api.storage.local.get('robloxPolicy').then(({robloxPolicy}) => {
        policy = accept({enabled:true},robloxPolicy) === robloxPolicy ? robloxPolicy : null;
      });
      await loading;
      if (!port && Date.now() >= retry) {
        try {
          port = api.runtime.connectNative('com.tabguard.roblox');
          port.onMessage.addListener(message => {
            const updated = accept(policy,message);
            if (updated !== policy) {
              policy = updated;
              api.storage.local.set({robloxPolicy:policy});
            }
          });
          port.onDisconnect.addListener(() => {
            if (api.runtime.lastError) retry = Date.now() + 30000;
            port = null;
          });
        } catch { retry = Date.now() + 30000; }
      }
      return policy;
    };
  }
  globalThis.TabGuardRoblox = { site, route, bridge, accept };
})();
