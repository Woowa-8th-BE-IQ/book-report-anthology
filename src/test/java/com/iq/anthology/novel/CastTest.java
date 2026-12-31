package com.iq.anthology.novel;

import static com.iq.anthology.Fixtures.NOW;
import static com.iq.anthology.Fixtures.anthologyWithThree;
import static com.iq.anthology.Fixtures.cloud;
import static com.iq.anthology.Fixtures.potato;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.iq.anthology.anthology.Anthology;
import com.iq.anthology.anthology.Contributor;
import com.iq.anthology.support.ErrorType;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 인물 수첩의 규칙. 소설은 레오와 감자가 쓰고, 구름은 구경꾼. */
class CastTest {

    private final Anthology anthology = anthologyWithThree();
    private final Contributor leo = anthology.editor();
    private final Contributor potato = potato(anthology);
    private final Contributor cloud = cloud(anthology);
    private final Novel novel = Novel.begin(1L, "우산 가게", leo, potato, "비가 오는 날이었다.", NOW);
    private final Cast cast = new Cast(novel, List.of(), List.of());
    private long ids = 1;

    private Character person(String name) {
        Character character = cast.add(leo, name, null, null, null, null, 0.5, 0.5);
        character.assignId(ids++);
        return character;
    }

    @Test
    void 인물은_이름만으로_만들고_성격은_쉼표로_나눠_적는다() {
        Character owner = cast.add(potato, " 주인 ", "우산을 판 적 없는 사람", "말수 적은, 고집 센,, 말수 적은",
                "우산이 돌아오는 것", "비가 그치는 것", 0.2, 0.8);

        assertThat(owner.name()).isEqualTo("주인");
        assertThat(owner.traits()).containsExactly("말수 적은", "고집 센");
        assertThat(owner.traitsText()).isEqualTo("말수 적은, 고집 센");
        assertThat(owner.want()).isEqualTo("우산이 돌아오는 것");
        assertThat(person("손님").summary()).isNull();
    }

    @Test
    void 이름은_겹칠_수_없고_칸마다_길이를_지킨다() {
        person("주인");

        assertThatThrownBy(() -> cast.add(leo, "주인", null, null, null, null, 0.5, 0.5))
                .extracting("type").isEqualTo(ErrorType.CONFLICT);
        assertThatThrownBy(() -> cast.add(leo, " ", null, null, null, null, 0.5, 0.5))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
        assertThatThrownBy(() -> cast.add(leo, "손님", null, "하나,둘,셋,넷,다섯,여섯", null, null, 0.5, 0.5))
                .hasMessageContaining("5개까지");
        assertThatThrownBy(() -> cast.add(leo, "손님", null, "가".repeat(13), null, null, 0.5, 0.5))
                .hasMessageContaining("12자까지");
        assertThat(cast.characters()).hasSize(1);
    }

    @Test
    void 고칠_때도_다른_인물의_이름과는_겹칠_수_없다() {
        Character owner = person("주인");
        Character guest = person("손님");

        cast.describe(leo, owner.id(), "주인", "소개를 고쳤다", null, null, null); // 제 이름은 그대로 둬도 된다
        assertThat(owner.summary()).isEqualTo("소개를 고쳤다");
        assertThatThrownBy(() -> cast.describe(leo, guest.id(), "주인", null, null, null, null))
                .extracting("type").isEqualTo(ErrorType.CONFLICT);
    }

    @Test
    void 관계에는_방향이_있고_같은_방향에_다시_적으면_고쳐_쓴다() {
        Character owner = person("주인");
        Character guest = person("손님");

        Relation toGuest = cast.relate(leo, owner.id(), guest.id(), "기다렸다");
        toGuest.assignId(100L);
        cast.relate(potato, guest.id(), owner.id(), "미안하다").assignId(101L);
        Relation again = cast.relate(potato, owner.id(), guest.id(), "용서했다");

        assertThat(again).isSameAs(toGuest);
        assertThat(cast.relations()).extracting(Relation::label).containsExactly("용서했다", "미안하다");
        assertThatThrownBy(() -> cast.relate(leo, owner.id(), owner.id(), "자기 자신"))
                .hasMessageContaining("자기 자신과는");
        assertThatThrownBy(() -> cast.relate(leo, owner.id(), 999L, "없는 사람"))
                .extracting("type").isEqualTo(ErrorType.NOT_FOUND);
        assertThatThrownBy(() -> cast.relate(leo, owner.id(), guest.id(), " "))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
    }

    @Test
    void 인물을_지우면_그_인물에_닿은_관계도_사라진다() {
        Character owner = person("주인");
        Character guest = person("손님");
        Character cat = person("고양이");
        cast.relate(leo, owner.id(), guest.id(), "기다렸다").assignId(100L);
        cast.relate(leo, cat.id(), owner.id(), "밥 주는 사람").assignId(101L);
        cast.relate(leo, cat.id(), guest.id(), "낯선 사람").assignId(102L);

        List<Relation> gone = cast.remove(potato, owner.id());

        assertThat(gone).extracting(Relation::id).containsExactly(100L, 101L);
        assertThat(cast.characters()).extracting(Character::name).containsExactly("손님", "고양이");
        assertThat(cast.relations()).extracting(Relation::id).containsExactly(102L);
    }

    @Test
    void 판_위의_자리는_판_안으로_맞춘다() {
        Character owner = person("주인");

        cast.move(leo, owner.id(), 1.7, -0.2);
        assertThat(owner.x()).isEqualTo(1.0);
        assertThat(owner.y()).isEqualTo(0.0);
        cast.move(leo, owner.id(), Double.NaN, 0.25);
        assertThat(owner.x()).isEqualTo(0.5);
        assertThat(owner.y()).isEqualTo(0.25);
    }

    @Test
    void 쓰는_두_사람만_고치고_완결하면_아무도_고치지_못한다() {
        Character owner = person("주인");

        assertThat(cast.editableBy(cloud)).isFalse();
        assertThatThrownBy(() -> cast.add(cloud, "끼어든 사람", null, null, null, null, 0.5, 0.5))
                .extracting("type").isEqualTo(ErrorType.FORBIDDEN);
        assertThatThrownBy(() -> cast.move(cloud, owner.id(), 0.1, 0.1))
                .extracting("type").isEqualTo(ErrorType.FORBIDDEN);

        novel.continueWith(potato, "문이 열렸다.", NOW);
        novel.proposeEnd(leo, NOW);
        novel.proposeEnd(potato, NOW);

        assertThat(cast.editableBy(leo)).isFalse();
        assertThatThrownBy(() -> cast.describe(leo, owner.id(), "주인장", null, null, null, null))
                .hasMessageContaining("완결한 소설");
    }

    @Test
    void 인물은_열두_명까지_둔다() {
        for (int i = 0; i < Cast.CHARACTERS_MAX; i++) {
            person("인물" + i);
        }

        assertThatThrownBy(() -> person("하나 더")).hasMessageContaining("12명까지");
    }
}
