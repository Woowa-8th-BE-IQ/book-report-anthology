package com.iq.anthology.web;

import com.iq.anthology.anthology.Contributor;
import com.iq.anthology.book.BookService;
import com.iq.anthology.book.NovelBooks;
import com.iq.anthology.novel.Novel;
import com.iq.anthology.novel.NovelService;
import com.iq.anthology.novel.NovelService.Reading;
import com.iq.anthology.novel.NovelService.Shelf;
import com.iq.anthology.novel.Passage;
import com.iq.anthology.support.DomainException;
import com.iq.anthology.support.ErrorType;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 둘이 번갈아 쓰는 소설: 목록·시작, 읽기·이어 쓰기·고치기, 끝내기 합의, 책으로 받기. 규칙은 도메인이 확인한다. */
@Controller
public class NovelController extends FormSupport {

    private final NovelService novelService;
    private final NovelBooks novelBooks;
    private final ContributorCookies cookies;

    public NovelController(NovelService novelService, NovelBooks novelBooks, ContributorCookies cookies) {
        this.novelService = novelService;
        this.novelBooks = novelBooks;
        this.cookies = cookies;
    }

    @GetMapping("/anthologies/{code}/novels")
    public String list(@PathVariable String code, HttpServletRequest request, Model model) {
        Shelf shelf;
        try {
            shelf = novelService.shelf(code, cookies.read(request, code));
        } catch (DomainException e) {
            if (e.type() == ErrorType.FORBIDDEN) {
                return "redirect:/anthologies/" + code; // 참여자가 아니면 문집 화면에서 참여부터
            }
            throw e;
        }
        model.addAttribute("a", shelf.anthology());
        model.addAttribute("novels", shelf.novels().stream()
                .map(novel -> new NovelView(shelf.anthology(), shelf.me(), novel)).toList());
        List<Contributor> partners = shelf.anthology().contributors().stream()
                .filter(each -> !each.id().equals(shelf.me().id())).toList();
        model.addAttribute("partners", partners);
        if (!model.containsAttribute("form")) {
            model.addAttribute("form", new Forms.StartNovel());
        }
        model.addAttribute("titleMax", Novel.TITLE_MAX);
        model.addAttribute("bodyMax", Passage.BODY_MAX);
        return "anthologies/novels";
    }

    @PostMapping("/anthologies/{code}/novels")
    public String start(@PathVariable String code, Forms.StartNovel form, HttpServletRequest request,
                        RedirectAttributes redirect) {
        return attempt(redirect, "/anthologies/" + code + "/novels#start", "form", form, () -> {
            Novel novel = novelService.start(code, cookies.read(request, code), form.getTitle(), form.getPartner(),
                    form.getBody());
            redirect.addFlashAttribute("notice", "소설을 시작했어요. 상대가 이어 쓰면 알려 드려요.");
            return "redirect:/anthologies/" + code + "/novels/" + novel.id();
        });
    }

    @GetMapping("/anthologies/{code}/novels/{novelId}")
    public String read(@PathVariable String code, @PathVariable Long novelId, HttpServletRequest request,
                       Model model) {
        Reading reading;
        try {
            reading = novelService.read(code, cookies.read(request, code), novelId);
        } catch (DomainException e) {
            if (e.type() == ErrorType.FORBIDDEN) {
                return "redirect:/anthologies/" + code;
            }
            throw e;
        }
        model.addAttribute("a", reading.anthology());
        model.addAttribute("novel", new NovelView(reading.anthology(), reading.me(), reading.novel()));
        model.addAttribute("bodyMax", Passage.BODY_MAX);
        model.addAttribute("pdfUnprintable", novelBooks.pdfUnprintable(reading));
        return "anthologies/novel";
    }

    @PostMapping("/anthologies/{code}/novels/{novelId}/passages")
    public String write(@PathVariable String code, @PathVariable Long novelId,
                        @RequestParam(required = false) String body, HttpServletRequest request,
                        RedirectAttributes redirect) {
        String back = "/anthologies/" + code + "/novels/" + novelId;
        Forms.Draft draft = new Forms.Draft(body);
        return attempt(redirect, back + "#write", "draft", draft, () -> {
            novelService.write(code, cookies.read(request, code), novelId, body);
            redirect.addFlashAttribute("justWrote", true);
            return "redirect:" + back + "#latest";
        });
    }

    @PostMapping("/anthologies/{code}/novels/{novelId}/passages/{passageId}")
    public String revise(@PathVariable String code, @PathVariable Long novelId, @PathVariable Long passageId,
                         @RequestParam(required = false) String body, HttpServletRequest request,
                         RedirectAttributes redirect) {
        String back = "/anthologies/" + code + "/novels/" + novelId;
        return attempt(redirect, back + "#latest", null, null, () -> {
            novelService.revise(code, cookies.read(request, code), novelId, passageId, body);
            redirect.addFlashAttribute("notice", "방금 쓴 대목을 고쳤어요.");
            return "redirect:" + back + "#latest";
        });
    }

    @PostMapping("/anthologies/{code}/novels/{novelId}/end")
    public String end(@PathVariable String code, @PathVariable Long novelId, HttpServletRequest request,
                      RedirectAttributes redirect) {
        String back = "/anthologies/" + code + "/novels/" + novelId;
        return attempt(redirect, back + "#end", null, null, () -> {
            boolean finished = novelService.proposeEnd(code, cookies.read(request, code), novelId);
            redirect.addFlashAttribute("notice", finished ? "둘이 함께 마침표를 찍었어요. 책으로 받을 수 있어요."
                    : "여기서 끝내자고 전했어요. 상대가 답하면 완결돼요.");
            return "redirect:" + back + "#end";
        });
    }

    @PostMapping("/anthologies/{code}/novels/{novelId}/keep")
    public String keep(@PathVariable String code, @PathVariable Long novelId, HttpServletRequest request,
                       RedirectAttributes redirect) {
        String back = "/anthologies/" + code + "/novels/" + novelId;
        return attempt(redirect, back + "#end", null, null, () -> {
            novelService.keepWriting(code, cookies.read(request, code), novelId);
            redirect.addFlashAttribute("notice", "더 쓰기로 했어요.");
            return "redirect:" + back + "#write";
        });
    }

    /** 화면이 가끔 물어본다: 상대가 이었는지, 끝내자고 했는지. 달라졌으면 화면을 다시 그린다. */
    @GetMapping(path = "/anthologies/{code}/novels/{novelId}/state", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<Map<String, Object>> state(@PathVariable String code, @PathVariable Long novelId,
                                                     HttpServletRequest request) {
        try {
            Novel novel = novelService.read(code, cookies.read(request, code), novelId).novel();
            return ResponseEntity.ok(Map.of("mark", mark(novel)));
        } catch (DomainException e) {
            return ResponseEntity.status(e.type().status()).body(Map.of("message", e.getMessage()));
        }
    }

    /** 소설의 지금 모습을 한 줄로. 대목 수, 마지막 대목의 길이, 끝내자는 말, 완결 여부가 달라지면 달라진다. */
    static String mark(Novel novel) {
        return novel.passages().size() + ":" + novel.last().body().length() + ":" + novel.endProposedBy() + ":"
                + novel.status();
    }

    @GetMapping("/anthologies/{code}/novels/{novelId}/novel.epub")
    public ResponseEntity<byte[]> epub(@PathVariable String code, @PathVariable Long novelId,
                                       HttpServletRequest request) {
        return attachment(novelBooks.epub(code, cookies.read(request, code), novelId));
    }

    @GetMapping("/anthologies/{code}/novels/{novelId}/novel.pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable String code, @PathVariable Long novelId,
                                      HttpServletRequest request) {
        return attachment(novelBooks.pdf(code, cookies.read(request, code), novelId));
    }

    private static ResponseEntity<byte[]> attachment(BookService.Book book) {
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(book.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(book.mediaType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(book.content());
    }
}
