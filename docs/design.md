# 덕후감 설계

같은 책 한 권을 읽은 사람들이 각자 독후감을 한 편씩 쓰고, 그 글을 한 권의 전자책(EPUB) 문집으로 엮는다.

영감은 『일단 나부터 리팩터링 합니다 1』(우아한테크코스 6기 크루 45명, 부크크)에서 왔다. 목차가 곧 지은이 목록이고(`감자(김주하) … 5`), 엮은이가 소개와 정렬을 맡는 구조를 그대로 가져왔다.

핵심 경험은 "남의 독후감이 궁금해서 산다"이다.

## 1. 흐름

```
엮은이가 문집을 연다 (책, 마감일) → 초대 링크로 참여 (최대 100명)
  → 각자 독후감을 쓴다 (초안 저장 ↔ 제출)
  → 내 글을 제출하면 남의 제출된 글이 열린다 → 읽고 답글
  → 엮은이가 마감 (제출 2편 이상)
  → 원고 미리보기 · 각자 책에서 뺄지 결정 → EPUB 다운로드
  → 공개 소개 페이지: 도서 소개 + 목차만 (본문 없음)
```

## 2. 도메인 규칙

| 규칙 | 내용 | 위반 시 |
| --- | --- | --- |
| 참여 | 모으는 중일 때만, 최대 100명, 닉네임 유일 | 422 / 409 |
| 지은이 표기 | `닉네임(실명)`, 실명은 선택 | — |
| 독후감 | 문집당 한 사람 한 편 | 409 |
| 초안 | 비어 있어도 저장. 최대 길이만 검사 | 422 |
| 제출 | 제목 1~60자, 본문 200~30,000자 | 422 |
| 제출 후 수정 | 마감 전까지 가능. 단 제출 기준을 계속 지켜야 한다 | 422 |
| 밑줄(원문 인용) | 한 편에 하나, 최대 150자 | 422 |
| 읽기 | 내 글은 언제나. 남의 글은 제출된 것만, 내가 제출했거나 마감된 뒤에 | 403 |
| 답글 | 읽을 수 있는 남의 제출된 글에만. 책에는 안 실린다 | 403 / 422 |
| 도서 소개 | 엮은이만, 마감 전까지, 최대 2,000자 | 403 / 422 |
| 마감 | 엮은이만, 제출 2편 이상. 되돌릴 수 없다 | 403 / 422 |
| 책 포함 여부 | 마감 뒤 본인 글만 | 403 / 422 |
| 글감 질문 | 엮은이만, 마감 전까지, 최대 3개, 한 줄 100자 | 403 / 422 |
| 링크 다시 만들기 | 엮은이만, 다른 사람의 링크만. 옛 토큰은 즉시 막힌다 | 403 / 422 |
| 내보내기 | 엮은이만, 마감 전, 엮은이 자신은 못 내보낸다. 그 사람의 글·답글·기록도 지운다 | 403 / 422 |
| 책 순서 | 엮은이가 정한 순서(마감 뒤 ↑↓) → 없으면 닉네임 가나다순(한국어 Collator) → 먼저 낸 순 | 403 / 422 |
| 부록 | 엮은이만, 언제든, 최대 10,000자. 비우면 빠진다 | 403 / 422 |
| 공개 맛보기 | 마감 뒤 쓴 사람만 허락·철회. 책에 실리는 글 중 책 순서로 첫 한 편만 공개 | 403 / 422 |
| 책 생성 | 마감 후, 실릴 글이 한 편 이상 | 422 |

밑줄 150자 상한은 저작권법 제28조(정당한 범위의 인용)를 지키기 위한 제품 규칙이다. 모든 밑줄에는 원서 출처가 자동으로 붙는다. 수치는 법률 자문 후 조정한다.

### 상태

```
문집:   COLLECTING ──마감──▶ CLOSED        (역방향 없음)
독후감: DRAFT ──제출──▶ SUBMITTED          (역방향 없음)
```

## 3. 신원

계정이 없다. 참여할 때 비밀 토큰(UUID)을 발급한다.

- 문집별 쿠키 `ab_{code}`에 180일. HttpOnly, SameSite=Lax(다른 사이트 POST엔 안 실림).
- 다른 기기에서는 개인 링크 `/me/{token}`으로 이어 쓴다.
- 출입증은 밖에서 지우거나 바꿔치기할 수 없어야 한다. 쿠키가 없어도 되는 요청이 응답의 `Set-Cookie`로 출입증을 건드릴 수 있기 때문이다.
  - 다른 사이트에서 보낸 POST는 받지 않는다(`CrossSiteGuard`. `Sec-Fetch-Site`, 없으면 `Origin`으로 가린다).
  - 이미 다른 사람으로 들어와 있는 브라우저가 개인 링크를 열면 바로 바꾸지 않고 묻는다. 화면을 띄울 수 없는 데스크톱 펫은 붙인 링크를 따른다.
  - 이미 들어와 있는 브라우저의 참여 요청은 새 사람을 만들지 않는다. 펫에서 빼기는 그 출입증을 들고 온 요청일 때만 지운다.
- 세션에는 flash(알림 문구, 오류와 함께 되돌려 보내는 폼)만 담긴다. 쿠키 없이 온 요청마다 세션이 새로 생기므로 받은 입력을 통째로 담지 않는다. 폼은 칸마다 길이를 잘라서만 담고(`Forms.Returnable`), 세션은 5분만 둔다.
- 페이지에 `referrer: same-origin`을 걸어 토큰 URL이 밖으로 새지 않게 한다.

## 4. 스키마 (H2 / PostgreSQL 호환)

```sql
anthology(id, code UNIQUE, title, book_title, book_author, introduction, due_date,
          status, created_at, closed_at)
contributor(id, anthology_id, nickname, real_name, token UNIQUE, join_order, joined_at,
            UNIQUE(anthology_id, join_order), UNIQUE(anthology_id, nickname))
essay(id, anthology_id, contributor_id, title, quote, body TEXT, status, included_in_book,
      created_at, updated_at, submitted_at, UNIQUE(anthology_id, contributor_id))
reply(id, essay_id, contributor_id, body, created_at)
activity(id, anthology_id, contributor_id, kind, essay_id, created_at)   -- 퍼널 기록
room_message(id, anthology_id, contributor_id, body, created_at)        -- 모임방
-- contributor.last_seen_at(마지막 접속), avatar_style(고른 꼬깃단 slug, 없으면 참여 순서로), last_read_message_id(모임방 어디까지 읽었나),
--   nudged_on(마감 재촉 보낸 날), chat_in_book(FALSE면 내 말을 책에 싣지 않음)
room_bookmark(message_id, contributor_id, created_at, PK(message_id, contributor_id))  -- 책갈피
-- 2차: anthology.prompts, anthology.appendix, essay.book_order, essay.public_sample
--      (ALTER TABLE … ADD COLUMN IF NOT EXISTS 로 기존 DB에 그대로 붙는다)
```

동시성은 DB가 막는다.

| 경쟁 | 방어 |
| --- | --- |
| 두 사람이 동시에 참여 | `UNIQUE(anthology_id, join_order)` → 409 |
| 한 사람이 두 탭에서 첫 저장 | `UNIQUE(anthology_id, contributor_id)` → 409 |
| 마감과 제출이 동시에 | 둘 다 `SELECT … FOR UPDATE`로 문집 행을 잠그고 상태를 다시 읽는다 |
| 마감 두 번 | `UPDATE … WHERE status = 'COLLECTING'` 0행이면 409 |

## 5. 라우트

| 메서드 | 경로 | 설명 |
| --- | --- | --- |
| GET | `/` | 랜딩 |
| GET | `/anthologies/new` | 문집 열기 폼 |
| POST | `/anthologies` | 문집 열기 |
| GET | `/anthologies/{code}` | 문집 화면 (비참여자면 참여 폼) |
| POST | `/anthologies/{code}/contributors` | 참여 |
| POST | `/anthologies/{code}/introduction` | 도서 소개 저장 (엮은이) |
| POST | `/anthologies/{code}/prompts` | 글감 질문 저장 (엮은이) |
| POST | `/anthologies/{code}/appendix` | 부록 저장 (엮은이) |
| POST | `/anthologies/{code}/contributors/{id}/reissue` | 개인 링크 다시 만들기 (엮은이) |
| POST | `/anthologies/{code}/contributors/{id}/remove` | 참여자 내보내기 (엮은이) |
| POST | `/anthologies/{code}/essay/autosave` | 자동 저장. JSON으로 답한다 |
| POST | `/anthologies/{code}/essays/{id}/move` | 차례 순서 바꾸기 `delta=±1` (엮은이, 마감 뒤) |
| POST | `/anthologies/{code}/essays/{id}/sample` | 공개 맛보기 허락·철회 (쓴 사람) |
| GET | `/anthologies/{code}/book.pdf` | A5 인쇄용 PDF (참여자만) |
| GET | `/anthologies/{code}/room` | 모임방 (참여자만, 아니면 참여 폼으로) |
| GET | `/anthologies/{code}/room/stream` | 모임방 실시간 연결 (SSE) |
| POST | `/anthologies/{code}/room/messages` | 말하기. `X-Room` 헤더면 JSON, 아니면 PRG |
| POST | `/anthologies/{code}/room/typing` | 쓰는 중 알리기 (저장 안 함) |
| GET | `/anthologies/{code}/room/images/{id}` | 모임방 사진 한 장 (참여자만) |
| POST | `/anthologies/{code}/room/position` | 내 아바타 자리 옮기기 (저장 안 함) |
| GET | `/anthologies/{code}/room/messages?before=말 id` | 이전 대화 더 보기 (JSON, 80개씩) |
| POST | `/anthologies/{code}/room/messages/{id}/bookmark` | 책갈피 남기기·거두기 (JSON) |
| GET | `/anthologies/{code}/room/bookmarks` | 책갈피 모음 (`show=mine`이면 내가 남긴 것만) |
| POST | `/anthologies/{code}/room/chat-in-book` | 내 말을 책에 실을지 `include=true/false` |
| GET | `/out?url=` | 대화 속 바깥 링크 안내 화면 (눌러서 간다) |
| POST | `/anthologies/{code}/room/read` | 여기까지 읽었다 `upTo=말 id` (뒤로 가지 않음) |
| GET | `/anthologies/{code}/avatar` | 캐릭터 고르기 (꼬깃단 아홉 친구 중 하나) |
| POST | `/anthologies/{code}/avatar` | 캐릭터 저장. `X-Room` 헤더면 JSON |
| GET | `/anthologies/{code}/novels` | 둘이 쓰는 소설 목록과 시작 칸 |
| POST | `/anthologies/{code}/novels` | 제목·짝(선택)·첫 대목으로 시작 |
| GET | `/anthologies/{code}/novels/{id}` | 읽기. 내 차례면 이어 쓰는 칸 |
| POST | `/anthologies/{code}/novels/{id}/passages` | 한 대목 잇기 |
| POST | `/anthologies/{code}/novels/{id}/passages/{pid}` | 방금 쓴 대목 고치기 |
| POST | `/anthologies/{code}/novels/{id}/end` · `/keep` | 끝내자고 하기(둘 다 하면 완결) · 더 쓰기 |
| GET | `/anthologies/{code}/novels/{id}/cast` | 인물 수첩: 관계도 판, 인물 카드 |
| POST | `/anthologies/{code}/novels/{id}/cast/characters` · `/{cid}` · `/{cid}/remove` | 인물 더하기·고치기·지우기 |
| POST | `/anthologies/{code}/novels/{id}/cast/characters/{cid}/position` | 판에서 끌어 옮긴 자리 저장(JSON) |
| POST | `/anthologies/{code}/novels/{id}/cast/relations` · `/{rid}/remove` | 관계 잇기(같은 방향이면 고쳐 쓰기)·지우기 |
| GET | `/anthologies/{code}/novels/{id}/state` | 화면이 가끔 묻는 지금 모습(JSON) |
| GET | `/anthologies/{code}/novels/{id}/novel.epub` · `.pdf` | 완결한 소설을 책으로 |
| GET | `/avatars/v4/{slug}.svg` | 꼬깃단 그림 (오래 캐시, 그림을 고치면 판을 올림). 예전 `v3` 주소도 열린다 |
| GET | `/characters` | 꼬깃단 소개 + 바탕화면 펫 설치 안내 |
| GET | `/pet` | 데스크톱 펫 화면 (출입증의 모든 문집) |
| POST | `/pet/leave` | 펫에서 문집 빼기 (출입증만 지움) |
| POST | `/pet/anthologies` | 펫에서 문집 열기. JSON(초대 링크·개인 링크) |
| POST | `/pet/join` | 펫에서 초대 링크로 참여. 이미 참여했으면 그대로 |
| GET | `/anthologies/{code}/write` | 내 독후감 쓰기 |
| POST | `/anthologies/{code}/essay` | 저장(`action=save`) / 제출(`action=submit`) |
| GET | `/anthologies/{code}/essays/{id}` | 독후감 읽기 |
| POST | `/anthologies/{code}/essays/{id}/replies` | 답글 |
| POST | `/anthologies/{code}/close` | 마감 (엮은이) |
| GET | `/anthologies/{code}/book` | 원고 미리보기 |
| POST | `/anthologies/{code}/essays/{id}/inclusion` | 책 포함 여부 |
| GET | `/anthologies/{code}/book.epub` | EPUB 다운로드 (참여자만) |
| GET | `/anthologies/{code}/about` | 공개 소개 페이지 (마감 후, 목차만) |
| GET | `/me/{token}` | 개인 링크로 이어 쓰기 (`to=pet` 펫 화면, `to=library` 꼬깃 서고) |
| POST | `/me/{token}` | 다른 사람으로 들어와 있던 브라우저가 이 링크의 사람으로 바꾸기 |
| GET | `/anthologies/{code}/library` | 꼬깃 서고 (참여자만). 실시간은 `/room/stream?library=true` |
| POST | `/anthologies/{code}/library/spot` | 서고 안 자리·상태 `x,y,seat,status,place,level,pose` (저장 안 함, 자리가 찼으면 409) |
| POST | `/anthologies/{code}/library/act` | 서고 몸짓 `act=bow·stretch·flip` (저장 안 함) |

책(EPUB·PDF)을 내려받을 때는 원고를 읽고 내려받은 것을 적는 동안만 트랜잭션을 연다. 조판은 몇 초씩 걸리는 계산이라 그 밖에서 한다(안에서 하면 그동안 DB 커넥션을 붙든다). 같은 책은 한 번에 하나만 찍고, 원고가 그대로면 찍어 둔 것을 내준다(`Press`. 최근 6권, 4MB 이하만 들고 있는다).

폼은 PRG. 규칙 위반(422)·충돌(409)은 입력값을 들고 폼으로 돌아가고, 권한(403)·없음(404)은 오류 화면으로 간다.

## 6. EPUB

EPUB 3, `java.util.zip`만 쓴다. epubcheck 통과.

```
mimetype                  무압축, 첫 항목
META-INF/container.xml
OEBPS/content.opf         dc:creator = 각 지은이, cover-image
OEBPS/cover.svg           표지 그림 (CoverArt: 종이 카드 + 제목 + N명)
OEBPS/cover.xhtml         표지 (spine 첫 장)
OEBPS/title.xhtml         표제지: 제목 · "~을 읽고" · N명이 쓴 독후감
OEBPS/introduction.xhtml  도서 소개 + 글감 질문 (있을 때만)
OEBPS/nav.xhtml           차례: 지은이 · 제목
OEBPS/essay-{n}.xhtml     독후감 (밑줄 + 출처, 본문)
OEBPS/appendix.xhtml      부록 (있을 때만)
OEBPS/colophon.xhtml      지은이 목록, 마감일, 저작권 안내
```

### 인쇄용 PDF (POD)

OpenPDF로 A5(148×210mm) PDF를 만든다. 부크크, 교보문고 바로출판(POD)에 그대로 올리는 용도.

- 나눔명조(OFL)를 `resources/fonts`에 두고 서브셋으로 넣는다.
- 나눔명조에 없는 글자(한자, 가나, 악센트 붙은 로마자, 원문자 등)는 글자마다 본명조(Noto Serif KR, OFL)로 찍는다. 굵은 글씨 자리에서도 보통 굵기다. 한글만 있는 원고에는 본명조가 들어가지 않는다.
  - 글꼴이 바뀌는 자리에서 줄이 갈라지지 않게, 붙어 있는 괄호·문장부호와 같은 로마자 낱말의 나머지 글자는 본명조로 함께 찍는다.
  - 본명조는 CID 글꼴이라, 읽어 들일 때 CID를 글리프 번호와 같게 맞춘다. 안 그러면 뷰어와 인쇄기에서 한자·한글이 빈칸이나 엉뚱한 글자로 나온다(글자 추출로는 드러나지 않는다).
- 탭과 글꼴에 없는 공백은 공백으로, 두 글꼴에 다 없는 글자는 뜻이 같은 호환 글자로 바꿔 찍는다(H₂O → H2O, ⅓ → 1/3).
- 그래도 못 찍는 글자는 뺀다(이모지, 본명조 한국어판에 없는 일본식·중국식 한자, 태국·아랍 문자 등). 악센트 붙은 로마자는 악센트만 떼고 찍는다(Ž → Z). 이런 글자가 있으면 책 화면의 PDF 내려받기 옆에 어떤 글자인지 알린다(`PdfBook.unprintable`).
- 표제 → 소개·질문 → 차례 → 글(한 편씩 새 쪽) → 부록 → 판권. 표제 쪽엔 쪽번호가 없다.
- 차례의 쪽번호는 두 번 그려서 얻는다(첫 번째에서 각 글의 시작 쪽을 재고, 두 번째에 채운다).
- 줄바꿈은 어절 단위.

## 7. 화면 경험 (2차)

| 장면 | 하는 일 |
| --- | --- |
| 쓰기 | 2.5초 쉬면 자동 저장(15초 넘게 계속 쓰면 그 사이에도). 서버보다 먼저 이 기기(localStorage)에 사본. 사본이 서버보다 새것이면 "불러올까요?" 저장할 때 이 화면이 아는 저장 시각(`base`)과 화면의 표(`editor`)를 함께 보낸다. 그 뒤에 다른 기기나 탭이 고쳤으면 덮어쓰지 않고 409로 알리고, 화면이 "그쪽 글 보기 / 이 화면의 글로 덮어쓰기"를 묻는다 |
| 200자 문턱 | 본문 아래 선이 차오른다. 넘으면 "제출할 수 있어요" |
| 제출 전 | 책 한 쪽에 실린 모습으로 미리보기 → "이대로 제출하기" |
| 열리는 순간 | 첫 제출 직후 잠긴 카드가 하나씩 테이프가 떨어지며 열린다 |
| 잠긴 카드 | 본문은 서버가 보내지 않는다. 글 길이에 비례한 줄 수, 분량·답글 수만 |
| 책장 | 지난 방문 뒤 들어온 글에 "새 글", 읽은 글은 흐리게, "안 읽은 글만" 보기 (이 기기 기준) |
| 카드 → 글 | View Transitions로 카드가 글 종이로 이어진다 |
| 마감 직후 | 종이가 쌓이고 표지가 덮이는 장면. 누르면 넘어간다 |
| 엮은이 | 퍼널(참여→써 봄→제출→읽음→내려받음), 아직 안 낸 사람에게 보낼 문구 복사 |
| 링크 미리보기 | 카카오톡·슬랙용 OG 태그와 1200×630 이미지 |

### 모임방

문집마다 방이 하나. 참여자는 꼬깃단(`Critter`, 아홉 마리) 중 하나로 책상에 둘러앉는다. 고르지 않으면 참여 순서대로 처음 여덟이 돌아가며 받는다(나중에 더한 골골은 직접 골라야 한다. 돌아가는 수를 바꾸면 이미 받은 캐릭터가 모두 바뀐다)(문집을 연 사람이 뒤뚱).

- 실시간은 SSE. `RoomHub`가 서버 메모리에 연결을 들고 `hello`·`presence`·`message`·`typing`을 보낸다.
- 20초마다 `ping` 이벤트로 프록시가 연결을 끊지 않게 하고, 끊긴 연결을 걸러 낸다. 연결은 15분마다 새로 붙는다(EventSource가 자동으로).
- 전송은 연결마다 줄(최대 256개)을 세워 전용 스레드가 비운다. 말한 사람의 요청 스레드는 줄에 넣기만 하고 돌아온다. 받지 못하는 연결 하나가 방 전체를 붙잡지 않고, 줄이 넘치면 그 연결만 끊는다.
- 사진도 보낼 수 있다. 말을 보내는 주소에 multipart로 사진(`image`)과 크기(`width`·`height`)를 함께 보내고, 말은 없어도 된다.
  - 서버에 파일을 둘 곳이 없어 DB(`room_image.content`, BYTEA)에 둔다. 말에는 사진의 id와 크기만 둔다(`room_message.image_*`).
  - 보내는 화면(`room-photo.js`)이 긴 변 1280px 안의 JPEG로 다시 그려 보낸다(400KB 안으로. 촬영 위치 같은 부가 정보도 빠진다). 서버는 JPEG만, 한 장 600KB까지만 받는다.
  - 보관 한도: 문집마다 300장, 서비스 전체 300MB(`RoomImage`). 넘으면 사진만 거절하고 글은 그대로 보낸다.
  - 사진은 참여자에게만 내리고, 브라우저만 오래 들고 있게 한다(`Cache-Control: private, immutable`). 내보낸 사람의 사진은 말과 함께 지운다.
  - 책(EPUB·PDF)과 책갈피 모음에는 사진 대신 "(사진)"이라고 적는다.
- 화면은 `room-stream.js`로 붙는다. 다시 붙으려다 200이 아닌 답을 받아 EventSource가 닫히거나 `ping`이 70초 넘게 없으면 연결을 새로 만들고, 붙을 때마다(처음 붙을 때도) 최근 대화를 받아 놓친 말을 채운다. 화면의 가장 오래된 말보다 새것 가운데 없는 것만 id 순서대로 끼우고, 한 번에 받는 개수보다 많이 놓쳤으면 더 거슬러 받는다. 다른 화면으로 넘어가면 연결을 놓고, 뒤로 가기로 되살아나면 다시 붙는다.
- 말은 1~500자, DB에 남는다. 방에 들어오면 최근 160개(펫은 60개)를 보여 준다. 마감 뒤에도 열려 있다.
- 서버가 한 대라는 전제다. 여러 대로 늘리면 Redis pub/sub 같은 중계가 필요하다.
- 엮은이가 참여자를 내보내면 그 사람의 말과 연결도 정리한다.
- **부르기**: 말 속 `@닉네임`(겹치면 가장 긴 이름), `@모두`. `message` 이벤트의 `mentions`에 부른 사람 id가 담긴다(`Mentions`). 저장하지 않고 그릴 때마다 다시 찾는다.
- **문집 소식**: `EssayService`가 `EssayEvents`(제출·답글·마감)를 내고, 커밋 뒤 `RoomNews`가 받아 지금 연결된 사람에게 `news` 이벤트로 보낸다. 사람마다 글이 다르다(낸 사람에게는 "읽을 수 있어요", 안 낸 사람에게는 "내면 N편이 열려요"). 잠긴 글의 본문은 보내지 않는다. 소식은 저장하지 않는다.
- **마감 재촉**: 마감이 오늘·내일이고 아직 안 냈으면, 방에 들어올 때와 10분마다 확인해 하루 한 번 낮(9~23시)에만 보낸다. 보낸 기록은 서버 메모리에 있어 재시작하면 한 번 더 갈 수 있다.
- **책갈피**: 마음에 든 말에 누구나 남긴다. 다시 누르면 거둔다. 받은 수는 방에 `bookmark` 이벤트로 알린다. 책갈피 모음에서 날짜별 대화로 본다.
- **함께 나눈 이야기**: 책(EPUB·PDF)에 책갈피를 하나라도 받은 말을 날짜별로 싣는다. 독후감 다음, 부록 앞. 말한 사람이 "내 말은 빼기"를 하면 그 사람 말은 빠진다. 공개 소개 페이지에는 싣지 않는다.
- **이전 대화 더 보기**: 처음엔 최근 160개(펫 60개)만, 위에서 80개씩 더 불러온다. 말은 지우지 않는다.
- **안 읽은 수**: `contributor.last_read_message_id`. 처음 방에 오면 그때까지를 읽은 것으로 친다. 펫·방이 보고 있을 때 `/room/read`로 올린다.

### 둘이 쓰는 소설

문집 안에서 두 사람이 한 대목씩 번갈아 쓰는 소설(`novel`, `novel_passage`). 문집 하나에 여러 편을 쓸 수 있다.

- 쓰는 사람은 둘뿐이다. 시작한 사람과 짝. 짝은 시작할 때 고르거나, 비워 두면 처음 이어 쓰는 사람이 된다. 다른 참여자는 읽기만 한다.
- 엄격히 번갈아 쓴다. 내가 쓴 다음에는 상대가 쓸 때까지 쓸 수 없다. 대목은 1~2000자.
- 방금 쓴 대목은 상대가 잇기 전까지 고칠 수 있다.
- 끝은 둘 다 동의해야 난다. 한 사람이 끝내자고 하면 상대가 받아들이거나, 더 써서(또는 '더 쓸래요'로) 물린다. 둘이 한 번씩은 써야 끝낼 수 있다.
- 완결(`FINISHED`)은 되돌리지 않는다. 완결한 소설은 문집 참여자가 EPUB·PDF로 받는다. 대목을 이어 붙인 한 편으로 싣고 지은이 쪽에 두 사람을 적는다(`Manuscript.Edition`).
- 동시성: 잇기·고치기·끝내기는 소설 행을 `FOR UPDATE`로 잠그고, 대목 순서는 `(novel_id, passage_order)` 유일 제약으로 지킨다.
- 알림: 시작·잇기·끝내자는 말·완결을 `NovelEvents`로 내고 `RoomNews`가 방·펫에 "news"로 보낸다(다음에 쓸 사람에게). 화면은 15초마다 `/state`를 물어 달라졌으면 다시 그린다(쓰는 중이면 알림만).
- 차례 알림(kind `turn`)은 누를 때까지 남는다. 소식은 저장하지 않으므로, 방에 들어오거나 펫을 켤 때 내 차례인 소설을 다시 알린다(`RoomNews.remindTurns`). 같은 차례는 `dismissKey`(소설·대목 수·끝내자는 말)로 가려 한 번 닫으면 다시 띄우지 않고, 다시 연결해도 겹쳐 띄우지 않는다. 문집 화면에도 "내 차례 N편"이 보인다. 펫 대화창에는 위쪽 띠로 붙고 '쓰러 가기'를 누르면 쓰는 화면(`#write`)이 열린다.
- 펫이 브라우저로 여는 문집 안 화면(소설, 답글, 쓰기)은 개인 링크를 거친다: `/me/{token}?to=/anthologies/{code}/…`. 브라우저에는 펫의 출입증이 없을 수 있어서다. `to`는 그 문집 아래의 주소만 받는다(`AnthologyController.insideOf`).
- 쓰던 사람이 문집에서 나가거나 내보내지면 그 사람이 쓰던 소설은 통째로 지운다(함께 쓴 글이라 반쪽만 남기지 않는다).
- 문집의 마감 여부와는 상관없이 쓸 수 있다.
- 쓰는 화면은 원고 한 장이다. 제목 아래로 줄글이 이어지고(줄 높이를 하나로 맞춘 옅은 밑줄 위), 내 차례면 그 끝에서 테두리 없는 칸에 바로 이어 쓴다. 쓰는 만큼 칸이 자라고 ⌘/Ctrl+Enter로 차례를 넘긴다. '집필 모드'는 원고만 남기고 불을 낮춘다(Esc로 나온다).
- 소설 원고의 타자 소리는 수동 타자기다(`data-typing-sound="typewriter"`): 글쇠는 틱·착·툭과 짧은 쇠 울림, 띄어쓰기는 묵직하게, 줄을 바꾸면 종이 울리고 롤러가 돌아간다. 켜고 끈 적이 없는 기기에서는 켜진 채로 시작한다.

#### 인물 수첩 (`Cast`: `novel_character`, `novel_relation`)

둘이 같은 인물을 보고 쓰게 하는 공유 수첩. 소설을 쓰는 두 사람만 고치고, 다른 참여자는 본다. 완결하면 고치지 않는다.

- 인물(`Character`): 이름만 꼭 적는다. 한 줄 소개, 성격 키워드(쉼표로 5개까지), 원하는 것, 두려워하는 것은 선택. 소설에 12명까지, 이름은 겹치지 않는다.
- 관계(`Relation`)는 방향이 있다. "A → B: 짝사랑"과 "B → A: 단골손님"은 따로다. 같은 방향에 다시 적으면 고쳐 쓴다. 인물을 지우면 닿은 관계도 지운다.
- 관계도 판: 인물 카드를 끌어 옮기고(자리는 판에 대한 0~1 비율로 저장), '관계 잇기'를 켠 뒤 두 인물을 차례로 눌러 아래 칸에 관계를 적는다. 선은 화면이 그린다(양방향이면 서로 비켜 휜다). 스크립트 없이도 고르는 칸만으로 이을 수 있다.
- 소설 화면의 쓰는 칸 위에 인물 요약이 접혀 있다.
- 책 앞의 "등장인물" 쪽에는 이름·한 줄 소개·성격만 싣는다. 원하는 것·두려워하는 것·관계는 싣지 않는다(읽기 전에 속을 알려 주지 않는다).

### 꼬깃 서고

문집마다 하나 있는 걸어 다니는 공간. 모임방 대화를 같이 쓴다(서고에서 한 말도 모임방 말). 위치·자세는 저장하지 않는다.

- **3D 종이 디오라마**(`library3d.js`, three.js 0.170 `static/js/vendor`): 앞이 트인 상자 같은 방, 꼬깃단은 그림 그대로 오린 종이 인형. 아래 20%(다리)가 접혀 의자에 앉고, 이불·해먹에는 눕는다. 끌어서 둘러보고 굴려서 당긴다. 카메라와 방 사이의 벽은 치운다.
- WebGL2가 없거나 `?flat`이면 2D 서고(`library.js`). 큰 서고 바닥 좌표·자리 이름이 2D와 같아서 섞여 있어도 같은 자리에 보인다. 2D는 다른 장소·다락에 있는 사람을 숨긴다.
- **장소**(`place`)는 층으로 쌓인 건물이다. 아래에서 위로 `cave` 지하 서고 굴 · `hall` 1층 큰 서고 · `cafe` 2층 북카페 사락 · `forum` 3층 토론방 맞불 · `scribe` 4층 필사실 꾹꾹 · `roof` 옥상 정원. 장소마다 바닥 0~1 비율 좌표를 쓴다.
  - 계단 문(`↑ 위층`·`↓ 아래층`)은 지어진 층 순서(`FLOORS`)에서 바로 위·아래 층으로 잇는다. 큰 서고는 다락 왼쪽 문이 위층 계단, 옥상은 계단 집이 아래층 계단이다.
  - **책 엘리베이터**: 층마다 하나. 다가가면 문이 열리고, 층 단추를 고르면 그 층 엘리베이터 앞에 내린다.
  - 큰 서고 오른쪽 벽 문은 모임방으로 나간다.
- **지하 서고 굴**: 큰 서고 앞 왼쪽 바닥 구멍(↓ 지하 굴)으로 내려간다. 흙벽에 책 굴 일곱, 가운데 받침 위에 이 문집이 떠 돈다(누르면 문집 쪽지), 그루터기 넷, 앞이 트인 굴방 둘, 오가는 책 광차, 빛나는 버섯·반딧불·물웅덩이. 해가 들지 않아 시간대와 상관없이 어둑하다.
- **필사실 꾹꾹**: 칸막이 1인 책상 여덟(스탠드, 타자기·원고지). 책상에 앉으면 상태가 저절로 '쓰는 중'이 되고 일어나면 돌아온다. 앉은 사람 자리에서 타자 소리. 조용한 층이라 남의 소리가 작게 들린다. 오른쪽 필사 벽에는 "필사: …"로 한 말이 종이에 적혀 최근 여섯이 붙는다(저장하지 않음). 천장에 종이학.
- **토론방 맞불**: 연단(조금 높은 무대, 서서 말하면 이 층 모두에게 크게 🎤), 발제 칠판(글감 질문, 누가 "발제: …"로 말하면 최근 셋이 붙는다. 저장하지 않음), 찬(왼쪽 초록)·반(오른쪽 주황) 의자 다섯씩, 벽난로와 안락의자, 구경꾼 벤치.
- **북카페 사락**: 창가 바(높은 의자), 둥근 탁자(앉으면 위 등이 밝아짐), 소파 자리, 카운터. 카운터에서 음료를 고르면 손에 컵을 들고 다닌다(`hold`: `americano`·`latte`·`cocoa`·`matcha`, 다른 사람에게도 보이고 다른 층에도 들고 간다).
- **층**(`level`): 0 바닥, 1 다락. 왼쪽 벽 계단으로 오른다. 길 찾기는 층마다 20cm 격자 + 계단 층(앞·뒤 끝에서만 이어짐)의 A*.
- **자리**(`seat`): 한 사람만 앉는다(먼저 앉은 사람이 이기고 늦은 쪽은 409). 의자·벤치·빈백·방석은 앉고, 다락 이불·옥상 해먹은 눕는다.
- **자세**(`pose`): `up`, `doze`(45초 가만히 있으면 꾸벅꾸벅), `sleep`(150초, 또는 낮잠 단추·이불·해먹). 움직이면 깬다.
- 말풍선은 가까운 사람 것이 크고, 먼 사람 것은 작고 흐리다. 다른 장소에 있는 사람 말은 알림으로만 뜬다.
- 날씨(맑음·비·눈)는 날짜로 정해 모두에게 같다. 옥상에 내리고, 비 오는 날은 큰 서고 창에도 빗줄기가 진다.
- 소리: 배경음(`ambience.js`, 서고에서는 저장하지 않음)과 효과음(`library-sound.js`, 녹음 없이 합성). 발소리는 꼬깃단마다 다르다.

### 데스크톱 펫

- `/pet`은 이 브라우저(펫)가 가진 문집 출입증(`ab_{code}` 쿠키)을 모두 읽어 문집마다 탭을 만든다. 개인 링크를 붙일 때마다 출입증이 하나씩 쌓인다(`/me/{token}?to=pet`).
- 문집마다 실시간 연결(SSE)을 하나씩 연다. 말풍선에는 문집이 둘 이상일 때 `[문집 이름]`을 붙인다.
- 우클릭 메뉴와 캐릭터 바꾸기는 펫이 띄우는 웹 화면에 있어서, 서버만 배포해도 예전 펫 앱에 반영된다.
- 설정은 따로 여는 설정 화면(`/pet/settings`)에 모은다. 펫 앱(0.5.0부터)은 이 화면을 보통 창으로 띄우고(우클릭 → 설정…, 메뉴 막대 → 설정…), 브라우저에서는 새 탭으로 열린다. 시스템 설정처럼 왼쪽 갈래·오른쪽 카드로 짜고, 카드 안은 "이름·설명 / 조작" 한 줄씩으로 통일한다. 갈래는 다섯이다.
  - 문집: 한 줄 요약(초대 링크 복사)을 누르면 바로 가기(모임방·문집 화면·서고·책갈피), 개인 링크, 참여자(엮은이의 내보내기·링크 다시 만들기), 펫에서 빼기(출입증만 지움), 문집 나가기(`POST /pet/settings/{code}/leave`)가 펼쳐진다. 아래에 문집 더하기.
  - 캐릭터: 문집마다 고른다(문집이 여럿이면 위에서 문집을 고른다).
  - 화면: 밝기·걸음 효과, 그리고 앱이 있을 때 펫 보이기·산책·제자리로.
  - 소리: 타자 소리·배경음.
  - 일반: 버전과 업데이트 확인, 로그인할 때 열기, 펫 끄기(앱이 있을 때만).
  - 화면·소리 값은 펫과 같은 `localStorage`에 쓰고 펫은 `storage` 이벤트로 바로 따라온다. 문집이 바뀌면 `pet-changed`를 써서 펫이 쓰던 말이 없을 때 다시 그린다. 앱 설정은 앱이 `window.petApp.settings`로 열어 준 통로가 있을 때만 보인다.
- 문집 나가기는 모집 중인 참여자만 할 수 있다(엮은이와 마감한 문집은 안 된다). 내보내기와 똑같이 그 사람의 글·답글·모임방 말·사진을 지운다.
- 설정 화면을 열 수 있으면 우클릭 메뉴는 문집 목록·설정·펫 끄기만 남긴다. 열 수 없는 예전 펫 앱에는 예전 항목(문집 열기·참여, 캐릭터, 배경음, 서고, 책갈피, 밝기, 걸음 효과, 펫에서 빼기)을 그대로 둔다(`data-legacy`).
- 배경음은 펫 화면(`ambience.js`)에서 Web Audio로 튼다. 녹음 8개(CC0, `static/sounds`)는 끝을 1.6초 겹쳐 이어 반복하고, 피아노·소음은 합성한다. 고른 소리·음량·재생 여부는 펫에 기억해 새로 고침·재시작 뒤에도 잇는다. 출처는 `docs/sound-credits.md`.
- 서버 판(`RoomHub.BUILD`, Render 커밋)을 `hello`와 `/pet/build`로 알린다. 펫·모임방 화면은 판이 바뀌면 쓰던 말이 없을 때 스스로 새로 고친다. 펫 앱도 5분마다 `/pet/build`를 보고, 접혀서 쉬고 있으면 새로 고친다.
- 펫 앱은 켤 때와 30분마다 GitHub 릴리스에서 새 버전을 찾아 받아 두고, 누르면(아니면 끌 때) 바꿔 끼운다. 받아 두면 화면 오른쪽 위에 작은 팝업(지금 업데이트 / 나중에)을 띄운다(0.5.1부터). 포커스는 뺏지 않고, '나중에'는 4시간 뒤 다시 묻는다.
- 소식·부르기 말풍선은 누를 때까지 남는 것(부르기·답글·마감 재촉)과 저절로 사라지는 것(말 9초, 나머지 소식 30초)이 있다.

## 8. 패키지

```
com.iq.anthology
├── anthology  Anthology, Contributor, AnthologyService, AnthologyRepository(+Jdbc)
├── essay      Essay, Reply, Shelf(읽기 규칙·책 순서), EssayService, EssayEvents, 저장소(+Jdbc)
├── activity   ActivityLog(+Jdbc), ActivityType, Funnel
├── room       Avatar, RoomMessage, RoomHub(SSE), RoomService, Mentions, RoomNews(소식·재촉), 저장소(+Jdbc)
├── book       Manuscript, ManuscriptFactory, EpubWriter, CoverArt, PdfBook, BookService
├── support    DomainException, ErrorType, Texts(글자 수·조사), IdentifierGenerator
└── web        AnthologyController, EditorController, DraftApiController, RoomController, ShelfView, ContributorCookies, ErrorPages
```

도메인 모델은 Spring에 의존하지 않는다.

## 9. 다음 단계 (이번 범위 밖)

- 공개 소개 페이지에서 구매 연결
- 마감일 알림 (메일) — 지금은 펫·모임방에 연결된 사람에게만 간다
- 책장의 "읽은 글" 표시를 기기 밖(서버)으로
