// 모임방 실시간 연결(SSE). 모임방·펫·서고가 함께 쓴다.
//
// EventSource는 잠깐 끊기면 스스로 다시 붙지만, 다시 붙으려다 200이 아닌 답(서버가 깨어나는 중의 502·503 등)을
// 받으면 그대로 닫혀 버리고 다시는 붙지 않는다. 그러면 화면은 멀쩡해 보이는데 남의 말이 오지 않는다.
// 여기서는 닫힌 연결을 새로 만들고, 서버의 "ping"이 한동안 없으면 죽은 연결로 보고 새로 붙는다.
(() => {
  'use strict';

  const SILENCE_MAX = 70000; // 서버는 20초마다 ping을 보낸다. 이만큼 조용하면 죽은 연결이다
  const RETRY_MAX = 30000;

  // EventSource처럼 addEventListener로 이벤트를 받는다. 연결을 새로 만들어도 받는 쪽은 그대로다.
  // onDown(): 끊겨서 다시 붙는 중일 때. onBack(): 처음이 아닌 hello(다시 붙음)를 받았을 때, 놓친 말을 채울 때 쓴다.
  const open = (url, { onDown, onBack } = {}) => {
    const listeners = [];
    let source = null;
    let timer = null;
    let attempts = 0;
    let lastHeard = Date.now();
    let greeted = false;
    let closed = false;

    const heard = () => { lastHeard = Date.now(); };
    const retry = (soon) => {
      if (closed) return;
      clearTimeout(timer);
      const wait = soon ? 0 : Math.min(RETRY_MAX, 1000 * 2 ** attempts) + Math.random() * 500;
      attempts += 1;
      timer = setTimeout(connect, wait);
    };
    function connect() {
      if (closed) return;
      if (source) source.close();
      heard();
      const current = new EventSource(url);
      source = current;
      current.addEventListener('ping', heard);
      current.addEventListener('hello', () => {
        heard();
        attempts = 0;
        if (greeted && onBack) onBack();
        greeted = true;
      });
      listeners.forEach(([name, handler]) => current.addEventListener(name, handler));
      current.onerror = () => {
        if (current !== source || closed) return;
        if (onDown) onDown();
        // CONNECTING이면 브라우저가 알아서 다시 붙는다. CLOSED면 우리가 새로 만든다.
        if (current.readyState === EventSource.CLOSED) retry(false);
      };
    }

    const watchdog = setInterval(() => {
      if (closed || !source) return;
      if (Date.now() - lastHeard > SILENCE_MAX) {
        if (onDown) onDown();
        retry(true);
      }
    }, 10000);
    // 화면으로 돌아오거나 네트워크가 돌아오면 기다리지 않고 바로 확인한다
    const check = () => {
      if (closed || document.visibilityState === 'hidden') return;
      if (!source || source.readyState === EventSource.CLOSED || Date.now() - lastHeard > SILENCE_MAX) {
        attempts = 0;
        retry(true);
      }
    };
    document.addEventListener('visibilitychange', check);
    window.addEventListener('online', check);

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
        clearInterval(watchdog);
        document.removeEventListener('visibilitychange', check);
        window.removeEventListener('online', check);
        if (source) source.close();
      },
    };
  };

  window.RoomStream = { open };
})();
