package com.iq.anthology.novel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.iq.anthology.anthology.Anthology;
import com.iq.anthology.anthology.AnthologyService;
import com.iq.anthology.anthology.AnthologyService.Admission;
import com.iq.anthology.fake.FakeActivityLog;
import com.iq.anthology.fake.FakeAnthologyRepository;
import com.iq.anthology.fake.FakeNovelRepository;
import com.iq.anthology.fake.SequentialIdentifiers;
import com.iq.anthology.support.ErrorType;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 저장소는 Fake로 바꾸고, 서비스가 바뀐 것을 빠짐없이 저장하고 알리는지 본다. */
class NovelServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-10-20T11:00:00Z"), ZoneId.of("Asia/Seoul"));
    private final List<Object> published = new ArrayList<>();
    private AnthologyService anthologyService;
    private NovelService novelService;
    private Admission leo;
    private Admission potato;
    private Admission cloud;

    @BeforeEach
    void setUp() {
        anthologyService = new AnthologyService(new FakeAnthologyRepository(), new SequentialIdentifiers(),
                new FakeActivityLog(), clock);
        novelService = new NovelService(anthologyService, new FakeNovelRepository(), clock, published::add);
        leo = anthologyService.open("둘이서", "데미안", null, null, "레오", null);
        potato = anthologyService.join(leo.code(), "감자", null);
        cloud = anthologyService.join(leo.code(), "구름", null);
    }

    private Long idOf(Admission admission) {
        Anthology anthology = anthologyService.get(leo.code());
        return anthology.findByToken(admission.token()).orElseThrow().id();
    }

    private Novel stored(Long novelId) {
        return novelService.read(leo.code(), leo.token(), novelId).novel();
    }

    @Test
    void 시작하고_번갈아_쓴_것이_모두_저장되고_차례를_알린다() {
        Novel novel = novelService.start(leo.code(), leo.token(), "우산 가게", idOf(potato), "비가 오는 날이었다.");
        novelService.write(leo.code(), potato.token(), novel.id(), "문이 열렸다.");
        novelService.write(leo.code(), leo.token(), novel.id(), "손님이었다.");

        assertThat(stored(novel.id()).passages()).extracting(Passage::body)
                .containsExactly("비가 오는 날이었다.", "문이 열렸다.", "손님이었다.");
        assertThat(published).hasSize(3);
        assertThat(published.get(0)).isEqualTo(
                new NovelEvents.Started(leo.code(), novel.id(), "우산 가게", idOf(leo), idOf(potato), "1:11:null:WRITING"));
        assertThat(published.get(1)).isEqualTo(
                new NovelEvents.Continued(leo.code(), novel.id(), "우산 가게", idOf(potato), idOf(leo), "2:7:null:WRITING"));
        assertThat(published.get(2)).isEqualTo(
                new NovelEvents.Continued(leo.code(), novel.id(), "우산 가게", idOf(leo), idOf(potato), "3:6:null:WRITING"));
    }

    @Test
    void 차례가_아니면_저장되지_않는다() {
        Novel novel = novelService.start(leo.code(), leo.token(), "우산 가게", idOf(potato), "비가 오는 날이었다.");

        assertThatThrownBy(() -> novelService.write(leo.code(), leo.token(), novel.id(), "또 내가"))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
        assertThatThrownBy(() -> novelService.write(leo.code(), cloud.token(), novel.id(), "끼어들기"))
                .extracting("type").isEqualTo(ErrorType.FORBIDDEN);

        assertThat(stored(novel.id()).passages()).hasSize(1);
    }

    @Test
    void 짝을_비워_두고_시작하면_처음_이은_사람이_짝으로_저장된다() {
        Novel novel = novelService.start(leo.code(), leo.token(), "우산 가게", null, "비가 오는 날이었다.");

        novelService.write(leo.code(), cloud.token(), novel.id(), "문이 열렸다.");

        assertThat(stored(novel.id()).partnerId()).isEqualTo(idOf(cloud));
        assertThatThrownBy(() -> novelService.write(leo.code(), potato.token(), novel.id(), "끼어들기"))
                .extracting("type").isEqualTo(ErrorType.FORBIDDEN);
    }

    @Test
    void 방금_쓴_대목을_고치면_고친_글이_저장된다() {
        Novel novel = novelService.start(leo.code(), leo.token(), "우산 가게", idOf(potato), "비가 오는 날이었다.");
        Long first = stored(novel.id()).last().id();

        novelService.revise(leo.code(), leo.token(), novel.id(), first, "비가 쏟아지는 날이었다.");

        assertThat(stored(novel.id()).last().body()).isEqualTo("비가 쏟아지는 날이었다.");
    }

    @Test
    void 둘_다_끝내자고_하면_완결이_저장되고_더_쓰면_물린다() {
        Novel novel = novelService.start(leo.code(), leo.token(), "우산 가게", idOf(potato), "비가 오는 날이었다.");
        novelService.write(leo.code(), potato.token(), novel.id(), "문이 열렸다.");

        assertThat(novelService.proposeEnd(leo.code(), potato.token(), novel.id())).isFalse();
        assertThat(stored(novel.id()).endProposedBy()).isEqualTo(idOf(potato));
        novelService.write(leo.code(), leo.token(), novel.id(), "아직 할 얘기가 남았다.");
        assertThat(stored(novel.id()).endProposedBy()).isNull();

        novelService.proposeEnd(leo.code(), leo.token(), novel.id());
        novelService.keepWriting(leo.code(), potato.token(), novel.id());
        assertThat(stored(novel.id()).endProposedBy()).isNull();

        novelService.proposeEnd(leo.code(), leo.token(), novel.id());
        assertThat(novelService.proposeEnd(leo.code(), potato.token(), novel.id())).isTrue();
        assertThat(stored(novel.id()).isFinished()).isTrue();
        assertThat(published.getLast()).isEqualTo(
                new NovelEvents.Finished(leo.code(), novel.id(), "우산 가게", idOf(potato), idOf(leo)));
    }

    @Test
    void 다른_문집의_소설은_없는_것으로_본다() {
        Novel novel = novelService.start(leo.code(), leo.token(), "우산 가게", idOf(potato), "비가 오는 날이었다.");
        Admission other = anthologyService.open("다른 문집", "싯다르타", null, null, "하늘", null);

        assertThatThrownBy(() -> novelService.read(other.code(), other.token(), novel.id()))
                .extracting("type").isEqualTo(ErrorType.NOT_FOUND);
    }

    @Test
    void 쓰던_사람이_떠나면_함께_쓰던_소설을_지운다() {
        Novel mine = novelService.start(leo.code(), leo.token(), "우산 가게", idOf(potato), "비가 오는 날이었다.");
        Novel theirs = novelService.start(leo.code(), leo.token(), "다른 이야기", idOf(cloud), "눈이 오는 날이었다.");

        assertThat(novelService.forget(idOf(potato))).isEqualTo(1);

        assertThat(novelService.shelf(leo.code(), leo.token()).novels()).extracting(Novel::id)
                .containsExactly(theirs.id());
        assertThatThrownBy(() -> novelService.read(leo.code(), leo.token(), mine.id()))
                .extracting("type").isEqualTo(ErrorType.NOT_FOUND);
    }

    @Test
    void 내가_할_차례인_소설만_골라_준다() {
        Novel mine = novelService.start(leo.code(), leo.token(), "우산 가게", idOf(potato), "비가 오는 날이었다.");
        novelService.start(leo.code(), leo.token(), "짝 없는 이야기", null, "눈이 오는 날이었다.");
        Anthology anthology = anthologyService.get(leo.code());
        var potatoInside = anthology.findByToken(potato.token()).orElseThrow();
        var leoInside = anthology.findByToken(leo.token()).orElseThrow();
        var cloudInside = anthology.findByToken(cloud.token()).orElseThrow();

        // 감자가 이을 차례. 짝이 없는 소설은 누구의 차례로도 치지 않는다
        assertThat(novelService.awaiting(anthology, potatoInside)).extracting(Novel::id).containsExactly(mine.id());
        assertThat(novelService.awaiting(anthology, leoInside)).isEmpty();
        assertThat(novelService.awaiting(anthology, cloudInside)).isEmpty();

        // 감자가 잇고 끝내자고 하면, 레오는 이어 쓸 차례이자 답할 차례다
        novelService.write(leo.code(), potato.token(), mine.id(), "문이 열렸다.");
        novelService.write(leo.code(), leo.token(), mine.id(), "손님이었다.");
        novelService.proposeEnd(leo.code(), leo.token(), mine.id());
        assertThat(novelService.awaiting(anthology, potatoInside)).hasSize(1);
        assertThat(novelService.awaiting(anthology, leoInside)).isEmpty();

        // 완결하면 아무의 차례도 아니다
        novelService.proposeEnd(leo.code(), potato.token(), mine.id());
        assertThat(novelService.awaiting(anthology, potatoInside)).isEmpty();
    }
}
