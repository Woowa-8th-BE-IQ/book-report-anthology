package com.iq.anthology.room;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.iq.anthology.room.RoomHub.Position;
import com.iq.anthology.support.ErrorType;
import org.junit.jupiter.api.Test;

class RoomHubTest {

    private final RoomHub hub = new RoomHub();

    @Test
    void 자리는_방_밖으로_나가지_않는다() {
        assertThat(new Position(-0.3, 1.7)).isEqualTo(new Position(0, 1));
        assertThat(new Position(0.12345, 0.5)).isEqualTo(new Position(0.123, 0.5));
    }

    @Test
    void 숫자가_아닌_자리는_거절한다() {
        assertThatThrownBy(() -> new Position(Double.NaN, 0.5))
                .extracting("type").isEqualTo(ErrorType.RULE_VIOLATION);
    }

    @Test
    void 방에_있는_사람만_움직일_수_있다() {
        hub.move(1L, 10L, new Position(0.2, 0.2));
        assertThat(hub.positionsOf(1L)).isEmpty();

        hub.join(1L, 10L);
        hub.move(1L, 10L, new Position(0.2, 0.3));

        assertThat(hub.online(1L)).containsExactly(10L);
        assertThat(hub.positionsOf(1L)).containsEntry(10L, new Position(0.2, 0.3));
    }

    @Test
    void 아무도_걷지_않은_방에서_나가도_바로_빠지고_마지막_접속이_남는다() {
        java.util.List<Long> left = new java.util.ArrayList<>();
        hub.onLeave((anthologyId, contributorId) -> left.add(contributorId));
        hub.join(1L, 10L);
        hub.join(1L, 11L);

        hub.kick(1L, 11L);

        assertThat(hub.online(1L)).containsExactly(10L);
        assertThat(left).containsExactly(11L);
    }

    @Test
    void 서고에서는_서고에_들어온_사람만_움직이고_자리_하나에는_한_사람만_앉는다() {
        hub.join(1L, 10L); // 모임방에만
        hub.moveInLibrary(1L, 10L, new RoomHub.Spot(new Position(0.5, 0.5), null, "read"));
        assertThat(hub.librarySpotsOf(1L)).isEmpty();

        hub.join(1L, 10L, true);
        hub.join(1L, 11L, true);
        assertThat(hub.inLibrary(1L)).containsExactly(10L, 11L);
        assertThat(hub.online(1L)).containsExactly(10L, 11L); // 서고에 있어도 모임방에 있는 것으로 센다

        assertThat(hub.moveInLibrary(1L, 10L, new RoomHub.Spot(new Position(0.3, 0.4), "bench-1", "write"))).isTrue();
        assertThat(hub.moveInLibrary(1L, 11L, new RoomHub.Spot(new Position(0.3, 0.4), "bench-1", null))).isFalse();
        assertThat(hub.librarySpotsOf(1L).get(10L).seat()).isEqualTo("bench-1");
        assertThat(hub.librarySpotsOf(1L)).doesNotContainKey(11L);

        // 일어나면 다른 사람이 앉을 수 있다
        hub.moveInLibrary(1L, 10L, new RoomHub.Spot(new Position(0.3, 0.45), null, "write"));
        assertThat(hub.moveInLibrary(1L, 11L, new RoomHub.Spot(new Position(0.3, 0.4), "bench-1", null))).isTrue();
    }

    @Test
    void 서고_자리_이름과_상태는_정해진_모양만_받는다() {
        RoomHub.Spot spot = new RoomHub.Spot(new Position(0.1, 0.1), "<script>", "dance");

        assertThat(spot.seat()).isNull();
        assertThat(spot.status()).isEqualTo("read");
        assertThat(new RoomHub.Spot(new Position(0.1, 0.1), "tl-2", "rest").seat()).isEqualTo("tl-2");
    }

    @Test
    void 서고_장소_층_자세도_정해진_모양만_받는다() {
        RoomHub.Spot odd = new RoomHub.Spot(new Position(0.1, 0.1), null, "rest", "Roof!", 9, "dance");
        RoomHub.Spot loft = new RoomHub.Spot(new Position(0.1, 0.1), "loft-futon", "rest", "hall", 1, "sleep");

        assertThat(odd.place()).isEqualTo("hall");
        assertThat(odd.level()).isEqualTo(3);
        assertThat(odd.pose()).isEqualTo("up");
        assertThat(loft.level()).isEqualTo(1);
        assertThat(loft.pose()).isEqualTo("sleep");
        assertThat(new RoomHub.Spot(new Position(0.1, 0.1), null, "read").place()).isEqualTo("hall");
    }

    @Test
    void 서고에서_손에_드는_것은_카페_메뉴만_받는다() {
        RoomHub.Spot latte = new RoomHub.Spot(new Position(0.1, 0.1), null, "read", "cafe", 0, "up", "latte");
        RoomHub.Spot odd = new RoomHub.Spot(new Position(0.1, 0.1), null, "read", "cafe", 0, "up", "<script>");

        assertThat(latte.hold()).isEqualTo("latte");
        assertThat(latte.event(1L)).containsEntry("hold", "latte");
        assertThat(odd.hold()).isNull();
        assertThat(odd.event(1L)).doesNotContainKey("hold");
    }

    @Test
    void 서고에서_나가면_서고_자리도_지워진다() {
        hub.join(1L, 10L, true);
        hub.join(1L, 11L, true);
        hub.moveInLibrary(1L, 11L, new RoomHub.Spot(new Position(0.2, 0.2), "nook-l", "rest"));

        hub.kick(1L, 11L);

        assertThat(hub.inLibrary(1L)).containsExactly(10L);
        assertThat(hub.librarySpotsOf(1L)).doesNotContainKey(11L);
    }
    @Test
    void 받지_못하는_연결은_말하는_사람을_붙잡지_않고_줄이_넘치면_끊긴다() {
        // 전송 스레드가 영영 돌지 않는 상황: 연결 하나가 막혀 아무것도 빠져나가지 못한다
        RoomHub stuck = new RoomHub(task -> { });
        java.util.List<Long> left = new java.util.ArrayList<>();
        stuck.onLeave((anthologyId, contributorId) -> left.add(contributorId));
        stuck.join(1L, 10L);

        for (int i = 0; i <= RoomHub.OUTBOX_MAX; i++) {
            stuck.broadcast(1L, "message", java.util.Map.of("id", i)); // 막히지 않고 바로 돌아온다
        }

        assertThat(stuck.online(1L)).isEmpty();
        assertThat(left).containsExactly(10L);
    }

    @Test
    void 한_연결로_나가는_이벤트는_보낸_순서대로_하나씩_비운다() {
        java.util.List<Runnable> tasks = new java.util.ArrayList<>();
        RoomHub queued = new RoomHub(tasks::add);
        queued.join(1L, 10L);
        queued.broadcast(1L, "message", java.util.Map.of("id", 1));
        queued.broadcast(1L, "message", java.util.Map.of("id", 2));

        assertThat(tasks).hasSize(1); // 비우는 일은 연결마다 하나만 돈다

        tasks.get(0).run();
        queued.broadcast(1L, "message", java.util.Map.of("id", 3));

        assertThat(tasks).hasSize(2); // 다 비운 뒤에 온 것은 새로 잡는다
        assertThat(queued.online(1L)).containsExactly(10L);
    }
}
