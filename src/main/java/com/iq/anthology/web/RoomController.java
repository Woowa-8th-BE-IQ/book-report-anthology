package com.iq.anthology.web;

import com.iq.anthology.essay.EssayService;
import com.iq.anthology.room.RoomHub;
import com.iq.anthology.room.RoomMessage;
import com.iq.anthology.room.RoomService;
import com.iq.anthology.room.RoomService.Room;
import com.iq.anthology.support.DomainException;
import com.iq.anthology.support.ErrorType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import com.iq.anthology.room.RoomImage;
import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.web.multipart.MultipartFile;

/** 모임방: 화면, 실시간 연결(SSE), 말하기, 쓰는 중. */
@Controller
public class RoomController {

    private final RoomService roomService;
    private final EssayService essayService;
    private final ContributorCookies cookies;

    public RoomController(RoomService roomService, EssayService essayService, ContributorCookies cookies) {
        this.roomService = roomService;
        this.essayService = essayService;
        this.cookies = cookies;
    }

    @GetMapping("/anthologies/{code}/room")
    public String room(@PathVariable String code, HttpServletRequest request, Model model) {
        String token = cookies.read(request, code);
        Room room;
        try {
            room = roomService.enter(code, token);
        } catch (DomainException e) {
            if (e.type() == ErrorType.FORBIDDEN) {
                return "redirect:/anthologies/" + code; // 참여 폼으로
            }
            throw e;
        }
        model.addAttribute("room", RoomView.of(room, essayService.shelf(room.anthology()), roomService.now()));
        model.addAttribute("bodyMax", RoomMessage.BODY_MAX);
        model.addAttribute("history", RoomService.HISTORY);
        model.addAttribute("build", com.iq.anthology.room.RoomHub.BUILD);
        model.addAttribute("personalUrl", org.springframework.web.servlet.support.ServletUriComponentsBuilder
                .fromCurrentContextPath().path("/me/" + room.me().token()).toUriString());
        return "anthologies/room";
    }

    @GetMapping(path = "/anthologies/{code}/room/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable String code, @RequestParam(defaultValue = "false") boolean library,
                             HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Accel-Buffering", "no");
        return roomService.connect(code, cookies.read(request, code), library);
    }

    /**
     * 꼬깃 서고: 문집마다 하나 있는 넓은 서고. 걸어 다니고, 자리에 앉고, 한마디를 말풍선으로 띄운다.
     * 대화는 모임방과 같은 것이라 서고에서 한 말도 모임방·펫에 그대로 보인다.
     */
    @GetMapping("/anthologies/{code}/library")
    public String library(@PathVariable String code, HttpServletRequest request, Model model) {
        Room room;
        try {
            room = roomService.enter(code, cookies.read(request, code));
        } catch (DomainException e) {
            if (e.type() == ErrorType.FORBIDDEN) {
                return "redirect:/anthologies/" + code; // 참여 폼으로
            }
            throw e;
        }
        model.addAttribute("library", LibraryView.of(room, essayService.shelf(room.anthology()), roomService.now()));
        model.addAttribute("bodyMax", RoomMessage.BODY_MAX);
        model.addAttribute("build", com.iq.anthology.room.RoomHub.BUILD);
        return "anthologies/library";
    }

    /** 서고 안에서 걷거나 앉는다. 이미 누가 앉은 자리면 409. */
    @PostMapping("/anthologies/{code}/library/spot")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> spot(@PathVariable String code, @RequestParam double x,
                                                    @RequestParam double y,
                                                    @RequestParam(required = false) String seat,
                                                    @RequestParam(required = false) String status,
                                                    @RequestParam(required = false) String place,
                                                    @RequestParam(defaultValue = "0") int level,
                                                    @RequestParam(required = false) String pose,
                                                    @RequestParam(required = false) String hold,
                                                    HttpServletRequest request) {
        try {
            RoomHub.Spot spot = new RoomHub.Spot(new RoomHub.Position(x, y), seat, status, place, level, pose, hold);
            if (roomService.moveInLibrary(code, cookies.read(request, code), spot)) {
                return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
            }
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "누가 먼저 앉았어요."));
        } catch (DomainException e) {
            return ResponseEntity.status(e.type().status()).body(Map.of("message", e.getMessage()));
        }
    }

    /** 서고에서 짧은 몸짓(인사·기지개·책장 넘기기). */
    @PostMapping("/anthologies/{code}/library/act")
    @ResponseBody
    public ResponseEntity<Void> act(@PathVariable String code, @RequestParam String act, HttpServletRequest request) {
        roomService.actInLibrary(code, cookies.read(request, code), act);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    /** JS가 없을 때: 폼 제출 뒤 방으로 돌아온다. */
    @PostMapping("/anthologies/{code}/room/messages")
    public String say(@PathVariable String code, @RequestParam(required = false) String body,
                      HttpServletRequest request) {
        roomService.say(code, cookies.read(request, code), body);
        return "redirect:/anthologies/" + code + "/room#talk-end";
    }

    /** JS에서 보낼 때(X-Room 헤더): JSON으로 답한다. 내 말도 실시간 이벤트로 다시 돌아온다. */
    @PostMapping(path = "/anthologies/{code}/room/messages", headers = "X-Room")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> sayFromScript(@PathVariable String code,
                                                             @RequestParam(required = false) String body,
                                                             @RequestParam(required = false) MultipartFile image,
                                                             @RequestParam(defaultValue = "0") int width,
                                                             @RequestParam(defaultValue = "0") int height,
                                                             HttpServletRequest request) {
        try {
            String token = cookies.read(request, code);
            if (image != null && !image.isEmpty()) {
                // 사진을 붙여 보낼 때(multipart). 말은 없어도 된다
                return ResponseEntity.ok(roomService.show(code, token, body, bytesOf(image), width, height).event());
            }
            return ResponseEntity.ok(roomService.say(code, token, body).event());
        } catch (DomainException e) {
            return ResponseEntity.status(e.type().status()).body(Map.of("message", e.getMessage()));
        }
    }

    private static byte[] bytesOf(MultipartFile image) {
        if (image.getSize() > RoomImage.MAX_BYTES) {
            throw DomainException.rule("사진이 너무 커요. (최대 " + RoomImage.MAX_BYTES / 1000 + "KB)");
        }
        try {
            return image.getBytes();
        } catch (java.io.IOException e) {
            throw DomainException.rule("사진을 읽을 수 없어요. 다시 보내 주세요.");
        }
    }

    /**
     * 모임방 사진 한 장. 참여한 사람만 본다. 사진은 바뀌지 않으므로 브라우저가 오래 들고 있게 하되,
     * 중간 서버(CDN)는 들고 있지 못하게 private으로 내린다.
     */
    @GetMapping("/anthologies/{code}/room/images/{imageId}")
    @ResponseBody
    public ResponseEntity<byte[]> image(@PathVariable String code, @PathVariable Long imageId,
                                        HttpServletRequest request) {
        RoomImage image = roomService.image(code, cookies.read(request, code), imageId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(RoomImage.CONTENT_TYPE))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .body(image.content());
    }

    /** 이전 대화 더 보기: before보다 오래된 말을 JSON으로. */
    @GetMapping(path = "/anthologies/{code}/room/messages", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<Object> older(@PathVariable String code, @RequestParam(required = false) Long before,
                                        HttpServletRequest request) {
        try {
            return ResponseEntity.ok(roomService.older(code, cookies.read(request, code), before));
        } catch (DomainException e) {
            return ResponseEntity.status(e.type().status()).body(Map.of("message", e.getMessage()));
        }
    }

    /** 마음에 든 말에 책갈피를 남기거나 거둔다. */
    @PostMapping("/anthologies/{code}/room/messages/{messageId}/bookmark")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> bookmark(@PathVariable String code, @PathVariable Long messageId,
                                                        HttpServletRequest request) {
        try {
            return ResponseEntity.ok(roomService.bookmark(code, cookies.read(request, code), messageId));
        } catch (DomainException e) {
            return ResponseEntity.status(e.type().status()).body(Map.of("message", e.getMessage()));
        }
    }

    /** 책갈피 모음: 서로 책갈피를 남긴 말을 대화처럼 모아 본다. */
    @GetMapping("/anthologies/{code}/room/bookmarks")
    public String bookmarks(@PathVariable String code, @RequestParam(defaultValue = "all") String show,
                            HttpServletRequest request, Model model) {
        String token = cookies.read(request, code);
        RoomService.Collection collection;
        try {
            collection = roomService.collection(code, token);
        } catch (DomainException e) {
            if (e.type() == ErrorType.FORBIDDEN) {
                return "redirect:/anthologies/" + code;
            }
            throw e;
        }
        model.addAttribute("view", BookmarksView.of(collection, "mine".equals(show)));
        model.addAttribute("show", "mine".equals(show) ? "mine" : "all");
        return "anthologies/bookmarks";
    }

    /** 내 말을 책에 실을지 정한다. */
    @PostMapping("/anthologies/{code}/room/chat-in-book")
    public String chatInBook(@PathVariable String code, @RequestParam(defaultValue = "false") boolean include,
                             HttpServletRequest request) {
        roomService.chatInBook(code, cookies.read(request, code), include);
        return "redirect:/anthologies/" + code + "/room/bookmarks";
    }

        /** 여기까지 읽었다. 펫의 안 읽은 수가 다시 켜도 이어지게 한다. */
    @PostMapping("/anthologies/{code}/room/read")
    @ResponseBody
    public ResponseEntity<Void> read(@PathVariable String code, @RequestParam(required = false) Long upTo,
                                     HttpServletRequest request) {
        roomService.read(code, cookies.read(request, code), upTo);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    @PostMapping("/anthologies/{code}/room/position")
    @ResponseBody
    public ResponseEntity<Void> move(@PathVariable String code, @RequestParam double x, @RequestParam double y,
                                     HttpServletRequest request) {
        roomService.move(code, cookies.read(request, code), x, y);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    @PostMapping("/anthologies/{code}/room/typing")
    @ResponseBody
    public ResponseEntity<Void> typing(@PathVariable String code, HttpServletRequest request) {
        roomService.typing(code, cookies.read(request, code));
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }
}
