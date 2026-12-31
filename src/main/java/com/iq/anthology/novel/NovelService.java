package com.iq.anthology.novel;

import com.iq.anthology.anthology.Anthology;
import com.iq.anthology.anthology.AnthologyService;
import com.iq.anthology.anthology.Contributor;
import com.iq.anthology.support.DomainException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 둘이 번갈아 쓰는 소설. 문집 참여자면 누구나 읽고, 쓰는 것은 두 사람뿐이다. */
@Service
public class NovelService {

    private final AnthologyService anthologyService;
    private final NovelRepository novels;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public NovelService(AnthologyService anthologyService, NovelRepository novels, Clock clock,
                        ApplicationEventPublisher events) {
        this.anthologyService = anthologyService;
        this.novels = novels;
        this.clock = clock;
        this.events = events;
    }

    /** 첫 대목과 함께 시작한다. partnerId가 없으면 처음 이어 쓰는 사람이 짝이 된다. */
    @Transactional
    public Novel start(String code, String token, String title, Long partnerId, String firstPassage) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        Contributor partner = partnerId == null ? null : anthology.contributorById(partnerId);
        Novel novel = novels.save(Novel.begin(anthology.id(), title, me, partner, firstPassage, now()));
        events.publishEvent(new NovelEvents.Started(code, novel.id(), novel.title(), me.id(), novel.partnerId(),
                novel.mark()));
        return novel;
    }

    @Transactional(readOnly = true)
    public Shelf shelf(String code, String token) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        return new Shelf(anthology, me, novels.findByAnthologyId(anthology.id()));
    }

    /** 이 사람이 뭔가 할 차례인 소설들(이어 쓰기, 끝낼지 답하기). 펫을 켰을 때와 문집 화면에서 알린다. */
    @Transactional(readOnly = true)
    public List<Novel> awaiting(Anthology anthology, Contributor me) {
        return novels.findByAnthologyId(anthology.id()).stream().filter(novel -> novel.awaits(me)).toList();
    }

    @Transactional(readOnly = true)
    public Reading read(String code, String token, Long novelId) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        return new Reading(anthology, me, find(anthology, novels.findById(novelId).orElse(null)));
    }

    @Transactional
    public Passage write(String code, String token, Long novelId, String body) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        Novel novel = locked(anthology, novelId);
        Passage passage = novel.continueWith(me, body, now());
        novels.addPassage(novel.id(), passage);
        novels.updateState(novel); // 짝이 정해졌을 수 있고, 끝내자는 말은 물린다
        events.publishEvent(new NovelEvents.Continued(code, novel.id(), novel.title(), me.id(),
                novel.nextWriterId().orElse(null), novel.mark()));
        return passage;
    }

    @Transactional
    public void revise(String code, String token, Long novelId, Long passageId, String body) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        Novel novel = locked(anthology, novelId);
        novels.updatePassage(novel.revise(me, passageId, body));
    }

    /**
     * 여기서 끝내자고 한다. 상대가 먼저 말했다면 완결된다.
     *
     * @return 완결됐으면 true
     */
    @Transactional
    public boolean proposeEnd(String code, String token, Long novelId) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        Novel novel = locked(anthology, novelId);
        boolean finished = novel.proposeEnd(me, now());
        novels.updateState(novel);
        Long other = me.id().equals(novel.starterId()) ? novel.partnerId() : novel.starterId();
        events.publishEvent(finished
                ? new NovelEvents.Finished(code, novel.id(), novel.title(), me.id(), other)
                : new NovelEvents.EndProposed(code, novel.id(), novel.title(), me.id(), other, novel.mark()));
        return finished;
    }

    /** 끝내자는 말을 거두거나, 더 쓰자고 답한다. */
    @Transactional
    public void keepWriting(String code, String token, Long novelId) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        Novel novel = locked(anthology, novelId);
        novel.keepWriting(me);
        novels.updateState(novel);
    }

    /** 문집에서 나가거나 내보내진 사람이 쓰던 소설을 지운다(함께 쓴 글이라 반쪽만 남기지 않는다). */
    @Transactional
    public int forget(Long contributorId) {
        return novels.deleteByWriter(contributorId);
    }

    private Novel locked(Anthology anthology, Long novelId) {
        return find(anthology, novels.lockById(novelId).orElse(null));
    }

    private static Novel find(Anthology anthology, Novel novel) {
        if (novel == null || !novel.anthologyId().equals(anthology.id())) {
            throw DomainException.notFound("없는 소설이에요.");
        }
        return novel;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** 문집의 소설들. 새로 시작한 것이 위. */
    public record Shelf(Anthology anthology, Contributor me, List<Novel> novels) {
    }

    public record Reading(Anthology anthology, Contributor me, Novel novel) {
    }
}
