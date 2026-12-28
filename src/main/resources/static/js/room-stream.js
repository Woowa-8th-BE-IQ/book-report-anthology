// 모임방 실시간 연결(SSE). 모임방·펫·서고가 함께 쓴다.
//
// EventSource는 잠깐 끊기면 스스로 다시 붙지만, 다시 붙으려다 200이 아닌 답(서버가 깨어나는 중의 502·503 등)을
// 받으면 그대로 닫혀 버리고 다시는 붙지 않는다. 그러면 화면은 멀쩡해 보이는데 남의 말이 오지 않는다.
// 여기서는 닫힌 연결을 새로 만들고, 서버의 "ping"이 한동안 없으면 죽은 연결로 보고 새로 붙는다.
(() => {
  'use strict';

  const SILENCE_MAX = 70000; // 서버는 20초마다 ping을 보낸다. 이만큼 조용하면 죽은 연결이다
  const RETRY_MAX = 30000;
  const DOWN_GRACE = 4000; // 서버는 15분마다 연결을 끊고 화면은 3초쯤 뒤 다시 붙는다. 그 정도는 알리지 않는다

  // EventSource처럼 addEventListener로 이벤트를 받는다. 연결을 새로 만들어도 받는 쪽은 그대로다.
  // onDown(): 끊긴 채 DOWN_GRACE가 지났을 때. onBack(): hello를 받을 때마다(처음 붙을 때도). 그사이 놓친 말을 채울 때 쓴다.
  const open = (url, { onDown, onBack } = {}) => {
    const listeners = [];
    let source = null;
    let timer = null;
    let downTimer = null;
    let attempts = 0;
    let lastHeard = Date.now();
    let closed = false;
    let away = false; // 다른 화면으로 넘어가 있는 동안(뒤로 가기로 되살아나면 다시 붙는다)

    const heard = () => { lastHeard = Date.now(); };
    const down = () => {
      if (!onDown || downTimer) return;
      downTimer = setTimeout(() => { downTimer = null; onDown(); }, DOWN_GRACE);
    };
    const up = () => { clearTimeout(downTimer); downTimer = null; };
    const retry = (soon) => {
      if (closed || away) return;
      clearTimeout(timer);
      const wait = soon ? 0 : Math.min(RETRY_MAX, 1000 * 2 ** attempts) + Math.random() * 500;
      attempts += 1;
      timer = setTimeout(connect, wait);
    };
    function connect() {
      if (closed || away) return;
      if (source) source.close();
      heard();
      const current = new EventSource(url);
      source = current;
      current.addEventListener('ping', heard);
      current.addEventListener('hello', () => {
        heard();
        attempts = 0;
        up();
        if (onBack) onBack();
      });
      listeners.forEach(([name, handler]) => current.addEventListener(name, handler));
      current.onerror = () => {
        if (current !== source || closed) return;
        down();
        // CONNECTING이면 브라우저가 알아서 다시 붙는다. CLOSED면 우리가 새로 만든다.
        if (current.readyState === EventSource.CLOSED) retry(false);
      };
    }

    const watchdog = setInterval(() => {
      if (closed || away || !source) return;
      if (Date.now() - lastHeard > SILENCE_MAX) {
        down();
        retry(true);
      }
    }, 10000);
    // 화면으로 돌아오거나 네트워크가 돌아오면 기다리지 않고 바로 확인한다
    const check = () => {
      if (closed || away || document.visibilityState === 'hidden') return;
      if (!source || source.readyState === EventSource.CLOSED || Date.now() - lastHeard > SILENCE_MAX) {
        attempts = 0;
        retry(true);
      }
    };
    // 다른 화면으로 넘어갈 때는 연결을 놓는다. 브라우저가 뒤로 가기로 이 화면을 그대로 되살리면 다시 붙는다
    // (되살린 화면은 대화가 그대로 보여 멀쩡해 보이지만, 연결이 닫혀 있어 남의 말이 오지 않는다)
    const leave = () => {
      if (closed) return;
      away = true;
      clearTimeout(timer);
      up();
      if (source) { source.close(); source = null; }
    };
    const comeBack = () => {
      if (closed || !away) return;
      away = false;
      attempts = 0;
      connect();
    };
    document.addEventListener('visibilitychange', check);
    window.addEventListener('online', check);
    window.addEventListener('pagehide', leave);
    window.addEventListener('pageshow', comeBack);

    connect();
    return {
      addEventListener(name, handler) {
        const wrapped = (event) => { heard(); handler(event); };
        listeners.push([name, wrapped]);
        if (source) source.addEventListener(name, wrapped);
      },
      close() {
        closed = true;
        clearTimeout(timer);
        up();
        clearInterval(watchdog);
        document.removeEventListener('visibilitychange', check);
        window.removeEventListener('online', check);
        window.removeEventListener('pagehide', leave);
        window.removeEventListener('pageshow', comeBack);
        if (source) source.close();
      },
    };
  };

  // 다시 붙었을 때 놓친 말 찾기(모임방·펫 공용). 최근 대화부터 거슬러 받으며, 화면의 가장 오래된 말(floor)보다
  // 새것 가운데 아직 없는 것(has(id)가 거짓)만 모아 오래된 순으로 돌려준다. floor보다 오래된 말은 놓친 말이 아니라
  // "이전 대화 더 보기"로 불러올 옛 대화다. 끊긴 사이에 한 번에 받는 개수보다 많이 오갔으면 더 거슬러 받는다.
  const MISSED_PAGES = 5;
  const missed = async (sayUrl, floor, has) => {
    const found = [];
    let before = null;
    for (let page = 0; page < MISSED_PAGES; page += 1) {
      const response = await fetch(before === null ? sayUrl : `${sayUrl}?before=${before}`,
        { credentials: 'same-origin', headers: { Accept: 'application/json' } });
      if (!response.ok) break;
      const result = await response.json();
      const messages = result.messages || [];
      const fresh = messages.filter((message) => message.id > floor && !has(message.id));
      found.push(...fresh);
      // 이미 가진 말이 섞여 나오면 아는 구간에 닿은 것이다
      if (!messages.length || !result.more || fresh.length < messages.length) break;
      before = Math.min(...messages.map((message) => message.id));
    }
    return found.sort((a, b) => a.id - b.id);
  };

  window.RoomStream = { open, missed };
})();
