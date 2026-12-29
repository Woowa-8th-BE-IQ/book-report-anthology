package com.iq.anthology.essay;

import com.iq.anthology.activity.ActivityLog;
import com.iq.anthology.activity.ActivityType;
import com.iq.anthology.activity.Funnel;
import com.iq.anthology.anthology.Anthology;
import com.iq.anthology.anthology.AnthologyRepository;
import com.iq.anthology.anthology.AnthologyService;
import com.iq.anthology.anthology.Contributor;
import com.iq.anthology.support.DomainException;
import com.iq.anthology.support.ErrorType;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EssayService {

    private final AnthologyService anthologyService;
    private final AnthologyRepository anthologyRepository;
    private final EssayRepository essayRepository;
    private final ReplyRepository replyRepository;
    private final ActivityLog activityLog;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public EssayService(AnthologyService anthologyService, AnthologyRepository anthologyRepository,
                        EssayRepository essayRepository, ReplyRepository replyRepository, ActivityLog activityLog,
                        Clock clock, ApplicationEventPublisher events) {
        this.anthologyService = anthologyService;
        this.anthologyRepository = anthologyRepository;
        this.essayRepository = essayRepository;
        this.replyRepository = replyRepository;
        this.activityLog = activityLog;
        this.clock = clock;
        this.events = events;
    }

    /** 내 독후감을 저장한다. submit이면 제출까지 한다. 첫 저장이면 새로 만든다. 자동 저장도 이 길로 온다. */
    @Transactional
    public Essay save(String code, String token, String title, String quote, String body, boolean submit) {
        return save(code, token, title, quote, body, submit, null);
    }

    /**
     * 쓰기 화면에서 온 저장. 그 화면이 마지막으로 본 뒤에 다른 화면(다른 기기나 탭)이 글을 고쳤으면 덮어쓰지 않고
     * 충돌로 알린다. 저장은 행 전체를 바꾸기 때문에, 며칠 전 열어 둔 화면에서 한 글자만 쳐도 새 글이 통째로 사라졌다.
     * 문집 행을 잠근 채 확인하므로 두 화면이 동시에 저장해도 한쪽은 충돌이 된다.
     */
    @Transactional
    public Essay save(String code, String token, String title, String quote, String body, boolean submit,
                      Screen screen) {
        Anthology anthology = locked(code);
        anthology.requireCollecting("마감한 문집이라 더 쓰거나 고칠 수 없어요.");
        Contributor writer = AnthologyService.requireContributor(anthology, token);

        Essay essay = essayRepository.findByAnthologyIdAndContributorId(anthology.id(), writer.id()).orElse(null);
        if (essay == null) {
            essay = essayRepository.save(Essay.start(anthology.id(), writer.id(), now()));
            activityLog.record(anthology.id(), writer.id(), ActivityType.FIRST_SAVED, essay.id());
        } else if (screen != null && essay.changedElsewhereSince(screen.seenAt(clock), screen.editor())) {
            throw new ChangedElsewhere(savedAtMillis(essay), essay.updatedAt());
        }
        boolean wasSubmitted = essay.isSubmitted();
        essay.revise(title, quote, body, now());
        essay.editedBy(screen == null ? null : screen.editor()); // 표를 보내지 않는 예전 화면이 고치면 비운다
        if (submit) {
            essay.submit(now());
        }
        essayRepository.update(essay);
        if (!wasSubmitted && essay.isSubmitted()) {
            activityLog.record(anthology.id(), writer.id(), ActivityType.SUBMITTED, essay.id());
            events.publishEvent(new EssayEvents.Submitted(anthology.code(), writer.id(), essay.id()));
        }
        return essay;
    }

    /** 화면과 주고받는 저장 시각(밀리초). 화면은 이 수를 받아 두었다가 다음 저장 때 그대로 돌려준다. */
    public long savedAtMillis(Essay essay) {
        return essay.updatedAt().atZone(clock.getZone()).toInstant().toEpochMilli();
    }

    /**
     * 저장을 보낸 쓰기 화면. seenAtMillis는 그 화면이 알고 있는 저장 시각({@link #savedAtMillis}로 받은 수, 처음 쓰는 글이면 0),
     * editor는 화면을 열 때마다 새로 받는 표다. 화면이 보내지 않았으면(예전에 열어 둔 화면) 만들지 않는다.
     */
    public record Screen(long seenAtMillis, String editor) {

        private static final int EDITOR_MAX = 64;

        public static Screen of(Long seenAtMillis, String editor) {
            if (seenAtMillis == null) {
                return null;
            }
            String trimmed = editor == null ? "" : editor.strip();
            return new Screen(seenAtMillis, trimmed.length() > EDITOR_MAX ? trimmed.substring(0, EDITOR_MAX) : trimmed);
        }

        /** 화면이 본 시각의 그 밀리초가 끝나는 때. 저장 시각은 밀리초 아래 자리가 있어, 같은 밀리초면 같은 저장으로 본다. */
        LocalDateTime seenAt(Clock clock) {
            return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(seenAtMillis), clock.getZone())
                    .plusNanos(999_999);
        }
    }

    /** 다른 화면이 이 글을 더 최근에 고쳤다. 지금 서버에 있는 글의 저장 시각을 함께 알려 준다. */
    public static class ChangedElsewhere extends DomainException {

        private final long savedAtMillis;
        private final transient LocalDateTime savedAt;

        ChangedElsewhere(long savedAtMillis, LocalDateTime savedAt) {
            super(ErrorType.CONFLICT, "다른 기기나 탭에서 이 글을 더 최근에 고쳤어요. "
                    + "지금 화면의 글로 덮어쓰려면 한 번 더 저장해 주세요.");
            this.savedAtMillis = savedAtMillis;
            this.savedAt = savedAt;
        }

        public long savedAtMillis() {
            return savedAtMillis;
        }

        public LocalDateTime savedAt() {
            return savedAt;
        }
    }

    /** 독후감 한 편을 읽는다. 남의 글이면 "읽음"을 기록한다. */
    @Transactional
    public Reading read(String code, String token, Long essayId) {
        Anthology anthology = anthologyService.get(code);
        Contributor viewer = AnthologyService.requireContributor(anthology, token);
        Shelf shelf = shelf(anthology);
        Essay essay = readable(shelf, viewer, essayId);
        if (!essay.isWrittenBy(viewer.id())) {
            activityLog.record(anthology.id(), viewer.id(), ActivityType.READ_OTHERS, essay.id());
        }
        return new Reading(shelf, viewer, essay);
    }

    @Transactional
    public Reply reply(String code, String token, Long essayId, String body) {
        Anthology anthology = anthologyService.get(code);
        Contributor viewer = AnthologyService.requireContributor(anthology, token);
        Shelf shelf = shelf(anthology);
        Essay essay = readable(shelf, viewer, essayId);
        Reply reply = replyRepository.save(Reply.to(essay, viewer.id(), body, now()));
        events.publishEvent(new EssayEvents.Replied(anthology.code(), essay.id(), essay.contributorId(), viewer.id(),
                reply.body()));
        return reply;
    }

    /** 모집을 마감한다. 엮은이만, 제출된 독후감이 두 편 이상일 때. */
    @Transactional
    public void close(String code, String token) {
        Anthology anthology = locked(code);
        Contributor requester = AnthologyService.requireContributor(anthology, token);
        anthology.close(requester, shelf(anthology).submittedCount(), now());
        anthologyRepository.markClosed(anthology);
        events.publishEvent(new EssayEvents.Closed(anthology.code()));
    }

    @Transactional
    public void changeInclusion(String code, String token, Long essayId, boolean included) {
        Anthology anthology = anthologyService.get(code);
        if (!anthology.isClosed()) {
            throw DomainException.rule("책에 넣을 글은 마감한 뒤에 고를 수 있어요.");
        }
        Contributor requester = AnthologyService.requireContributor(anthology, token);
        Essay essay = essayOf(anthology, essayId);
        essay.changeInclusion(requester.id(), included);
        essayRepository.update(essay);
    }

    @Transactional
    public void allowPublicSample(String code, String token, Long essayId, boolean allowed) {
        Anthology anthology = anthologyService.get(code);
        Contributor requester = AnthologyService.requireContributor(anthology, token);
        Essay essay = essayOf(anthology, essayId);
        essay.allowPublicSample(requester.id(), allowed);
        essayRepository.update(essay);
    }

    /** 엮은이가 책 속 순서를 한 칸 옮긴다. */
    @Transactional
    public void move(String code, String token, Long essayId, int delta) {
        Anthology anthology = locked(code);
        Contributor requester = AnthologyService.requireContributor(anthology, token);
        for (Essay changed : shelf(anthology).move(requester, essayId, delta)) {
            essayRepository.update(changed);
        }
    }

    /** 엮은이가 참여자를 내보낸다. 그 사람의 글·답글·기록도 함께 지운다. */
    @Transactional
    public String remove(String code, String token, Long contributorId) {
        Anthology anthology = locked(code);
        Contributor removed = anthology.remove(AnthologyService.requireContributor(anthology, token), contributorId);
        replyRepository.deleteAllAround(removed.id());
        essayRepository.deleteByContributor(removed.id());
        activityLog.forgetContributor(removed.id());
        anthologyRepository.deleteContributor(removed.id());
        return removed.nickname();
    }

    /** 참여자가 스스로 나간다. 내 글·답글·기록도 함께 지운다. 나간 사람을 돌려준다. */
    @Transactional
    public Contributor leave(String code, String token) {
        Anthology anthology = locked(code);
        Contributor left = anthology.leave(AnthologyService.requireContributor(anthology, token));
        replyRepository.deleteAllAround(left.id());
        essayRepository.deleteByContributor(left.id());
        activityLog.forgetContributor(left.id());
        anthologyRepository.deleteContributor(left.id());
        return left;
    }

    @Transactional(readOnly = true)
    public Shelf shelf(Anthology anthology) {
        List<Essay> essays = essayRepository.findByAnthologyId(anthology.id());
        List<Long> essayIds = essays.stream().map(Essay::id).toList();
        Map<Long, List<Reply>> replies = replyRepository.findByEssayIds(essayIds).stream()
                .collect(Collectors.groupingBy(Reply::essayId));
        return new Shelf(anthology, essays, replies);
    }

    /** 참여 → 써 봄 → 제출 → 남의 글 읽음 → 내려받음. 엮은이 화면에 보여 준다. */
    @Transactional(readOnly = true)
    public Funnel funnel(Shelf shelf) {
        Anthology anthology = shelf.anthology();
        return new Funnel(anthology.contributors().size(), shelf.essays().size(), shelf.submittedCount(),
                activityLog.engagement(anthology.id()));
    }

    /** 읽을 수 있는 독후감을 꺼낸다. 없으면 404, 아직 못 읽으면 403. */
    public static Essay readable(Shelf shelf, Contributor viewer, Long essayId) {
        Essay essay = shelf.findById(essayId)
                .orElseThrow(() -> DomainException.notFound("독후감을 찾을 수 없어요."));
        if (!shelf.canRead(viewer, essay)) {
            throw DomainException.forbidden("내 독후감을 먼저 제출하면 다른 사람의 글을 읽을 수 있어요.");
        }
        return essay;
    }

    private Essay essayOf(Anthology anthology, Long essayId) {
        return shelf(anthology).findById(essayId)
                .orElseThrow(() -> DomainException.notFound("독후감을 찾을 수 없어요."));
    }

    private Anthology locked(String code) {
        return anthologyRepository.lockByCode(code)
                .orElseThrow(() -> DomainException.notFound("문집을 찾을 수 없어요."));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** 읽기 화면에 필요한 것: 책장(앞뒤 글), 읽는 사람, 글. */
    public record Reading(Shelf shelf, Contributor viewer, Essay essay) {
    }
}
