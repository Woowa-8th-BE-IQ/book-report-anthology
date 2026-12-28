package com.iq.anthology.room;

import com.iq.anthology.anthology.Anthology;
import com.iq.anthology.anthology.AnthologyService;
import com.iq.anthology.anthology.Contributor;
import com.iq.anthology.support.DomainException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 모임방: 참여자만 들어오고, 말은 DB에 남기고 방에 있는 사람들에게 바로 보낸다. */
@Service
public class RoomService {

    public static final int HISTORY = 160;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final AnthologyService anthologyService;
    private final com.iq.anthology.anthology.AnthologyRepository anthologies;
    private final RoomMessageRepository messages;
    private final RoomImageRepository images;
    private final RoomHub hub;
    private final RoomNews news;
    private final Clock clock;

    public RoomService(AnthologyService anthologyService, com.iq.anthology.anthology.AnthologyRepository anthologies,
                       RoomMessageRepository messages, RoomImageRepository images, RoomHub hub, RoomNews news,
                       Clock clock) {
        this.anthologyService = anthologyService;
        this.anthologies = anthologies;
        this.messages = messages;
        this.images = images;
        this.hub = hub;
        this.news = news;
        this.clock = clock;
        // 방에서 나가는 순간을 마지막 접속으로 남긴다
        hub.onLeave((anthologyId, contributorId) -> anthologyService.seenById(contributorId));
    }

    public Room enter(String code, String token) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        messages.startReading(anthology.id(), me.id());
        List<RoomMessage> recent = messages.recent(anthology.id(), HISTORY);
        return new Room(anthology, me, recent, hub.online(anthology.id()),
                hub.positionsOf(anthology.id()), messages.unreadCount(anthology.id(), me.id()),
                messages.lastRead(me.id()), messages.bookmarkers(recent.stream().map(RoomMessage::id).toList()));
    }

    public static final int PAGE = 80;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M월 d일");

    /** 이전 대화 더 보기: before보다 오래된 말 PAGE개. 말마다 부른 사람·책갈피 수·내 책갈피를 붙인다. */
    public Older older(String code, String token, Long beforeId) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        List<RoomMessage> page = messages.before(anthology.id(), beforeId == null ? Long.MAX_VALUE : beforeId, PAGE + 1);
        boolean more = page.size() > PAGE;
        List<RoomMessage> shown = more ? page.subList(1, page.size()) : page;
        Map<Long, List<Long>> marks = messages.bookmarkers(shown.stream().map(RoomMessage::id).toList());
        java.util.Set<Long> members = anthology.contributors().stream().map(Contributor::id)
                .collect(java.util.stream.Collectors.toSet());
        List<Map<String, Object>> events = shown.stream()
                .filter(message -> members.contains(message.contributorId()))
                .map(message -> {
                    Map<String, Object> event = new java.util.LinkedHashMap<>(event(message,
                            Mentions.find(message.body(), anthology.contributors(), message.contributorId())));
                    List<Long> markers = marks.getOrDefault(message.id(), List.of());
                    event.put("marks", markers.size());
                    event.put("marked", markers.contains(me.id()));
                    event.put("day", message.createdAt().format(DAY));
                    return (Map<String, Object>) event;
                })
                .toList();
        return new Older(events, more);
    }

    public record Older(List<Map<String, Object>> messages, boolean more) {
    }

    /** 마음에 든 말에 책갈피를 남기거나 거둔다. 방에 책갈피 수를 알린다. */
    public Map<String, Object> bookmark(String code, String token, Long messageId) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        RoomMessage message = messages.findById(messageId)
                .filter(found -> found.anthologyId().equals(anthology.id()))
                .orElseThrow(() -> com.iq.anthology.support.DomainException.notFound("그 말을 찾을 수 없어요."));
        boolean marked = messages.toggleBookmark(message.id(), me.id(), LocalDateTime.now(clock));
        int count = messages.bookmarkers(List.of(message.id())).getOrDefault(message.id(), List.of()).size();
        hub.broadcast(anthology.id(), "bookmark", Map.of("messageId", message.id(), "marks", count));
        return Map.of("messageId", message.id(), "marks", count, "marked", marked);
    }

    /** 책갈피 모음: 책갈피를 받은 말과 남긴 사람들, 내 "책에 싣기" 설정. */
    public Collection collection(String code, String token) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        List<RoomMessage> marked = messages.bookmarked(anthology.id());
        Map<Long, List<Long>> marks = messages.bookmarkers(marked.stream().map(RoomMessage::id).toList());
        return new Collection(anthology, me, marked, marks, !messages.chatOptOuts(anthology.id()).contains(me.id()));
    }

    public record Collection(Anthology anthology, Contributor me, List<RoomMessage> messages,
                             Map<Long, List<Long>> marks, boolean chatInBook) {
    }

    /** 내 말을 책에 실을지. */
    public void chatInBook(String code, String token, boolean include) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        messages.setChatInBook(me.id(), include);
    }


    public SseEmitter connect(String code, String token) {
        return connect(code, token, false);
    }

    /** library가 참이면 꼬깃 서고에 들어온다(모임방 대화는 그대로 함께 받는다). */
    public SseEmitter connect(String code, String token, boolean library) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        anthologyService.seen(me);
        SseEmitter emitter = hub.join(anthology.id(), me.id(), library);
        news.greet(anthology, me); // 마감이 가까우면 들어오자마자 알린다
        return emitter;
    }

    /** 말한다. "@닉네임"으로 부른 사람은 mentions에 담아 그 사람의 펫만 크게 반응하게 한다. */
    public Said say(String code, String token, String body) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        RoomMessage message = messages.save(RoomMessage.say(anthology.id(), me.id(), body, LocalDateTime.now(clock)));
        Said said = new Said(message, Mentions.find(message.body(), anthology.contributors(), me.id()));
        messages.markRead(me.id(), message.id()); // 내 말까지는 읽은 것이다
        hub.broadcast(anthology.id(), "message", said.event());
        return said;
    }

    /**
     * 사진을 보낸다. 곁들이는 말은 없어도 된다. 사진은 문집마다, 그리고 서비스 전체로 보관 한도가 있다.
     * 사진을 먼저 저장하고 말을 저장한다. 말 저장이 실패하면 주인 없는 사진이 남지 않게 지운다.
     */
    public Said show(String code, String token, String caption, byte[] content, int width, int height) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        LocalDateTime now = LocalDateTime.now(clock);
        RoomImage image = RoomImage.of(anthology.id(), me.id(), content, width, height, now);
        String body = RoomMessage.caption(caption); // 말의 규칙(길이)을 사진을 저장하기 전에 본다
        if (images.countByAnthology(anthology.id()) >= RoomImage.MAX_PER_ANTHOLOGY) {
            throw DomainException.rule("이 문집에는 사진을 더 보낼 수 없어요. (최대 " + RoomImage.MAX_PER_ANTHOLOGY + "장)");
        }
        if (images.totalBytes() + content.length > RoomImage.MAX_TOTAL_BYTES) {
            throw DomainException.rule("사진 보관함이 가득 찼어요. 지금은 사진을 보낼 수 없어요.");
        }
        Long imageId = images.save(image).id();
        RoomMessage message;
        try {
            message = messages.save(RoomMessage.show(anthology.id(), me.id(), body,
                    new RoomMessage.Picture(imageId, width, height), now));
        } catch (RuntimeException e) {
            images.delete(imageId);
            throw e;
        }
        Said said = new Said(message, Mentions.find(message.body(), anthology.contributors(), me.id()));
        messages.markRead(me.id(), message.id());
        hub.broadcast(anthology.id(), "message", said.event());
        return said;
    }

    /** 모임방 사진 한 장. 이 문집에 참여한 사람만 본다. */
    public RoomImage image(String code, String token, Long imageId) {
        Anthology anthology = anthologyService.get(code);
        AnthologyService.requireContributor(anthology, token);
        return images.find(anthology.id(), imageId)
                .orElseThrow(() -> DomainException.notFound("사진을 찾을 수 없어요."));
    }

    /** 여기까지 읽었다(펫·방에서 대화를 보고 있을 때). */
    public void read(String code, String token, Long messageId) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        if (messageId != null && messageId > 0) {
            messages.markRead(me.id(), messageId);
        }
    }

    public record Said(RoomMessage message, java.util.Set<Long> mentions) {

        public Map<String, Object> event() {
            return RoomService.event(message, mentions);
        }
    }

    /**
     * 내 캐릭터를 바꾼다. 비어 있으면 참여 순서로 받은 캐릭터로 돌아간다.
     * 모임방과 펫에 바로 보이도록 새 그림을 방에 알린다.
     */
    public Critter changeAvatar(String code, String token, String slug) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        boolean reset = slug == null || slug.isBlank();
        Critter chosen = reset ? Critter.derived(me.joinOrder()) : Critter.of(slug);
        me.dressUp(reset ? null : chosen.slug());
        anthologies.updateAvatar(me);
        hub.broadcast(anthology.id(), "avatar", Map.of("contributorId", me.id(), "svg", Avatar.svg(chosen)));
        return chosen;
    }

    /** 캐릭터 고르기 화면에 쓸 지금 내 캐릭터와 처음 받은 캐릭터. */
    public Dressing dressing(String code, String token) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        return new Dressing(anthology, me, Avatar.critterOf(me), Critter.derived(me.joinOrder()));
    }

    public record Dressing(Anthology anthology, Contributor me, Critter current, Critter original) {
    }

    /** "○○님이 쓰는 중". 저장하지 않고 방에만 알린다. */
    public void typing(String code, String token) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        hub.broadcast(anthology.id(), "typing", Map.of("contributorId", me.id()));
    }

    /** 내 아바타를 걸어가게 한다. 저장하지 않고 방에만 알린다. */
    public void move(String code, String token, double x, double y) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        hub.move(anthology.id(), me.id(), new RoomHub.Position(x, y));
    }

    /** 꼬깃 서고 안에서 걷거나 앉는다. 이미 누가 앉은 자리면 false. */
    public boolean moveInLibrary(String code, String token, double x, double y, String seat, String status) {
        return moveInLibrary(code, token, new RoomHub.Spot(new RoomHub.Position(x, y), seat, status));
    }

    /** 장소(place)·층(level)·자세(pose)까지 담은 자리. */
    public boolean moveInLibrary(String code, String token, RoomHub.Spot spot) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        return hub.moveInLibrary(anthology.id(), me.id(), spot);
    }

    /** 꼬깃 서고에서 짧은 몸짓을 한다. */
    public void actInLibrary(String code, String token, String act) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        hub.actInLibrary(anthology.id(), me.id(), act);
    }

    public java.util.Set<Long> online(Anthology anthology) {
        return hub.online(anthology.id());
    }

    public LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** 문집 화면에 "지금 N명 있어요"를 띄울 때. */
    public int onlineCount(Anthology anthology) {
        return hub.online(anthology.id()).size();
    }

    /** 엮은이가 참여자를 내보내면 그 사람의 말과 연결도 정리한다. */
    public void forget(Long anthologyId, Long contributorId) {
        messages.deleteByContributor(contributorId);
        images.deleteByContributor(contributorId);
        hub.kick(anthologyId, contributorId);
    }

    /** 사진이 붙은 말에는 image(id, width, height)가 함께 간다. 주소는 화면이 만든다. */
    public static Map<String, Object> event(RoomMessage message, java.util.Set<Long> mentions) {
        Map<String, Object> event = new java.util.LinkedHashMap<>();
        event.put("id", message.id());
        event.put("contributorId", message.contributorId());
        event.put("body", message.body());
        event.put("at", message.createdAt().format(TIME));
        event.put("mentions", List.copyOf(mentions));
        event.put("marks", 0);
        RoomMessage.Picture picture = message.picture();
        if (picture != null) {
            event.put("image", Map.of("id", picture.id(), "width", picture.width(), "height", picture.height()));
        }
        return event;
    }

    /** unread는 내가 읽은 뒤 남이 한 말 수, lastRead는 마지막으로 읽은 말 id. */
    /** marks는 말마다 책갈피를 남긴 사람들. */
    public record Room(Anthology anthology, Contributor me, List<RoomMessage> messages, java.util.Set<Long> online,
                       Map<Long, RoomHub.Position> positions, int unread, long lastRead, Map<Long, List<Long>> marks) {
    }
}
