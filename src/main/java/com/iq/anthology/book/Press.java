package com.iq.anthology.book;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * 책을 찍어 내는 곳. 조판은 오래 걸리는 계산이라(작은 서버에서는 몇 초), 두 가지를 지킨다.
 *
 * <ul>
 *   <li>같은 책은 한 번에 하나만 찍는다. 여럿이 동시에 받으러 와도 한 번만 찍고 나머지는 그 결과를 받는다.</li>
 *   <li>원고가 그대로면 다시 찍지 않고 찍어 둔 것을 내준다. 원고가 한 글자라도 바뀌면 새로 찍는다.</li>
 * </ul>
 *
 * <p>찍어 둔 책은 최근 것 몇 권만 들고 있는다. 원고는 지문(SHA-256)만 기억한다.
 */
final class Press {

    /** 들고 있는 책 수. 책 한 권이 보통 수백 KB, 커도 몇 MB다. */
    static final int KEEP = 6;
    /** 이보다 큰 책은 들고 있지 않는다(받을 때마다 찍는다). */
    static final int KEEP_MAX_BYTES = 4 * 1024 * 1024;

    private final Map<String, Object> turns = new ConcurrentHashMap<>();
    private final Map<String, Printed> shelf = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Printed> eldest) {
            return size() > KEEP;
        }
    };

    /**
     * @param edition 어느 책의 어느 판형인지(문집 코드와 형식)
     * @param printer 원고를 책으로 찍는 함수. 원고만으로 결과가 정해져야 한다
     */
    byte[] print(String edition, Manuscript manuscript, Function<Manuscript, byte[]> printer) {
        byte[] fingerprint = fingerprint(manuscript);
        synchronized (turns.computeIfAbsent(edition, key -> new Object())) {
            Printed last = kept(edition);
            if (last != null && Arrays.equals(last.fingerprint(), fingerprint)) {
                return last.book();
            }
            byte[] book = printer.apply(manuscript);
            keep(edition, new Printed(fingerprint, book));
            return book;
        }
    }

    private Printed kept(String edition) {
        synchronized (shelf) {
            return shelf.get(edition);
        }
    }

    private void keep(String edition, Printed printed) {
        synchronized (shelf) {
            if (printed.book().length > KEEP_MAX_BYTES) {
                shelf.remove(edition);
            } else {
                shelf.put(edition, printed);
            }
        }
    }

    /** 원고의 지문. 레코드의 toString은 모든 칸을 차례로 담으므로, 원고가 같으면 지문도 같다. */
    private static byte[] fingerprint(Manuscript manuscript) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(manuscript.toString().getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Printed(byte[] fingerprint, byte[] book) {
    }
}
