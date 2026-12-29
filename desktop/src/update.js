// 새 버전 팝업. 버전은 주소에 실려 온다. 누른 답만 앱에 전한다.
const params = new URLSearchParams(location.search);
const next = params.get('next') || '';
const now = params.get('now') || '';
if (next) document.getElementById('title').textContent = `덕후감 펫 ${next} 버전이 준비됐어요`;
if (now && next) {
  document.getElementById('text').textContent = `지금 버전은 ${now}이에요. 업데이트하면 펫이 잠깐 꺼졌다가 새 버전으로 다시 켜져요.`;
}
const answer = (yes) => {
  document.querySelectorAll('button').forEach((button) => { button.disabled = true; });
  if (yes) document.getElementById('now').textContent = '바꾸는 중…';
  window.petApp.answerUpdate(yes);
};
document.getElementById('now').addEventListener('click', () => answer(true));
document.getElementById('later').addEventListener('click', () => answer(false));
