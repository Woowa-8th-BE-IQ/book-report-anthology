// 타자 소리: 녹음 파일 없이 Web Audio로 짧은 '톡' 소리를 합성한다. 기본은 꺼짐, 이 기기에 기억한다.
// 독후감 쓰기·모임방·펫이 함께 쓴다(같은 기기에서는 켜고 끈 게 함께 바뀐다).
//   [data-typing-sound]         이 안의 글칸에서 키를 누르면 소리가 난다
//   [data-typing-sound="typewriter"]  소설 원고: 수동 타자기 소리(글쇠가 종이를 때리는 소리, 줄을 바꾸면 종이 울림)
//   [data-typing-sound-default="on"]  켜고 끈 적이 없는 기기에서는 켜진 채로 시작한다(소설 원고)
//   [data-typing-sound-toggle]  누르면 켜고 끈다. 안의 .label에 상태 글자를 쓴다
(() => {
  const Context = window.AudioContext || window.webkitAudioContext;
  if (!Context) return;

  const KEY = 'ab-typing-sound';
  const read = () => {
    try {
      const saved = localStorage.getItem(KEY);
      // 고른 적이 없으면: 소설 원고처럼 소리가 어울리는 화면에서는 켜진 채로, 그 밖에는 꺼진 채로
      return saved === null ? Boolean(document.querySelector('[data-typing-sound-default="on"]')) : saved === 'true';
    } catch (e) { return false; }
  };
  const write = (value) => { try { localStorage.setItem(KEY, String(value)); } catch (e) { /* 이번만 */ } };

  let enabled = read();
  let audio = null;
  let noise = null;
  let out = null; // 타자기 소리가 모이는 곳(빠르게 쳐도 찢어지지 않게 눌러 준다)
  let lastAt = 0;

  const ensureAudio = () => {
    if (!audio) {
      audio = new Context();
      // 짧은 백색 소음 한 조각을 만들어 두고 매번 걸러 쓴다
      noise = audio.createBuffer(1, Math.floor(audio.sampleRate * 0.05), audio.sampleRate);
      const data = noise.getChannelData(0);
      for (let i = 0; i < data.length; i++) {
        data[i] = (Math.random() * 2 - 1) * Math.pow(1 - i / data.length, 3);
      }
    }
    if (!out) {
      out = audio.createDynamicsCompressor();
      out.threshold.value = -14;
      out.ratio.value = 6;
      out.attack.value = 0.002;
      out.release.value = 0.12;
      out.connect(audio.destination);
    }
    if (audio.state === 'suspended') audio.resume();
  };

  // ───────── 수동 타자기 ─────────
  // 글쇠 하나: 손가락이 누르는 '틱' → 활자대가 종이와 고무 롤러를 때리는 '착' → 몸통이 받는 낮은 '툭' → 쇠가 남기는 짧은 울림.
  // 칠 때마다 높이와 세기를 조금씩 달리해 기계 소리가 되풀이되지 않게 한다.
  const burst = (at, { type = 'bandpass', freq, q = 1, level, decay, rate = 1 }) => {
    const source = audio.createBufferSource();
    source.buffer = noise;
    source.playbackRate.value = rate;
    const filter = audio.createBiquadFilter();
    filter.type = type;
    filter.frequency.value = freq;
    filter.Q.value = q;
    const gain = audio.createGain();
    gain.gain.setValueAtTime(level, at);
    gain.gain.exponentialRampToValueAtTime(0.0008, at + decay);
    source.connect(filter).connect(gain).connect(out);
    source.start(at);
    source.stop(at + decay + 0.02);
  };
  const ping = (at, { wave = 'sine', freq, to = freq, level, decay }) => {
    const osc = audio.createOscillator();
    osc.type = wave;
    osc.frequency.setValueAtTime(freq, at);
    if (to !== freq) osc.frequency.exponentialRampToValueAtTime(to, at + decay * 0.7);
    const gain = audio.createGain();
    gain.gain.setValueAtTime(level, at);
    gain.gain.exponentialRampToValueAtTime(0.0008, at + decay);
    osc.connect(gain).connect(out);
    osc.start(at);
    osc.stop(at + decay + 0.02);
  };
  const typewriter = (kind) => {
    const now = audio.currentTime;
    const vary = () => 1 + (Math.random() - 0.5) * 0.16;
    const force = 0.85 + Math.random() * 0.3;
    if (kind === 'space') { // 넓은 막대가 내려앉는 묵직한 '턱'. 종이를 때리지 않아 쇠 울림이 없다
      burst(now, { type: 'lowpass', freq: 900 * vary(), level: 0.3 * force, decay: 0.07 });
      ping(now, { freq: 105 * vary(), to: 55, level: 0.32 * force, decay: 0.1 });
      burst(now + 0.05, { freq: 2300, q: 2, level: 0.05, decay: 0.02 }); // 막대가 되올라오는 작은 소리
      return;
    }
    if (kind === 'delete') { // 뒤로 한 칸: 가볍게 '딸깍' 두 번
      burst(now, { freq: 2500 * vary(), q: 2.2, level: 0.14, decay: 0.022 });
      burst(now + 0.045, { freq: 2100 * vary(), q: 2.2, level: 0.11, decay: 0.024 });
      ping(now, { freq: 160, to: 90, level: 0.08, decay: 0.05 });
      return;
    }
    if (kind === 'enter') { // 줄 바꿈: 종이 울리고 → 롤러를 미는 '드르륵' → 끝에 닿는 '탁'
      ping(now, { freq: 2349, level: 0.07, decay: 0.9 });
      ping(now, { freq: 3520, level: 0.03, decay: 0.55 });
      for (let i = 0; i < 11; i++) {
        burst(now + 0.05 + i * (0.022 - i * 0.0006), { freq: 2700 - i * 70, q: 3, level: 0.1, decay: 0.014, rate: vary() });
      }
      const end = now + 0.31;
      burst(end, { type: 'lowpass', freq: 1200, level: 0.34, decay: 0.08 });
      ping(end, { freq: 95, to: 50, level: 0.36, decay: 0.13 });
      return;
    }
    burst(now, { type: 'highpass', freq: 4600, level: 0.09 * force, decay: 0.012 }); // 손가락
    const hit = now + 0.013;
    burst(hit, { freq: 1900 * vary(), q: 1.1, level: 0.32 * force, decay: 0.04, rate: vary() }); // 활자가 종이를 때린다
    burst(hit, { freq: 820 * vary(), q: 2, level: 0.17 * force, decay: 0.06 }); // 고무 롤러
    ping(hit, { freq: 125 * vary(), to: 62, level: 0.24 * force, decay: 0.075 }); // 몸통
    ping(hit, { wave: 'triangle', freq: 3100 * vary(), level: 0.022 * force, decay: 0.09 }); // 쇠 울림
  };

  // kind: key(일반 글쇠), space(넓고 낮게), enter(묵직하게), delete(가볍게)
  const click = (kind) => {
    const now = audio.currentTime;
    const tone = { key: 2600, space: 1500, enter: 1100, delete: 3200 }[kind];
    const level = { key: 0.22, space: 0.26, enter: 0.32, delete: 0.16 }[kind];
    const jitter = 1 + (Math.random() - 0.5) * 0.18;

    const source = audio.createBufferSource();
    source.buffer = noise;
    source.playbackRate.value = jitter;
    const band = audio.createBiquadFilter();
    band.type = 'bandpass';
    band.frequency.value = tone * jitter;
    band.Q.value = 1.4;
    const gain = audio.createGain();
    gain.gain.setValueAtTime(level, now);
    gain.gain.exponentialRampToValueAtTime(0.001, now + (kind === 'enter' ? 0.07 : 0.045));
    source.connect(band).connect(gain).connect(audio.destination);
    source.start(now);

    // 바닥에 닿는 낮은 '툭'
    const thump = audio.createOscillator();
    thump.type = 'sine';
    thump.frequency.setValueAtTime((kind === 'enter' || kind === 'space' ? 150 : 210) * jitter, now);
    thump.frequency.exponentialRampToValueAtTime(70, now + 0.04);
    const thumpGain = audio.createGain();
    thumpGain.gain.setValueAtTime(level * 0.55, now);
    thumpGain.gain.exponentialRampToValueAtTime(0.001, now + 0.05);
    thump.connect(thumpGain).connect(audio.destination);
    thump.start(now);
    thump.stop(now + 0.06);
  };

  const toggles = () => document.querySelectorAll('[data-typing-sound-toggle]');
  const render = () => {
    toggles().forEach((toggle) => {
      toggle.hidden = false;
      toggle.setAttribute('aria-pressed', String(enabled));
      toggle.title = enabled ? '타자 소리 끄기' : '타자 소리 켜기';
      const label = toggle.querySelector('.label');
      if (label) label.textContent = enabled ? '타자 소리 켜짐' : '타자 소리 꺼짐';
    });
  };

  document.addEventListener('click', (event) => {
    if (!event.target.closest('[data-typing-sound-toggle]')) return;
    enabled = !enabled;
    write(enabled);
    render();
    if (enabled) {
      ensureAudio();
      click('key');
    }
  });

  // 다른 탭(예: 쓰기 화면)에서 바꿔도 따라간다
  window.addEventListener('storage', (event) => {
    if (event.key === KEY) { enabled = read(); render(); }
  });

  document.addEventListener('keydown', (event) => {
    if (!enabled || event.ctrlKey || event.metaKey || event.altKey) return;
    const target = event.target;
    if (!target.matches?.('input[type=text], input:not([type]), textarea') || !target.closest('[data-typing-sound]')) return;
    const key = event.key;
    let kind = 'key';
    if (key === ' ') kind = 'space';
    else if (key === 'Enter') kind = 'enter';
    else if (key === 'Backspace' || key === 'Delete') kind = 'delete';
    else if (key.length > 1 && key !== 'Process' && key !== 'Unidentified') return; // Shift, 방향키 등
    // 꾹 누르고 있을 때 소리가 쏟아지지 않게
    const at = performance.now();
    if (event.repeat && at - lastAt < 70) return;
    lastAt = at;
    ensureAudio();
    if (target.closest('[data-typing-sound]').dataset.typingSound === 'typewriter') typewriter(kind); else click(kind);
  }, true);

  render();
})();
