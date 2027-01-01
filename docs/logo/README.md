# 로고

펼친 책 위로 눈만 내민 뒤뚱(바위뛰기펭귄). 노란 눈썹 깃과 주황 밑줄이 특징이다.

| 파일 | 쓰이는 곳 |
| --- | --- |
| `mark.svg` | 사이트 머리말·꼬리말(`fragments/layout.html`의 `mark`), 탭 아이콘(`static/img/mark.svg`) |
| `icon.svg` | 펫 앱 아이콘 `desktop/build/icon.png` (1024) |
| `tray-template.svg` | 맥 메뉴 막대 아이콘 `desktop/build/trayTemplate.png`(16)·`@2x`(32). 검정과 투명만 쓴다 |
| `tray-color.svg` | 윈도우 작업 표시줄 아이콘 `desktop/build/tray.png` (32) |

PNG는 크롬으로 찍는다: SVG를 `<img>` 하나로 담은 HTML을 만들어 `render.sh <html> <너비> <높이> <png>`.
공유 미리보기(`static/img/og.png`)는 로고 자리에만 새 로고를 얹어 다시 찍었다.
