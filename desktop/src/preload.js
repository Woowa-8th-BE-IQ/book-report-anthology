// 화면(웹 페이지)에 열어 주는 기능은 이것뿐이다. Node나 Electron 객체는 넘기지 않는다.
const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('petApp', {
  setInteractive: (on) => ipcRenderer.send('pet:interactive', Boolean(on)),
  setExpanded: (open) => ipcRenderer.send('pet:expand', Boolean(open)),
  dragBy: (dx, dy) => ipcRenderer.send('pet:drag', Number(dx) || 0, Number(dy) || 0),
  dragEnd: () => ipcRenderer.send('pet:drag-end'),
  attention: () => ipcRenderer.send('pet:attention'),
  relink: () => ipcRenderer.send('pet:relink'),
  addAnthology: () => ipcRenderer.send('pet:add'),
  hide: () => ipcRenderer.send('pet:hide'),
  quit: () => ipcRenderer.send('pet:quit'),
  openLink: (url) => ipcRenderer.send('pet:open-link', String(url || '')),
  onCommand: (callback) => ipcRenderer.on('pet:command', (event, name) => callback(String(name || ''))),
  onLayout: (callback) => ipcRenderer.on('pet:layout', (event, state) => callback({ flip: Boolean(state && state.flip) })),
  onWalk: (callback) => ipcRenderer.on('pet:walk', (event, state) => callback({
    walking: Boolean(state && state.walking),
    facing: state && (state.facing === 'left' || state.facing === 'right') ? state.facing : null,
  })),
  // 설정 창(0.5.0부터): 펫 화면이 열어 달라고 하고, 설정 창은 앱 설정을 읽고 바꾼다
  openSettings: () => ipcRenderer.send('pet:open-settings'),
  command: (name) => ipcRenderer.send('settings:command', String(name || '')),
  forgetLink: (link) => ipcRenderer.send('settings:forget-link', String(link || '')),
  settings: {
    get: () => ipcRenderer.invoke('settings:get'),
    set: (key, value) => ipcRenderer.send('settings:set', String(key || ''), Boolean(value)),
    act: (name) => ipcRenderer.send('settings:act', String(name || '')),
    onChange: (callback) => ipcRenderer.on('settings:state', (event, state) => callback(state)),
  },
  // 새 버전 팝업(0.5.1부터)의 답: 지금 업데이트 / 나중에
  answerUpdate: (now) => ipcRenderer.send('update:answer', Boolean(now)),
  submitLink: (text) => ipcRenderer.invoke('setup:submit', String(text || '')),
  applyUpdate: () => ipcRenderer.send('pet:apply-update'),
  onUpdate: (callback) => ipcRenderer.on('pet:update', (event, state) => callback({
    status: String(state && state.status || 'idle'),
    version: state && typeof state.version === 'string' ? state.version : null,
    problem: state && typeof state.problem === 'string' ? state.problem : null,
    progress: state && Number.isFinite(state.progress) ? state.progress : null,
  })),
});
