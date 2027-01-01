// 맥 앱을 묶은 직후 보이는 이름을 넣고 ad-hoc 서명을 붙인다. 애플 실리콘은 서명이 깨진 앱을 실행하지 않는다.
// (개발자 인증서가 없으므로 공증은 하지 않는다. 받은 사람은 처음 한 번 '열기'를 눌러야 한다.)
const { execFileSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');

// Finder·Launchpad에 보이는 이름. 앱 파일 이름(BookReportPet.app)은 그대로 둔다:
// 업데이트, 설치 스크립트, 로그인 항목, 설정 폴더가 모두 그 이름에 묶여 있다.
// 맥은 파일 이름이 Info.plist의 CFBundleDisplayName과 같을 때만 언어별 InfoPlist.strings의 이름을
// 대신 보여 준다. 그래서 Info.plist 쪽은 BookReportPet으로 두고(package.json), 여기서 덕후감을 넣는다.
const DISPLAY_NAME = '덕후감';

function localizeName(app) {
  const resources = path.join(app, 'Contents', 'Resources');
  const strings = `"CFBundleDisplayName" = "${DISPLAY_NAME}";\n"CFBundleName" = "${DISPLAY_NAME}";\n`;
  const languages = new Set(['en', 'ko']);
  for (const entry of fs.readdirSync(resources)) {
    if (entry.endsWith('.lproj')) languages.add(entry.slice(0, -'.lproj'.length));
  }
  for (const language of languages) {
    const dir = path.join(resources, `${language}.lproj`);
    fs.mkdirSync(dir, { recursive: true });
    // .strings는 UTF-16이 표준이다. BOM을 붙여 쓴다.
    fs.writeFileSync(path.join(dir, 'InfoPlist.strings'), Buffer.from(`\ufeff${strings}`, 'utf16le'));
  }
}

exports.default = async function afterPack(context) {
  if (context.electronPlatformName !== 'darwin') return;
  const app = path.join(context.appOutDir, `${context.packager.appInfo.productFilename}.app`);
  localizeName(app);
  execFileSync('codesign', ['--force', '--deep', '--sign', '-', app], { stdio: 'inherit' });
  execFileSync('codesign', ['--verify', '--deep', '--strict', '--verbose=2', app], { stdio: 'inherit' });
};

exports.localizeName = localizeName;
