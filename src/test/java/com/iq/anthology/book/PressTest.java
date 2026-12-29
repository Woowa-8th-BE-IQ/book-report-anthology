package com.iq.anthology.book;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class PressTest {

    private final AtomicInteger printed = new AtomicInteger();

    private byte[] print(Manuscript manuscript) {
        printed.incrementAndGet();
        return manuscript.title().getBytes();
    }

    private static Manuscript manuscript(String title, String body) {
        return new Manuscript("urn:uuid:00000000-0000-0000-0000-000000000001", title, "마틴 파울러, 『리팩터링』",
                "마틴 파울러, 『리팩터링』을 읽고", null, LocalDate.of(2026, 12, 1),
                List.of(new Manuscript.Piece(1, "코드보다 나를 먼저", "감자", null, body)));
    }

    @Test
    void 원고가_그대로면_다시_찍지_않고_찍어_둔_책을_내준다() {
        Press press = new Press();

        byte[] first = press.print("abcd.pdf", manuscript("문집", "본문"), this::print);
        byte[] again = press.print("abcd.pdf", manuscript("문집", "본문"), this::print);

        assertThat(again).isSameAs(first);
        assertThat(printed).hasValue(1);
    }

    @Test
    void 원고가_한_글자라도_바뀌면_새로_찍는다() {
        Press press = new Press();

        byte[] first = press.print("abcd.pdf", manuscript("문집", "본문"), this::print);
        byte[] changed = press.print("abcd.pdf", manuscript("문집", "본문."), this::print);
        byte[] back = press.print("abcd.pdf", manuscript("문집", "본문"), this::print);

        assertThat(changed).isNotSameAs(first);
        assertThat(back).isNotSameAs(first); // 판형마다 가장 최근에 찍은 것 하나만 들고 있는다
        assertThat(printed).hasValue(3);
    }

    @Test
    void 판형이_다르면_따로_찍는다() {
        Press press = new Press();
        Manuscript manuscript = manuscript("문집", "본문");

        press.print("abcd.pdf", manuscript, this::print);
        press.print("abcd.epub", manuscript, this::print);
        press.print("wxyz.pdf", manuscript, this::print);

        assertThat(printed).hasValue(3);
    }

    @Test
    void 여럿이_동시에_같은_책을_받으러_와도_한_번만_찍는다() {
        Press press = new Press();
        Manuscript manuscript = manuscript("문집", "본문");

        List<byte[]> books = IntStream.range(0, 8)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> press.print("abcd.pdf", manuscript, slow -> {
                    try {
                        Thread.sleep(100); // 찍는 데 시간이 걸리는 동안 나머지가 몰려온다
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return print(slow);
                })))
                .toList().stream().map(CompletableFuture::join).toList();

        assertThat(printed).hasValue(1);
        assertThat(books).allSatisfy(book -> assertThat(book).isSameAs(books.get(0)));
    }

    @Test
    void 최근에_찍은_몇_권만_들고_있고_너무_큰_책은_들고_있지_않는다() {
        Press press = new Press();
        Manuscript manuscript = manuscript("문집", "본문");

        press.print("first.pdf", manuscript, this::print);
        for (int i = 0; i < Press.KEEP; i++) {
            press.print("book" + i + ".pdf", manuscript, this::print);
        }
        press.print("first.pdf", manuscript, this::print); // 밀려났으니 다시 찍는다
        assertThat(printed).hasValue(Press.KEEP + 2);

        printed.set(0);
        press.print("huge.pdf", manuscript, m -> { printed.incrementAndGet(); return new byte[Press.KEEP_MAX_BYTES + 1]; });
        press.print("huge.pdf", manuscript, m -> { printed.incrementAndGet(); return new byte[Press.KEEP_MAX_BYTES + 1]; });
        assertThat(printed).hasValue(2);
    }
}
