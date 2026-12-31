package com.iq.anthology.novel;

/**
 * 소설에서 일어난 일. 모임방·펫이 받아서 알린다(novel 패키지는 누가 듣는지 모른다).
 * 트랜잭션이 커밋된 뒤에만 전달된다.
 */
public final class NovelEvents {

    private NovelEvents() {
    }

    /** 누가 새 소설을 시작했다. partnerId는 정한 짝(없을 수 있다). */
    public record Started(String code, Long novelId, String title, Long writerId, Long partnerId, String mark) {
    }

    /** 누가 한 대목을 이었다. nextId는 다음에 쓸 사람. */
    public record Continued(String code, Long novelId, String title, Long writerId, Long nextId, String mark) {
    }

    /** 누가 여기서 끝내자고 했다. otherId는 답할 사람. */
    public record EndProposed(String code, Long novelId, String title, Long writerId, Long otherId, String mark) {
    }

    /** 둘이 동의해 완결했다. writerId는 마지막에 동의한 사람. */
    public record Finished(String code, Long novelId, String title, Long writerId, Long otherId) {
    }
}
