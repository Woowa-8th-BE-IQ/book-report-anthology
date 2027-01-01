package com.iq.anthology.room;

import com.iq.anthology.anthology.Anthology;
import com.iq.anthology.anthology.AnthologyService;
import com.iq.anthology.anthology.Contributor;
import com.iq.anthology.essay.EssayEvents;
import com.iq.anthology.essay.EssayService;
import com.iq.anthology.essay.Shelf;
import com.iq.anthology.novel.Novel;
import com.iq.anthology.novel.NovelEvents;
import com.iq.anthology.novel.NovelService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 문집 소식을 방(과 펫)에 알린다: 누가 독후감을 냈다, 내 글에 답글이 달렸다, 모집을 마감했다, 마감이 코앞이다.
 *
 * <p>소식은 저장하지 않는다. 지금 방(펫)에 연결된 사람에게만 "news" 이벤트로 보낸다.
 * 잠긴 글의 본문은 보내지 않는다. 몇 편이 열리는지 같은 숫자만 보낸다.
 * 소식을 못 보내도 글쓰기·답글은 그대로 성공해야 하므로 실패는 기록만 하고 삼킨다.
 */
@Component
public class RoomNews {

    private static final Logger log = LoggerFactory.getLogger(RoomNews.class);
    /** 마감 재촉은 낮에만(밤에 펫이 조르지 않게). */
    private static final int NUDGE_FROM_HOUR = 9;
    private static final int NUDGE_UNTIL_HOUR = 23;
    private static final int SNIPPET_MAX = 60;

    private final RoomHub hub;
    private final AnthologyService anthologyService;
    private final EssayService essayService;
    private final Clock clock;
    /** 방 id → 문집 코드. 들어온 적 있는 방만 마감 재촉을 돌린다. */
    private final Map<Long, String> codes = new ConcurrentHashMap<>();
    private final RoomMessageRepository messages;

    private final NovelService novelService;

    public RoomNews(RoomHub hub, AnthologyService anthologyService, EssayService essayService,
                    RoomMessageRepository messages, Clock clock, NovelService novelService) {
        this.novelService = novelService;
        this.hub = hub;
        this.messages = messages;
        this.anthologyService = anthologyService;
        this.essayService = essayService;
        this.clock = clock;
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void on(EssayEvents.Submitted event) {
        safely(() -> {
            Anthology anthology = anthologyService.get(event.code());
            Contributor writer = contributor(anthology, event.contributorId()).orElse(null);
            if (writer == null) {
                return;
            }
            Shelf shelf = essayService.shelf(anthology);
            String title = writer.nickname() + "님이 독후감을 냈어요";
            for (Long viewerId : hub.online(anthology.id())) {
                if (viewerId.equals(writer.id())) {
                    continue;
                }
                Contributor viewer = contributor(anthology, viewerId).orElse(null);
                if (viewer == null) {
                    continue;
                }
                boolean canRead = anthology.isClosed() || shelf.hasSubmitted(viewer);
                Map<String, Object> news = canRead
                        ? news("submitted", writer.id(), title, "지금 읽을 수 있어요.",
                        "/anthologies/" + anthology.code() + "/essays/" + event.essayId())
                        : news("submitted", writer.id(), title,
                        "내 글을 내면 " + lockedFor(shelf, viewer) + "편이 열려요.", writePage(anthology));
                hub.sendTo(anthology.id(), viewerId, "news", news);
            }
        });
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void on(EssayEvents.Replied event) {
        if (event.writerId().equals(event.replierId())) {
            return; // 내 글에 내가 단 답글
        }
        safely(() -> {
            Anthology anthology = anthologyService.get(event.code());
            contributor(anthology, event.replierId()).ifPresent(replier ->
                    hub.sendTo(anthology.id(), event.writerId(), "news", news("reply", replier.id(),
                            replier.nickname() + "님이 내 글에 답글을 달았어요", snippet(event.body()),
                            "/anthologies/" + anthology.code() + "/essays/" + event.essayId())));
        });
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void on(EssayEvents.Closed event) {
        safely(() -> {
            Anthology anthology = anthologyService.get(event.code());
            hub.broadcast(anthology.id(), "news", news("closed", null, "모집을 마감했어요",
                    "이제 한 권으로 엮을 차례예요.", "/anthologies/" + anthology.code()));
        });
    }

    // ───────── 둘이 쓰는 소설 ─────────

    @TransactionalEventListener(fallbackExecution = true)
    public void on(NovelEvents.Started event) {
        safely(() -> {
            Anthology anthology = anthologyService.get(event.code());
            contributor(anthology, event.writerId()).ifPresent(writer -> {
                Map<String, Object> news = turn(writer.id(), writer.nickname() + "님이 소설을 시작했어요",
                        "「" + event.title() + "」 다음 대목을 이어 주세요.", event.code(), event.novelId(), event.mark());
                if (event.partnerId() != null) {
                    hub.sendTo(anthology.id(), event.partnerId(), "news", news);
                } else {
                    others(anthology, writer.id()).forEach(id -> hub.sendTo(anthology.id(), id, "news", news));
                }
            });
        });
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void on(NovelEvents.Continued event) {
        if (event.nextId() == null) {
            return;
        }
        safely(() -> {
            Anthology anthology = anthologyService.get(event.code());
            contributor(anthology, event.writerId()).ifPresent(writer ->
                    hub.sendTo(anthology.id(), event.nextId(), "news", turn(writer.id(),
                            writer.nickname() + "님이 소설을 이었어요", "「" + event.title() + "」 이제 내 차례예요.",
                            event.code(), event.novelId(), event.mark())));
        });
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void on(NovelEvents.EndProposed event) {
        safely(() -> {
            Anthology anthology = anthologyService.get(event.code());
            contributor(anthology, event.writerId()).ifPresent(writer ->
                    hub.sendTo(anthology.id(), event.otherId(), "news", turn(writer.id(),
                            writer.nickname() + "님이 여기서 끝내자고 해요", "「" + event.title() + "」 끝낼지, 더 쓸지 답해 주세요.",
                            event.code(), event.novelId(), event.mark())));
        });
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void on(NovelEvents.Finished event) {
        safely(() -> {
            Anthology anthology = anthologyService.get(event.code());
            hub.broadcast(anthology.id(), "news", news("novel", event.writerId(), "소설이 완결됐어요",
                    "「" + event.title() + "」 책으로 내려받을 수 있어요.", novelPage(event.code(), event.novelId())));
        });
    }

    /**
     * 방에 들어오면(펫을 켜면) 내 차례인 소설을 다시 알린다. 꺼져 있던 동안 온 차례 알림은 저장되지 않아 놓치기 때문이다.
     * 같은 차례는 한 번 보고 닫으면(dismissKey) 다시 띄우지 않는다.
     */
    void remindTurns(Anthology anthology, Contributor me) {
        for (Novel novel : novelService.awaiting(anthology, me)) {
            Long otherId = me.id().equals(novel.starterId()) ? novel.partnerId() : novel.starterId();
            String other = contributor(anthology, otherId).map(Contributor::nickname).orElse("상대");
            boolean asked = novel.endProposedBy() != null;
            hub.sendTo(anthology.id(), me.id(), "news", turn(otherId,
                    asked ? other + "님이 여기서 끝내자고 해요" : "소설을 이어 쓸 차례예요",
                    "「" + novel.title() + "」 " + (asked ? "끝낼지, 더 쓸지 답해 주세요." : other + "님이 기다리고 있어요."),
                    anthology.code(), novel.id(), novel.mark()));
        }
    }

    /** 차례 알림. 누를 때까지 남고, 같은 차례(mark)는 닫으면 다시 띄우지 않는다. */
    private static Map<String, Object> turn(Long actorId, String title, String text, String code, Long novelId,
                                            String mark) {
        Map<String, Object> news = news("turn", actorId, title, text, novelPage(code, novelId) + "#write");
        news.put("dismissKey", "novel:" + code + ":" + novelId + ":" + mark);
        return news;
    }

    private java.util.List<Long> others(Anthology anthology, Long exceptId) {
        return hub.online(anthology.id()).stream().filter(id -> !id.equals(exceptId)).toList();
    }

    private static String novelPage(String code, Long novelId) {
        return "/anthologies/" + code + "/novels/" + novelId;
    }

    /** 방에 들어오면(펫이 켜지면) 마감이 가까운지 본다. */
    void greet(Anthology anthology, Contributor me) {
        codes.put(anthology.id(), anthology.code());
        safely(() -> nudge(anthology, me));
        safely(() -> remindTurns(anthology, me));
    }

    /** 켜져 있는 펫에도 하루 한 번 마감을 알린다. */
    @Scheduled(initialDelay = 120_000, fixedDelay = 600_000)
    public void nudgeOnline() {
        for (Long anthologyId : hub.activeRooms()) {
            String code = codes.get(anthologyId);
            if (code == null) {
                continue;
            }
            safely(() -> {
                Anthology anthology = anthologyService.get(code);
                for (Long contributorId : hub.online(anthologyId)) {
                    contributor(anthology, contributorId).ifPresent(contributor -> nudge(anthology, contributor));
                }
            });
        }
    }

    /**
     * 마감이 오늘이나 내일인데 아직 내지 않은 사람에게, 하루 한 번 낮에만 알린다(그래서 많아야 두 번).
     * 펫에서 ✕로 닫으면 그 마감일에 대해서는 더 띄우지 않는다.
     *
     * @return 알렸으면 true
     */
    boolean nudge(Anthology anthology, Contributor contributor) {
        if (anthology.isClosed() || anthology.dueDate() == null) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        long daysLeft = ChronoUnit.DAYS.between(now.toLocalDate(), anthology.dueDate());
        if (daysLeft < 0 || daysLeft > 1 || now.getHour() < NUDGE_FROM_HOUR || now.getHour() >= NUDGE_UNTIL_HOUR) {
            return false;
        }
        Shelf shelf = essayService.shelf(anthology);
        if (shelf.hasSubmitted(contributor) || !messages.markNudged(contributor.id(), now.toLocalDate())) {
            return false; // 이미 냈거나, 오늘 이미 알렸다(DB에 남아 서버를 다시 켜도 한 번)
        }
        long locked = lockedFor(shelf, contributor);
        String start = shelf.essayOf(contributor).isPresent() ? "쓰던 글을 마저 내면 " : "독후감을 내면 ";
        String text = locked > 0 ? start + locked + "편이 열려요." : "아직 아무도 안 냈어요. 첫 글이 돼 보세요.";
        Map<String, Object> news = news("due", null, daysLeft == 0 ? "오늘이 마감이에요" : "내일이 마감이에요", text,
                writePage(anthology));
        // 펫에서 ✕로 닫으면 이 마감일에 대해서는 다시 띄우지 않는다
        news.put("dismissKey", "due:" + anthology.code() + ":" + anthology.dueDate());
        hub.sendTo(anthology.id(), contributor.id(), "news", news);
        return true;
    }

    /** 내가 내면 열리는 남의 글 수. */
    private static long lockedFor(Shelf shelf, Contributor viewer) {
        return shelf.submitted().stream().filter(essay -> !essay.isWrittenBy(viewer.id())).count();
    }

    private static String writePage(Anthology anthology) {
        return "/anthologies/" + anthology.code() + "/write";
    }

    private static Optional<Contributor> contributor(Anthology anthology, Long id) {
        return anthology.contributors().stream().filter(contributor -> contributor.id().equals(id)).findFirst();
    }

    private static String snippet(String body) {
        String flat = body == null ? "" : body.strip().replaceAll("\\s+", " ");
        int[] points = flat.codePoints().toArray();
        return points.length <= SNIPPET_MAX ? flat : new String(points, 0, SNIPPET_MAX) + "…";
    }

    /** kind: submitted·reply·closed·due·novel·turn(소설의 내 차례). actorId가 있으면 그 사람 얼굴을 띄운다. link는 누르면 열 화면. */
    static Map<String, Object> news(String kind, Long actorId, String title, String text, String link) {
        Map<String, Object> news = new LinkedHashMap<>();
        news.put("kind", kind);
        news.put("actorId", actorId);
        news.put("title", title);
        news.put("text", text);
        news.put("link", link);
        return news;
    }

    private static void safely(Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            log.warn("문집 소식을 보내지 못했어요: {}", e.getMessage());
        }
    }
}
