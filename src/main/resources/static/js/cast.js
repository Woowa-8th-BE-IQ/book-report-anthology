// 인물 관계도 판. 인물 카드를 끌어 옮기고, 두 인물을 차례로 눌러 관계를 잇는다.
// 자리(판에 대한 0~1 비율)만 그때그때 서버에 저장하고, 관계는 아래 폼으로 올린다(폼만으로도 쓸 수 있다).
(() => {
  const board = document.querySelector('[data-cast-board]');
  if (!board) return;
  const svg = board.querySelector('.cast-lines');
  const nodes = new Map([...board.querySelectorAll('.cast-node')].map((node) => [node.dataset.id, node]));
  const edges = [...board.querySelectorAll('.cast-edge')].map((edge) => ({ from: edge.dataset.from, to: edge.dataset.to, label: edge.dataset.label }));
  const editable = board.dataset.editable === 'true';
  const NS = 'http://www.w3.org/2000/svg';

  // ───────── 선 그리기 ─────────
  const centerOf = (node) => {
    const box = board.getBoundingClientRect();
    const own = node.getBoundingClientRect();
    return { x: own.left - box.left + own.width / 2, y: own.top - box.top + own.height / 2, w: own.width, h: own.height };
  };
  // 카드 가장자리에서 멈추게: 가운데에서 상대 쪽으로 가는 선이 카드 테두리와 만나는 점
  const edgeOf = (from, to) => {
    const dx = to.x - from.x; const dy = to.y - from.y;
    if (!dx && !dy) return from;
    const scale = Math.min((from.w / 2 + 6) / Math.abs(dx || 1e-6), (from.h / 2 + 6) / Math.abs(dy || 1e-6));
    return { x: from.x + dx * scale, y: from.y + dy * scale };
  };
  const draw = () => {
    svg.querySelectorAll('.cast-line, .cast-line-label').forEach((each) => each.remove());
    edges.forEach((edge) => {
      const a = nodes.get(edge.from); const b = nodes.get(edge.to);
      if (!a || !b) return;
      const ca = centerOf(a); const cb = centerOf(b);
      const start = edgeOf(ca, cb); const end = edgeOf(cb, ca);
      // 반대 방향 선이 있으면 서로 비켜 가게 휘고, 없으면 살짝만 휜다
      const twoWay = edges.some((other) => other.from === edge.to && other.to === edge.from);
      const dx = end.x - start.x; const dy = end.y - start.y; const length = Math.hypot(dx, dy) || 1;
      const bend = twoWay ? 26 : 8;
      const mid = { x: (start.x + end.x) / 2 - (dy / length) * bend, y: (start.y + end.y) / 2 + (dx / length) * bend };
      const path = document.createElementNS(NS, 'path');
      path.setAttribute('class', 'cast-line');
      path.setAttribute('d', `M${start.x} ${start.y}Q${mid.x} ${mid.y} ${end.x} ${end.y}`);
      path.setAttribute('marker-end', 'url(#cast-arrow)');
      svg.append(path);
      const label = document.createElementNS(NS, 'text');
      label.setAttribute('class', 'cast-line-label');
      // 곡선의 한가운데(제어점 쪽으로 반쯤 당겨진 자리)에 적는다
      label.setAttribute('x', (start.x + 2 * mid.x + end.x) / 4);
      label.setAttribute('y', (start.y + 2 * mid.y + end.y) / 4);
      label.textContent = edge.label;
      svg.append(label);
    });
  };
  draw();
  window.addEventListener('resize', draw);
  if (document.fonts?.ready) document.fonts.ready.then(draw);

  if (!editable) return;

  // ───────── 관계 잇기: 두 인물을 차례로 누른다 ─────────
  const connect = document.querySelector('[data-cast-connect]');
  const hint = document.querySelector('[data-cast-hint]');
  const form = document.getElementById('relate');
  let connecting = false;
  let first = null;
  const say = (text) => { if (hint) hint.textContent = text; };
  const setConnecting = (on) => {
    connecting = on;
    first = null;
    nodes.forEach((node) => node.classList.remove('picked'));
    board.classList.toggle('connecting', on);
    connect?.setAttribute('aria-pressed', String(on));
    say(on ? '먼저, 마음을 품은 쪽 인물을 눌러 주세요.' : '인물을 끌어 자리를 옮길 수 있어요.');
  };
  if (connect && form) {
    connect.hidden = false;
    connect.addEventListener('click', () => setConnecting(!connecting));
  }
  const pick = (node) => {
    if (!first) {
      first = node;
      node.classList.add('picked');
      say(`${node.querySelector('b').textContent} → 누구를 향한 마음인지, 상대 인물을 눌러 주세요.`);
      return;
    }
    if (first === node) { setConnecting(true); return; }
    form.querySelector('[name="from"]').value = first.dataset.id;
    form.querySelector('[name="to"]').value = node.dataset.id;
    const from = first.querySelector('b').textContent; const to = node.querySelector('b').textContent;
    setConnecting(false);
    say(`${from} → ${to}: 어떻게 여기는지 아래에 적고 '잇기'를 눌러 주세요.`);
    const label = form.querySelector('[name="label"]');
    const existing = edges.find((edge) => edge.from === form.querySelector('[name="from"]').value && edge.to === node.dataset.id);
    label.value = existing ? existing.label : '';
    label.focus();
  };

  // ───────── 끌어 옮기기 ─────────
  let drag = null;
  board.addEventListener('pointerdown', (event) => {
    const node = event.target.closest('.cast-node');
    if (!node || event.button !== 0) return;
    drag = { node, id: event.pointerId, startX: event.clientX, startY: event.clientY, moved: false };
  });
  board.addEventListener('pointermove', (event) => {
    if (!drag) return;
    if (!drag.moved) {
      if (connecting || Math.hypot(event.clientX - drag.startX, event.clientY - drag.startY) < 5) return;
      drag.moved = true;
      drag.node.classList.add('dragging');
      board.setPointerCapture(drag.id);
    }
    const box = board.getBoundingClientRect();
    const x = Math.min(1, Math.max(0, (event.clientX - box.left) / box.width));
    const y = Math.min(1, Math.max(0, (event.clientY - box.top) / box.height));
    drag.node.style.left = `${x * 100}%`;
    drag.node.style.top = `${y * 100}%`;
    drag.node.dataset.x = String(x);
    drag.node.dataset.y = String(y);
    draw();
  });
  const drop = () => {
    const was = drag;
    drag = null;
    if (!was) return;
    if (!was.moved) { if (connecting) pick(was.node); return; }
    was.node.classList.remove('dragging');
    const body = new URLSearchParams({ x: was.node.dataset.x, y: was.node.dataset.y });
    fetch(`${board.dataset.move}${was.node.dataset.id}/position`, { method: 'POST', credentials: 'same-origin', headers: { 'X-Room': '1' }, body })
      .then((response) => { if (!response.ok) say('자리를 저장하지 못했어요. 새로 고친 뒤 다시 해 주세요.'); })
      .catch(() => say('자리를 저장하지 못했어요. 인터넷 연결을 확인해 주세요.'));
  };
  board.addEventListener('pointerup', drop);
  board.addEventListener('pointercancel', drop);
  // 글쇠로도: 화살표로 옮기고(놓으면 저장), 잇는 중에는 Enter·Space로 고른다
  board.addEventListener('keydown', (event) => {
    const node = event.target.closest('.cast-node');
    if (!node) return;
    if (connecting && (event.key === 'Enter' || event.key === ' ')) { event.preventDefault(); pick(node); return; }
    const step = { ArrowLeft: [-0.03, 0], ArrowRight: [0.03, 0], ArrowUp: [0, -0.03], ArrowDown: [0, 0.03] }[event.key];
    if (!step) return;
    event.preventDefault();
    const x = Math.min(1, Math.max(0, Number(node.dataset.x) + step[0]));
    const y = Math.min(1, Math.max(0, Number(node.dataset.y) + step[1]));
    node.style.left = `${x * 100}%`; node.style.top = `${y * 100}%`;
    node.dataset.x = String(x); node.dataset.y = String(y);
    draw();
    clearTimeout(node.saving);
    node.saving = setTimeout(() => fetch(`${board.dataset.move}${node.dataset.id}/position`, { method: 'POST', credentials: 'same-origin', headers: { 'X-Room': '1' }, body: new URLSearchParams({ x: String(x), y: String(y) }) }).catch(() => {}), 500);
  });
})();
