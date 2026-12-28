package com.iq.anthology.room;

import static com.iq.anthology.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.iq.anthology.support.ErrorType;
import org.junit.jupiter.api.Test;

class RoomMessageTest {

    @Test
    void 앞뒤_공백을_다듬어_남긴다() {
        assertThat(RoomMessage.say(1L, 10L, "  반가워요  ", NOW).body()).isEqualTo("반가워요");
    }

    @Test
    void 빈_말은_보낼_수_없다() {
        assertThatThrownBy(() -> RoomMessage.say(1L, 10L, "   ", NOW))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
    }

    @Test
    void 오백자를_넘으면_보낼_수_없다() {
        assertThatThrownBy(() -> RoomMessage.say(1L, 10L, "가".repeat(RoomMessage.BODY_MAX + 1), NOW))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
    }

    @Test
    void 사진은_말_없이도_보낼_수_있다() {
        RoomMessage.Picture picture = new RoomMessage.Picture(7L, 1280, 720);

        RoomMessage alone = RoomMessage.show(1L, 10L, "  ", picture, NOW);
        RoomMessage captioned = RoomMessage.show(1L, 10L, " 여기 좀 보세요 ", picture, NOW);

        assertThat(alone.body()).isEmpty();
        assertThat(alone.picture()).isEqualTo(picture);
        assertThat(alone.readable()).isEqualTo("(사진)");
        assertThat(captioned.body()).isEqualTo("여기 좀 보세요");
        assertThat(captioned.readable()).isEqualTo("(사진) 여기 좀 보세요");
        assertThat(RoomMessage.say(1L, 10L, "글만", NOW).readable()).isEqualTo("글만");
        assertThatThrownBy(() -> RoomMessage.show(1L, 10L, "가".repeat(RoomMessage.BODY_MAX + 1), picture, NOW))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
    }
}
