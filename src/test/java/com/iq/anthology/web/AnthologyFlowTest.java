package com.iq.anthology.web;

import static com.iq.anthology.Fixtures.LONG_BODY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.iq.anthology.essay.Essay;
import com.iq.anthology.room.RoomImage;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 문집 열기 → 참여 → 쓰기·제출 → 잠금 해제 → 마감 → EPUB까지 화면 흐름 전체. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:flow;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE")
@AutoConfigureMockMvc
class AnthologyFlowTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private com.iq.anthology.room.RoomImageRepository roomImages;
    @Autowired
    private com.iq.anthology.anthology.AnthologyService anthologyService;

    @Test
    void 첫_화면_탭_이름은_서비스_이름이_먼저다() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("<title>덕후감 | 책 덕후들의 독후감</title>")));
    }

    @Test
    void 독후감을_모아_한_권으로_엮는다() throws Exception {
        // 엮은이가 문집을 연다
        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "일단 나부터 읽어 봅니다")
                        .param("bookTitle", "리팩터링")
                        .param("bookAuthor", "마틴 파울러")
                        .param("nickname", "레오")
                        .param("realName", "한동희"))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        Cookie editor = opened.getResponse().getCookie("ab_" + code);
        assertThat(editor).isNotNull();
        assertThat(editor.isHttpOnly()).isTrue();

        // 감자가 초대 링크로 들어온다
        Cookie potato = mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "감자"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getCookie("ab_" + code);

        // 엮은이가 제출한다
        mvc.perform(post("/anthologies/{code}/essay", code).cookie(editor)
                        .param("title", "테스트가 나를 붙잡아 준 날").param("body", LONG_BODY).param("action", "submit"))
                .andExpect(status().is3xxRedirection());

        // 감자는 아직 제출 전: 책장에 제목은 보이지만 잠겨 있다
        String locked = mvc.perform(get("/anthologies/{code}", code).cookie(potato))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(locked).contains("테스트가 나를 붙잡아 준 날").contains("제출하면 열려요");

        // 엮은이 화면의 책장 링크에서 엮은이 글의 id를 얻는다
        String editorView = mvc.perform(get("/anthologies/{code}", code).cookie(editor))
                .andReturn().getResponse().getContentAsString();
        java.util.regex.Matcher link = java.util.regex.Pattern.compile("/essays/(\\d+)").matcher(editorView);
        assertThat(link.find()).isTrue();
        String editorEssay = link.group(1);

        // 자동 저장은 JSON으로 답한다
        String saved = mvc.perform(post("/anthologies/{code}/essay/autosave", code).cookie(potato)
                        .param("title", "가제").param("quote", "").param("body", "첫 줄"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(saved).contains("\"saved\":true");
        mvc.perform(post("/anthologies/{code}/essay/autosave", code)
                        .param("title", "가제").param("body", "첫 줄"))
                .andExpect(status().isForbidden());

        // 감자가 초안만 저장한 상태로 엮은이 글을 열면 403
        mvc.perform(post("/anthologies/{code}/essay", code).cookie(potato)
                .param("title", "코드보다 나를 먼저").param("body", "아직").param("action", "save"));
        mvc.perform(get("/anthologies/{code}/essays/{id}", code, editorEssay).cookie(potato))
                .andExpect(status().isForbidden());

        // 감자가 제출하면 열린다
        mvc.perform(post("/anthologies/{code}/essay", code).cookie(potato)
                        .param("title", "코드보다 나를 먼저").param("body", LONG_BODY).param("action", "submit"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/anthologies/{code}/essays/{id}", code, editorEssay).cookie(potato))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("레오(한동희)")));

        // 감자는 마감할 수 없고, 엮은이는 할 수 있다
        mvc.perform(post("/anthologies/{code}/close", code).cookie(potato))
                .andExpect(status().isForbidden());
        mvc.perform(post("/anthologies/{code}/close", code).cookie(editor))
                .andExpect(status().is3xxRedirection());

        // 감자가 맛보기를 허락하면 공개 소개 페이지에 그 한 편만 보인다
        String bookPage = mvc.perform(get("/anthologies/{code}/book", code).cookie(potato))
                .andReturn().getResponse().getContentAsString();
        String potatoEssay = idOf(bookPage, "/sample");
        // 한글만 있는 원고라 PDF에 못 찍는 글자를 알릴 일이 없다
        assertThat(bookPage).doesNotContain("찍히지 않는 글자");
        mvc.perform(post("/anthologies/{code}/essays/{id}/sample", code, potatoEssay).cookie(potato)
                        .param("allowed", "true"))
                .andExpect(status().is3xxRedirection());
        assertThat(mvc.perform(get("/anthologies/{code}/about", code)).andReturn().getResponse()
                .getContentAsString()).contains("맛보기 한 편");
        mvc.perform(post("/anthologies/{code}/essays/{id}/sample", code, potatoEssay).cookie(potato)
                .param("allowed", "false"));

        // 공개 소개 페이지에는 목차만 있고 본문은 없다
        String about = mvc.perform(get("/anthologies/{code}/about", code))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(about).contains("감자", "코드보다 나를 먼저").doesNotContain(LONG_BODY.strip());

        // 함께 쓴 사람은 EPUB을 받는다. 남은 못 받는다.
        mvc.perform(get("/anthologies/{code}/book.epub", code).cookie(potato))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/epub+zip"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")));
        mvc.perform(get("/anthologies/{code}/book.epub", code))
                .andExpect(status().isForbidden());

        // 인쇄용 PDF
        byte[] pdf = mvc.perform(get("/anthologies/{code}/book.pdf", code).cookie(editor))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }

    @Test
    void 인쇄용_글꼴에_없는_글자가_있으면_책_화면에서_알려_준다() throws Exception {
        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "글자 문집").param("bookTitle", "논어").param("nickname", "레오"))
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        Cookie editor = opened.getResponse().getCookie("ab_" + code);
        Cookie potato = mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "감자"))
                .andReturn().getResponse().getCookie("ab_" + code);
        // 한자와 악센트 글자는 본명조로 찍히니 알리지 않고, 이모지만 알린다
        mvc.perform(post("/anthologies/{code}/essay", code).cookie(editor)
                        .param("title", "孔子의 『論語』").param("body", LONG_BODY + " García Márquez도 읽었다 😀")
                        .param("action", "submit"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/anthologies/{code}/essay", code).cookie(potato)
                        .param("title", "두 번째 글").param("body", LONG_BODY + " 좋았다 🎉").param("action", "submit"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/anthologies/{code}/close", code).cookie(editor))
                .andExpect(status().is3xxRedirection());

        String bookPage = mvc.perform(get("/anthologies/{code}/book", code).cookie(potato))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(bookPage).contains("PDF에 그대로 찍히지 않는 글자가 있어요", "<span>😀</span>", "<span>🎉</span>")
                .doesNotContain("<span>孔</span>", "<span>í</span>");
        // PDF는 그 글자를 빼고 만들어진다
        byte[] pdf = mvc.perform(get("/anthologies/{code}/book.pdf", code).cookie(editor))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, java.nio.charset.StandardCharsets.ISO_8859_1)).contains("NotoSerifKR");
    }

    @Test
    void 엮은이는_참여자의_링크를_다시_만들고_내보낼_수_있다() throws Exception {
        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "두 번째 문집").param("bookTitle", "객체지향의 사실과 오해")
                        .param("nickname", "레오"))
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        Cookie editor = opened.getResponse().getCookie("ab_" + code);
        Cookie potato = mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "감자"))
                .andReturn().getResponse().getCookie("ab_" + code);

        String editorView = mvc.perform(get("/anthologies/{code}", code).cookie(editor))
                .andReturn().getResponse().getContentAsString();
        String potatoId = idOf(editorView, "/reissue");

        mvc.perform(post("/anthologies/{code}/contributors/{id}/reissue", code, potatoId).cookie(editor))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getFlashMap().get("reissuedUrl")).asString().contains("/me/"));
        // 옛 쿠키(옛 토큰)로는 더 이상 들어오지 못한다
        mvc.perform(post("/anthologies/{code}/essay", code).cookie(potato)
                        .param("title", "제목").param("body", "본문").param("action", "save"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/anthologies/{code}/contributors/{id}/remove", code, potatoId).cookie(editor))
                .andExpect(status().is3xxRedirection());
        assertThat(mvc.perform(get("/anthologies/{code}", code).cookie(editor)).andReturn().getResponse()
                .getContentAsString()).doesNotContain("/contributors/" + potatoId + "/");
    }

    @Test
    void 참여자는_모임방에서_이야기한다() throws Exception {
        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "모임방 문집").param("bookTitle", "데미안").param("nickname", "레오"))
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        Cookie editor = opened.getResponse().getCookie("ab_" + code);

        // 참여자가 아니면 참여 폼으로 보낸다
        mvc.perform(get("/anthologies/{code}/room", code))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl())
                        .isEqualTo("/anthologies/" + code));
        mvc.perform(post("/anthologies/{code}/room/messages", code).header("X-Room", "1").param("body", "몰래"))
                .andExpect(status().isForbidden());

        // 스크립트로 보내면 JSON, 폼으로 보내면 방으로 돌아온다
        mvc.perform(post("/anthologies/{code}/room/messages", code).cookie(editor).header("X-Room", "1")
                        .param("body", "어서 오세요 <b>"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"body\":\"어서 오세요 <b>\"")));
        mvc.perform(post("/anthologies/{code}/room/messages", code).cookie(editor).param("body", "두 번째 말"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/anthologies/{code}/room/messages", code).cookie(editor).header("X-Room", "1")
                        .param("body", " "))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/anthologies/{code}/room/typing", code).cookie(editor))
                .andExpect(status().isNoContent());
        // 부른 사람(@닉네임)은 mentions로, 읽은 자리는 read로
        mvc.perform(post("/anthologies/{code}/room/messages", code).cookie(editor).header("X-Room", "1")
                        .param("body", "@모두 반가워요"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"mentions\":[]")));
        mvc.perform(post("/anthologies/{code}/room/read", code).cookie(editor).param("upTo", "1"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/anthologies/{code}/room/read", code).param("upTo", "1"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/anthologies/{code}/room/position", code).cookie(editor).param("x", "0.3").param("y", "0.8"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/anthologies/{code}/room/position", code).param("x", "0.3").param("y", "0.8"))
                .andExpect(status().isForbidden());

        String page = mvc.perform(get("/anthologies/{code}/room", code).cookie(editor))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(page).contains("어서 오세요 &lt;b&gt;", "두 번째 말", "avatar-svg", "data-seat-x=\"0.5\"").doesNotContain("어서 오세요 <b>");
        assertThat(page).contains("꼬깃 서고로 가기", "/anthologies/" + code + "/library");

        // 꼬깃 서고: 참여자만 들어오고, 걷기·몸짓은 조용히 받는다(서고에 연결하지 않았으면 무시)
        assertThat(mvc.perform(get("/anthologies/{code}/library", code).cookie(editor))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .contains("꼬깃 서고", "data-spot=", "lib-gate", "avatar-svg", "글감 질문",
                        "/js/library-sound", "data-manual", "소리와 함께 들어가기", "data-do=\"sfx\"",
                        "/js/library3d", "data-do=\"nap\"", "data-do=\"jump\"", "data-do=\"run\"", "lib-cam", "모임방으로 갈까요?");
        mvc.perform(get("/anthologies/{code}/library", code))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/anthologies/{code}/library/spot", code).cookie(editor)
                        .param("x", "0.5").param("y", "0.8").param("seat", "bench-1").param("status", "write"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/anthologies/{code}/library/spot", code).cookie(editor)
                        .param("x", "0.2").param("y", "0.3").param("seat", "loft-futon")
                        .param("place", "hall").param("level", "1").param("pose", "sleep"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/anthologies/{code}/library/act", code).cookie(editor).param("act", "jump"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/anthologies/{code}/library/spot", code).param("x", "0.5").param("y", "0.8"))
                .andExpect(status().isForbidden());

        // 데스크톱 펫: 개인 링크에 ?to=pet을 붙이면 펫 화면으로, ?to=library면 꼬깃 서고로 간다
        String token = editor.getValue();
        mvc.perform(get("/me/{token}", token).param("to", "library"))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl())
                        .isEqualTo("/anthologies/" + code + "/library"));
        mvc.perform(get("/me/{token}", token).param("to", "pet"))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl())
                        .isEqualTo("/pet?focus=" + code));
        mvc.perform(get("/anthologies/{code}/pet", code))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl())
                        .isEqualTo("/pet?focus=" + code));
        // 책갈피: 남기고, 모음에서 보고, 이전 대화를 불러온다
        String said = mvc.perform(post("/anthologies/{code}/room/messages", code).cookie(editor).header("X-Room", "1")
                        .param("body", "걷는 장면이 오래 남았어요"))
                .andReturn().getResponse().getContentAsString();
        String saidId = said.replaceAll(".*\"id\":(\\d+).*", "$1");
        mvc.perform(post("/anthologies/{code}/room/messages/{id}/bookmark", code, saidId).cookie(editor))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"marked\":true")));
        mvc.perform(post("/anthologies/{code}/room/messages/{id}/bookmark", code, saidId))
                .andExpect(status().isForbidden());
        assertThat(mvc.perform(get("/anthologies/{code}/room/bookmarks", code).cookie(editor)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).contains("책갈피 모음", "걷는 장면이 오래 남았어요");
        mvc.perform(get("/anthologies/{code}/room/messages", code).cookie(editor).param("before", saidId)
                        .accept(org.springframework.http.MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"more\":false")));
        mvc.perform(post("/anthologies/{code}/room/chat-in-book", code).cookie(editor).param("include", "false"))
                .andExpect(status().is3xxRedirection());

        // 대화 속 바깥 링크는 안내 화면을 거쳐 사람이 눌러서 간다(http·https만)
        assertThat(mvc.perform(get("/out").param("url", "https://example.com/a?b=1")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString())
                .contains("바깥 사이트로 가요", "example.com", "href=\"https://example.com/a?b=1\"");
        mvc.perform(get("/out").param("url", "javascript:alert(1)")).andExpect(status().isUnprocessableEntity());
        assertThat(mvc.perform(get("/pet/build")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString()).isEqualTo(com.iq.anthology.room.RoomHub.BUILD);
        assertThat(mvc.perform(get("/pet").cookie(editor))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString())
                .contains("pet-avatar", "두 번째 말", "data-face=", "모임방 문집", "캐릭터 바꾸기", "걸음 효과",
                        "꼬깃 서고 가기", "data-library=\"/me/" + token + "?to=library\"");
        assertThat(mvc.perform(get("/pet"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString())
                .contains("연결된 문집이 없어요");

        // 펫 하나에 문집 여러 개: 다른 문집의 출입증도 있으면 탭이 둘
        MvcResult second = mvc.perform(post("/anthologies")
                        .param("title", "두 번째 펫 문집").param("bookTitle", "변신").param("nickname", "레오"))
                .andReturn();
        String secondLocation = second.getResponse().getRedirectedUrl();
        String secondCode = secondLocation.substring(secondLocation.lastIndexOf('/') + 1);
        Cookie secondPass = second.getResponse().getCookie("ab_" + secondCode);
        String both = mvc.perform(get("/pet").param("focus", secondCode).cookie(editor, secondPass))
                .andReturn().getResponse().getContentAsString();
        assertThat(both).contains("모임방 문집", "두 번째 펫 문집", "data-selected=\"" + secondCode + "\"");
        // 엉뚱한 출입증은 무시하고 지운다
        String stale = mvc.perform(get("/pet").cookie(editor, new Cookie("ab_nothing", "wrong")))
                .andExpect(header().stringValues("Set-Cookie", org.hamcrest.Matchers.hasItem(
                        org.hamcrest.Matchers.startsWith("ab_nothing=;"))))
                .andReturn().getResponse().getContentAsString();
        assertThat(stale).contains("모임방 문집");
        mvc.perform(post("/pet/leave").param("code", secondCode).cookie(secondPass))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.startsWith("ab_" + secondCode + "=;")));

        // 펫에서 바로 문집을 열고, 초대 링크로 참여한다
        MvcResult petOpened = mvc.perform(post("/pet/anthologies")
                        .param("title", "펫에서 연 문집").param("bookTitle", "이방인").param("nickname", "레오"))
                .andExpect(status().isOk())
                .andReturn();
        String petBody = petOpened.getResponse().getContentAsString();
        java.util.regex.Matcher petCode = java.util.regex.Pattern.compile("\"code\":\"([A-Za-z0-9]+)\"").matcher(petBody);
        assertThat(petCode.find()).isTrue();
        assertThat(petBody).contains("\"inviteUrl\":\"http://localhost/anthologies/" + petCode.group(1) + "\"");
        assertThat(petOpened.getResponse().getCookie("ab_" + petCode.group(1))).isNotNull();
        mvc.perform(post("/pet/anthologies").param("title", "제목만"))
                .andExpect(status().isUnprocessableEntity());
        Cookie joined = mvc.perform(post("/pet/join")
                        .param("invite", "http://localhost/anthologies/" + petCode.group(1) + "/room")
                        .param("nickname", "펫손님"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("ab_" + petCode.group(1));
        assertThat(joined).isNotNull();
        mvc.perform(post("/pet/join").cookie(joined).param("invite", petCode.group(1)).param("nickname", "또"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"already\":true")));
        mvc.perform(post("/pet/join").param("invite", "hello world").param("nickname", "감자"))
                .andExpect(status().isUnprocessableEntity());

        // 펫 안에서 캐릭터 바꾸기는 JSON으로 답한다
        mvc.perform(post("/anthologies/{code}/avatar", code).cookie(editor).header("X-Room", "1")
                        .param("critter", "frog"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"critter\":\"frog\"")));
        mvc.perform(post("/anthologies/{code}/avatar", code).cookie(editor).header("X-Room", "1")
                        .param("critter", "zzz"))
                .andExpect(status().isUnprocessableEntity());

        // 캐릭터 고르기: 그림, 고르기 화면, 저장하면 모임방에 새 얼굴
        mvc.perform(get("/avatars/v4/{slug}.svg", "snail"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith("image/svg+xml")));
        mvc.perform(get("/avatars/v4/{slug}.svg", "nope")).andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/avatars/v3/{style}.svg", "c8b4e2m3x5k1")).andExpect(status().isOk()); // 예전 주소도 열린다
        assertThat(mvc.perform(get("/anthologies/{code}/avatar", code).cookie(editor))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .contains("내 캐릭터", "꽥이", "처음 받은 친구", "/avatars/v4/frog.svg");
        mvc.perform(post("/anthologies/{code}/avatar", code).cookie(editor)
                        .param("critter", "snail").param("back", "room"))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getFlashMap().get("notice")).asString().contains("느릿"))
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl())
                        .isEqualTo("/anthologies/" + code + "/room"));
        assertThat(mvc.perform(get("/anthologies/{code}/room", code).cookie(editor)).andReturn().getResponse()
                .getContentAsString()).contains(com.iq.anthology.room.Avatar.svg(com.iq.anthology.room.Critter.SNAIL));
        mvc.perform(post("/anthologies/{code}/avatar", code).cookie(editor).param("critter", "unicorn"))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getFlashMap().get("error")).asString().contains("없는 캐릭터"));
        // 비워서 보내면 처음 받은 친구로 돌아간다
        mvc.perform(post("/anthologies/{code}/avatar", code).cookie(editor).param("critter", ""))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getFlashMap().get("notice")).asString().contains("뒤뚱이에요"));

        // 꼬깃단 소개와 펫 설치 안내는 누구나 본다
        assertThat(mvc.perform(get("/characters")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString())
                .contains("꼬깃단", "조금씩 서툰 친구들", "뒤뚱", "느릿", "바위뛰기펭귄", "덕후감 대표", "인내심 전무", "프리허그 담당", "/pet/install.sh", "/pet/install.ps1")
                .doesNotContain("이름은 옛날 그대로");

        // 설치 스크립트를 내려준다
        assertThat(mvc.perform(get("/pet/install.sh")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).contains("BookReportPet.app");
        mvc.perform(get("/pet/install.ps1")).andExpect(status().isOk());

        // 문집 화면의 참여자 목록에 마지막 접속이 보인다
        Cookie guest = mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "손님"))
                .andReturn().getResponse().getCookie("ab_" + code);
        assertThat(mvc.perform(get("/anthologies/{code}", code).cookie(guest))
                .andReturn().getResponse().getContentAsString())
                .contains("class=\"seen", "/pet/install.sh | bash", "내 개인 링크");
        assertThat(mvc.perform(get("/anthologies/{code}", code)).andReturn().getResponse().getContentAsString())
                .doesNotContain("pet-install-mac"); // 참여자가 아니면 개인 링크·펫 안내가 없다

        // 실시간 연결은 이벤트 스트림으로 열린다
        mvc.perform(get("/anthologies/{code}/room/stream", code).cookie(editor))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.request().asyncStarted())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith("text/event-stream")));
    }

    /** 응답 HTML에서 "/{id}{suffix}" 꼴 링크의 id를 꺼낸다. */
    private static String idOf(String html, String suffix) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("/(\\d+)" + java.util.regex.Pattern.quote(suffix))
                .matcher(html);
        assertThat(matcher.find()).as(suffix + " 링크").isTrue();
        return matcher.group(1);
    }

    @Test
    void 규칙을_어기면_입력값을_들고_폼으로_돌아간다() throws Exception {
        mvc.perform(post("/anthologies").param("title", "제목").param("bookTitle", "").param("nickname", "레오"))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/anthologies/new"))
                .andExpect(result -> assertThat(result.getFlashMap().get("error")).asString().contains("책 제목"));
    }

    @Test
    void 없는_문집은_404다() throws Exception {
        mvc.perform(get("/anthologies/{code}", "nothing")).andExpect(status().isNotFound());
    }

    @Test
    void 남의_출입증은_밖에서_지우거나_바꿔치기할_수_없다() throws Exception {
        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "출입증 지키기")
                        .param("bookTitle", "리팩터링")
                        .param("nickname", "레오"))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        String pass = "ab_" + code;
        Cookie editor = opened.getResponse().getCookie(pass);
        Cookie potato = mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "감자"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getCookie(pass);

        // 다른 사이트에서 보낸 상태 변경 요청은 받지 않는다(브라우저가 알려 주는 출처로 가린다)
        mvc.perform(post("/pet/leave").param("code", code).cookie(editor).header("Sec-Fetch-Site", "cross-site"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Set-Cookie"));
        mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "침입자")
                        .header("Sec-Fetch-Site", "cross-site"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Set-Cookie"));
        mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "침입자")
                        .header("Origin", "https://evil.example"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "침입자")
                        .header("Origin", "null"))
                .andExpect(status().isForbidden());
        // 같은 사이트의 요청과 읽기 요청은 그대로 된다
        mvc.perform(post("/anthologies/{code}/room/typing", code).cookie(editor)
                        .header("Sec-Fetch-Site", "same-origin").header("Origin", "http://localhost"))
                .andExpect(status().is2xxSuccessful());
        mvc.perform(get("/anthologies/{code}", code).header("Sec-Fetch-Site", "cross-site"))
                .andExpect(status().isOk());
        assertThat(mvc.perform(get("/anthologies/{code}", code).cookie(editor)).andReturn().getResponse()
                .getContentAsString()).doesNotContain("침입자");

        // 출입증 없이 온 요청으로는 출입증이 지워지지 않는다
        mvc.perform(post("/pet/leave").param("code", code))
                .andExpect(status().isNoContent())
                .andExpect(header().doesNotExist("Set-Cookie"));
        mvc.perform(post("/pet/leave").param("code", "a b;c"))
                .andExpect(status().isNoContent())
                .andExpect(header().doesNotExist("Set-Cookie"));

        // 남의 개인 링크를 눌러도 내 출입증은 그대로다. 바꿀지 먼저 묻는다
        String asked = mvc.perform(get("/me/{token}", potato.getValue()).cookie(editor))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn().getResponse().getContentAsString();
        assertThat(asked).contains("레오").contains("감자").contains("/me/" + editor.getValue());
        // 데스크톱 펫은 화면을 띄울 수 없으니 묻지 않고 붙인 링크로 바꾼다
        mvc.perform(get("/me/{token}", potato.getValue()).param("to", "pet").cookie(editor)
                        .header("User-Agent", "Mozilla/5.0 BookReportPet/0.4.9 Chrome/130.0 Electron/33.2.1 Safari/537.36"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().exists("Set-Cookie"));
        // 바꾸겠다고 하면 바뀐다
        assertThat(mvc.perform(post("/me/{token}", potato.getValue()).cookie(editor))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getCookie(pass).getValue()).isEqualTo(potato.getValue());
        // 출입증이 없는 브라우저와 같은 사람의 링크는 묻지 않고 들어간다
        mvc.perform(get("/me/{token}", potato.getValue()))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().exists("Set-Cookie"));
        mvc.perform(get("/me/{token}", potato.getValue()).cookie(potato))
                .andExpect(status().is3xxRedirection());

        // 이미 들어와 있는 사람이 참여를 또 보내도 새 사람이 생기지 않고 출입증도 그대로다
        mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "감자둘").cookie(potato))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().doesNotExist("Set-Cookie"));
        assertThat(mvc.perform(get("/anthologies/{code}", code).cookie(editor)).andReturn().getResponse()
                .getContentAsString()).doesNotContain("감자둘");

        // 내 출입증을 가진 요청이면 펫에서 뺄 수 있다
        Cookie cleared = mvc.perform(post("/pet/leave").param("code", code).cookie(potato))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(pass);
        assertThat(cleared.getMaxAge()).isZero();
    }

    @Test
    void 되돌려_보내는_폼은_잘라서만_세션에_담는다() throws Exception {
        // 검증에 실패한 입력은 오류와 함께 되돌려 보내려고 세션에 잠깐 담는다. 통째로 담으면 요청 몇백 번에 메모리가 찬다
        MvcResult rejected = mvc.perform(post("/anthologies")
                        .param("title", "가".repeat(200_000))
                        .param("bookTitle", "나".repeat(200_000))
                        .param("nickname", "다".repeat(200_000)))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        Forms.OpenAnthology kept = (Forms.OpenAnthology) rejected.getFlashMap().get("form");
        assertThat(kept.getTitle()).hasSize(Forms.SHORT_FIELD_KEEP);
        assertThat(kept.getBookTitle()).hasSize(Forms.SHORT_FIELD_KEEP);
        assertThat(kept.getNickname()).hasSize(Forms.SHORT_FIELD_KEEP);

        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "폼 지키기").param("bookTitle", "리팩터링").param("nickname", "레오"))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        Cookie editor = opened.getResponse().getCookie("ab_" + code);

        Forms.Join joining = (Forms.Join) mvc.perform(post("/anthologies/{code}/contributors", code)
                        .param("nickname", "라".repeat(200_000)))
                .andExpect(status().is3xxRedirection())
                .andReturn().getFlashMap().get("joinForm");
        assertThat(joining.getNickname()).hasSize(Forms.SHORT_FIELD_KEEP);

        // 조금 넘겨 쓴 독후감은 고쳐 쓸 수 있게 그대로 돌아온다
        String over = "마".repeat(Essay.BODY_MAX + 500);
        Forms.WriteEssay returned = (Forms.WriteEssay) mvc.perform(post("/anthologies/{code}/essay", code)
                        .cookie(editor).param("title", "제목").param("body", over).param("action", "submit"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getFlashMap().get("essayForm");
        assertThat(returned.getBody()).isEqualTo(over);
        // 터무니없이 큰 본문은 잘린다
        Forms.WriteEssay clipped = (Forms.WriteEssay) mvc.perform(post("/anthologies/{code}/essay", code)
                        .cookie(editor).param("title", "제목").param("quote", "바".repeat(100_000))
                        .param("body", "마".repeat(400_000)).param("action", "submit"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getFlashMap().get("essayForm");
        assertThat(clipped.getBody()).hasSize(Essay.BODY_MAX * 2);
        assertThat(clipped.getQuote()).hasSize(Essay.QUOTE_MAX * 2);
    }

    @Test
    void 모임방에_사진을_보내고_참여한_사람만_본다() throws Exception {
        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "사진 문집").param("bookTitle", "데미안").param("nickname", "레오"))
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        Cookie editor = opened.getResponse().getCookie("ab_" + code);
        Cookie potato = mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "감자"))
                .andReturn().getResponse().getCookie("ab_" + code);
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 9, 8, 7, (byte) 0xFF, (byte) 0xD9};

        // 감자가 사진에 말을 곁들여 보낸다
        String sent = mvc.perform(multipart("/anthologies/{code}/room/messages", code)
                        .file(new MockMultipartFile("image", "photo.jpg", "image/jpeg", jpeg))
                        .param("body", "표지가 예뻐요").param("width", "640").param("height", "480")
                        .header("X-Room", "1").cookie(potato))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(sent).contains("\"body\":\"표지가 예뻐요\"").contains("\"width\":640").contains("\"height\":480");
        String imageId = sent.replaceAll(".*\"image\":\\{[^}]*\"id\":(\\d+).*", "$1");
        String imageUrl = "/anthologies/" + code + "/room/images/" + imageId;
        // 말 없이 사진만 보내도 된다
        mvc.perform(multipart("/anthologies/{code}/room/messages", code)
                        .file(new MockMultipartFile("image", "photo.jpg", "image/jpeg", jpeg))
                        .param("width", "10").param("height", "10").header("X-Room", "1").cookie(editor))
                .andExpect(status().isOk());

        // 참여한 사람은 사진을 받는다. 브라우저만 오래 들고 있고 중간 서버는 들고 있지 못한다
        mvc.perform(get(imageUrl).cookie(editor))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("private")))
                .andExpect(content().bytes(jpeg));
        // 참여하지 않은 사람과 다른 문집의 사람은 받지 못한다
        mvc.perform(get(imageUrl)).andExpect(status().isForbidden());
        MvcResult other = mvc.perform(post("/anthologies")
                        .param("title", "남의 문집").param("bookTitle", "데미안").param("nickname", "남"))
                .andReturn();
        String otherLocation = other.getResponse().getRedirectedUrl();
        String otherCode = otherLocation.substring(otherLocation.lastIndexOf('/') + 1);
        mvc.perform(get("/anthologies/{code}/room/images/{id}", otherCode, imageId)
                        .cookie(other.getResponse().getCookie("ab_" + otherCode)))
                .andExpect(status().isNotFound());

        // 방 화면과 이전 대화에도 사진이 실린다
        assertThat(mvc.perform(get("/anthologies/{code}/room", code).cookie(editor)).andReturn().getResponse()
                .getContentAsString()).contains("src=\"" + imageUrl + "\"").contains("표지가 예뻐요");
        assertThat(mvc.perform(get("/anthologies/{code}/room/messages", code).cookie(editor)
                        .header("Accept", "application/json")).andReturn().getResponse().getContentAsString())
                .contains("\"image\":{").contains("\"id\":" + imageId);

        // 사진이 아닌 파일, 참여하지 않은 사람의 사진은 받지 않는다
        mvc.perform(multipart("/anthologies/{code}/room/messages", code)
                        .file(new MockMultipartFile("image", "x.svg", "image/svg+xml", "<svg/>".getBytes()))
                        .param("width", "10").param("height", "10").header("X-Room", "1").cookie(editor))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(multipart("/anthologies/{code}/room/messages", code)
                        .file(new MockMultipartFile("image", "photo.jpg", "image/jpeg", jpeg))
                        .param("width", "10").param("height", "10").header("X-Room", "1"))
                .andExpect(status().isForbidden());

        // 내보낸 사람의 사진은 함께 지운다
        String editorView = mvc.perform(get("/anthologies/{code}", code).cookie(editor))
                .andReturn().getResponse().getContentAsString();
        String potatoId = editorView.replaceAll("(?s).*contributors/(\\d+)/remove.*", "$1");
        mvc.perform(post("/anthologies/{code}/contributors/{id}/remove", code, potatoId).cookie(editor))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(imageUrl).cookie(editor)).andExpect(status().isNotFound());
    }

    @Test
    void 모임방_사진은_문집마다_보관_한도가_있다() throws Exception {
        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "사진 한도").param("bookTitle", "데미안").param("nickname", "레오"))
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        Cookie editor = opened.getResponse().getCookie("ab_" + code);
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, (byte) 0xFF, (byte) 0xD9};
        var anthology = anthologyService.get(code);
        for (int i = 0; i < RoomImage.MAX_PER_ANTHOLOGY; i++) {
            roomImages.save(RoomImage.of(anthology.id(), anthology.editor().id(), jpeg, 10, 10,
                    java.time.LocalDateTime.now()));
        }

        // 한도가 찬 문집은 사진을 더 받지 않는다. 글은 그대로 보낼 수 있다
        String refused = mvc.perform(multipart("/anthologies/{code}/room/messages", code)
                        .file(new MockMultipartFile("image", "photo.jpg", "image/jpeg", jpeg))
                        .param("width", "10").param("height", "10").header("X-Room", "1").cookie(editor))
                .andExpect(status().isUnprocessableEntity())
                .andReturn().getResponse().getContentAsString();
        assertThat(refused).contains("최대 " + RoomImage.MAX_PER_ANTHOLOGY + "장");
        assertThat(roomImages.countByAnthology(anthology.id())).isEqualTo(RoomImage.MAX_PER_ANTHOLOGY);
        mvc.perform(post("/anthologies/{code}/room/messages", code).cookie(editor).header("X-Room", "1")
                        .param("body", "글은 보낼 수 있어요"))
                .andExpect(status().isOk());
    }

    @Test
    void 오래_열어_둔_화면의_저장은_더_새로운_글을_덮어쓰지_않는다() throws Exception {
        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "덮어쓰기 막기").param("bookTitle", "데미안").param("nickname", "레오"))
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        Cookie editor = opened.getResponse().getCookie("ab_" + code);
        String autosave = "/anthologies/" + code + "/essay/autosave";

        // 휴대폰 화면이 글을 처음 저장한다(이 화면이 아는 저장 시각이 base가 된다)
        String first = mvc.perform(post(autosave).cookie(editor).param("title", "가제").param("body", "짧은 초안")
                        .param("base", "0").param("editor", "phone"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String phoneBase = first.replaceAll(".*\"savedAtMillis\":(\\d+).*", "$1");
        Thread.sleep(5);

        // 노트북에서 이어 써서 훨씬 길게 고친다(노트북은 화면을 새로 열어 휴대폰의 저장 시각을 안다)
        String longer = "노트북에서 한참 더 쓴 글. ".repeat(40);
        String second = mvc.perform(post(autosave).cookie(editor).param("title", "제목을 정했다").param("body", longer)
                        .param("base", phoneBase).param("editor", "laptop"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String laptopBase = second.replaceAll(".*\"savedAtMillis\":(\\d+).*", "$1");
        Thread.sleep(5);

        // 며칠 전 열어 둔 휴대폰 화면에서 한 글자를 친다. 자동 저장은 거절되고 노트북의 글이 남는다
        String refused = mvc.perform(post(autosave).cookie(editor).param("title", "가제").param("body", "짧은 초안!")
                        .param("base", phoneBase).param("editor", "phone"))
                .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
        assertThat(refused).contains("\"saved\":false").contains("\"conflict\":true")
                .contains("\"savedAtMillis\":" + laptopBase);
        assertThat(mvc.perform(get("/anthologies/{code}/write", code).cookie(editor)).andReturn().getResponse()
                .getContentAsString()).contains("노트북에서 한참 더 쓴 글").doesNotContain("짧은 초안!");

        // 버튼으로 저장해도 마찬가지다. 쓰던 글은 화면에 되돌려 주고, 한 번 더 누르면 그때는 덮어쓴다
        mvc.perform(post("/anthologies/{code}/essay", code).cookie(editor).param("title", "가제")
                        .param("body", "짧은 초안!").param("action", "save").param("base", phoneBase)
                        .param("editor", "phone"))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getFlashMap().get("error")).asString().contains("더 최근에"));
        assertThat(mvc.perform(get("/anthologies/{code}/write", code).cookie(editor)).andReturn().getResponse()
                .getContentAsString()).contains("노트북에서 한참 더 쓴 글");

        // 같은 화면이 연달아 보낸 저장은 앞 저장의 답을 받기 전이라 base가 옛것이어도 받는다
        mvc.perform(post(autosave).cookie(editor).param("title", "제목을 정했다").param("body", longer + " 더.")
                        .param("base", phoneBase).param("editor", "laptop"))
                .andExpect(status().isOk());
        // 어느 쪽이 최신인지 알고 덮어쓰는 것(최신 저장 시각을 base로)은 받는다
        String latest = mvc.perform(post(autosave).cookie(editor).param("title", "제목을 정했다")
                        .param("body", longer + " 더더.").param("base", phoneBase).param("editor", "laptop"))
                .andReturn().getResponse().getContentAsString().replaceAll(".*\"savedAtMillis\":(\\d+).*", "$1");
        Thread.sleep(5);
        mvc.perform(post(autosave).cookie(editor).param("title", "가제").param("body", "휴대폰 글로 덮어쓰기로 했다")
                        .param("base", latest).param("editor", "phone"))
                .andExpect(status().isOk());
        // base를 보내지 않는 예전 화면은 전처럼 저장된다
        mvc.perform(post(autosave).cookie(editor).param("title", "가제").param("body", "예전 화면"))
                .andExpect(status().isOk());
    }

    @Test
    void 펫_설정에서_문집을_관리한다() throws Exception {
        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "설정 문집").param("bookTitle", "데미안").param("nickname", "레오"))
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        Cookie editor = opened.getResponse().getCookie("ab_" + code);
        Cookie potato = mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "감자"))
                .andReturn().getResponse().getCookie("ab_" + code);
        Cookie goguma = mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "고구마"))
                .andReturn().getResponse().getCookie("ab_" + code);

        // 출입증이 없으면 빈 화면, 있으면 그 문집이 보인다. 엮은이에게만 내보내기가 보인다
        mvc.perform(get("/pet/settings")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("연결된 문집이 없어요")));
        String editorView = mvc.perform(get("/pet/settings").cookie(editor)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(editorView).contains("설정 문집", "data-act=\"remove\"", "엮은이는 문집에서 나갈 수 없어요");
        assertThat(editorView).doesNotContain("data-act=\"leave\"");
        String potatoView = mvc.perform(get("/pet/settings").cookie(potato))
                .andReturn().getResponse().getContentAsString();
        assertThat(potatoView).contains("data-act=\"leave\"").doesNotContain("data-act=\"remove\"");
        java.util.regex.Matcher member = java.util.regex.Pattern
                .compile("data-member=\"(\\d+)\" data-name=\"고구마\"").matcher(editorView);
        assertThat(member.find()).isTrue();
        String gogumaId = member.group(1);

        // 참여자는 남을 내보내지 못하고, 엮은이는 나가지 못한다
        mvc.perform(post("/pet/settings/{code}/members/{id}/remove", code, gogumaId).cookie(potato))
                .andExpect(status().isForbidden());
        mvc.perform(post("/pet/settings/{code}/leave", code).cookie(editor))
                .andExpect(status().isUnprocessableEntity());
        // 다른 사이트가 시킨 요청은 막힌다
        mvc.perform(post("/pet/settings/{code}/leave", code).cookie(potato).header("Sec-Fetch-Site", "cross-site"))
                .andExpect(status().isForbidden());

        // 엮은이가 링크를 다시 만들면 옛 출입증은 막힌다
        mvc.perform(post("/pet/settings/{code}/members/{id}/reissue", code, gogumaId).cookie(editor))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/me/")));
        mvc.perform(get("/anthologies/{code}/room", code).cookie(goguma)).andExpect(status().is3xxRedirection());
        mvc.perform(post("/pet/settings/{code}/members/{id}/remove", code, gogumaId).cookie(editor))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("고구마")));

        // 스스로 나가면 출입증이 지워지고 문집에서도 빠진다
        mvc.perform(post("/anthologies/{code}/room/messages", code).cookie(potato).header("X-Room", "1")
                        .param("body", "곧 나가요"))
                .andExpect(status().isOk());
        MvcResult left = mvc.perform(post("/pet/settings/{code}/leave", code).cookie(potato))
                .andExpect(status().isOk()).andReturn();
        assertThat(left.getResponse().getCookie("ab_" + code).getMaxAge()).isZero();
        String after = mvc.perform(get("/pet/settings").cookie(editor)).andReturn().getResponse().getContentAsString();
        assertThat(after).contains("data-member-count>1명<").doesNotContain("감자");
        assertThat(mvc.perform(get("/anthologies/{code}/room", code).cookie(editor)).andReturn().getResponse()
                .getContentAsString()).doesNotContain("곧 나가요");

        // 개인 링크로 모임방에 바로 들어간다(설정의 '모임방 열기')
        assertThat(editorView).contains("?to=library", "?to=bookmarks");
        mvc.perform(get("/me/{token}", editor.getValue()).param("to", "bookmarks"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .redirectedUrl("/anthologies/" + code + "/room/bookmarks"));
        mvc.perform(get("/me/{token}", editor.getValue()).param("to", "room"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl("/anthologies/" + code + "/room"));
    }

    @Test
    void 둘이_번갈아_소설을_쓰고_완결하면_책으로_받는다() throws Exception {
        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "둘이서").param("bookTitle", "데미안").param("nickname", "레오"))
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        Cookie leo = opened.getResponse().getCookie("ab_" + code);
        Cookie potato = mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "감자"))
                .andReturn().getResponse().getCookie("ab_" + code);
        Cookie cloud = mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "구름"))
                .andReturn().getResponse().getCookie("ab_" + code);
        String novels = "/anthologies/" + code + "/novels";

        // 참여자가 아니면 문집 화면으로 돌려보내고, 참여자는 빈 목록과 시작 칸을 본다
        mvc.perform(get(novels)).andExpect(status().is3xxRedirection());
        String empty = mvc.perform(get(novels).cookie(leo)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(empty).contains("아직 시작한 소설이 없어요", "처음 이어 쓰는 사람과", "감자", "구름");
        assertThat(mvc.perform(get("/anthologies/{code}", code).cookie(leo)).andReturn().getResponse()
                .getContentAsString()).contains(novels);

        // 제목이 없으면 쓰던 첫 대목을 들고 돌아온다
        MvcResult rejected = mvc.perform(post(novels).cookie(leo).param("title", " ").param("body", "비가 오는 날이었다."))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(rejected.getFlashMap().get("error")).asString().contains("제목");

        // 짝을 비워 두고 시작한다. 시작한 사람은 연달아 쓸 수 없다
        String novel = mvc.perform(post(novels).cookie(leo).param("title", "우산 가게").param("body", "비가 오는 날이었다."))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        assertThat(novel).startsWith(novels + "/");
        MvcResult twice = mvc.perform(post(novel + "/passages").cookie(leo).param("body", "또 내가 쓴다."))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(twice.getFlashMap().get("error")).asString().contains("상대가 이어 쓸 차례");
        assertThat(((Forms.Draft) twice.getFlashMap().get("draft")).getBody()).isEqualTo("또 내가 쓴다.");

        // 처음 이어 쓴 감자가 짝이 된다. 구름은 읽기만 한다
        String beforePotato = mvc.perform(get(novel).cookie(potato)).andReturn().getResponse().getContentAsString();
        assertThat(beforePotato).contains("이어 쓰면 이 소설의 짝이 돼요", "name=\"body\"");
        mvc.perform(post(novel + "/passages").cookie(potato).param("body", "가게 문이 열렸다."))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(novel + "/passages").cookie(cloud).param("body", "끼어들기"))
                .andExpect(status().isForbidden());
        String cloudView = mvc.perform(get(novel).cookie(cloud)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(cloudView).contains("두 사람이 쓰는 소설이에요", "비가 오는 날이었다.", "가게 문이 열렸다.")
                .doesNotContain("name=\"body\"");

        // 감자는 방금 쓴 대목을 고칠 수 있고, 레오의 차례가 됐다
        String potatoView = mvc.perform(get(novel).cookie(potato)).andReturn().getResponse().getContentAsString();
        assertThat(potatoView).contains("레오님이 쓸 차례예요", "방금 쓴 대목 고치기");
        java.util.regex.Matcher passage = java.util.regex.Pattern.compile("/passages/(\\d+)").matcher(potatoView);
        assertThat(passage.find()).isTrue();
        mvc.perform(post(novel + "/passages/" + passage.group(1)).cookie(potato).param("body", "가게 문이 조용히 열렸다."))
                .andExpect(status().is3xxRedirection());
        String leoView = mvc.perform(get(novel).cookie(leo)).andReturn().getResponse().getContentAsString();
        assertThat(leoView).contains("내 차례예요", "가게 문이 조용히 열렸다.", "레오 × 감자");
        String markBefore = mvc.perform(get(novel + "/state").cookie(leo)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // 완결 전에는 책으로 받을 수 없다
        mvc.perform(get(novel + "/novel.epub").cookie(leo)).andExpect(status().isUnprocessableEntity());

        // 레오가 끝내자고 하고, 감자가 좋다고 하면 완결된다
        mvc.perform(post(novel + "/end").cookie(leo)).andExpect(status().is3xxRedirection());
        assertThat(mvc.perform(get(novel + "/state").cookie(leo)).andReturn().getResponse().getContentAsString())
                .isNotEqualTo(markBefore);
        assertThat(mvc.perform(get(novel).cookie(potato)).andReturn().getResponse().getContentAsString())
                .contains("레오님이 여기서 끝내자고 해요");
        mvc.perform(post(novel + "/end").cookie(cloud)).andExpect(status().isForbidden());
        mvc.perform(post(novel + "/end").cookie(potato)).andExpect(status().is3xxRedirection());
        String finished = mvc.perform(get(novel).cookie(cloud)).andReturn().getResponse().getContentAsString();
        assertThat(finished).contains("완결했어요", "novel.epub", "novel.pdf").doesNotContain("name=\"body\"");
        MvcResult late = mvc.perform(post(novel + "/passages").cookie(leo).param("body", "후일담"))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(late.getFlashMap().get("error")).asString().contains("완결한 소설");

        // 참여자는 책으로 받는다(EPUB은 zip, PDF는 %PDF로 시작한다). 밖에서는 못 받는다
        byte[] epub = mvc.perform(get(novel + "/novel.epub").cookie(cloud)).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".epub")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(epub, 0, 2, java.nio.charset.StandardCharsets.ISO_8859_1)).isEqualTo("PK");
        byte[] pdf = mvc.perform(get(novel + "/novel.pdf").cookie(leo)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1)).isEqualTo("%PDF");
        mvc.perform(get(novel + "/novel.epub")).andExpect(status().isForbidden());

        // 목록에는 완결로 보이고, 감자를 내보내면 함께 쓰던 소설도 지워진다
        assertThat(mvc.perform(get(novels).cookie(leo)).andReturn().getResponse().getContentAsString())
                .contains("우산 가게", "완결", "레오 × 감자 · 2대목");
        String editorView = mvc.perform(get("/pet/settings").cookie(leo)).andReturn().getResponse().getContentAsString();
        assertThat(editorView).contains("?to=novels");
        java.util.regex.Matcher member = java.util.regex.Pattern
                .compile("data-member=\"(\\d+)\" data-name=\"감자\"").matcher(editorView);
        assertThat(member.find()).isTrue();
        mvc.perform(post("/pet/settings/{code}/members/{id}/remove", code, member.group(1)).cookie(leo))
                .andExpect(status().isOk());
        mvc.perform(get(novel).cookie(leo)).andExpect(status().isNotFound());
        mvc.perform(get("/me/{token}", leo.getValue()).param("to", "novels"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl(novels));
    }

    @Test
    void 소설의_등장인물을_만들고_관계를_이어_책에_싣는다() throws Exception {
        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "둘이서").param("bookTitle", "데미안").param("nickname", "레오"))
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        Cookie leo = opened.getResponse().getCookie("ab_" + code);
        Cookie potato = mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "감자"))
                .andReturn().getResponse().getCookie("ab_" + code);
        Cookie cloud = mvc.perform(post("/anthologies/{code}/contributors", code).param("nickname", "구름"))
                .andReturn().getResponse().getCookie("ab_" + code);
        String novel = mvc.perform(post("/anthologies/{code}/novels", code).cookie(leo)
                        .param("title", "우산 가게").param("body", "비가 오는 날이었다."))
                .andReturn().getResponse().getRedirectedUrl();
        mvc.perform(post(novel + "/passages").cookie(potato).param("body", "가게 문이 열렸다."))
                .andExpect(status().is3xxRedirection());
        String cast = novel + "/cast";

        // 빈 수첩. 쓰는 사람에게는 더하는 칸이, 구경꾼에게는 읽기 안내가 보인다
        assertThat(mvc.perform(get(novel).cookie(leo)).andReturn().getResponse().getContentAsString())
                .contains("등장인물과 관계도 만들기");
        assertThat(mvc.perform(get(cast).cookie(leo)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString()).contains("아직 인물이 없어요", "id=\"add\"");
        assertThat(mvc.perform(get(cast).cookie(cloud)).andReturn().getResponse().getContentAsString())
                .contains("소설을 쓰는 두 사람만 고칠 수 있어요").doesNotContain("id=\"add\"");

        // 인물을 더한다. 이름이 없으면 쓰던 것을 들고 돌아온다
        MvcResult nameless = mvc.perform(post(cast + "/characters").cookie(leo).param("name", " ").param("summary", "소개만"))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(nameless.getFlashMap().get("error")).asString().contains("이름");
        assertThat(((Forms.Person) nameless.getFlashMap().get("person")).getSummary()).isEqualTo("소개만");
        mvc.perform(post(cast + "/characters").cookie(leo).param("name", "주인").param("summary", "우산을 판 적 없는 사람")
                        .param("traits", "말수 적은, 고집 센").param("want", "우산이 돌아오는 것").param("fear", "비가 그치는 것"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(cast + "/characters").cookie(potato).param("name", "손님"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(cast + "/characters").cookie(cloud).param("name", "끼어든 사람"))
                .andExpect(status().isForbidden());
        MvcResult duplicate = mvc.perform(post(cast + "/characters").cookie(potato).param("name", "주인"))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(duplicate.getFlashMap().get("error")).asString().contains("이미 있는 이름");

        String page = mvc.perform(get(cast).cookie(potato)).andReturn().getResponse().getContentAsString();
        java.util.regex.Matcher ids = java.util.regex.Pattern.compile("class=\"cast-node\"[^>]*data-id=\"(\\d+)\"").matcher(page);
        assertThat(ids.find()).isTrue();
        String owner = ids.group(1);
        assertThat(ids.find()).isTrue();
        String guest = ids.group(1);
        assertThat(page).contains("말수 적은", "우산이 돌아오는 것", "data-cast-board", "관계 잇기");

        // 판에서 끌어 옮긴 자리를 저장하고, 두 방향의 관계를 잇는다
        mvc.perform(post(cast + "/characters/" + owner + "/position").cookie(leo).param("x", "0.25").param("y", "0.6"))
                .andExpect(status().isOk());
        mvc.perform(post(cast + "/characters/" + owner + "/position").cookie(cloud).param("x", "0.9").param("y", "0.9"))
                .andExpect(status().isForbidden());
        mvc.perform(post(cast + "/relations").cookie(leo).param("from", owner).param("to", guest).param("label", "기다렸다"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(cast + "/relations").cookie(potato).param("from", guest).param("to", owner).param("label", "미안하다"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(cast + "/relations").cookie(potato).param("from", owner).param("to", guest).param("label", "용서했다"))
                .andExpect(status().is3xxRedirection());
        MvcResult self = mvc.perform(post(cast + "/relations").cookie(leo).param("from", owner).param("to", owner).param("label", "혼자"))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(self.getFlashMap().get("error")).asString().contains("자기 자신과는");
        String related = mvc.perform(get(cast).cookie(cloud)).andReturn().getResponse().getContentAsString();
        assertThat(related).contains("left:25.0%;top:60.0%", "data-label=\"용서했다\"", "data-label=\"미안하다\"")
                .doesNotContain("기다렸다");

        // 소설 화면에서 쓰면서 본다
        assertThat(mvc.perform(get(novel).cookie(leo)).andReturn().getResponse().getContentAsString())
                .contains("등장인물 2명", "→ 손님: 용서했다", "원하는 것: 우산이 돌아오는 것");

        // 완결하면 수첩은 고칠 수 없고, 책 앞에 등장인물이 실린다(속마음은 싣지 않는다)
        mvc.perform(post(novel + "/end").cookie(leo)).andExpect(status().is3xxRedirection());
        mvc.perform(post(novel + "/end").cookie(potato)).andExpect(status().is3xxRedirection());
        MvcResult locked = mvc.perform(post(cast + "/characters").cookie(leo).param("name", "늦은 인물"))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(locked.getFlashMap().get("error")).asString().contains("완결한 소설");
        byte[] epub = mvc.perform(get(novel + "/novel.epub").cookie(leo)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        String front = "";
        try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(epub))) {
            for (java.util.zip.ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String text = new String(zip.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                if (text.contains("<h1>등장인물</h1>")) {
                    front = text;
                }
            }
        }
        assertThat(front).contains("주인 — 우산을 판 적 없는 사람 (말수 적은, 고집 센)", "손님")
                .doesNotContain("우산이 돌아오는 것", "비가 그치는 것");
        assertThat(mvc.perform(get(novel + "/novel.pdf").cookie(leo)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray()).isNotEmpty();
    }

    @Test
    void 개인_링크로_문집_안의_화면에_바로_들어간다() throws Exception {
        MvcResult opened = mvc.perform(post("/anthologies")
                        .param("title", "바로 가기").param("bookTitle", "데미안").param("nickname", "레오"))
                .andReturn();
        String location = opened.getResponse().getRedirectedUrl();
        String code = location.substring(location.lastIndexOf('/') + 1);
        Cookie leo = opened.getResponse().getCookie("ab_" + code);
        var redirected = org.springframework.test.web.servlet.result.MockMvcResultMatchers.class;

        // 펫의 '쓰러 가기': 출입증이 없는 브라우저에서도 출입증을 심고 그 화면으로 간다
        MvcResult inside = mvc.perform(get("/me/{token}", leo.getValue()).param("to", "/anthologies/" + code + "/novels/3#write"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .redirectedUrl("/anthologies/" + code + "/novels/3#write"))
                .andReturn();
        assertThat(inside.getResponse().getCookie("ab_" + code).getValue()).isEqualTo(leo.getValue());

        // 이 문집 밖의 주소, 다른 사이트로 새는 주소, 쿼리가 붙은 주소는 받지 않고 문집 화면으로 보낸다
        for (String outside : java.util.List.of("/anthologies/other123/novels/1", "//evil.example/anthologies/" + code + "/x",
                "/anthologies/" + code + "/../../admin", "/anthologies/" + code + "//evil.example",
                "/anthologies/" + code + "/novels?next=https://evil.example", "https://evil.example/")) {
            mvc.perform(get("/me/{token}", leo.getValue()).param("to", outside))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .redirectedUrl("/anthologies/" + code));
        }

        // 펫 화면의 링크들은 개인 링크를 거친다
        String pet = mvc.perform(get("/pet").cookie(leo)).andReturn().getResponse().getContentAsString();
        assertThat(pet).contains("data-personal=\"/me/" + leo.getValue() + "\"", "to=novels", "to=room", "pet-turns");
        assertThat(redirected).isNotNull();
    }
}
