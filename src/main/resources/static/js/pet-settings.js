// 펫 설정 화면. 펫 앱이 따로 창으로 띄우거나(window.petApp.settings가 있다) 브라우저에서 그냥 연다.
// 화면·소리 설정은 펫과 같은 저장소(localStorage)에 쓰고, 펫 창은 storage 이벤트로 바로 따라온다.
(() => {
  const app = window.petApp || null;
  const bridge = app && app.settings ? app.settings : null; // 앱 설정(로그인할 때 열기 등)은 새 펫 앱에서만
  const store = {
    get: (key) => { try { return localStorage.getItem(key); } catch (e) { return null; } },
    set: (key, value) => { try { if (value === null) localStorage.removeItem(key); else localStorage.setItem(key, value); } catch (e) { /* 이번만 */ } },
  };

  // ───────── 알림 한 줄 ─────────
  const note = document.getElementById('saved-note');
  let noteTimer = null;
  const say = (text, bad = false) => {
    note.textContent = text;
    note.classList.toggle('bad', bad);
    clearTimeout(noteTimer);
    noteTimer = setTimeout(() => { note.textContent = ''; }, 6000);
  };

  // 문집·캐릭터가 바뀌면 펫 창이 새로 그리도록 알린다
  const tellPet = () => store.set('pet-changed', String(Date.now()));

  // ───────── 갈래 ─────────
  const panes = [...document.querySelectorAll('.pane')];
  const links = [...document.querySelectorAll('[data-pane]')];
  const show = (id) => {
    const target = panes.some((pane) => pane.id === id) ? id : 'rooms';
    panes.forEach((pane) => pane.classList.toggle('on', pane.id === target));
    links.forEach((link) => link.setAttribute('aria-current', String(link.dataset.pane === target)));
  };
  links.forEach((link) => link.addEventListener('click', (event) => {
    event.preventDefault();
    show(link.dataset.pane);
    history.replaceState(null, '', `#${link.dataset.pane}`);
  }));
  show(location.hash.slice(1));
  window.addEventListener('hashchange', () => show(location.hash.slice(1)));

  // 펫 창이 있어야 되는 것 / 펫 앱이 있어야 되는 것 / 없을 때 대신 보이는 것
  const inPet = Boolean(app && app.command);
  document.querySelectorAll('[data-needs-pet]').forEach((element) => { element.hidden = !inPet; });
  document.querySelectorAll('[data-no-pet]').forEach((element) => { element.hidden = inPet; });
  document.querySelectorAll('[data-needs-app]').forEach((element) => { element.hidden = !(app && app.relink); });

  // ───────── 서버에 시키기 ─────────
  const post = async (url, body) => {
    let response;
    try {
      response = await fetch(url, { method: 'POST', credentials: 'same-origin', headers: { 'X-Room': '1' }, body });
    } catch (e) {
      throw new Error('서버에 닿지 못했어요. 잠시 뒤 다시 해 주세요.');
    }
    let data = {};
    try { data = await response.json(); } catch (e) { /* 내용 없는 답 */ }
    if (!response.ok) throw new Error(data.message || '하지 못했어요. 잠시 뒤 다시 해 주세요.');
    return data;
  };

  const copy = async (text) => {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch (e) {
      const box = document.createElement('textarea');
      box.value = text;
      box.style.position = 'fixed';
      box.style.opacity = '0';
      document.body.append(box);
      box.select();
      let done = false;
      try { done = document.execCommand('copy'); } catch (error) { done = false; }
      box.remove();
      return done;
    }
  };

  // ───────── 문집 ─────────
  document.addEventListener('click', async (event) => {
    const copier = event.target.closest('[data-copy]');
    if (copier) {
      say(await copy(copier.dataset.copy) ? copier.dataset.done : '복사하지 못했어요.', false);
      return;
    }

    const critter = event.target.closest('.critter');
    if (critter) {
      const place = critter.closest('.place');
      if (critter.getAttribute('aria-checked') === 'true') return;
      const all = [...place.querySelectorAll('.critter')];
      all.forEach((each) => { each.disabled = true; });
      try {
        const body = new URLSearchParams({ critter: critter.dataset.critter });
        const result = await post(`/anthologies/${place.dataset.code}/avatar`, body);
        all.forEach((each) => each.setAttribute('aria-checked', String(each.dataset.critter === result.critter)));
        const face = `/avatars/v4/${result.critter}.svg`;
        place.querySelector('.place-head .face').src = face;
        const mine = place.querySelector('.members li .tag:not(.who)')?.closest('li')?.querySelector('img');
        if (mine) mine.src = face;
        say('캐릭터를 바꿨어요. 모임방과 펫에도 바로 보여요.');
      } catch (error) {
        say(error.message, true);
      } finally {
        all.forEach((each) => { each.disabled = false; });
      }
      return;
    }

    const button = event.target.closest('[data-act]');
    if (!button) return;
    const place = button.closest('.place');
    const title = place?.dataset.title;
    switch (button.dataset.act) {
      case 'create': app.command('create'); break;
      case 'sound': app.command('sound'); break;
      case 'relink': app.relink(); break;
      case 'unpin': {
        if (!window.confirm(`'${title}' 문집을 펫에서 뺄까요?\n문집에서 나가는 건 아니에요. 개인 링크로 다시 연결할 수 있어요.`)) break;
        try {
          await post(`/pet/leave?code=${encodeURIComponent(place.dataset.code)}`);
          if (app && app.forgetLink) app.forgetLink(place.querySelector('[data-copy*="/me/"]').dataset.copy);
          place.remove();
          tellPet();
          say(`'${title}' 문집을 펫에서 뺐어요.`);
        } catch (error) { say(error.message, true); }
        break;
      }
      case 'leave': {
        const sure = window.confirm(`'${title}' 문집에서 나갈까요?\n\n내가 쓴 독후감·답글·모임방에 쓴 말이 모두 지워지고 되돌릴 수 없어요.`);
        if (!sure) break;
        button.disabled = true;
        try {
          await post(`/pet/settings/${place.dataset.code}/leave`);
          if (app && app.forgetLink) app.forgetLink(place.querySelector('[data-copy*="/me/"]').dataset.copy);
          place.remove();
          tellPet();
          say(`'${title}' 문집에서 나갔어요.`);
        } catch (error) { say(error.message, true); button.disabled = false; }
        break;
      }
      case 'remove': {
        const row = button.closest('li');
        const name = row.dataset.name;
        if (!window.confirm(`${name}님을 내보낼까요?\n\n그 사람의 독후감·답글·모임방에 쓴 말이 모두 지워지고 되돌릴 수 없어요.`)) break;
        button.disabled = true;
        try {
          await post(`/pet/settings/${place.dataset.code}/members/${row.dataset.member}/remove`);
          row.remove();
          const left = place.querySelectorAll('.members li').length;
          place.querySelector('.members').closest('details').querySelector('summary').textContent = `참여자 ${left}명`;
          tellPet();
          say(`${name}님을 내보냈어요.`);
        } catch (error) { say(error.message, true); button.disabled = false; }
        break;
      }
      case 'reissue': {
        const row = button.closest('li');
        const name = row.dataset.name;
        if (!window.confirm(`${name}님의 개인 링크를 다시 만들까요?\n지금 쓰는 링크는 막혀요. 새 링크를 직접 전해 주세요.`)) break;
        try {
          const result = await post(`/pet/settings/${place.dataset.code}/members/${row.dataset.member}/reissue`);
          const box = place.querySelector('.reissued');
          box.textContent = `${result.nickname}님의 새 링크: ${result.url}`;
          box.hidden = false;
          say(await copy(result.url) ? '새 링크를 만들어 복사했어요. 그 사람에게 전해 주세요.' : '새 링크를 만들었어요. 아래 주소를 전해 주세요.');
        } catch (error) { say(error.message, true); }
        break;
      }
      default:
    }
  });

  // ───────── 화면·소리 ─────────
  const themeButtons = [...document.querySelectorAll('[data-theme-pick]')];
  const applyTheme = () => {
    const theme = store.get('pet-theme') || 'auto';
    if (theme === 'light' || theme === 'dark') document.documentElement.dataset.theme = theme;
    else delete document.documentElement.dataset.theme;
    themeButtons.forEach((each) => each.setAttribute('aria-checked', String(each.dataset.themePick === theme)));
  };
  themeButtons.forEach((each) => each.addEventListener('click', () => {
    store.set('pet-theme', each.dataset.themePick === 'auto' ? null : each.dataset.themePick);
    applyTheme();
  }));
  applyTheme();

  // 켜짐을 저장하는 값이 키마다 다르다(걸음 효과는 'on', 타자 소리는 'true')
  const ON = { 'pet-gait': 'on', 'ab-typing-sound': 'true' };
  const toggles = [...document.querySelectorAll('[data-toggle]')];
  const applyToggles = () => toggles.forEach((each) => {
    each.setAttribute('aria-checked', String(store.get(each.dataset.toggle) === ON[each.dataset.toggle]));
  });
  toggles.forEach((each) => each.addEventListener('click', () => {
    const key = each.dataset.toggle;
    const next = each.getAttribute('aria-checked') !== 'true';
    if (key === 'ab-typing-sound') store.set(key, String(next));
    else store.set(key, next ? ON[key] : null);
    applyToggles();
  }));
  applyToggles();
  // 펫의 메뉴나 다른 창에서 바꿔도 따라간다
  window.addEventListener('storage', () => { applyTheme(); applyToggles(); });

  // ───────── 앱 ─────────
  if (!bridge) return;
  document.getElementById('app-missing').hidden = true;
  document.getElementById('app-card').hidden = false;
  const appToggles = [...document.querySelectorAll('[data-app-toggle]')];
  const updateText = (update) => {
    switch (update.status) {
      case 'ready': return `새 버전 ${update.version} 받아 두었어요.`;
      case 'downloading': return `새 버전 ${update.version} 받는 중… ${update.progress || 0}%`;
      case 'preparing': return `새 버전 ${update.version} 설치 준비 중…`;
      case 'checking': return '확인 중…';
      default: return update.problem ? `업데이트하지 못했어요 · ${update.problem}` : '새 버전이 나오면 받아 두고 알려 드려요.';
    }
  };
  const render = (state) => {
    if (!state) return;
    appToggles.forEach((each) => each.setAttribute('aria-checked', String(Boolean(state[each.dataset.appToggle]))));
    document.getElementById('app-version').textContent = state.version || '';
    if (state.toggleKey) document.getElementById('toggle-key').textContent = state.toggleKey;
    const update = state.update || {};
    document.getElementById('app-update').textContent = updateText(update);
    document.getElementById('app-apply').hidden = update.status !== 'ready';
    const check = document.getElementById('app-check');
    check.hidden = ['ready', 'downloading', 'preparing'].includes(update.status);
    check.disabled = update.status === 'checking';
  };
  bridge.get().then(render);
  bridge.onChange(render);
  appToggles.forEach((each) => each.addEventListener('click', () => {
    bridge.set(each.dataset.appToggle, each.getAttribute('aria-checked') !== 'true');
  }));
  document.querySelectorAll('[data-app-act]').forEach((each) => each.addEventListener('click', () => {
    if (each.dataset.appAct === 'quit' && !window.confirm('펫을 끌까요?')) return;
    bridge.act(each.dataset.appAct);
  }));
})();
