// 둘이 쓰는 소설 화면.
// - 쓰던 대목은 이 브라우저에 잠깐 적어 둔다(실수로 닫아도 남는다). 올리면 지운다.
// - 상대가 이었는지 가끔 물어보고, 달라졌으면 화면을 다시 그린다. 쓰는 중이면 방해하지 않고 알림만 띄운다.
(() => {
  const root = document.getElementById('novel');
  if (!root) return;
  const store = {
    get: (key) => { try { return localStorage.getItem(key); } catch (e) { return null; } },
    set: (key, value) => { try { if (value) localStorage.setItem(key, value); else localStorage.removeItem(key); } catch (e) { /* 이번만 */ } },
  };

  const key = root.dataset.draftKey;
  const draft = root.querySelector('[data-novel-draft]');
  if (root.dataset.justWrote === 'true') store.set(key, null); // 방금 올렸다
  if (draft) {
    const saved = store.get(key);
    if (saved && !draft.value) {
      draft.value = saved;
      draft.dispatchEvent(new Event('input', { bubbles: true })); // 글자 수를 다시 센다
    }
    draft.addEventListener('input', () => store.set(key, draft.value));
    // 알림의 '쓰러 가기'로 왔으면(#write) 바로 쓸 수 있게 칸에 들어가 있는다
    if (window.location.hash === '#write') draft.focus({ preventScroll: false });
  }

  // ───────── 원고 끝에서 이어 쓰기: 쓰는 만큼 칸이 자라고, ⌘/Ctrl+Enter로 넘긴다 ─────────
  if (draft) {
    const grow = () => { draft.style.height = 'auto'; draft.style.height = `${draft.scrollHeight}px`; };
    let composing = false; // 한글을 조합하는 동안 높이를 다시 재면 조합이 끊길 수 있다. 글자가 완성될 때 맞춘다
    draft.addEventListener('compositionstart', () => { composing = true; });
    draft.addEventListener('compositionend', () => { composing = false; grow(); });
    draft.addEventListener('input', (event) => { if (!composing && !event.isComposing) grow(); });
    window.addEventListener('resize', grow);
    grow();
    draft.addEventListener('keydown', (event) => {
      if (event.key === 'Enter' && (event.metaKey || event.ctrlKey) && !event.isComposing) {
        event.preventDefault();
        draft.form.requestSubmit();
      }
    });
  }

  // ───────── 집필 모드: 원고만 남긴다. Esc로 나온다 ─────────
  const roomButton = root.querySelector('[data-writing-room]');
  if (roomButton && draft) {
    const exit = document.createElement('button');
    exit.type = 'button';
    exit.className = 'ms-room-exit';
    exit.textContent = '집필 모드 나가기 · Esc';
    document.body.append(exit);
    const setRoom = (on) => {
      document.documentElement.classList.toggle('writing-room', on);
      roomButton.setAttribute('aria-pressed', String(on));
      try { if (on) sessionStorage.setItem('ab-writing-room', '1'); else sessionStorage.removeItem('ab-writing-room'); } catch (e) { /* 이번만 */ }
      if (on) { draft.focus(); draft.scrollIntoView({ block: 'center' }); }
    };
    roomButton.hidden = false;
    roomButton.addEventListener('click', () => setRoom(!document.documentElement.classList.contains('writing-room')));
    exit.addEventListener('click', () => setRoom(false));
    document.addEventListener('keydown', (event) => {
      if (event.key === 'Escape' && document.documentElement.classList.contains('writing-room')) setRoom(false);
    });
    // 차례를 넘기고 돌아와 또 내 차례일 때(같은 창에서 이어 쓸 때) 모드를 이어 간다
    try { if (sessionStorage.getItem('ab-writing-room') === '1') setRoom(true); } catch (e) { /* 이번만 */ }
  } else {
    try { sessionStorage.removeItem('ab-writing-room'); } catch (e) { /* 이번만 */ }
  }

  if (root.dataset.watch !== 'true') return;
  // 쓰는 중: 이어 쓰는 칸에 글이 있거나, 방금 쓴 대목을 고치려고 펼쳐 두었다
  const typing = () => Boolean(draft && draft.value.trim()) || Boolean(root.querySelector('details[open]'));
  let noted = false;
  const check = async () => {
    if (document.hidden) return;
    try {
      const response = await fetch(root.dataset.state, { credentials: 'same-origin', headers: { Accept: 'application/json' } });
      if (!response.ok) return;
      const { mark } = await response.json();
      if (!mark || mark === root.dataset.mark) return;
      if (!typing()) { window.location.reload(); return; }
      if (noted) return;
      noted = true; // 쓰는 중이면 지우지 않고, 누르면 새로 보게 한다(쓰던 글은 남아 있다)
      const note = document.createElement('p');
      note.className = 'novel-changed';
      note.setAttribute('role', 'status');
      note.innerHTML = '이야기가 바뀌었어요. <button type="button" class="btn small ghost">새로 보기</button>';
      note.querySelector('button').addEventListener('click', () => window.location.reload());
      (root.querySelector('.ms-write') || root.querySelector('.novel-desk')).prepend(note);
    } catch (e) { /* 다음에 다시 본다 */ }
  };
  setInterval(check, 15000);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) check(); });
})();
