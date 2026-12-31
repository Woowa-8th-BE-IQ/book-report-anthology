package com.iq.anthology.book;

import static org.assertj.core.api.Assertions.assertThat;

import com.iq.anthology.anthology.AnthologyService;
import com.iq.anthology.anthology.AnthologyService.Admission;
import com.iq.anthology.essay.EssayService;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** 책(PDF·EPUB)을 만드는 데는 시간이 걸린다. 그동안 DB 커넥션을 붙들지 않고, 같은 책을 거듭 만들지 않는다. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:book;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE")
class BookServiceTest {

    @Autowired
    private AnthologyService anthologyService;
    @Autowired
    private EssayService essayService;
    @Autowired
    private BookService bookService;
    @Autowired
    private DataSource dataSource;

    @Test
    void 책을_조판하는_동안에는_DB_커넥션을_쥐고_있지_않는다() throws Exception {
        Admission editor = closedAnthology("두꺼운 문집", 30, 20_000); // 조판에 눈에 띄게 시간이 걸릴 만큼 두꺼운 책
        HikariPoolMXBean pool = dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean();

        CompletableFuture<BookService.Book> printing =
                CompletableFuture.supplyAsync(() -> bookService.pdf(editor.code(), editor.token()));
        // 조판하는 동안에는 커넥션이 풀에 돌아와 있어야 한다. 조판 내내 커넥션을 쥐고 있으면 쉬는 모습이 거의 안 보인다.
        // (원고를 읽기 시작하기 전의 짧은 틈도 쉬는 것으로 세지만 몇 번뿐이다. 원고 읽는 순간을 꼭 봐야 세도록 하면,
        //  읽기가 2ms 안에 끝날 때 한 번도 세지 못해 테스트가 흔들렸다)
        int idleWhilePrinting = 0;
        while (!printing.isDone()) {
            if (pool.getActiveConnections() == 0) {
                idleWhilePrinting++;
            }
            TimeUnit.MILLISECONDS.sleep(2);
        }

        assertThat(printing.get().content()).isNotEmpty();
        assertThat(idleWhilePrinting)
                .as("조판하는 동안 커넥션이 쉬고 있는 것을 본 횟수(2ms마다 확인)")
                .isGreaterThan(20);
    }

    @Test
    void 원고가_그대로면_만들어_둔_책을_내주고_바뀌면_새로_만든다() {
        Admission editor = closedAnthology("얇은 문집", 2, 400);

        BookService.Book first = bookService.pdf(editor.code(), editor.token());
        BookService.Book again = bookService.pdf(editor.code(), editor.token());
        BookService.Book epub = bookService.epub(editor.code(), editor.token());
        assertThat(again.content()).isSameAs(first.content());
        assertThat(epub.content()).isNotSameAs(first.content());

        // 마감 뒤에도 원고는 바뀔 수 있다(부록, 책에서 빼기, 순서). 바뀌면 새로 만든다
        anthologyService.attachAppendix(editor.code(), editor.token(), "부록을 덧붙였다.");
        BookService.Book changed = bookService.pdf(editor.code(), editor.token());
        assertThat(changed.content()).isNotSameAs(first.content());
        assertThat(bookService.pdf(editor.code(), editor.token()).content()).isSameAs(changed.content());
    }

    /** 참여자 writers명이 length자짜리 독후감을 한 편씩 내고 마감한 문집. 엮은이의 출입증을 돌려준다. */
    private Admission closedAnthology(String title, int writers, int length) {
        Admission editor = anthologyService.open(title, "리팩터링", "마틴 파울러", null, "레오", null);
        String sentence = "같은 책을 읽고도 서로 다른 문장에 멈춘다는 게 신기했다. ";
        String body = sentence.repeat(length / sentence.length() + 1).substring(0, length);
        essayService.save(editor.code(), editor.token(), "엮은이의 글", null, body, true);
        for (int i = 1; i < writers; i++) {
            Admission writer = anthologyService.join(editor.code(), "글쓴이" + i, null);
            essayService.save(editor.code(), writer.token(), i + "번째 글", null, body, true);
        }
        essayService.close(editor.code(), editor.token());
        return editor;
    }
}
