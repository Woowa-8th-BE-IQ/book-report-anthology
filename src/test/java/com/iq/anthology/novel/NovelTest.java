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
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** 둘이 번갈아 쓰는 소설의 규칙. 시작한 사람은 레오(엮은이), 짝은 감자. 구름은 구경꾼. */
class NovelTest {

    private final Anthology anthology = anthologyWithThree();
    private final Contributor leo = anthology.editor();
    private final Contributor potato = potato(anthology);
    private final Contributor cloud = cloud(anthology);

    private Novel begun() {
        Novel novel = Novel.begin(1L, "우산 가게", leo, potato, "비가 오는 날이었다.", NOW);
        novel.assignId(1L);
        novel.last().assignId(100L);
        return novel;
    }

    @Nested
    class 시작 {

        @Test
        void 첫_대목과_함께_시작하고_다음은_짝의_차례다() {
            Novel novel = begun();

            assertThat(novel.passages()).singleElement().satisfies(first -> {
                assertThat(first.order()).isEqualTo(1);
                assertThat(first.body()).isEqualTo("비가 오는 날이었다.");
            });
            assertThat(novel.nextWriterId()).contains(potato.id());
            assertThat(novel.canContinue(potato)).isTrue();
            assertThat(novel.canContinue(leo)).isFalse();
        }

        @Test
        void 혼자서는_시작할_수_없고_제목과_첫_대목이_있어야_한다() {
            assertThatThrownBy(() -> Novel.begin(1L, "제목", leo, leo, "첫 대목", NOW))
                    .hasMessageContaining("혼자서는");
            assertThatThrownBy(() -> Novel.begin(1L, " ", leo, potato, "첫 대목", NOW))
                    .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
            assertThatThrownBy(() -> Novel.begin(1L, "제목", leo, potato, "  ", NOW))
                    .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
            assertThatThrownBy(() -> Novel.begin(1L, "제목", leo, potato, "가".repeat(Passage.BODY_MAX + 1), NOW))
                    .hasMessageContaining("1~" + Passage.BODY_MAX);
        }

        @Test
        void 짝을_비워_두면_처음_이어_쓰는_사람이_짝이_된다() {
            Novel novel = Novel.begin(1L, "우산 가게", leo, null, "비가 오는 날이었다.", NOW);

            assertThat(novel.nextWriterId()).isEmpty();
            assertThat(novel.canContinue(cloud)).isTrue();
            novel.continueWith(cloud, "문이 열렸다.", NOW);

            assertThat(novel.partnerId()).isEqualTo(cloud.id());
            assertThatThrownBy(() -> novel.continueWith(potato, "끼어들기", NOW))
                    .extracting("type").isEqualTo(ErrorType.FORBIDDEN);
        }
    }

    @Nested
    class 번갈아_쓰기 {

        @Test
        void 내가_쓴_다음에는_상대가_쓸_때까지_쓸_수_없다() {
            Novel novel = begun();

            assertThatThrownBy(() -> novel.continueWith(leo, "또 내가", NOW)).hasMessageContaining("상대가 이어 쓸 차례");
            novel.continueWith(potato, "문이 열렸다.", NOW);
            assertThatThrownBy(() -> novel.continueWith(potato, "또 내가", NOW)).hasMessageContaining("상대가 이어 쓸 차례");
            novel.continueWith(leo, "손님이었다.", NOW);

            assertThat(novel.passages()).extracting(Passage::order).containsExactly(1, 2, 3);
            assertThat(novel.text()).isEqualTo("비가 오는 날이었다.\n\n문이 열렸다.\n\n손님이었다.");
        }

        @Test
        void 두_사람이_아니면_읽기만_한다() {
            Novel novel = begun();

            assertThat(novel.canContinue(cloud)).isFalse();
            assertThatThrownBy(() -> novel.continueWith(cloud, "끼어들기", NOW))
                    .extracting("type").isEqualTo(ErrorType.FORBIDDEN);
        }

        @Test
        void 방금_쓴_대목은_상대가_잇기_전까지만_고친다() {
            Novel novel = begun();

            novel.revise(leo, 100L, "비가 쏟아지는 날이었다.");
            assertThat(novel.last().body()).isEqualTo("비가 쏟아지는 날이었다.");
            assertThatThrownBy(() -> novel.revise(potato, 100L, "남의 글")).extracting("type").isEqualTo(ErrorType.FORBIDDEN);

            novel.continueWith(potato, "문이 열렸다.", NOW).assignId(101L);
            assertThatThrownBy(() -> novel.revise(leo, 100L, "늦었다")).hasMessageContaining("상대가 이어 쓴 뒤");
        }
    }

    @Nested
    class 끝내기 {

        @Test
        void 둘_다_좋다고_해야_완결된다() {
            Novel novel = begun();
            novel.continueWith(potato, "문이 열렸다.", NOW);

            assertThat(novel.proposeEnd(leo, NOW)).isFalse();
            assertThat(novel.isFinished()).isFalse();
            assertThatThrownBy(() -> novel.proposeEnd(leo, NOW)).hasMessageContaining("이미 끝내자고");
            assertThat(novel.proposeEnd(potato, NOW)).isTrue();

            assertThat(novel.isFinished()).isTrue();
            assertThat(novel.finishedAt()).isEqualTo(NOW);
            assertThat(novel.nextWriterId()).isEmpty();
        }

        @Test
        void 상대가_더_쓰면_끝내자는_말은_물린다() {
            Novel novel = begun();
            novel.continueWith(potato, "문이 열렸다.", NOW);
            novel.proposeEnd(potato, NOW);

            novel.continueWith(leo, "아직 할 얘기가 남았다.", NOW);

            assertThat(novel.endProposedBy()).isNull();
            assertThat(novel.proposeEnd(potato, NOW)).isFalse(); // 다시 처음부터 묻는다
        }

        @Test
        void 끝내자는_말은_거두거나_거절할_수_있다() {
            Novel novel = begun();
            novel.continueWith(potato, "문이 열렸다.", NOW);
            novel.proposeEnd(leo, NOW);

            novel.keepWriting(potato);

            assertThat(novel.endProposedBy()).isNull();
            assertThatThrownBy(() -> novel.keepWriting(cloud)).extracting("type").isEqualTo(ErrorType.FORBIDDEN);
        }

        @Test
        void 둘이_한_번씩은_써야_끝낼_수_있고_구경꾼은_끝낼_수_없다() {
            Novel novel = begun();

            assertThatThrownBy(() -> novel.proposeEnd(leo, NOW)).hasMessageContaining("한 번씩은");
            novel.continueWith(potato, "문이 열렸다.", NOW);
            assertThatThrownBy(() -> novel.proposeEnd(cloud, NOW)).extracting("type").isEqualTo(ErrorType.FORBIDDEN);
        }

        @Test
        void 완결한_소설은_잇거나_고치거나_다시_열_수_없다() {
            Novel novel = begun();
            novel.continueWith(potato, "문이 열렸다.", NOW).assignId(101L);
            novel.proposeEnd(leo, NOW);
            novel.proposeEnd(potato, NOW);

            assertThatThrownBy(() -> novel.continueWith(leo, "후일담", NOW)).hasMessageContaining("완결한 소설");
            assertThatThrownBy(() -> novel.revise(potato, 101L, "고치기")).hasMessageContaining("완결한 소설");
            assertThatThrownBy(() -> novel.keepWriting(leo)).hasMessageContaining("이미 완결");
            assertThat(novel.canContinue(leo)).isFalse();
            assertThat(novel.canRevise(potato)).isFalse();
        }
    }
}
