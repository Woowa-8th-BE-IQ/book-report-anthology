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
    private final CastRepository casts;

    public NovelService(AnthologyService anthologyService, NovelRepository novels, CastRepository casts, Clock clock,
                        ApplicationEventPublisher events) {
        this.casts = casts;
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

    // ───────── 인물 수첩 ─────────

    /** 소설과 인물 수첩을 함께 읽는다. 문집 참여자면 누구나 본다. */
    @Transactional(readOnly = true)
    public Casting cast(String code, String token, Long novelId) {
        Reading reading = read(code, token, novelId);
        return new Casting(reading.anthology(), reading.me(), casts.find(reading.novel()));
    }

    @Transactional(readOnly = true)
    public Cast castOf(Novel novel) {
        return casts.find(novel);
    }

    @Transactional
    public Character addCharacter(String code, String token, Long novelId, String name, String summary,
                                  String traits, String want, String fear) {
        Editing editing = editing(code, token, novelId);
        // 새 인물은 판 가운데 둘레에 차례로 놓는다(겹치지 않게 황금각으로 돌린다). 그 뒤에는 끌어서 옮긴다
        int count = editing.cast().characters().size();
        double angle = Math.toRadians(count * 137.5 - 90);
        double radius = count == 0 ? 0 : 0.3;
        Character character = editing.cast().add(editing.me(), name, summary, traits, want, fear,
                0.5 + Math.cos(angle) * radius, 0.5 + Math.sin(angle) * radius);
        return casts.saveCharacter(novelId, character);
    }

    @Transactional
    public void describeCharacter(String code, String token, Long novelId, Long characterId, String name,
                                  String summary, String traits, String want, String fear) {
        Editing editing = editing(code, token, novelId);
        casts.updateCharacter(editing.cast().describe(editing.me(), characterId, name, summary, traits, want, fear));
    }

    @Transactional
    public void moveCharacter(String code, String token, Long novelId, Long characterId, double x, double y) {
        Editing editing = editing(code, token, novelId);
        casts.updateCharacter(editing.cast().move(editing.me(), characterId, x, y));
    }

    @Transactional
    public void removeCharacter(String code, String token, Long novelId, Long characterId) {
        Editing editing = editing(code, token, novelId);
        editing.cast().remove(editing.me(), characterId);
        casts.deleteCharacter(characterId);
    }

    @Transactional
    public Relation relate(String code, String token, Long novelId, Long fromId, Long toId, String label) {
        Editing editing = editing(code, token, novelId);
        return casts.saveRelation(novelId, editing.cast().relate(editing.me(), fromId, toId, label));
    }

    @Transactional
    public void unrelate(String code, String token, Long novelId, Long relationId) {
        Editing editing = editing(code, token, novelId);
        casts.deleteRelation(editing.cast().unrelate(editing.me(), relationId).id());
    }

    /** 수첩을 고칠 때는 소설을 잠근다(둘이 동시에 같은 이름·같은 관계를 넣지 않게). */
    private Editing editing(String code, String token, Long novelId) {
        Anthology anthology = anthologyService.get(code);
        Contributor me = AnthologyService.requireContributor(anthology, token);
        return new Editing(me, casts.find(locked(anthology, novelId)));
    }

    private record Editing(Contributor me, Cast cast) {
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

    public record Casting(Anthology anthology, Contributor me, Cast cast) {

        public Novel novel() {
            return cast.novel();
        }
    }
}
