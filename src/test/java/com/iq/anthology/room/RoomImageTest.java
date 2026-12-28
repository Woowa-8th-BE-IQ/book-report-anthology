package com.iq.anthology.room;

import static com.iq.anthology.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.iq.anthology.support.ErrorType;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class RoomImageTest {

    /** JPEG의 머리(FF D8 FF)와 꼬리(FF D9)만 갖춘 가장 작은 바이트. */
    static byte[] jpeg(int size) {
        byte[] bytes = new byte[Math.max(size, 8)];
        bytes[0] = (byte) 0xFF;
        bytes[1] = (byte) 0xD8;
        bytes[2] = (byte) 0xFF;
        bytes[3] = (byte) 0xE0;
        bytes[bytes.length - 2] = (byte) 0xFF;
        bytes[bytes.length - 1] = (byte) 0xD9;
        return bytes;
    }

    @Test
    void JPEG_사진을_받는다() {
        RoomImage image = RoomImage.of(1L, 10L, jpeg(2_000), 1280, 720, NOW);

        assertThat(image.width()).isEqualTo(1280);
        assertThat(image.height()).isEqualTo(720);
        assertThat(image.content()).hasSize(2_000);
    }

    @Test
    void JPEG가_아니면_받지_않는다() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
                .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> RoomImage.of(1L, 10L, png, 10, 10, NOW))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
        assertThatThrownBy(() -> RoomImage.of(1L, 10L, svg, 10, 10, NOW))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
        assertThatThrownBy(() -> RoomImage.of(1L, 10L, new byte[0], 10, 10, NOW))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
    }

    @Test
    void 너무_큰_사진과_크기가_이상한_사진은_받지_않는다() {
        assertThatThrownBy(() -> RoomImage.of(1L, 10L, jpeg(RoomImage.MAX_BYTES + 1), 100, 100, NOW))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
        assertThat(RoomImage.of(1L, 10L, jpeg(RoomImage.MAX_BYTES), 100, 100, NOW).content())
                .hasSize(RoomImage.MAX_BYTES);
        assertThatThrownBy(() -> RoomImage.of(1L, 10L, jpeg(100), 0, 100, NOW))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
        assertThatThrownBy(() -> RoomImage.of(1L, 10L, jpeg(100), 100, RoomImage.MAX_SIDE + 1, NOW))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
    }
}
