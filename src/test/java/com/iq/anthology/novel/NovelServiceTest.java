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
        novelService = new NovelService(anthologyService, new FakeNovelRepository(),
                new com.iq.anthology.fake.FakeCastRepository(), clock, published::add);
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

    @Test
    void 인물_수첩을_고친_것이_모두_저장된다() {
        Novel novel = novelService.start(leo.code(), leo.token(), "우산 가게", idOf(potato), "비가 오는 날이었다.");

        Character owner = novelService.addCharacter(leo.code(), leo.token(), novel.id(), "주인", "우산을 판 적 없는 사람",
                "말수 적은, 고집 센", "우산이 돌아오는 것", null);
        Character guest = novelService.addCharacter(leo.code(), potato.token(), novel.id(), "손님", null, null, null, null);
        novelService.describeCharacter(leo.code(), potato.token(), novel.id(), guest.id(), "손님", "우산을 들고 온 사람",
                null, null, "문전박대");
        novelService.moveCharacter(leo.code(), leo.token(), novel.id(), owner.id(), 0.2, 0.7);
        novelService.relate(leo.code(), leo.token(), novel.id(), owner.id(), guest.id(), "기다렸다");
        novelService.relate(leo.code(), potato.token(), novel.id(), owner.id(), guest.id(), "용서했다");
        novelService.relate(leo.code(), potato.token(), novel.id(), guest.id(), owner.id(), "미안하다");

        Cast cast = novelService.cast(leo.code(), cloud.token(), novel.id()).cast(); // 구경꾼도 본다
        assertThat(cast.characters()).extracting(Character::name).containsExactly("주인", "손님");
        assertThat(cast.character(owner.id()).traits()).containsExactly("말수 적은", "고집 센");
        assertThat(cast.character(owner.id()).x()).isEqualTo(0.2);
        assertThat(cast.character(guest.id()).summary()).isEqualTo("우산을 들고 온 사람");
        assertThat(cast.character(guest.id()).fear()).isEqualTo("문전박대");
        assertThat(cast.relations()).extracting(Relation::label).containsExactly("용서했다", "미안하다");
        // 처음 둔 자리는 겹치지 않는다
        assertThat(cast.character(guest.id()).x()).isNotEqualTo(0.5);

        // 구경꾼은 고치지 못하고, 인물을 지우면 관계도 함께 사라진다
        assertThatThrownBy(() -> novelService.addCharacter(leo.code(), cloud.token(), novel.id(), "끼어든 사람", null,
                null, null, null)).extracting("type").isEqualTo(ErrorType.FORBIDDEN);
        novelService.unrelate(leo.code(), leo.token(), novel.id(), cast.relations().getFirst().id());
        novelService.removeCharacter(leo.code(), leo.token(), novel.id(), guest.id());
        Cast after = novelService.cast(leo.code(), leo.token(), novel.id()).cast();
        assertThat(after.characters()).extracting(Character::name).containsExactly("주인");
        assertThat(after.relations()).isEmpty();
    }
}
