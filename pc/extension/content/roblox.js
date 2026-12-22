(() => {
  const { route } = globalThis.TabGuardRoblox;
  const style = document.createElement('style');
  style.textContent = `
    html[data-tg-stop] > body { display:none!important }
    [data-tg-link],.game-cards,.game-carousel,.game-grid-container,.game-recommendations,
    #game-recommendations-container,#game-recommendations,.recommended-games,
    #games-carousel-page,.home-game-container,.game-card-container:has([data-tg-link]),
    .game-card:has([data-tg-link]),li:has(> [data-tg-link]) { display:none!important }
  `;
  const panel = document.createElement('aside');
  panel.id = 'tabguard-roblox';
  const shadow = panel.attachShadow({mode:'closed'});
  shadow.innerHTML = `<style>
    :host{all:initial;position:fixed;inset:0;z-index:2147483647;background:#102333;color:#f3f8fc;
      display:grid;place-items:center;font:17px/1.5 system-ui,sans-serif}
    main{max-width:34rem;padding:32px} small{color:#99e6d7} h1{font-size:30px;line-height:1.2}
    a{color:#9deddb;display:inline-block;margin:8px 20px 0 0}
  </style><main lang="ru"><small>Страж вкладок · Roblox</small>
    <h1>Режим разработчика</h1>
    <p>Каталог и игры вне списка закрыты. Если это другое место вашего проекта, начните со стартового места.</p>
    <nav></nav><a href="https://create.roblox.com/dashboard/creations">Creator Dashboard</a>
  </main>`;
  let rules, lastUrl, scheduled = false;
  function filterLinks() {
    scheduled = false;
    if (!rules?.enabled || !document.documentElement) return;
    for (const a of document.querySelectorAll('a[href],a[data-tg-link]')) {
      const hide = route(a.href, rules) === 'block';
      if (a.hasAttribute('data-tg-link') !== hide) a.toggleAttribute('data-tg-link',hide);
    }
  }
  function refresh() {
    const root = document.documentElement;
    if (!root) return;
    lastUrl = location.href;
    const mode = route(lastUrl,rules);
    root.toggleAttribute('data-tg-stop',mode === 'block');
    if (mode === 'pass') {
      style.remove(); panel.remove();
      for (const a of document.querySelectorAll('[data-tg-link]')) a.removeAttribute('data-tg-link');
      return;
    }
    if (!style.isConnected) root.append(style);
    if (mode === 'block') {
      const nav = shadow.querySelector('nav');
      nav.replaceChildren();
      for (const place of rules.places) {
        const a = document.createElement('a');
        a.href = 'https://www.roblox.com/games/' + place;
        a.textContent = rules.places.length === 1 ? 'Открыть свою игру' : 'Место ' + place;
        nav.append(a);
      }
      if (!panel.isConnected) root.append(panel);
    } else panel.remove();
    filterLinks();
  }
  const observer = new MutationObserver(() => {
    if (location.href !== lastUrl || (rules?.enabled && !style.isConnected)) refresh();
    if (rules?.enabled && !scheduled) {
      scheduled = true;
      requestAnimationFrame(filterLinks);
    }
  });
  observer.observe(document,{childList:true,subtree:true,attributes:true,attributeFilter:['href']});
  let generation = 0;
  function apply(next) {
    generation++;
    if (JSON.stringify(next) !== JSON.stringify(rules)) { rules = next; refresh(); }
  }
  chrome.storage.onChanged.addListener((changes,area) => {
    if (area === 'local' && changes.robloxPolicy?.newValue) apply(changes.robloxPolicy.newValue);
  });
  function sync() {
    const before = generation;
    chrome.runtime.sendMessage({type:'roblox-policy'}).then(reply => {
      if (reply && before === generation) apply(reply);
    }).catch(()=>{});
  }
  addEventListener('pageshow',sync);
  addEventListener('popstate',refresh);
  setInterval(() => { if (location.href !== lastUrl) refresh(); },300);
  setInterval(() => { if (!document.hidden) sync(); },30000);
  sync();
})();
