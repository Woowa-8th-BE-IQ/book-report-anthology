package com.iq.anthology.web;

import com.iq.anthology.anthology.Anthology;
import com.iq.anthology.anthology.AnthologyService;
import com.iq.anthology.anthology.AnthologyService.Reissued;
import com.iq.anthology.anthology.Contributor;
import com.iq.anthology.essay.EssayService;
import com.iq.anthology.room.Avatar;
import com.iq.anthology.room.Critter;
import com.iq.anthology.room.RoomService;
import com.iq.anthology.support.DomainException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * 펫 설정 화면. 펫의 우클릭 메뉴에 쌓이던 설정과 문집 관리를 한 화면에 모은다.
 * 펫 앱은 이 화면을 따로 창으로 띄우고, 브라우저에서는 그냥 열린다. 펫과 같은 출입증(쿠키)을 본다.
 */
@Controller
public class PetSettingsController {

    private final AnthologyService anthologyService;
    private final EssayService essayService;
    private final RoomService roomService;
    private final ContributorCookies cookies;
    private final com.iq.anthology.novel.NovelService novelService;

    public PetSettingsController(AnthologyService anthologyService, EssayService essayService,
                                 RoomService roomService, ContributorCookies cookies,
                                 com.iq.anthology.novel.NovelService novelService) {
        this.novelService = novelService;
        this.anthologyService = anthologyService;
        this.essayService = essayService;
        this.roomService = roomService;
        this.cookies = cookies;
    }

    @GetMapping("/pet/settings")
    public String settings(HttpServletRequest request, HttpServletResponse response, Model model) {
        String base = ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        List<Place> places = new ArrayList<>();
        for (Map.Entry<String, String> pass : cookies.all(request).entrySet()) {
            try {
                Anthology anthology = anthologyService.get(pass.getKey());
                Contributor me = AnthologyService.requireContributor(anthology, pass.getValue());
                places.add(Place.of(anthology, me, base));
            } catch (DomainException e) {
                cookies.clear(request, response, pass.getKey()); // 링크가 바뀌었거나 내보내진 문집은 잊는다
            }
        }
        places.sort(Comparator.comparing(Place::anthologyId));
        model.addAttribute("places", places);
        model.addAttribute("critters", Critter.values());
        return "anthologies/pet-settings";
    }

    /** 문집에서 나간다(내 글과 말도 지운다). 펫에서 빼기(/pet/leave)와 달리 되돌릴 수 없다. */
    @PostMapping("/pet/settings/{code}/leave")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> leave(@PathVariable String code, HttpServletRequest request,
                                                     HttpServletResponse response) {
        return answer(() -> {
            Contributor left = essayService.leave(code, cookies.read(request, code));
            roomService.forget(anthologyService.get(code).id(), left.id());
            novelService.forget(left.id());
            cookies.clear(request, response, code);
            return Map.of("nickname", left.nickname());
        });
    }

    /** 엮은이가 참여자를 내보낸다. */
    @PostMapping("/pet/settings/{code}/members/{contributorId}/remove")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> remove(@PathVariable String code, @PathVariable Long contributorId,
                                                      HttpServletRequest request) {
        return answer(() -> {
            String nickname = essayService.remove(code, cookies.read(request, code), contributorId);
            roomService.forget(anthologyService.get(code).id(), contributorId);
            novelService.forget(contributorId);
            return Map.of("nickname", nickname);
        });
    }

    /** 엮은이가 참여자의 개인 링크를 다시 만든다. 이전 링크는 막힌다. */
    @PostMapping("/pet/settings/{code}/members/{contributorId}/reissue")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> reissue(@PathVariable String code, @PathVariable Long contributorId,
                                                       HttpServletRequest request) {
        String base = ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        return answer(() -> {
            Reissued reissued = anthologyService.reissueLink(code, cookies.read(request, code), contributorId);
            return Map.of("nickname", reissued.nickname(), "url", base + "/me/" + reissued.token());
        });
    }

    private static ResponseEntity<Map<String, Object>> answer(Supplier<Map<String, Object>> work) {
        try {
            return ResponseEntity.ok(work.get());
        } catch (DomainException e) {
            return ResponseEntity.status(e.type().status()).body(Map.of("message", e.getMessage()));
        }
    }

    /** 설정 화면의 문집 한 칸. */
    public record Place(Long anthologyId, String code, String title, String book, boolean closed, String due,
                        Person me, List<Person> members, String inviteUrl, String personalUrl, String roomUrl,
                        String homeUrl, String libraryUrl, String bookmarksUrl, String novelsUrl) {

        static Place of(Anthology anthology, Contributor me, String base) {
            List<Person> members = anthology.contributors().stream()
                    .map(each -> Person.of(each, each.id().equals(me.id())))
                    .toList();
            String personal = base + "/me/" + me.token();
            return new Place(anthology.id(), anthology.code(), anthology.title(), anthology.citation(),
                    anthology.isClosed(),
                    Optional.ofNullable(anthology.dueDate()).map(java.time.LocalDate::toString).orElse(null),
                    Person.of(me, true), members,
                    base + "/anthologies/" + anthology.code(), personal,
                    // 브라우저에는 이 문집의 출입증이 없을 수 있어 개인 링크를 거쳐 들어간다
                    personal + "?to=room", personal, personal + "?to=library", personal + "?to=bookmarks",
                    personal + "?to=novels");
        }

        /** 스스로 나갈 수 있는가(모집 중이고 엮은이가 아닐 때). */
        public boolean canLeave() {
            return !closed && !me.editor();
        }

        /** 사람을 내보낼 수 있는가(엮은이이고 모집 중일 때). */
        public boolean canRemove() {
            return !closed && me.editor();
        }
    }

    public record Person(Long id, String nickname, String byline, boolean editor, boolean me, String critter) {

        static Person of(Contributor contributor, boolean me) {
            return new Person(contributor.id(), contributor.nickname(), contributor.byline(), contributor.isEditor(),
                    me, Avatar.critterOf(contributor).slug());
        }
    }
}
