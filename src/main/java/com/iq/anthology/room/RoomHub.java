package com.iq.anthology.room;

import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 모임방의 실시간 연결(Server-Sent Events). 누가 들어와 있는지 기억하고, 말·쓰는 중·들고 남을 방 전체에 알린다.
 *
 * <p>연결은 서버 한 대의 메모리에만 있다. 서버를 여러 대로 늘리면 Redis pub/sub 같은 중계가 필요하다.
 * 연결이 끊겨도 브라우저(EventSource)가 알아서 다시 붙고, 말은 DB에 남아 있으니 잃지 않는다.
 */
@Component
public class RoomHub {

    static final Duration CONNECTION_TTL = Duration.ofMinutes(15);
    /** 한 연결에 밀려 있을 수 있는 이벤트 수. 넘치면 받지 못하는 연결로 보고 끊는다(브라우저가 다시 붙는다). */
    static final int OUTBOX_MAX = 256;

    /**
     * 지금 떠 있는 서버 판. 배포하면 바뀐다(Render는 커밋을, 그 밖에서는 켠 시각을 쓴다).
     * 펫·모임방 화면은 다시 붙었을 때 이 값이 다르면 스스로 새로 고친다.
     */
    public static final String BUILD = java.util.Optional.ofNullable(System.getenv("RENDER_GIT_COMMIT"))
            .filter(commit -> !commit.isBlank())
            .orElseGet(() -> Long.toString(System.currentTimeMillis(), 36));

    private final Map<Long, List<Connection>> rooms = new ConcurrentHashMap<>();
    /** 방 안에서 걸어간 자리. 방을 완전히 나가면 지워지고 다시 들어오면 제자리에서 시작한다. */
    private final Map<Long, Map<Long, Position>> positions = new ConcurrentHashMap<>();
    /** 꼬깃 서고(문집마다 하나 있는 넓은 공간) 안의 자리·앉은 곳·상태. 모임방 자리와 따로 둔다. 저장하지 않는다. */
    private final Map<Long, Map<Long, Spot>> librarySpots = new ConcurrentHashMap<>();
    private volatile java.util.function.BiConsumer<Long, Long> leaveListener = (anthologyId, contributorId) -> { };
    /**
     * 실제 전송을 맡는 스레드. 말한 사람의 요청 스레드나 하트비트 스레드에서 직접 쓰지 않는다.
     * 받지 못하는 연결 하나(잠든 노트북 등)에 쓰다가 막히면 그 연결의 전송만 멈추고 나머지는 그대로 흐른다.
     */
    private final Executor senders;

    public RoomHub() {
        this(Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "room-send");
            thread.setDaemon(true);
            return thread;
        }));
    }

    RoomHub(Executor senders) {
        this.senders = senders;
    }

    /** 한 사람의 마지막 연결이 끊길 때 불린다(마지막 접속 기록용). */
    public void onLeave(java.util.function.BiConsumer<Long, Long> listener) {
        this.leaveListener = listener;
    }

    /** 방에 들어온다. 들어온 사람에게 지금 있는 사람들을, 방 전체에 새 얼굴을 알린다. */
    public SseEmitter join(Long anthologyId, Long contributorId) {
        return join(anthologyId, contributorId, false);
    }

    /**
     * library가 참이면 꼬깃 서고 화면에서 붙은 연결이다. 서고에 있는 사람도 모임방에 있는 것으로 센다
     * (같은 대화를 나누고 펫의 "몇 명 있어요"에도 잡힌다). 서고 안의 자리는 서고에 있는 사람끼리만 보인다.
     */
    public SseEmitter join(Long anthologyId, Long contributorId, boolean library) {
        SseEmitter emitter = new SseEmitter(CONNECTION_TTL.toMillis());
        Connection connection = new Connection(contributorId, emitter, library, new Outbox());
        List<Connection> room = rooms.computeIfAbsent(anthologyId, id -> new CopyOnWriteArrayList<>());
        room.add(connection);
        Runnable leave = () -> leave(anthologyId, connection);
        emitter.onCompletion(leave);
        emitter.onTimeout(leave);
        emitter.onError(error -> leave.run());

        send(anthologyId, connection, "hello", Map.of("online", online(anthologyId),
                "positions", positionsOf(anthologyId), "build", BUILD, "library", library(anthologyId)));
        broadcast(anthologyId, "presence", Map.of("online", online(anthologyId)));
        if (library) {
            broadcast(anthologyId, "library", library(anthologyId));
        }
        return emitter;
    }

    public void broadcast(Long anthologyId, String event, Object data) {
        for (Connection connection : rooms.getOrDefault(anthologyId, List.of())) {
            send(anthologyId, connection, event, data);
        }
    }

    /** 한 사람에게만 보낸다(그 사람이 연 탭·펫 모두). */
    public void sendTo(Long anthologyId, Long contributorId, String event, Object data) {
        for (Connection connection : rooms.getOrDefault(anthologyId, List.of())) {
            if (connection.contributorId().equals(contributorId)) {
                send(anthologyId, connection, event, data);
            }
        }
    }

    /** 누군가 들어와 있는 방(문집 id). */
    public Set<Long> activeRooms() {
        return Set.copyOf(rooms.keySet());
    }

    /** 지금 방에 있는 참여자 id. 한 사람이 탭을 여러 개 열어도 한 번만 센다. */
    public Set<Long> online(Long anthologyId) {
        Set<Long> ids = new LinkedHashSet<>();
        rooms.getOrDefault(anthologyId, List.of()).forEach(connection -> ids.add(connection.contributorId()));
        return ids;
    }

    /** 내 아바타를 방 안의 (x, y)로 옮긴다. 둘 다 0~1(방 너비·높이에 대한 비율)이다. */
    public void move(Long anthologyId, Long contributorId, Position position) {
        if (!online(anthologyId).contains(contributorId)) {
            return; // 방에 없는 사람은 움직일 수 없다
        }
        positions.computeIfAbsent(anthologyId, id -> new ConcurrentHashMap<>()).put(contributorId, position);
        broadcast(anthologyId, "move", Map.of("contributorId", contributorId, "x", position.x(), "y", position.y()));
    }

    public Map<Long, Position> positionsOf(Long anthologyId) {
        return Map.copyOf(positions.getOrDefault(anthologyId, Map.of()));
    }

    /** 지금 꼬깃 서고에 들어와 있는 참여자 id. */
    public Set<Long> inLibrary(Long anthologyId) {
        Set<Long> ids = new LinkedHashSet<>();
        rooms.getOrDefault(anthologyId, List.of()).stream().filter(Connection::library)
                .forEach(connection -> ids.add(connection.contributorId()));
        return ids;
    }

    public Map<Long, Spot> librarySpotsOf(Long anthologyId) {
        return Map.copyOf(librarySpots.getOrDefault(anthologyId, Map.of()));
    }

    /**
     * 서고 안에서 걷거나 앉는다. 서고에 없는 사람의 움직임은 조용히 무시한다.
     * 자리(방석·의자) 하나에는 한 사람만 앉는다. 이미 누가 앉은 자리면 false를 돌려주고 아무것도 바꾸지 않는다.
     */
    public boolean moveInLibrary(Long anthologyId, Long contributorId, Spot spot) {
        if (!inLibrary(anthologyId).contains(contributorId)) {
            return true;
        }
        Map<Long, Spot> spots = librarySpots.computeIfAbsent(anthologyId, id -> new ConcurrentHashMap<>());
        synchronized (spots) {
            if (spot.seat() != null && spots.entrySet().stream()
                    .anyMatch(e -> !e.getKey().equals(contributorId) && spot.seat().equals(e.getValue().seat()))) {
                return false;
            }
            spots.put(contributorId, spot);
        }
        broadcast(anthologyId, "library-move", spot.event(contributorId));
        return true;
    }

    /** 서고에서 짧은 몸짓(인사·기지개·책장 넘기기)을 한다. 저장하지 않고 알리기만 한다. */
    public void actInLibrary(Long anthologyId, Long contributorId, String act) {
        if (!inLibrary(anthologyId).contains(contributorId) || !Spot.ACTS.contains(act)) {
            return;
        }
        broadcast(anthologyId, "library-act", Map.of("contributorId", contributorId, "act", act));
    }

    private Map<String, Object> library(Long anthologyId) {
        Map<String, Object> spots = new java.util.HashMap<>();
        librarySpotsOf(anthologyId).forEach((id, spot) -> spots.put(id.toString(), spot.event(id)));
        return Map.of("here", inLibrary(anthologyId), "spots", spots);
    }

    /** 내보낸 사람의 연결을 끊는다. */
    public void kick(Long anthologyId, Long contributorId) {
        rooms.getOrDefault(anthologyId, List.of()).stream()
                .filter(connection -> connection.contributorId().equals(contributorId))
                .forEach(connection -> {
                    connection.emitter().complete();
                    leave(anthologyId, connection); // 바로 방에서 뺀다(완료 콜백을 기다리지 않는다)
                });
    }

    /**
     * 프록시가 조용한 연결을 끊지 않도록 20초마다 신호를 보낸다. 끊긴 연결도 이때 걸러진다.
     * 화면은 이 "ping"이 한동안 오지 않으면 연결이 죽은 것으로 보고 새로 붙는다.
     */
    @Scheduled(fixedDelay = 20_000)
    public void heartbeat() {
        rooms.forEach((anthologyId, room) -> room.forEach(connection ->
                enqueue(anthologyId, connection, SseEmitter.event().name("ping").data("1"))));
    }

    private void send(Long anthologyId, Connection connection, String event, Object data) {
        enqueue(anthologyId, connection, SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
    }

    /** 보낼 것을 연결의 줄에 세우기만 하고 바로 돌아온다. 줄이 넘치면 받지 못하는 연결이라 끊는다. */
    private void enqueue(Long anthologyId, Connection connection, SseEmitter.SseEventBuilder event) {
        Outbox outbox = connection.outbox();
        if (!outbox.events.offer(event)) {
            drop(anthologyId, connection);
            return;
        }
        if (outbox.draining.compareAndSet(false, true)) {
            try {
                senders.execute(() -> drain(anthologyId, connection));
            } catch (RuntimeException e) {
                outbox.draining.set(false);
                drop(anthologyId, connection);
            }
        }
    }

    /** 한 연결의 줄을 차례대로 비운다. 한 연결에는 한 번에 한 스레드만 쓴다(순서가 지켜진다). */
    private void drain(Long anthologyId, Connection connection) {
        Outbox outbox = connection.outbox();
        do {
            try {
                SseEmitter.SseEventBuilder event;
                while ((event = outbox.events.poll()) != null) {
                    connection.emitter().send(event);
                }
            } catch (IOException | RuntimeException e) {
                outbox.events.clear();
                outbox.draining.set(false);
                leave(anthologyId, connection);
                return;
            }
            outbox.draining.set(false);
            // 비우고 깃발을 내리는 사이에 새로 들어온 것이 있으면 다시 잡는다
        } while (!outbox.events.isEmpty() && outbox.draining.compareAndSet(false, true));
    }

    /** 받지 못하는 연결을 방에서 빼고 닫는다. */
    private void drop(Long anthologyId, Connection connection) {
        connection.outbox().events.clear();
        leave(anthologyId, connection);
        // 닫는 일도 부른 쪽에서 하지 않는다. 그 연결에 쓰다가 막힌 스레드가 잠금을 쥐고 있으면 닫기도 함께 기다린다
        try {
            senders.execute(() -> {
                try {
                    connection.emitter().complete();
                } catch (RuntimeException ignored) {
                    // 이미 닫힌 연결
                }
            });
        } catch (RuntimeException ignored) {
            // 전송 스레드를 더 만들 수 없다. 연결은 이미 방에서 뺐다
        }
    }

    private void leave(Long anthologyId, Connection connection) {
        List<Connection> room = rooms.get(anthologyId);
        if (room == null || !room.remove(connection)) {
            return;
        }
        boolean gone = !online(anthologyId).contains(connection.contributorId());
        boolean leftLibrary = connection.library() && !inLibrary(anthologyId).contains(connection.contributorId());
        if (leftLibrary) {
            Map<Long, Spot> walked = librarySpots.get(anthologyId);
            if (walked != null) {
                walked.remove(connection.contributorId());
            }
        }
        if (room.isEmpty()) {
            rooms.remove(anthologyId, room);
            positions.remove(anthologyId);
            librarySpots.remove(anthologyId);
        } else if (gone) {
            // 아무도 걷지 않은 방에는 자리 표가 없다(빈 Map.of()에 remove하면 예외가 나서 나간 사람이 계속 남았다)
            Map<Long, Position> walked = positions.get(anthologyId);
            if (walked != null) {
                walked.remove(connection.contributorId());
            }
        }
        if (gone) {
            try {
                leaveListener.accept(anthologyId, connection.contributorId());
            } catch (RuntimeException ignored) {
                // 기록 실패가 연결 정리를 막지 않게 한다
            }
        }
        broadcast(anthologyId, "presence", Map.of("online", online(anthologyId)));
        if (leftLibrary) {
            broadcast(anthologyId, "library", library(anthologyId));
        }
    }

    /** library: 꼬깃 서고 화면에서 붙은 연결인가. */
    private record Connection(Long contributorId, SseEmitter emitter, boolean library, Outbox outbox) {
    }

    /** 한 연결로 나갈 이벤트의 줄. draining이 참이면 어떤 스레드가 비우는 중이다. */
    private static final class Outbox {
        private final BlockingQueue<SseEmitter.SseEventBuilder> events = new LinkedBlockingQueue<>(OUTBOX_MAX);
        private final AtomicBoolean draining = new AtomicBoolean();
    }

    /**
     * 꼬깃 서고 안의 한 사람. x·y는 그 장소 바닥에 대한 0~1 비율, seat는 앉은(누운) 자리 이름(서 있으면 null),
     * status는 읽는 중(read)·쓰는 중(write)·쉬는 중(rest).
     * place는 서고 안의 장소(hall 큰 서고, roof 옥상 정원…), level은 층(0 바닥, 1 다락),
     * pose는 깨어 있음(up)·꾸벅꾸벅 조는 중(doze)·자는 중(sleep).
     * hold는 손에 든 것(북카페에서 산 음료 등, 없으면 null).
     */
    public record Spot(Position at, String seat, String status, String place, int level, String pose, String hold) {

        static final Set<String> STATUSES = Set.of("read", "write", "rest");
        static final Set<String> POSES = Set.of("up", "doze", "sleep");
        static final Set<String> ACTS = Set.of("bow", "stretch", "flip", "jump");
        static final Set<String> HOLDS = Set.of("americano", "latte", "cocoa", "matcha");
        private static final java.util.regex.Pattern SEAT = java.util.regex.Pattern.compile("[a-z0-9-]{1,24}");
        private static final java.util.regex.Pattern PLACE = java.util.regex.Pattern.compile("[a-z]{1,12}");

        public Spot {
            java.util.Objects.requireNonNull(at);
            if (seat != null && (seat.isBlank() || !SEAT.matcher(seat).matches())) {
                seat = null;
            }
            if (status == null || !STATUSES.contains(status)) {
                status = "read";
            }
            if (place == null || !PLACE.matcher(place).matches()) {
                place = "hall";
            }
            level = Math.clamp(level, 0, 3);
            if (pose == null || !POSES.contains(pose)) {
                pose = "up";
            }
            if (hold != null && !HOLDS.contains(hold)) {
                hold = null;
            }
        }

        /** 손에 든 것 없이. */
        public Spot(Position at, String seat, String status, String place, int level, String pose) {
            this(at, seat, status, place, level, pose, null);
        }

        /** 큰 서고 바닥에서 깨어 있는 사람(예전 화면이 보내는 모양). */
        public Spot(Position at, String seat, String status) {
            this(at, seat, status, "hall", 0, "up", null);
        }

        Map<String, Object> event(Long contributorId) {
            Map<String, Object> event = new java.util.HashMap<>();
            event.put("contributorId", contributorId);
            event.put("x", at.x());
            event.put("y", at.y());
            event.put("status", status);
            event.put("place", place);
            event.put("level", level);
            event.put("pose", pose);
            if (seat != null) {
                event.put("seat", seat);
            }
            if (hold != null) {
                event.put("hold", hold);
            }
            return event;
        }
    }

    /** 방 안의 자리. 0~1 밖의 값은 가장자리로 붙인다. */
    public record Position(double x, double y) {

        public Position {
            if (Double.isNaN(x) || Double.isNaN(y)) {
                throw com.iq.anthology.support.DomainException.rule("자리가 숫자가 아니에요.");
            }
            x = Math.round(Math.clamp(x, 0.0, 1.0) * 1000) / 1000.0;
            y = Math.round(Math.clamp(y, 0.0, 1.0) * 1000) / 1000.0;
        }
    }
}
